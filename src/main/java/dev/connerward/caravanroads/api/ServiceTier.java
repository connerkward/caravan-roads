package dev.connerward.caravanroads.api;

/**
 * Connectivity tier implementing the Dec 2, 2026 connectivity standard, computed from ROAD-edge
 * degree only. The water tier is reported separately via {@link RoadGraphView#hasWaterLink(String)}
 * (false in v1) so a future port boost is additive, never a tier reshuffle.
 */
public enum ServiceTier {
    /** 0 road links. */
    NONE,
    /** Exactly 1 road link (the todo's "1 link → stable or farrier"). */
    LINKED,
    /** 2+ road links (the todo's "junction of 2+ → stable + farrier + market"). */
    JUNCTION
}
