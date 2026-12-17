package dev.connerward.caravanroads.farmstead;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.JsonOps;
import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.farmstead.FarmsteadRules.Lot;
import dev.connerward.caravanroads.farmstead.FarmsteadRules.Tpl;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.Field;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.pools.SinglePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructurePoolElement;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Lone-field farmsteads (MM-D507 Q193). Country Roads plans wheat fields per road edge ({@code FieldPlanner.plan} fills
 * {@code EdgePlan.fields}); {@code FieldPlannerFarmsteadMixin} calls {@link #offer} from the planner threads. On the server
 * thread, one field per sweep: the field must not lie inside a village's piece boxes (config), the closest village gives the
 * building set, a lot on the field's rim next to its road is searched with the growth site rules (MM-D508), a small
 * farmhouse of that set is placed through its pool element (own processors) on a sloped pad with a short path to the road,
 * and one farmer villager is bound to a composter in or beside it. Once per field ({@link FarmsteadData}), deterministic.
 */
public final class Farmstead {
    static final Logger LOG = LoggerFactory.getLogger("caravanroads/farmstead");
    private static final int SWEEP_TICKS = 40, MAX_QUEUE = 4096, MAX_TRIES = 120;
    private static final String[] SKIP = {"street", "road", "terminator", "deco", "tree", "villager", "zombie", "animal", "center", "centre", "path", "bridge", "plate"};

    private record Entry(EdgePlan ep, Field f, AtomicInteger tries) {}

    private static final ConcurrentLinkedQueue<Entry> QUEUE = new ConcurrentLinkedQueue<>();
    private static final Set<Long> SEEN = ConcurrentHashMap.newKeySet();
    private static final Map<String, Style> STYLES = new ConcurrentHashMap<>();
    private static final Map<Long, String[]> NEAR = new ConcurrentHashMap<>();
    private static final String[] NO_VILLAGE = new String[0];
    private static volatile Set<Structure> villageSet;
    private static int since;

    private Farmstead() {}

    public static void clear() { QUEUE.clear(); SEEN.clear(); STYLES.clear(); NEAR.clear(); villageSet = null; }

    /** Planner threads: queue the fields of a planned edge (once per field per session). */
    public static void offer(EdgePlan ep) {
        if (!CaravanConfig.get().farmsteads || ep.fields == null) return;
        dev.connerward.caravanroads.crsupport.KeepEdge ke = dev.connerward.caravanroads.crsupport.KeepEdge.current();
        for (Field f : new ArrayList<>(ep.fields)) {
            if (ke != null && ke.inBandBlock((int) f.fx, (int) f.fz)) continue;
            if (QUEUE.size() >= MAX_QUEUE) return;
            if (SEEN.add(FarmsteadRules.fieldKey(f.cx(), f.cz()))) QUEUE.add(new Entry(ep, f, new AtomicInteger()));
        }
    }

    public static void tick(MinecraftServer server) {
        if (++since < SWEEP_TICKS) return;
        since = 0;
        Entry e = QUEUE.poll();
        if (e == null || !CaravanConfig.get().farmsteads) return;
        try {
            ServerLevel level = server.overworld();
            FarmsteadData data = level.getDataStorage().computeIfAbsent(FarmsteadData.FACTORY, FarmsteadData.NAME);
            long key = FarmsteadRules.fieldKey(e.f.cx(), e.f.cz());
            if (data.done.contains(key) || !e.ep.fields.contains(e.f)) return;
            Result r = process(level, e);
            if (r == Result.RETRY && e.tries.incrementAndGet() < MAX_TRIES) { QUEUE.add(e); return; }
            if (r == Result.ABSENT) {
                // the planned field never became real (discarded plan): forget it so a later real plan can be offered again
                if (e.tries.incrementAndGet() < ABSENT_TRIES) { QUEUE.add(e); return; }
                SEEN.remove(key);
                return;
            }
            data.done.add(key);
            data.setDirty();
        } catch (RuntimeException ex) {
            LOG.warn("[caravan] farmstead sweep failed", ex);
        }
    }

    private enum Result { DONE, RETRY, NONE, ABSENT }
    private static final int ABSENT_TRIES = 6;

    // ---- one field ----

    private static Result process(ServerLevel level, Entry e) {
        Field f = e.f;
        CaravanConfig cfg = CaravanConfig.get();
        if (!loaded(level, (int) f.fx, (int) f.fz)) return Result.RETRY;
        if (!fieldExists(level, f)) return Result.ABSENT;
        if (cfg.farmsteadLoneOnly && inVillage(level, f)) return Result.NONE;
        // the closest village: building set (style)
        String[] nv = nearestVillage(level, f, cfg);
        String structureId = nv.length > 0 ? nv[0] : null, startPool = nv.length > 1 ? nv[1] : null;
        Style style = null;
        for (String prefix : FarmStyle.order(structureId, startPool, null)) {
            style = style(level, prefix);
            if (style != null) break;
        }
        if (style == null) return Result.NONE;
        long seed = FarmsteadRules.fieldSeed(level.getSeed(), f.cx(), f.cz());
        Tpl tpl = FarmsteadRules.chooseTemplate(style.tpls, seed);
        if (tpl == null) return Result.NONE;
        // lot search
        List<double[]> road = new ArrayList<>();
        for (int i = 0; i < e.ep.x.length; i++) {
            if (Math.hypot(e.ep.x[i] - f.fx, e.ep.z[i] - f.fz) < 90) road.add(new double[] {e.ep.x[i], e.ep.z[i]});
        }
        FarmsteadRules.InField in = (x, z) -> f.covers(x, z, 29.0);
        for (Lot lot : FarmsteadRules.candidates(f.fx, f.fz, road, seed, in)) {
            int toward = FarmsteadRules.doorFacing(lot, f.fx, f.fz);
            int rot = FarmsteadRules.rotationSteps(tpl.front(), toward);
            int[] rs = FarmsteadRules.rotatedSize(tpl.sx(), tpl.sz(), rot);
            int[] box = FarmsteadRules.boxAround(lot.x(), lot.z(), rs[0], rs[1]);
            if (!FarmsteadRules.clearOfField(box, in)) continue;
            int reach = FarmsteadRules.TAPER_REACH + 2;
            if (!allLoaded(level, box[0] - reach, box[1] - reach, box[2] + reach, box[3] + reach)) {
                if (e.tries.get() < MAX_TRIES - 1) return Result.RETRY;
                continue;
            }
            int[] ground = siteGround(level, box);
            if (ground == null || !FarmsteadRules.siteOk(ground[2] != 0, ground[0], ground[1], cfg.farmsteadMaxRange)) continue;
            if (!naturalAround(level, box) || level.structureManager().hasAnyStructureAt(new BlockPos(lot.x(), ground[0], lot.z()))) continue;
            if (cfg.farmsteadLoneOnly && inVillageAt(level, lot.x(), lot.z())) continue;
            dev.connerward.caravanroads.crsupport.KeepEdge ke = dev.connerward.caravanroads.crsupport.KeepEdge.current();
            if (ke != null && (ke.inBandBlock(box[0], box[1]) || ke.inBandBlock(box[2], box[3]) || ke.inBandBlock(lot.x(), lot.z()))) continue;
            place(level, style, tpl, lot, box, rot, FarmsteadRules.padTop(ground[0], ground[1]), toward, f);
            LOG.info("[caravan] farmstead {} at {} {} for the field at {} {} (set {})", tpl.id(), box[0], box[1], f.cx(), f.cz(), style.prefix);
            return Result.DONE;
        }
        return Result.NONE;
    }

    /** Style source per 32-chunk cell: the nearest-structure search can force sync chunk loads, so run it once per cell. */
    private static String[] nearestVillage(ServerLevel level, Field f, CaravanConfig cfg) {
        long cell = FarmsteadRules.fieldKey(f.cx() >> 9, f.cz() >> 9);
        String[] hit = NEAR.get(cell);
        if (hit != null) return hit;
        Pair<BlockPos, Holder<Structure>> near = level.getChunkSource().getGenerator().findNearestMapStructure(level,
                level.registryAccess().registryOrThrow(Registries.STRUCTURE).getOrCreateTag(
                        TagKey.create(Registries.STRUCTURE, ResourceLocation.withDefaultNamespace("village"))),
                new BlockPos(f.cx(), 64, f.cz()), Math.max(8, cfg.farmsteadVillageSearch), false);
        String[] r = NO_VILLAGE;
        if (near != null) {
            String id = near.getSecond().unwrapKey().map(k -> k.location().toString()).orElse(null);
            r = new String[] {id, startPool(level, near.getSecond().value())};
        }
        NEAR.put(cell, r);
        return r;
    }

    /** The planned field really exists in the world: farmland or wheat near its centre (guards against discarded plans). */
    private static boolean fieldExists(ServerLevel level, Field f) {
        int crops = 0;
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        for (int dx = -6; dx <= 6; dx += 2) for (int dz = -6; dz <= 6; dz += 2) {
            int x = (int) Math.floor(f.fx) + dx, z = (int) Math.floor(f.fz) + dz;
            if (!(level.getChunkSource().getChunkNow(x >> 4, z >> 4) instanceof LevelChunk ch)) continue;
            int surf = ch.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
            for (int y = surf - 3; y <= surf; y++) {
                BlockState b = ch.getBlockState(q.set(x, y, z));
                if (b.is(Blocks.FARMLAND) || b.is(Blocks.WHEAT)) { crops++; break; }
            }
        }
        return FarmsteadRules.fieldPresent(crops);
    }

    // ---- site ----

    private static boolean loaded(ServerLevel level, int x, int z) { return level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null; }

    static boolean allLoaded(ServerLevel level, int x0, int z0, int x1, int z1) {
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) for (int cz = z0 >> 4; cz <= z1 >> 4; cz++)
            if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
        return true;
    }

    /** {lo, hi, water} of the footprint's ground top block y, water = 1 when a water column lies in the box + 2 margin. */
    static int[] siteGround(ServerLevel level, int[] box) {
        int[] wb = FarmsteadRules.waterBox(box);
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE, water = 0;
        for (int x = wb[0]; x <= wb[2]; x++) for (int z = wb[1]; z <= wb[3]; z++) {
            if (!(level.getChunkSource().getChunkNow(x >> 4, z >> 4) instanceof LevelChunk ch)) return null;
            int surf = ch.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15) - 1;
            if (!ch.getBlockState(new BlockPos(x, surf, z)).getFluidState().isEmpty()) { water = 1; continue; }
            if (x >= box[0] && x <= box[2] && z >= box[1] && z <= box[3]) {
                int g = groundTop(level, x, z) - 1;
                lo = Math.min(lo, g); hi = Math.max(hi, g);
            }
        }
        return lo == Integer.MAX_VALUE ? null : new int[] {lo, hi, water};
    }

    static int groundTop(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        while (y > level.getMinBuildHeight() + 1) {
            BlockState b = level.getBlockState(new BlockPos(x, y - 1, z));
            if (b.is(BlockTags.LOGS) || b.is(BlockTags.LEAVES) || b.is(Blocks.VINE) || b.isAir()) y--; else break;
        }
        return y;
    }

    /** No built block (fence, wall, planks ...) in the footprint + 1 ring: only natural ground, plants, wheat fields. */
    static boolean naturalAround(ServerLevel level, int[] box) {
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        for (int x = box[0] - 1; x <= box[2] + 1; x++) for (int z = box[1] - 1; z <= box[3] + 1; z++) {
            int g = groundTop(level, x, z);
            for (int y = g - 1; y <= g + 2; y++) {
                String id = level.getBlockState(q.set(x, y, z)).getBlock().builtInRegistryHolder().key().location().toString();
                if (!isNatural(id)) return false;
            }
        }
        return true;
    }

    static boolean isNatural(String id) {
        if (id.startsWith("minecraft:")) {
            String p = id.substring(10);
            if (p.endsWith("_leaves") || p.endsWith("_log") || p.endsWith("_sapling") || p.endsWith("_ore") || p.endsWith("_terracotta") || p.endsWith("_sand")) return true;
            if (p.equals("air") || p.equals("cave_air") || p.equals("water") || p.equals("grass_block") || p.equals("dirt") || p.equals("coarse_dirt")
                    || p.equals("podzol") || p.equals("mycelium") || p.equals("rooted_dirt") || p.equals("mud") || p.equals("clay") || p.equals("gravel")
                    || p.equals("sand") || p.equals("sandstone") || p.equals("snow") || p.equals("snow_block") || p.equals("dirt_path") || p.equals("farmland")
                    || p.equals("short_grass") || p.equals("tall_grass") || p.equals("fern") || p.equals("large_fern") || p.equals("dead_bush")
                    || p.equals("vine") || p.equals("stone") || p.equals("granite") || p.equals("diorite") || p.equals("andesite") || p.equals("terracotta")
                    || p.equals("wheat") || p.equals("sugar_cane") || p.equals("moss_block") || p.equals("moss_carpet") || p.equals("sweet_berry_bush")
                    || p.equals("dandelion") || p.equals("poppy") || p.equals("cornflower") || p.equals("oxeye_daisy") || p.equals("azure_bluet")
                    || p.equals("lily_of_the_valley") || p.equals("sunflower") || p.equals("lilac") || p.equals("rose_bush") || p.equals("peony")
                    || p.equals("pumpkin") || p.equals("melon") || p.equals("cactus") || p.equals("bamboo") || p.equals("bedrock") || p.equals("deepslate")) return true;
            return false;
        }
        return false;
    }

    // ---- village checks ----

    private static List<Holder<Structure>> villages(ServerLevel level) {
        List<Holder<Structure>> out = new ArrayList<>();
        var reg = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (Holder<Structure> h : reg.getTagOrEmpty(TagKey.create(Registries.STRUCTURE, ResourceLocation.withDefaultNamespace("village")))) out.add(h);
        return out;
    }

    private static Set<Structure> villageSet(ServerLevel level) {
        Set<Structure> v = villageSet;
        if (v == null) {
            v = new HashSet<>();
            for (Holder<Structure> h : villages(level)) v.add(h.value());
            villageSet = v;
        }
        return v;
    }

    static boolean inVillageAt(ServerLevel level, int x, int z) {
        BlockPos at = new BlockPos(x, 64, z);
        Set<Structure> vs = villageSet(level);
        // structures that reference this chunk (cheap), then the exact piece test only for village ones
        for (Structure s : level.structureManager().getAllStructuresAt(at).keySet()) {
            if (vs.contains(s) && level.structureManager().getStructureWithPieceAt(at, s).isValid()) return true;
        }
        return false;
    }

    /** The field lies inside a village: its centre or any of 8 points on its rim are in a village piece box. */
    private static boolean inVillage(ServerLevel level, Field f) {
        if (inVillageAt(level, f.cx(), f.cz())) return true;
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            if (inVillageAt(level, (int) Math.round(f.fx + Math.cos(a) * 22), (int) Math.round(f.fz + Math.sin(a) * 22))) return true;
        }
        return false;
    }

    static String startPool(ServerLevel level, Structure s) {
        try {
            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
            JsonElement j = Structure.DIRECT_CODEC.encodeStart(ops, s).result().orElse(null);
            if (j != null && j.isJsonObject()) {
                JsonObject o = j.getAsJsonObject();
                if (o.has("start_pool")) return o.get("start_pool").getAsString();
            }
        } catch (RuntimeException ignored) {
            // style falls through to the structure id / plains
        }
        return null;
    }

    // ---- building set ----

    static final class Style {
        final String prefix;
        final List<Tpl> tpls = new ArrayList<>();
        final Map<String, StructurePoolElement> elements = new LinkedHashMap<>();
        Style(String prefix) { this.prefix = prefix; }
    }

    private static Style style(ServerLevel level, String prefix) {
        Style s = STYLES.computeIfAbsent(prefix, p -> build(level, p));
        return s.tpls.isEmpty() || FarmsteadRules.chooseTemplate(s.tpls, 0) == null ? null : s;
    }

    private static Style build(ServerLevel level, String prefix) {
        Style style = new Style(prefix);
        var pools = level.registryAccess().registryOrThrow(Registries.TEMPLATE_POOL);
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, level.registryAccess());
        var manager = level.getServer().getStructureManager();
        for (ResourceLocation poolId : pools.keySet()) {
            String full = poolId.toString();
            if (!full.startsWith(prefix)) continue;
            String rest = full.substring(prefix.length());
            boolean skip = false;
            for (String s : SKIP) if (rest.contains(s)) { skip = true; break; }
            if (skip) continue;
            StructureTemplatePool pool = pools.get(poolId);
            if (pool == null) continue;
            for (StructurePoolElement el : pool.getShuffledTemplates(RandomSource.create(1L))) {
                if (!(el instanceof SinglePoolElement)) continue;
                JsonElement j = StructurePoolElement.CODEC.encodeStart(ops, el).result().orElse(null);
                if (j == null || !j.isJsonObject() || !j.getAsJsonObject().has("location")) continue;
                String loc = j.getAsJsonObject().get("location").getAsString();
                if (!FarmStyle.inSet(prefix, loc) || style.elements.containsKey(loc)) continue;
                var tpl = manager.get(ResourceLocation.parse(loc));
                if (tpl.isEmpty()) continue;
                style.elements.put(loc, el);
                style.tpls.add(classify(loc, tpl.get()));
            }
        }
        LOG.info("[caravan] farmstead set {}: {} templates", prefix, style.tpls.size());
        return style;
    }

    /** Bed, composter and street-jigsaw side of a template, from its saved NBT. */
    static Tpl classify(String id, StructureTemplate tpl) {
        CompoundTag tag = tpl.save(new CompoundTag());
        ListTag palette = tag.contains("palette") ? tag.getList("palette", Tag.TAG_COMPOUND)
                : tag.getList("palettes", Tag.TAG_LIST).isEmpty() ? new ListTag() : tag.getList("palettes", Tag.TAG_LIST).getList(0);
        Set<Integer> beds = new HashSet<>(), comp = new HashSet<>();
        Map<Integer, Integer> jig = new java.util.HashMap<>();
        for (int i = 0; i < palette.size(); i++) {
            CompoundTag e = palette.getCompound(i);
            String name = e.getString("Name");
            if (name.endsWith("_bed")) beds.add(i);
            if (name.equals("minecraft:composter")) comp.add(i);
            if (name.equals("minecraft:jigsaw")) {
                String o = e.getCompound("Properties").getString("orientation");
                int us = o.indexOf('_');
                jig.put(i, switch (us < 0 ? o : o.substring(0, us)) { case "north" -> 0; case "east" -> 1; case "south" -> 2; case "west" -> 3; default -> -1; });
            }
        }
        boolean bed = false, composter = false;
        int front = -1;
        for (Tag b : tag.getList("blocks", Tag.TAG_COMPOUND)) {
            int st = ((CompoundTag) b).getInt("state");
            if (beds.contains(st)) bed = true;
            if (comp.contains(st)) composter = true;
            if (front < 0 && jig.containsKey(st)) front = jig.get(st);
        }
        var size = tpl.getSize();
        return new Tpl(id, size.getX(), size.getY(), size.getZ(), bed, composter, front);
    }

    // ---- placing ----

    private static void place(ServerLevel level, Style style, Tpl tpl, Lot lot, int[] box, int rot, int padTop, int toward, Field f) {
        BoundingBox bb = placeElement(level, style.elements.get(tpl.id()), box, Rotation.values()[Math.floorMod(rot, 4)], padTop);
        connectPath(level, bb, lot);
        BlockPos job = composter(level, bb, toward, bb.minY());
        farmer(level, job, bb.minY());
    }

    /** Pad (cleared above, dirt below), taper round it, then the element with its own processors; box {minX, minZ, ...} at the pad top. */
    static BoundingBox placeElement(ServerLevel level, StructurePoolElement el, int[] box, Rotation rotation, int padTop) {
        var manager = level.getServer().getStructureManager();
        BlockState top = Blocks.GRASS_BLOCK.defaultBlockState();
        BlockPos origin0 = new BlockPos(box[0], padTop, box[1]);
        BoundingBox bb0 = el.getBoundingBox(manager, origin0, rotation);
        BlockPos pos = origin0.offset(box[0] - bb0.minX(), 0, box[1] - bb0.minZ());
        BoundingBox bb = el.getBoundingBox(manager, pos, rotation);
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        int topY = Math.min(bb.maxY() + 3, level.getMaxBuildHeight() - 1);
        for (int x = bb.minX(); x <= bb.maxX(); x++) for (int z = bb.minZ(); z <= bb.maxZ(); z++) {
            for (int y = pos.getY() + 1; y <= topY; y++) { q.set(x, y, z); if (!level.getBlockState(q).isAir()) level.setBlock(q, Blocks.AIR.defaultBlockState(), 2); }
            level.setBlock(q.set(x, pos.getY(), z), top, 2);
            for (int y = pos.getY() - 1; y >= pos.getY() - 7; y--) {
                q.set(x, y, z);
                BlockState s = level.getBlockState(q);
                if (s.isSolidRender(level, q) && s.getFluidState().isEmpty() && y < pos.getY() - 1) break;
                level.setBlock(q, Blocks.DIRT.defaultBlockState(), 2);
            }
        }
        taper(level, bb, pos.getY(), top);
        el.place(manager, level, level.structureManager(), level.getChunkSource().getGenerator(), pos, pos, rotation, bb,
                RandomSource.create(pos.asLong()), LiquidSettings.IGNORE_WATERLOGGING, false);
        return bb;
    }

    private static void taper(ServerLevel level, BoundingBox bb, int padTop, BlockState top) {
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        int r = FarmsteadRules.TAPER_REACH;
        for (int x = bb.minX() - r; x <= bb.maxX() + r; x++) for (int z = bb.minZ() - r; z <= bb.maxZ() + r; z++) {
            int d = Math.max(Math.max(bb.minX() - x, x - bb.maxX()), Math.max(bb.minZ() - z, z - bb.maxZ()));
            if (d < 1 || !loaded(level, x, z)) continue;
            int nat = groundTop(level, x, z) - 1;
            BlockState natState = level.getBlockState(q.set(x, nat, z));
            if (!level.getBlockState(q.set(x, nat + 1, z)).getFluidState().isEmpty() || !natState.getFluidState().isEmpty()) continue;
            if (!(natState.is(Blocks.GRASS_BLOCK) || natState.is(Blocks.DIRT) || natState.is(Blocks.COARSE_DIRT) || natState.is(Blocks.PODZOL)
                    || natState.is(BlockTags.SAND) || natState.is(Blocks.SNOW_BLOCK) || natState.is(Blocks.MYCELIUM))) continue;
            int want = FarmsteadRules.taperTop(nat, padTop, d);
            if (want == nat) continue;
            if (want > nat) {
                for (int y = nat; y < want; y++) level.setBlock(q.set(x, y, z), Blocks.DIRT.defaultBlockState(), 2);
            } else {
                for (int y = nat; y > want; y--) level.setBlock(q.set(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            }
            level.setBlock(q.set(x, want, z), natState, 2);
            for (int y = want + 1; y <= want + 3; y++) {
                q.set(x, y, z);
                BlockState s = level.getBlockState(q);
                if (!s.isAir() && s.getFluidState().isEmpty() && !s.isSolidRender(level, q)) level.setBlock(q, Blocks.AIR.defaultBlockState(), 2);
            }
        }
    }

    /** Short dirt path (L-shaped, natural grass/dirt only) from the footprint edge to the road point. */
    static void connectPath(ServerLevel level, BoundingBox bb, Lot lot) {
        int x = Math.max(bb.minX() - 1, Math.min(lot.roadX(), bb.maxX() + 1)), z = Math.max(bb.minZ() - 1, Math.min(lot.roadZ(), bb.maxZ() + 1));
        int guard = 40;
        while ((x != lot.roadX() || z != lot.roadZ()) && guard-- > 0) {
            if (loaded(level, x, z)) {
                BlockPos g = new BlockPos(x, groundTop(level, x, z) - 1, z);
                BlockState s = level.getBlockState(g);
                if ((s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.PODZOL))
                        && level.getBlockState(g.above()).isAir()) level.setBlock(g, Blocks.DIRT_PATH.defaultBlockState(), 2);
            }
            if (x != lot.roadX()) x += Integer.signum(lot.roadX() - x); else z += Integer.signum(lot.roadZ() - z);
        }
    }

    /** The composter inside the building, else a new one on the door side, beside the wall. */
    private static BlockPos composter(ServerLevel level, BoundingBox bb, int toward, int padY) {
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        for (int x = bb.minX(); x <= bb.maxX(); x++) for (int z = bb.minZ(); z <= bb.maxZ(); z++)
            for (int y = bb.minY(); y <= bb.maxY(); y++)
                if (level.getBlockState(q.set(x, y, z)).is(Blocks.COMPOSTER)) return q.immutable();
        int cx = (bb.minX() + bb.maxX()) / 2, cz = (bb.minZ() + bb.maxZ()) / 2;
        int x = switch (toward) { case 1 -> bb.maxX() + 1; case 3 -> bb.minX() - 1; default -> cx + 2; };
        int z = switch (toward) { case 0 -> bb.minZ() - 1; case 2 -> bb.maxZ() + 1; default -> cz + 2; };
        x = Math.max(bb.minX() - 1, Math.min(bb.maxX() + 1, x));
        z = Math.max(bb.minZ() - 1, Math.min(bb.maxZ() + 1, z));
        BlockPos at = new BlockPos(x, groundTop(level, x, z), z);
        if (level.getBlockState(at).isAir()) level.setBlock(at, Blocks.COMPOSTER.defaultBlockState(), 2);
        return at;
    }

    /** One farmer villager, standing next to the workstation, bound to it as its job site. */
    private static void farmer(ServerLevel level, BlockPos job, int padY) {
        Villager v = EntityType.VILLAGER.create(level);
        if (v == null) return;
        BlockPos stand = job.north();
        for (BlockPos c : new BlockPos[] {job.north(), job.south(), job.east(), job.west()}) {
            if (level.getBlockState(c).isAir() && level.getBlockState(c.above()).isAir()) { stand = c; break; }
        }
        v.moveTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5, 0f, 0f);
        v.finalizeSpawn(level, level.getCurrentDifficultyAt(stand), MobSpawnType.STRUCTURE, null);
        v.setVillagerData(v.getVillagerData().setType(VillagerType.byBiome(level.getBiome(stand))).setProfession(VillagerProfession.FARMER).setLevel(1));
        v.setPersistenceRequired();
        v.getBrain().setMemory(MemoryModuleType.JOB_SITE, GlobalPos.of(level.dimension(), job));
        level.addFreshEntityWithPassengers(v);
    }
}
