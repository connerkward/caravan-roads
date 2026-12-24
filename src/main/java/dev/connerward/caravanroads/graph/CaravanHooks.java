package dev.connerward.caravanroads.graph;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.api.EdgeStatus;
import dev.connerward.caravanroads.api.NameProviders;
import dev.connerward.caravanroads.api.RoadAddon;
import dev.connerward.caravanroads.api.RoadAddons;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.world.RoadColumns;
import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The capture entry points the reconstructed Country Roads internals call (wired in by Phase 1).
 * All graph mutation is marshaled to the server thread (capture runs on planner pool threads, and
 * {@link CaravanGraphState} is world SavedData). Painting is never affected — this only observes.
 */
public final class CaravanHooks {

    private CaravanHooks() {}

    /** Stable node id for a CR village (deterministic from the village key). */
    public static String nodeId(VillageOracle.Village v) {
        return dev.connerward.caravanroads.api.GraphIds.village(v.key());
    }

    /**
     * Called when Country Roads has finished planning an edge (the EdgePlan is complete with its
     * realised centreline + names). Records nodes + edge. {@code backfilled} marks capture-only
     * re-plan recovery so addons can distinguish it.
     */
    public static void onPlanReady(ServerLevel level, EdgePlan plan, boolean backfilled) {
        if (plan == null || plan.edge == null || !CaravanConfig.get().captureGraph) return;
        VillageOracle.Village va = plan.edge.a();
        VillageOracle.Village vb = plan.edge.b();
        if (va == null || vb == null) return;

        String idA = nodeId(va), idB = nodeId(vb);
        if (idA.equals(idB)) {   // MM-434: two villages of different structure sets at one chunk share a node id; not a road
            dev.connerward.caravanroads.CaravanRoads.LOG.info("CR-GRAPH refused self-loop edge {} + {} at chunk {}", va.structure(), vb.structure(), va.chunk());
            return;
        }
        NodeRecord na = villageNode(idA, va, plan.nameA);
        NodeRecord nb = villageNode(idB, vb, plan.nameB);

        EdgeRecord e = new EdgeRecord();
        e.nodeA = idA;
        e.nodeB = idB;
        e.id = EdgeRecord.edgeId(idA, idB);
        int n = Math.min(plan.x.length, Math.min(plan.z.length, plan.y.length));
        for (int i = 0; i < n; i++) {
            e.polyline.add(new BlockPos((int) Math.round(plan.x[i]), Math.round(plan.y[i]), (int) Math.round(plan.z[i])));
        }
        e.recomputeLength();
        // provisional sign distance = straight-line village distance; onSign overwrites with the painted value
        e.signDistance = (int) Math.round(plan.edge.length());
        e.sharedCorridor = anyTrue(plan.shared);
        e.status = EdgeStatus.PLANNED;

        // gate = where this road enters each settlement (consumed by the API; e.g. a stables mod
        // places buildings there). ~8 blocks in from the village end of the realised centreline.
        setGate(na, va, plan, n);
        setGate(nb, vb, plan, n);

        final List<BlockPos> poly = new ArrayList<>(e.polyline);
        level.getServer().execute(() -> {
            CaravanGraphState g = CaravanGraphState.get(level);
            g.upsertNode(na);
            g.upsertNode(nb);
            g.upsertEdge(e);
            g.fireChanged(level, Set.of(idA, idB), Set.of(e.id));
            for (RoadAddon a : RoadAddons.registered()) {
                try { a.onPathReady(level, e.id, poly, backfilled); } catch (Exception ignored) {}
            }
            GraphJsonExport.maybeExport(level, g);
        });
    }

    /** Record the road-entry gate (point + village->gate facing) for a settlement from an edge's centreline. */
    private static void setGate(NodeRecord node, VillageOracle.Village v, EdgePlan plan, int n) {
        if (node.gate != null || n < 2) return;
        BlockPos vp = v.pos();
        dev.connerward.caravanroads.crsupport.TownRoads.Town town = dev.connerward.caravanroads.crsupport.TownRoads.ofVillage(v.key());
        if (!dev.connerward.caravanroads.crsupport.TownRoads.gatesOn(town, dev.connerward.caravanroads.CaravanConfig.get())) town = null;
        if (town != null && !town.gates().isEmpty()) {   // a walled canal town: the real gate this edge leaves by (its centreline starts on the gate column)
            boolean first = sq(plan.x[0] - vp.getX()) + sq(plan.z[0] - vp.getZ()) <= sq(plan.x[n - 1] - vp.getX()) + sq(plan.z[n - 1] - vp.getZ());
            double ex = first ? plan.x[0] : plan.x[n - 1], ez = first ? plan.z[0] : plan.z[n - 1];
            int[] best = null;
            for (int[] g : town.gates()) if (best == null || sq(g[0] - ex) + sq(g[1] - ez) < sq(best[0] - ex) + sq(best[1] - ez)) best = g;
            node.gate = new BlockPos(best[0], best[5], best[1]);
            node.gateFacing = net.minecraft.core.Direction.getNearest(best[2], 0, best[3]).getName();
            return;
        }
        double d0 = sq(plan.x[0] - vp.getX()) + sq(plan.z[0] - vp.getZ());
        double d1 = sq(plan.x[n - 1] - vp.getX()) + sq(plan.z[n - 1] - vp.getZ());
        boolean nearStart = d0 <= d1;
        int step = nearStart ? 1 : -1, i = nearStart ? 0 : n - 1;
        double acc = 0;
        while (true) {
            int j = i + step;
            if (j < 0 || j >= n) break;
            acc += Math.hypot(plan.x[j] - plan.x[i], plan.z[j] - plan.z[i]);
            i = j;
            if (acc >= 8.0) break;
        }
        node.gate = new BlockPos((int) Math.round(plan.x[i]), Math.round(plan.y[i]), (int) Math.round(plan.z[i]));
        net.minecraft.core.Direction f =
                net.minecraft.core.Direction.getNearest(node.gate.getX() - vp.getX(), 0, node.gate.getZ() - vp.getZ());
        node.gateFacing = f.getName();
    }

