package dev.connerward.caravanroads.api;

import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.OptionalInt;

/**
 * A read view of one graph edge.
 *
 * <p><b>Length honesty:</b> {@link #lengthBlocks()} is measured from the realised polyline;
 * {@link #signDistance()} is what the gallows sign actually says. They are kept separate and never
 * silently reconciled — if they diverge, that is data, not a bug.
 *
 * <p><b>Edge contract:</b> an edge guarantees an ordered polyline, an arc length, and a
 * {@link #kind()} — it never guarantees that road blocks exist along the polyline.
 */
public interface GraphEdge {

    /** Deterministic id from the unordered node-id pair. */
    String id();

    String nodeA();

    String nodeB();

    /** {@link EdgeKind#ROAD} in v1; {@link EdgeKind#WATER} is reserved and never created. */
    EdgeKind kind();

    EdgeStatus status();

    /** The realised per-column route, as an ordered list of block positions. */
    List<BlockPos> polyline();

    /** Arc length of the polyline, in blocks. */
    double lengthBlocks();

    /** The distance figure Country Roads paints on this edge's gallows sign, if one was captured. */
    OptionalInt signDistance();

    /**
     * Max vessel class for a {@link EdgeKind#WATER} edge (1 boat · 2 Small Ships · 3 Sable hull), set from
     * the ports mod's route bottleneck. Empty for ROAD edges and for WATER edges with no rating.
     */
    OptionalInt maxVesselClass();

    /** Ordered (biome, run-length) segments along the polyline. */
    List<BiomeSegment> biomeSpan();

    /** Captured gallows signs on this edge, each with its block position and destination node id. */
    List<SignInfo> signs();

    /** True when the trunk discount merged part of this edge onto an existing corridor (informational). */
    boolean isSharedCorridor();

    /**
     * Block-level walkability of this edge's painted path. Added after 3.2.0 as a default method (binary-compatible):
     * implementors that do not walk their paths report {@link Traversal#UNCHECKED}.
     */
    default Traversal traversal() { return Traversal.UNCHECKED; }

    /**
     * True when a caravan could actually travel this edge. WATER edges keep their own rules (always true here);
     * a ROAD edge needs {@link EdgeStatus#PAINTED} and a {@link Traversal.State#OK} walk. An unchecked edge is false.
     */
    default boolean traversable() {
        if (kind() == EdgeKind.WATER) return true;
        return status() == EdgeStatus.PAINTED && traversal().ok();
    }
}
