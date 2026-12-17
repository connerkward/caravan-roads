package dev.connerward.caravanroads.graph;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.api.EdgeKind;
import dev.connerward.caravanroads.api.EdgeStatus;
import dev.connerward.caravanroads.api.Traversal;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.core.Direction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Server side of the traversal check (overworld, where roads are planned): queues painted ROAD edges, walks them with
 * {@link TraversalWalker} a little each sweep, stores the result on the {@link EdgeRecord} and fires the graph change
 * feed so consumers pick it up. Never generates chunks; loads already-generated ones from disk within a small budget.
 *
 * <p>Re-checks: unchecked edges are found by a periodic scan; broken and unchecked edges re-queue when one of their
 * chunks loads (players repairing a bridge, a late chunk); every edge re-walks after {@code traversalRecheckTicks}.
 * All state is touched on the server thread only.
 */
public final class TraversalChecker {
    private static final Logger LOG = LoggerFactory.getLogger("caravanroads/traversal");
    private static final long SCAN_TICKS = 200;
    private static final long CHUNK_REQUEUE_GAP = 1200;
    private static final long SWEEP_NANOS = 5_000_000L;

    private static final ArrayDeque<String> QUEUE = new ArrayDeque<>();
    private static final Set<String> QUEUED = new HashSet<>();
    private static final Map<String, TraversalWalker> ACTIVE = new HashMap<>();
    private static final Map<Long, List<String>> NOT_OK_BY_CHUNK = new HashMap<>();
    private static long nextSweep, nextScan;
    private static boolean loading;

    private TraversalChecker() {}

    public static void clear() {
        REPAIRS.clear(); QUEUE.clear(); QUEUED.clear(); ACTIVE.clear(); NOT_OK_BY_CHUNK.clear(); nextSweep = 0; nextScan = 0; loading = false;
    }

    /** Ask for a fresh walk of an edge (command or event). */
    public static void request(String edgeId) {
        if (QUEUED.add(edgeId)) QUEUE.add(edgeId);
        ACTIVE.remove(edgeId);
    }

    public static int pending() { return QUEUE.size(); }

    public static void tick(MinecraftServer server) {
        CaravanConfig cfg = CaravanConfig.get();
        if (!cfg.verifyTraversal) return;
        ServerLevel level = server.overworld();
        long now = level.getGameTime();
        if (now < nextSweep) return;
        nextSweep = now + Math.max(1, cfg.traversalSweepTicks);
        CaravanGraphState g = CaravanGraphState.get(level);
        if (now >= nextScan) { nextScan = now + SCAN_TICKS; scan(g, now, cfg); }
        if (QUEUE.isEmpty()) return;

        long deadline = System.nanoTime() + SWEEP_NANOS;
        int[] loads = {cfg.traversalLoadChunks ? Math.max(0, cfg.traversalChunkLoads) : 0};
        LevelWorld world = new LevelWorld(level, loads);
        int n = QUEUE.size();
        for (int i = 0; i < n && System.nanoTime() < deadline; i++) {
            String id = QUEUE.poll();
            EdgeRecord e = g.edge(id);
            if (e == null || e.kind != EdgeKind.ROAD || e.status != EdgeStatus.PAINTED) { QUEUED.remove(id); ACTIVE.remove(id); continue; }
            TraversalWalker w = ACTIVE.computeIfAbsent(id, k -> newWalker(g, e, cfg, now));
            TraversalWalker.Outcome out;
            loading = true;
            try { out = w.advance(world, deadline); } finally { loading = false; }
            switch (out.kind()) {
                case DONE -> { QUEUED.remove(id); ACTIVE.remove(id); apply(level, g, e, toTraversal(out.result(), now)); }
                case NEED_COLUMN, YIELD -> QUEUE.add(id);   // resume next sweep; the rest of the queue goes first
            }
        }
    }

    /** A chunk finished loading: re-queue the not-OK edges that cross it. */
    public static void onChunkLoad(ServerLevel level, ChunkAccess chunk) {
        if (loading || !CaravanConfig.get().verifyTraversal || NOT_OK_BY_CHUNK.isEmpty()) return;
        if (!level.getServer().isSameThread()) { level.getServer().execute(() -> onChunkLoad(level, chunk)); return; }
        List<String> ids = NOT_OK_BY_CHUNK.get(chunk.getPos().toLong());
        if (ids == null) return;
        CaravanGraphState g = CaravanGraphState.get(level);
        long now = level.getGameTime();
        for (String id : ids) {
            EdgeRecord e = g.edge(id);
            if (e != null && now - e.travChecked >= CHUNK_REQUEUE_GAP) request(id);
        }
    }