    private static double sq(double d) { return d * d; }

    /** Called from {@code Planner.signEither} with the real painted distance for this edge. */
    public static void onSign(ServerLevel level, Edge edge, int dist) {
        if (edge == null || !CaravanConfig.get().captureGraph) return;
        String id = EdgeRecord.edgeId(nodeId(edge.a()), nodeId(edge.b()));
        level.getServer().execute(() -> {
            CaravanGraphState g = CaravanGraphState.get(level);
            EdgeRecord e = g.edge(id);
            if (e != null) { e.signDistance = dist; g.setDirty(); }
        });
    }

    /**
     * Called from the chunk-gating path when a chunk's roads are persisted/restored. Flips edges to
     * PAINTED once every chunk their polyline crosses has been confirmed painted.
     *
     * <p>Uses the {@link CaravanGraphState} paint index: only edges crossing {@code chunk} are touched,
     * and each edge keeps the set of its chunks not yet confirmed painted (monotonic — a chunk confirmed
     * painted stays confirmed, since RoadColumns persist with the chunk). For the touched edges, any
     * other still-unconfirmed chunk that is currently loaded and painted is also confirmed, so an edge
     * whose earlier chunks were painted before it was captured still completes. Never forces a load.
     * Marshals to the server thread (chunk load events can arrive on worker threads).
     */
    public static void onChunkPainted(ServerLevel level, ChunkAccess chunk) {
        if (!CaravanConfig.get().captureGraph) return;
        if (!level.getServer().isSameThread()) {
            level.getServer().execute(() -> onChunkPainted(level, chunk));
            return;
        }
        CaravanGraphState g = CaravanGraphState.get(level);
        long c = chunk.getPos().toLong();
        Set<String> touching = g.unpaintedEdgesAt(c);
        if (touching.isEmpty()) return;
        if (RoadColumns.get(chunk) == null) return; // this chunk carries no painted road columns
        for (String id : new ArrayList<>(touching)) {
            EdgeRecord e = g.edge(id);
            if (e == null) continue;
            if (e.status == EdgeStatus.PAINTED) { g.markPainted(e); continue; } // flipped elsewhere; unindex
            boolean done = g.chunkPainted(id, c);
            if (!done) {
                long[] rest = g.unpaintedChunksOf(id);
                if (rest != null) {
                    for (long o : rest) {
                        // getChunkNow: only an ALREADY-loaded chunk; never forces a load.
                        net.minecraft.world.level.chunk.LevelChunk lc =
                                level.getChunkSource().getChunkNow(ChunkPos.getX(o), ChunkPos.getZ(o));
                        if (lc != null && RoadColumns.get(lc) != null) done = g.chunkPainted(id, o);
                    }
                }
            }
            if (done) {
                g.markPainted(e);
                BlockPos a = e.polyline.get(0), b = e.polyline.get(e.polyline.size() - 1);
                org.slf4j.LoggerFactory.getLogger("caravanroads/paint").info("edge {} PAINTED: {} blocks, {} -> {}",
                        e.id, Math.round(e.lengthBlocks), a.toShortString(), b.toShortString());
            }
        }
    }

    /** Back-compat overload: resolves the chunk only if already loaded. */
    public static void onChunkPainted(ServerLevel level, ChunkPos chunk) {
        if (!level.getServer().isSameThread()) {
            level.getServer().execute(() -> onChunkPainted(level, chunk));
            return;
        }
        net.minecraft.world.level.chunk.LevelChunk lc = level.getChunkSource().getChunkNow(chunk.x, chunk.z);
        if (lc != null) onChunkPainted(level, lc);
    }

    // --- helpers ---

    private static NodeRecord villageNode(String id, VillageOracle.Village v, String name) {
        NodeRecord n = new NodeRecord(id, v.pos(), "VILLAGE");
        n.villageKey = v.key();
        n.hasVillageKey = true;
        n.overnightCapable = true;
        if (name != null && !name.isEmpty()) n.name = name;
        if (NameProviders.provided(id, name)) n.tags.add(NameProviders.PROVIDED_TAG);
        if (v.structure() != null) n.tags.add("structure:" + v.structure());
        return n;
    }

    private static boolean anyTrue(boolean[] a) {
        if (a == null) return false;
        for (boolean b : a) if (b) return true;
        return false;
    }
}
