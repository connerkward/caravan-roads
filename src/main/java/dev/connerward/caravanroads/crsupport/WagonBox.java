package dev.connerward.caravanroads.crsupport;

import java.util.function.IntUnaryOperator;

/**
 * MM-555, the pure part: the box a wagon needs over a road column (1 to {@value #HEIGHT} blocks above the road surface) and what stands in it.
 * A column is described by a category per height (see the constants); no Minecraft types here so it can be unit tested.
 */
public final class WagonBox {
    public static final int AIR = 0, LEAF = 1, KEEP_LEAF = 2, LOG = 3, SOLID = 4;
    public static final int HEIGHT = 3;
    public static final int MAX_DESCENT = 48;

    private WagonBox() {}

    /**
     * The road surface of a column: walk down from {@code top} through air, leaves and logs to the first solid block. Returns that y, or
     * {@link Integer#MIN_VALUE} when there is none within {@link #MAX_DESCENT} blocks (or above {@code floor}).
     */
    public static int ground(IntUnaryOperator catAt, int top, int floor) {
        int stop = Math.max(floor, top - MAX_DESCENT);
        for (int y = top; y >= stop; y--) {
            if (catAt.applyAsInt(y) == SOLID) return y;
        }
        return Integer.MIN_VALUE;
    }

    /** Bit (h-1) set: natural leaves at ground+h; bit (h+2) set: a log at ground+h; for h = 1..HEIGHT. Persistent leaves (hedges) never count. */
    public static int hits(IntUnaryOperator catAt, int ground) { return hits(catAt, ground, 1); }

    /** Same, from height {@code from} up: beside the road (a wagon is wider than the road columns) the first block is a bank it climbs. */
    public static int hits(IntUnaryOperator catAt, int ground, int from) {
        int m = 0;
        for (int h = from; h <= HEIGHT; h++) {
            int c = catAt.applyAsInt(ground + h);
            if (c == LEAF) m |= 1 << (h - 1);
            else if (c == LOG) m |= 1 << (h + 2);
        }
        return m;
    }

    /** Chebyshev distance 0..reach from (x, z) to the nearest road column in {@code road(x, z)}, or -1 when none is that near. */
    public static int nearRoad(java.util.function.BiPredicate<Integer, Integer> road, int x, int z, int reach) {
        for (int d = 0; d <= reach; d++) {
            for (int dx = -d; dx <= d; dx++) {
                for (int dz = -d; dz <= d; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == d && road.test(x + dx, z + dz)) return d;
                }
            }
        }
        return -1;
    }

    public static int leafBits(int hits) { return hits & 7; }

    public static boolean hasLog(int hits) { return (hits >> 3) != 0; }

    /** Lowest log offset (1..HEIGHT) in {@code hits}, or 0. */
    public static int firstLog(int hits) {
        for (int h = 1; h <= HEIGHT; h++) if ((hits >> (h + 2) & 1) != 0) return h;
        return 0;
    }

    /** Trees in a dense forest are joined: up to what TreeClear fells in one go. Fewer grown leaves than {@link #LEAST_LEAVES}, or than one for two logs, are a wall, a post or a dead log. */
    static final int MOST_LOGS = 1000, LEAST_LEAVES = 6;

    /** {@code column}: the logs stand in one single column: a trunk whose crown other clearing already took still has a leaf or two, a post or a pillar has none. */
    static boolean isTree(int logs, int grownLeaves, boolean column) {
        if (column && logs >= 4 && grownLeaves > 0) return true;
        return logs <= MOST_LOGS && grownLeaves >= LEAST_LEAVES && grownLeaves * 2 >= logs;
    }
}