    private static void scan(CaravanGraphState g, long now, CaravanConfig cfg) {
        NOT_OK_BY_CHUNK.clear();
        for (EdgeRecord e : g.edges()) {
            if (e.kind != EdgeKind.ROAD || e.status != EdgeStatus.PAINTED) continue;
            boolean ok = e.travState == Traversal.State.OK;
            boolean stale = cfg.traversalRecheckTicks > 0 && now - e.travChecked >= cfg.traversalRecheckTicks;
            if (e.travState == Traversal.State.UNCHECKED || stale) {
                if (!QUEUED.contains(e.id)) request(e.id);
            }
            if (!ok) {
                Set<Long> chunks = new HashSet<>();
                for (BlockPos p : e.polyline) chunks.add(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4));
                for (long c : chunks) NOT_OK_BY_CHUNK.computeIfAbsent(c, k -> new ArrayList<>(2)).add(e.id);
            }
        }
    }

    private static TraversalWalker newWalker(CaravanGraphState g, EdgeRecord e, CaravanConfig cfg, long now) {
        return new TraversalWalker(pts(e.polyline), anchors(g.node(e.nodeA)), anchors(g.node(e.nodeB)), cfg.traversalEndTolerance);
    }

    private static TraversalWalker.Pt pt(BlockPos p) { return new TraversalWalker.Pt(p.getX(), p.getY(), p.getZ()); }

    private static List<TraversalWalker.Pt> pts(List<BlockPos> l) {
        List<TraversalWalker.Pt> out = new ArrayList<>(l.size());
        for (BlockPos p : l) out.add(pt(p));
        return out;
    }

    private static List<TraversalWalker.Pt> anchors(NodeRecord n) {
        List<TraversalWalker.Pt> out = new ArrayList<>(2);
        if (n != null) { if (n.pos != null) out.add(pt(n.pos)); if (n.gate != null) out.add(pt(n.gate)); }
        if (out.isEmpty()) out.add(new TraversalWalker.Pt(0, 0, 0));
        return out;
    }

    private static Traversal toTraversal(TraversalWalker.Verdict v, long now) {
        if (v.ok()) return Traversal.ok(now);
        return Traversal.broken(v.reason(), v.at() == null ? null : new BlockPos(v.at().x(), v.at().y(), v.at().z()), v.detail(), now);
    }

    private static final Map<String, Integer> REPAIRS = new HashMap<>();

    /**
     * FULL-status repair of a broken edge (RoadRepair): mend the first failure on the loaded blocks and queue a fresh walk. Returns true when something was
     * written (the edge stays UNCHECKED-pending, not BROKEN, until the walk after the repair decides).
     */
    private static boolean repair(ServerLevel level, EdgeRecord e, TraversalWalker.Verdict v, CaravanConfig cfg) {
        if (!cfg.repairRoads || REPAIRS.getOrDefault(e.id, 0) >= cfg.traversalRepairPasses) return false;
        if (v.reason() != Traversal.Reason.GAP && v.reason() != Traversal.Reason.STEP && v.reason() != Traversal.Reason.HEADROOM) return false;
        LevelGround ground = new LevelGround(level);
        RoadRepair.Result r = RoadRepair.repair(v, pts(e.polyline), new LevelWorld(level, new int[]{0}), ground);
        if (!r.repaired()) { LOG.info("edge {} not repairable ({}): {}", e.id, v.reason(), r.what()); return false; }
        int n = ground.write(r.edits());
        REPAIRS.merge(e.id, 1, Integer::sum);
        LOG.info("edge {} repair {} ({} blocks written): {}", e.id, REPAIRS.get(e.id), n, r.what());
        return n > 0;
    }

    /** Block classification and writes for {@link RoadRepair}: only loaded chunks are touched (an unloaded column reads as built, so nothing is replaced there). */
    private static final class LevelGround implements RoadRepair.Ground {
        private final ServerLevel level;
        LevelGround(ServerLevel level) { this.level = level; }
        private LevelChunk chunk(int x, int z) { return level.getChunkSource().getChunkNow(x >> 4, z >> 4); }
        @Override public RoadRepair.Mat mat(int x, int y, int z) {
            LevelChunk ch = chunk(x, z);
            if (ch == null || y < level.getMinBuildHeight() || y >= level.getMaxBuildHeight()) return RoadRepair.Mat.BUILT;
            BlockState s = ch.getBlockState(new BlockPos(x, y, z));
            if (s.isAir()) return RoadRepair.Mat.OPEN;
            if (!s.getFluidState().isEmpty() && s.getFluidState().is(FluidTags.WATER)) return s.getCollisionShape(ch, new BlockPos(x, y, z)).isEmpty() ? RoadRepair.Mat.WATER : RoadRepair.Mat.BUILT;
            if (s.is(net.minecraft.tags.BlockTags.LEAVES) || s.is(net.minecraft.tags.BlockTags.LOGS) || s.is(net.minecraft.tags.BlockTags.SAPLINGS)) return RoadRepair.Mat.TREE;
            if (s.canBeReplaced() && s.getFluidState().isEmpty()) return RoadRepair.Mat.OPEN;     // grass, ferns, flowers, snow layers
            if (s.is(net.minecraft.tags.BlockTags.DIRT) || s.is(net.minecraft.tags.BlockTags.SAND) || s.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD)
                    || s.is(net.minecraft.tags.BlockTags.TERRACOTTA) || s.is(net.minecraft.world.level.block.Blocks.GRAVEL) || s.is(net.minecraft.world.level.block.Blocks.DIRT_PATH)
                    || s.is(net.minecraft.world.level.block.Blocks.SNOW_BLOCK) || s.is(net.minecraft.world.level.block.Blocks.CLAY) || s.is(net.minecraft.world.level.block.Blocks.MUD)) return RoadRepair.Mat.NATURAL;
            return RoadRepair.Mat.BUILT;
        }
        int write(List<RoadRepair.Edit> edits) {
            int n = 0;
            for (RoadRepair.Edit ed : edits) {
                BlockPos p = new BlockPos(ed.x(), ed.y(), ed.z());
                if (chunk(ed.x(), ed.z()) == null) continue;
                BlockState st = switch (ed.op()) {
                    case AIR -> net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                    case ROAD -> net.minecraft.world.level.block.Blocks.DIRT_PATH.defaultBlockState();
                    case FILL -> net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState();
                    case DECK -> net.minecraft.world.level.block.Blocks.SPRUCE_PLANKS.defaultBlockState();
                    case PIER -> net.minecraft.world.level.block.Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState();
                };
                if (level.setBlock(p, st, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) n++;
            }
            return n;
        }
    }

    private static void apply(ServerLevel level, CaravanGraphState g, EdgeRecord e, Traversal t) {
        if (t.ok()) REPAIRS.remove(e.id);
        else if (t.state() == Traversal.State.BROKEN) {
            TraversalWalker.Verdict v = new TraversalWalker.Verdict(false, t.reason(), t.firstBad() == null ? null : new TraversalWalker.Pt(t.firstBad().getX(), t.firstBad().getY(), t.firstBad().getZ()), t.detail());
            if (repair(level, e, v, CaravanConfig.get())) { request(e.id); return; }    // walked again next sweep; the stored state is only written by a walk that finds no more to mend
        }
        Traversal before = e.traversal();
        e.setTraversal(t);
        g.setDirty();
        boolean changed = before.state() != t.state() || before.reason() != t.reason();
        if (t.ok()) {
            if (changed) LOG.info("edge {} walkable: {} blocks, {} -> {}", e.id, Math.round(e.lengthBlocks), e.nodeA, e.nodeB);
        } else if (changed || !before.describe().equals(t.describe())) {
            LOG.info("edge {} BROKEN ({} -> {}): {}", e.id, e.nodeA, e.nodeB, t.describe());
        }
        if (changed) g.fireChanged(level, Set.of(e.nodeA, e.nodeB), Set.of(e.id));
    }

    /** Level adapter: classifies blocks; loads an already-generated chunk from disk while the sweep budget lasts. */
    private static final class LevelWorld implements TraversalWalker.World {
        private final ServerLevel level;
        private final int[] loads;
        private final BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        private int cx = Integer.MIN_VALUE, cz = Integer.MIN_VALUE;
        private ChunkAccess chunk;

        LevelWorld(ServerLevel level, int[] loads) { this.level = level; this.loads = loads; }

        @Override public TraversalWalker.Column column(int x, int z) {
            int ccx = x >> 4, ccz = z >> 4;
            if (chunk == null || ccx != cx || ccz != cz) {
                ChunkAccess c = level.getChunkSource().getChunkNow(ccx, ccz);
                if (c == null && loads[0] > 0 && onDisk(ccx, ccz)) {
                    loads[0]--;
                    c = level.getChunk(ccx, ccz, ChunkStatus.FULL, true);
                }
                if (!(c instanceof LevelChunk)) return null;
                chunk = c; cx = ccx; cz = ccz;
            }
            final ChunkAccess ch = chunk;
            final int fx = x, fz = z;
            return y -> classify(ch, mp.set(fx, y, fz));
        }

        private boolean onDisk(int x, int z) {
            try {
                var tag = level.getChunkSource().chunkMap.read(new ChunkPos(x, z)).join();   // saved chunk data, if any (never generates)
                return tag.isPresent() && "minecraft:full".equals(tag.get().getString("Status"));
            } catch (Throwable t) {
                return false;   // unknown: do not risk generating
            }
        }
    }

    static TraversalWalker.Cell classify(ChunkAccess ch, BlockPos pos) {
        if (pos.getY() < ch.getMinBuildHeight() || pos.getY() >= ch.getMaxBuildHeight()) return TraversalWalker.Cell.AIR;
        BlockState s = ch.getBlockState(pos);
        if (s.isAir()) return TraversalWalker.Cell.AIR;
        var shape = s.getCollisionShape(ch, pos);
        if (shape.isEmpty() || shape.max(Direction.Axis.Y) <= 0.25) {
            var f = s.getFluidState();
            if (f.isEmpty()) return TraversalWalker.Cell.AIR;
            return f.is(FluidTags.LAVA) ? TraversalWalker.Cell.HAZARD : TraversalWalker.Cell.LIQUID;
        }
        if (s.getBlock() instanceof StairBlock) return TraversalWalker.Cell.STEP;
        if (s.getBlock() instanceof SlabBlock && s.getValue(SlabBlock.TYPE) != SlabType.DOUBLE) return TraversalWalker.Cell.STEP;
        return TraversalWalker.Cell.SOLID;
    }
}
