package dev.connerward.caravanroads.api;

import net.minecraft.core.BlockPos;

/** Result of a nearest-road query: the nearest polyline point, its edge, and the arc distance there. */
public record RoadHit(BlockPos point, String edgeId, double distanceAlong) {}
