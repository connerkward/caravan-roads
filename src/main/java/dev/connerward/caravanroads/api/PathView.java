package dev.connerward.caravanroads.api;

import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Arc-length positioning over edge polylines — the primitive waymark/milestone placement and
 * encounter windows are built from. Mirrors an earlier road-graph API's {@code PathView} and adds the true
 * length and arc-length operations RA never stored.
 */
public interface PathView {

    /** The full realised polyline for the edge. */
    List<BlockPos> path(String edgeId);

    EdgeStatus status(String edgeId);

    /** True arc length of the edge polyline, in blocks. */
    double length(String edgeId);

    /** The point at {@code distanceAlong} blocks from the edge start (clamped to the edge). */
    Optional<BlockPos> pointAt(String edgeId, double distanceAlong);

    /** Index of the polyline segment containing {@code distanceAlong}. */
    OptionalInt segmentAt(String edgeId, double distanceAlong);

    /** The polyline points between two arc-length positions, inclusive of interpolated endpoints. */
    List<BlockPos> subpath(String edgeId, double fromDist, double toDist);

    List<BiomeSegment> biomeSpan(String edgeId);

    // --- Phase 3 additions ---
    /** Gaps between consecutive capable edge-stops (and edge ends) of the given types, in arc-length. */
    List<Gap> gapsAlong(String edgeId, Set<String> capableTypes);

    /** What this edge's sign says as signed from {@code fromNodeId}. */
    Optional<SignData> signData(String edgeId, String fromNodeId);
}
