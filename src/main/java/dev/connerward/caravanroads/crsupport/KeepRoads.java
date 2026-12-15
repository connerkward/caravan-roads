package dev.connerward.caravanroads.crsupport;

/**
 * MM-D507 pure rules for roads over chunks converted from the older world ("kept" chunks), judged against the real
 * ground table ({@link KeepGround}) instead of the seed's noise prediction.
 */
public final class KeepRoads {
    private KeepRoads() {}

    /** Country Roads' {@code ChunkMask.kind} / {@code EdgePlan.kind} value of a bridge. */
    public static final byte BRIDGE = 2;
    /** Fewest planned points inside kept chunks before a plan is judged at all (a road that only clips a kept corner is left alone). */
    public static final int MIN_KEPT_POINTS = 4;

    /** {kept points, wet points}: planned points {@code (x[i], z[i])} inside kept chunks, and those over real water. */
    public static int[] waterCount(KeepGround g, double[] x, double[] z) {
        int kept = 0, wet = 0;
        for (int i = 0; i < x.length; i++) {
            int bx = (int) Math.floor(x[i]), bz = (int) Math.floor(z[i]);
            if (!g.isKeptBlock(bx, bz)) continue;
            kept++;
            if (g.wet(bx, bz)) wet++;
        }
        return new int[]{kept, wet};
    }

    /** Percentage of the path's kept-chunk points that are water; 0 when too few points are in kept chunks. */
    public static double waterPercent(KeepGround g, double[] x, double[] z) {
        int[] c = waterCount(g, x, z);
        return c[0] < MIN_KEPT_POINTS ? 0.0 : 100.0 * c[1] / c[0];
    }

    /** True when the plan must be refused: more than {@code maxPercent} of its kept-chunk points are water. */
    public static boolean refuse(KeepGround g, double[] x, double[] z, double maxPercent) {
        return g != null && waterPercent(g, x, z) > maxPercent;
    }

    /** Painter rule: a column of kind {@code kind} at block (x,z) must not be painted (wet kept column that is not a real bridge piece). */
    public static boolean skipPaint(KeepGround g, int x, int z, byte kind) {
        return g != null && kind != BRIDGE && g.wet(x, z);
    }
}
