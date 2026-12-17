// Conner Ward via Opus 5.5 2026
package dev.connerward.caravanroads.farmstead;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.crsupport.RoadAnchor;
import dev.connerward.caravanroads.crsupport.RoadCorridor;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.Field;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code roadAnchorStructures} (MM-D558): buildings that only ever stand beside a road. Conner, 2026-12-16: no lone barns "in the middle of
 * nowhere without being anchored to a road". The structure's own set stays empty (rustic-placement datapack); caravan-roads places it
 * instead, from the finished road plan: every planned edge offers spots ({@link RoadAnchor#spots}, one per {@code roadAnchorEvery} blocks of
 * road, away from the villages at its ends), and on the server thread, once the spot's chunks are loaded, the first listed structure whose own
 * biomes hold the spot is fitted beside the road ({@link RoadAnchor#fit}: long side along the road, clear of every road edge by
 * {@code roadAnchorGap}, within {@code roadAnchorReach} of the centre line), checked like a farmstead lot (ground range, water, built blocks,
 * fields, structures, villages) and placed through its pool element on the farmstead pad with a short path to the road. Once per spot.
 *
 * Not a veto on the set's own starts: at STRUCTURE_STARTS the road plan is not ready in this pack (a long-run test refused 14 of 14 barn
 * starts after a 5 s wait each; docs/INCIDENTS.md 2026-12-17). Not tied to farmsteads either: lone-field farmsteads are too rare (one field in
 * 1280 x 1280 blocks of the lean test world, and it had no lot).
 */
public final class RoadBuilding {
    private RoadBuilding() {}

    private static final int SWEEP_TICKS = 20, PER_SWEEP = 32, MAX_QUEUE = 4096, MAX_TRIES = 600;

    private record Entry(EdgePlan ep, RoadAnchor.Spot spot, AtomicInteger tries) {}

    private static final ConcurrentLinkedQueue<Entry> QUEUE = new ConcurrentLinkedQueue<>();
    private static final Set<Long> SEEN = ConcurrentHashMap.newKeySet();
    private static int since;

    public static void clear() { QUEUE.clear(); SEEN.clear(); }

    /** Planner threads: queue the spots of a finished edge plan. */
    public static void offer(EdgePlan ep) {
        CaravanConfig cfg = CaravanConfig.get();
        if (cfg.roadAnchorStructures == null || cfg.roadAnchorStructures.isEmpty()) return;
        for (RoadAnchor.Spot s : RoadAnchor.spots(ep.x, ep.z, ep.connA, ep.connB, ep.edge.seed(), cfg.roadAnchorEvery, cfg.roadAnchorReach * 0.6)) {
            if (QUEUE.size() >= MAX_QUEUE) return;
            if (SEEN.add(s.key())) QUEUE.add(new Entry(ep, s, new AtomicInteger()));
        }
    }

    public static void tick(MinecraftServer server) {
        if (++since < SWEEP_TICKS) return;
        since = 0;
        // spots whose chunks are not loaded are cheap to skip: look at up to PER_SWEEP of them, judge at most one
        for (int k = 0; k < PER_SWEEP; k++) {
            Entry e = QUEUE.poll();
            if (e == null) return;
            try {
                ServerLevel level = server.overworld();
                FarmsteadData data = level.getDataStorage().computeIfAbsent(FarmsteadData.FACTORY, FarmsteadData.NAME);
                if (data.done.contains(e.spot.key())) continue;
                String r = process(level, e);
                if (r == null) { if (e.tries.incrementAndGet() < MAX_TRIES) QUEUE.add(e); continue; }   // chunks round it not loaded yet
                if (!r.isEmpty()) Farmstead.LOG.info("[caravan] road building: none at {} {} ({})", e.spot.x(), e.spot.z(), r);
                data.done.add(e.spot.key());
                data.setDirty();
                return;
            } catch (RuntimeException ex) {
                Farmstead.LOG.warn("[caravan] road building sweep failed", ex);
                return;
            }
        }
    }

    /** null = try again later (not loaded); "" = placed; otherwise why nothing stands at this spot. */
    private static String process(ServerLevel level, Entry e) {
        CaravanConfig cfg = CaravanConfig.get();
        int sx = e.spot.x(), sz = e.spot.z();
        int far = (int) Math.ceil(2 * cfg.roadAnchorReach + 48);
        if (!Farmstead.allLoaded(level, sx - far, sz - far, sx + far, sz + far)) return null;
        RoadNetwork n = RoadNetwork.get(level);
        if (n == null) return "no road network";
        // Every road that can touch the spot is already planned: all chunks within `far` are generated, and Country Roads finishes the plans
        // within 60 blocks of a chunk before painting it. So read the finished plans (never block the server thread on an unfinished one);
        // Waiting on plansReady() instead stalled the 2026-12-17 lean test after 20 spots (edges whose ellipse only reaches the spot need not
        // be planned at all).
        double pad = 2 * cfg.roadAnchorReach + 64;
        List<EdgePlan> near = new ArrayList<>();
        near.add(e.ep);
        for (EdgePlan p : n.readyPlans()) if (p != e.ep && passesNear(p, sx, sz, pad)) near.add(p);
        List<RoadCorridor.Seg> ground = new ArrayList<>(), all = new ArrayList<>();
        List<Field> fields = new ArrayList<>();
        for (EdgePlan p : near) {
            for (int i = 0; i + 1 < p.x.length; i++) {
                if (p.kind[i] == EdgePlan.TUNNEL || p.kind[i + 1] == EdgePlan.TUNNEL) continue;
                List<RoadCorridor.Seg> s = RoadCorridor.clip(new double[]{p.x[i], p.x[i + 1]}, new double[]{p.z[i], p.z[i + 1]},
                        new float[]{p.hw[i], p.hw[i + 1]}, sx, sz, sx, sz, pad);
                all.addAll(s);
                if (p.kind[i] == EdgePlan.GROUND && p.kind[i + 1] == EdgePlan.GROUND) ground.addAll(s);
            }
            if (p.fields != null) fields.addAll(p.fields);
        }
        FarmsteadRules.InField inField = (x, z) -> { for (Field f : fields) if (f.covers(x, z, 29.0)) return true; return false; };
        var structures = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        var pools = level.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
        var manager = level.getServer().getStructureManager();
        Map<String, Integer> why = new TreeMap<>();
        for (String id : cfg.roadAnchorStructures) {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            Holder<Structure> h = rl == null ? null : structures.getHolder(ResourceKey.create(Registries.STRUCTURE, rl)).orElse(null);
            if (h == null) { why.merge("unknown structure " + id, 1, Integer::sum); continue; }
            if (!h.value().biomes().contains(level.getBiome(new BlockPos(sx, Farmstead.groundTop(level, sx, sz), sz)))) { why.merge("biome", 1, Integer::sum); continue; }
            String poolId = Farmstead.startPool(level, h.value());
            StructureTemplatePool pool = poolId == null ? null : pools.get(ResourceLocation.tryParse(poolId));
            if (pool == null) { why.merge("no start pool", 1, Integer::sum); continue; }
            StructurePoolElement el = pool.getRandomTemplate(RandomSource.create(e.spot.key()));
            Vec3i size = el.getSize(manager, Rotation.NONE);
            int length = Math.max(size.getX(), size.getZ()), width = Math.min(size.getX(), size.getZ());
            RoadAnchor.Fit fit = RoadAnchor.fit(ground, all, sx, sz, length, width, cfg.roadAnchorReach, cfg.roadAnchorGap);
            if (fit == null) { why.merge("no room beside the road", 1, Integer::sum); continue; }
            int[] box = {fit.minX(), fit.minZ(), fit.maxX(), fit.maxZ()};
            int cx = (box[0] + box[2]) / 2, cz = (box[1] + box[3]) / 2;
            if (!FarmsteadRules.clearOfField(box, inField)) { why.merge("wheat field", 1, Integer::sum); continue; }
            int[] g = Farmstead.siteGround(level, box);
            if (g == null || g[2] != 0) { why.merge("water", 1, Integer::sum); continue; }
            if (!FarmsteadRules.siteOk(false, g[0], g[1], cfg.roadAnchorMaxSlope)) { why.merge("ground range " + (g[1] - g[0]), 1, Integer::sum); continue; }
            if (!Farmstead.naturalAround(level, box) || farmland(level, box)) { why.merge("built ground", 1, Integer::sum); continue; }
            if (level.structureManager().hasAnyStructureAt(new BlockPos(cx, g[0], cz)) || Farmstead.inVillageAt(level, cx, cz)
                    || Farmstead.inVillageAt(level, box[0], box[1]) || Farmstead.inVillageAt(level, box[2], box[3])) { why.merge("structure", 1, Integer::sum); continue; }
            // long side along the road; either long side may face it (the barn has doors on both), varied per spot
            boolean templateLongZ = size.getZ() >= size.getX();
            boolean flip = (e.spot.key() & 1L) == 0L;
            Rotation rot = templateLongZ == fit.longAlongX() ? (flip ? Rotation.CLOCKWISE_90 : Rotation.COUNTERCLOCKWISE_90)
                    : (flip ? Rotation.NONE : Rotation.CLOCKWISE_180);
            BoundingBox bb = Farmstead.placeElement(level, el, box, rot, FarmsteadRules.padTop(g[0], g[1]));
            int[] foot = RoadAnchor.nearestPoint(ground, cx, cz);
            Farmstead.connectPath(level, bb, new FarmsteadRules.Lot(cx, cz, fit.roadDistance(), foot[0], foot[1], 0));
            Farmstead.LOG.info("[caravan] road building {} at {} {} to {} {} ({}, {} blocks from the road centre line at {} {})", id,
                    bb.minX(), bb.minZ(), bb.maxX(), bb.maxZ(), rot, String.format("%.1f", fit.roadDistance()), foot[0], foot[1]);
            return "";
        }
        return why.toString();
    }

    private static boolean passesNear(EdgePlan p, double x, double z, double pad) {
        for (int i = 0; i < p.x.length; i += 4) if (Math.abs(p.x[i] - x) <= pad + 8 && Math.abs(p.z[i] - z) <= pad + 8) return true;
        return false;
    }

    private static boolean farmland(ServerLevel level, int[] box) {
        for (int x = box[0]; x <= box[2]; x += 2) for (int z = box[1]; z <= box[3]; z += 2) {
            BlockPos p = new BlockPos(x, Farmstead.groundTop(level, x, z) - 1, z);
            if (level.getBlockState(p).is(Blocks.FARMLAND) || level.getBlockState(p.above()).is(Blocks.WHEAT)) return true;
        }
        return false;
    }
}
