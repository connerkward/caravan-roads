package dev.connerward.caravanroads.graph;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanServer;
import io.github.profetgit.countryroads.plan.ChunkMask;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Captures the exact block position of each Country Roads gallows sign, tied to the edge it belongs
 * to and the destination node its FRONT line names. The two paint-side mixins feed this:
 * {@link #CURRENT_MASK} is set at {@code RoadPainter.decor} HEAD (the only place the owning
 * {@link ChunkMask} is in scope) and read at {@code RoadPainter.hangingSign} TAIL, where the real
 * terrain-adjusted sign position is known.
 *
 * <p>A sign's FRONT1 is the <em>destination</em> town (the far end of the edge); FRONT2 is the
 * "&lt;dist&gt; blocks" distance line. We resolve FRONT1 back to the edge endpoint whose name matches
 * and record {@code destNodeId} so a settlement-naming layer can later re-stamp the sign.
 *
 * <p>Everything is guarded: sign capture must never break painting.
 */
public final class SignCapture {

    private SignCapture() {}

    /** The ChunkMask of the decor currently being painted, set at RoadPainter.decor HEAD. */
    public static final ThreadLocal<ChunkMask> CURRENT_MASK = new ThreadLocal<>();

    /** Called from {@code RoadPainter.hangingSign} TAIL with the realised (terrain-adjusted) sign pos. */
    public static void onSign(int x, int y, int z, EdgePlan.Decor d) {
        try {
            if (d == null || !CaravanConfig.get().captureGraph) return;
            ChunkMask m = CURRENT_MASK.get();
            if (m == null) return;
            EdgePlan plan = m.plan[ChunkMask.idx(d.x() & 15, d.z() & 15)];
            if (plan == null || plan.edge == null) return;
            Edge edge = plan.edge;
            VillageOracle.Village va = edge.a();
            VillageOracle.Village vb = edge.b();
            if (va == null || vb == null) return;

            // FRONT1 names the destination (the OTHER end). Resolve it to the matching endpoint.
            String front1 = d.front1();
            VillageOracle.Village dest;
            if (front1 != null && front1.equals(plan.nameB)) {
                dest = vb;
            } else if (front1 != null && front1.equals(plan.nameA)) {
                dest = va;
            } else {
                return; // front line matches neither endpoint name — not a town-naming sign
            }

            String destNodeId = "cr:" + dest.key();
            String edgeId = EdgeRecord.edgeId("cr:" + va.key(), "cr:" + vb.key());
            BlockPos pos = new BlockPos(x, y, z);

            ServerLevel level = CaravanServer.overworld();
            if (level == null) return;
            level.getServer().execute(() -> {
                try {
                    CaravanGraphState g = CaravanGraphState.get(level);
                    EdgeRecord e = g.edge(edgeId);
                    if (e == null) return;
                    if (e.addSign(pos, destNodeId)) g.setDirty();
                } catch (Exception ignored) {}
            });
        } catch (Exception ignored) {}
    }
}
