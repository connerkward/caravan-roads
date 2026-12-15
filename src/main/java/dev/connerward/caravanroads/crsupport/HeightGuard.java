package dev.connerward.caravanroads.crsupport;

/**
 * Pure rule behind {@code CaravanConfig.roadHeightGuard}: a planned ordinary road column (kind 0) whose planned surface
 * is far above or below the chunk's real surface at paint time is left unpainted.
 *
 * <p>Country Roads plans road heights from the generator's noise estimate ({@code getBaseHeight}, cached by
 * {@code FastHeights}) long before the chunk exists. Where the final terrain differs from that estimate (Tectonic noise
 * plus Lost Cities zone chunks, chunks converted from an older world) the road is planned at the estimate's height and
 * painted onto the real, much lower or higher ground: {@code RoadPainter.road0} turns any ordinary column more than
 * {@code MAX_FILL} above ground into a bridge and piles a pier column under it, giving a viaduct that climbs over flat
 * ground and ends in midair. Real bridges over water or a gorge are planned as kind 2 (bridge) and are not touched here;
 * door-connector columns (they follow a village's own floor heights) are left alone too.
 */
public final class HeightGuard {
    /** Country Roads' {@code ChunkMask.kind} for an ordinary road column. */
    public static final int KIND_ROAD = 0;

    private HeightGuard() {
    }

    /** Pure per-column test: should an ordinary road column planned at {@code planned} be skipped given real surface {@code real}? */
    public static boolean mismatch(double planned, int real, int above, int below) {
        double d = planned - (real + 1);   // the road surface sits on top of the real surface block
        return d > above || -d > below;
    }

    /**
     * Clears ({@code in[i] = -inf}) every kind-0, non-connector road-core column ({@code in >= 0}) whose surface is more
     * than {@code above} over or {@code below} under the real surface, but only where such columns form a connected
     * patch (8-neighbour, within the chunk) of at least {@code minRun} columns. A short patch is a real gap the road
     * crosses (a ravine, a cave mouth, a pit): Country Roads bridges those and they stay.
     *
     * @param planned per-column planned surface y ({@code ChunkMask.surface(i)}); read only where {@code in[i] >= 0}
     * @param real    per-column real surface height ({@code Canvas.surface}, first free y), index {@code lz << 4 | lx}
     * @return number of columns cleared
     */
    public static int guard(float[] in, byte[] kind, boolean[] conn, double[] planned, int[] real, int above, int below, int minRun) {
        boolean[] bad = new boolean[256];
        for (int i = 0; i < 256; i++) {
            // in < 0 marks verge columns beside the road (banks, shoulders): on a hillside they legitimately differ from the road's y.
            if (!(in[i] >= 0.0f) || kind[i] != KIND_ROAD || conn[i]) continue;
            // Canvas.surface is the heightmap value: the y of the first free block above the surface block.
            bad[i] = mismatch(planned[i], real[i] - 1, above, below);
        }
        boolean[] seen = new boolean[256];
        int[] stack = new int[256];
        int[] members = new int[256];
        int cleared = 0;
        for (int start = 0; start < 256; start++) {
            if (!bad[start] || seen[start]) continue;
            int sp = 0, n = 0;
            stack[sp++] = start;
            seen[start] = true;
            while (sp > 0) {
                int c = stack[--sp];
                members[n++] = c;
                int cx = c & 15, cz = c >> 4;
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = cx + dx, nz = cz + dz;
                        if (nx < 0 || nx > 15 || nz < 0 || nz > 15) continue;
                        int j = nz << 4 | nx;
                        if (bad[j] && !seen[j]) {
                            seen[j] = true;
                            stack[sp++] = j;
                        }
                    }
                }
            }
            if (n >= minRun) {
                for (int k = 0; k < n; k++) in[members[k]] = Float.NEGATIVE_INFINITY;
                cleared += n;
            }
        }
        return cleared;
    }
}
