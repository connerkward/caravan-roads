// Sonnet · Claude Code · local
package dev.connerward.caravanroads.api.impl;

import dev.connerward.caravanroads.api.DecorView;
import dev.connerward.caravanroads.api.RoadHit;
import dev.connerward.caravanroads.graph.CaravanGraphState;
import dev.connerward.caravanroads.graph.EdgeRecord;
import io.github.profetgit.countryroads.world.RoadColumns;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Optional;

/**
 * {@link DecorView} backed by {@link RoadColumns} (block-presence) and {@link CaravanGraphState}'s
 * edge polylines (nearest-road search).
 */
public final class DecorViewImpl implements DecorView {

    private final ServerLevel level;

    public DecorViewImpl(ServerLevel level) {
        this.level = level;
    }

    @Override
    public boolean isRoadColumn(Level level, BlockPos pos) {
        // RoadColumns.isRoad already resolves the chunk and checks the road bit for this column;
        // reusing it directly rather than re-deriving ChunkAccess + RoadColumns.get(...) + road(lx,lz).
        return RoadColumns.isRoad(level, pos.getX(), pos.getZ());
    }

    @Override
    public Optional<RoadHit> nearestRoad(BlockPos pos, double radius) {
        double bestDistSq = radius * radius;
        RoadHit best = null;
        for (EdgeRecord e : CaravanGraphState.get(level).edges()) {
            List<BlockPos> poly = e.polyline;
            double running = 0;
            for (int i = 0; i < poly.size(); i++) {
                BlockPos p = poly.get(i);
                if (i > 0) running += Math.sqrt(poly.get(i - 1).distSqr(p));
                double dSq = p.distSqr(pos);
                if (dSq <= bestDistSq) {
                    bestDistSq = dSq;
                    best = new RoadHit(p, e.id, running);
                }
            }
        }
        return Optional.ofNullable(best);
    }
}
