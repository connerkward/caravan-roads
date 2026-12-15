package dev.connerward.caravanroads.api;

/**
 * The kind of connection an edge represents.
 *
 * <p><b>Edge contract (API-wide rule):</b> an edge guarantees an ordered polyline, an arc length,
 * and a {@code kind} — it <i>never</i> guarantees that road blocks exist along the polyline.
 * Consumers (routing, distance, arc-length windows, connectivity) must not assume blocks.
 *
 * <p>{@link #ROAD} edges come from Country Roads. {@link #WATER} edges are sailing lines published by
 * ports through {@link EndpointApi#createWaterEdge} (id prefix {@code water:}); the generic
 * {@link EndpointApi#createEdge} still rejects WATER with a {@link ReservedKindException}.
 */
public enum EdgeKind {
    ROAD,
    /** Sailing line between two villages; created only via {@link EndpointApi#createWaterEdge}. */
    WATER
}
