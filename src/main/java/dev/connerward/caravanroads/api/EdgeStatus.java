package dev.connerward.caravanroads.api;

/**
 * Build status of an edge.
 *
 * <p>Mirrors an earlier road-graph API's READY-vs-built distinction: {@link #PLANNED} means "will exist" (the
 * route is captured but not every chunk it crosses has generated with the road painted yet);
 * consumers must treat PLANNED exactly as RA treats a READY-but-unbuilt path.
 */
public enum EdgeStatus {
    /** Route captured; not all chunks along the polyline have generated the painted road yet. */
    PLANNED,
    /** Every chunk the polyline crosses is final and the road is painted. */
    PAINTED,
    /** Country Roads' own planning/routing failed this edge. */
    FAILED
}
