package dev.connerward.caravanroads.graph;

import java.util.function.IntBinaryOperator;

/**
 * Pure mirror of vanilla {@code ChunkGenerationTask.canLoadWithoutGeneration} (MM-389): a FULL load of a chunk is served
 * from disk alone only when every chunk within the loading radius has a stored status at least {@code need[d]}, d being
 * its chessboard distance from the centre. Anything less and the load turns into worldgen.
 */
final class LoadGate {
    private LoadGate() {}

    /** {@code have} gives the stored status index of the chunk at offset (dx, dz), or -1 when there is none. */
    static boolean loadsWithoutGeneration(int[] need, IntBinaryOperator have) {
        int r = need.length - 1;
        for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz++)
                if (have.applyAsInt(dx, dz) < need[Math.max(Math.abs(dx), Math.abs(dz))]) return false;
        return true;
    }
}
