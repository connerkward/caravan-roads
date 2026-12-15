package dev.connerward.caravanroads.api;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import java.util.Optional;

/**
 * Road-presence queries backed by the graph plus Country Roads' {@code RoadColumns} registry.
 * (an earlier road-graph API's {@code buildQueue} view has no analogue — CR paints at chunk generation, there is
 * no pending-segment queue; the omission is intentional and documented.)
 */
public interface DecorView {

    boolean isRoadColumn(Level level, BlockPos pos);

    /** Nearest polyline point plus its edge and arc distance, within radius. */
    Optional<RoadHit> nearestRoad(BlockPos pos, double radius);
}
