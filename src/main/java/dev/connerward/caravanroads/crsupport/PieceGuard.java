package dev.connerward.caravanroads.crsupport;

import java.util.List;

/**
 * Pure rule behind {@code spareDestinationPieces}: which road-mask columns of one chunk Country Roads must not paint
 * because they lie on a destination's own buildings, while still letting the road join the destination's streets.
 *
 * <p>Country Roads paints a road in a chunk's FEATURES step, after the chunk's structure pieces are placed. For an
 * ordinary structure its {@code ChunkMask.build} clears every column within 2 blocks of a piece box whose road surface
 * is between {@code minY - 4} and {@code maxY + 3}. A road destination (a village, or anything in {@code roadDestinations})
 * gets the village rule instead, which keeps a connector column on any piece Country Roads counts as a street. Its
 * painter then takes "ground" to be the highest solid block in the column ({@code PaintRules.terrain} includes stone
 * bricks, crates and walls) and fills dirt up to the road's height. On a modded fort gate (a building that the
 * pack once listed in {@code streetElements}) that stacked dirt path and packed mud on the gatehouse floor and walls.
 *
 * <p>Two kinds of piece, two rules (docs/experiments/2026-12-05-road-joins-lanes.md):
 * <ul>
 *   <li><b>Buildings</b> (Country Roads' footprint {@code others}: every piece that is not a street or terminator):
 *       no road column on the box (plus {@link #MARGIN}), in Country Roads' structure-rule height window.</li>
 *   <li><b>Streets</b> (footprint {@code streets}: {@code /streets/}, a {@code *street*} processor list, or
 *       {@code streetElements}): the road may run up to and onto the street piece so it meets the street band, but
 *       inside the street piece's box only on columns within 1 block of a street-band column (the street's own walkable
 *       surface: gravel or path, else the piece's main floor block). Kerbs, lamps and props elsewhere on the piece are
 *       spared. Country Roads itself hands the band columns to its street painter.</li>
 * </ul>
 * A column near both a building and a street is cleared: the building rule wins.
 */
public final class PieceGuard {

    /**
     * Keep-off margin around a destination's buildings: 0, the margin of Country Roads' own village rule. Its connector
     * search ({@code Docking.search}) may not enter a building box but may pass right beside one, so any wider margin cuts
     * a connector it accepted in two. With 1, Fort Collingwood's road through a 2-block gap between the brig and the
     * flank wall stopped 6 blocks short of its lane; with 0 every road in the test windows joined and none touched a
     * building box (docs/experiments/2026-12-05-road-joins-lanes.md). Country Roads' structure rule for ordinary
     * structures uses 2.
     */
    public static final int MARGIN = 0;
    /** Country Roads' structure-rule height window (minY - 4, maxY + 3). */
    public static final int BELOW = 4;
    public static final int ABOVE = 3;
    /** Inside a street piece, a road column must be within this many blocks (Chebyshev) of a street-band column. */
    public static final int BAND_REACH = 1;

    /** Street-band membership by world x/z (Country Roads' {@code StreetBands.contains}). */
    @FunctionalInterface
    public interface Band {
        Band NONE = (x, z) -> false;

        boolean contains(int x, int z);
    }

    private PieceGuard() {
    }

    /** Buildings only, no streets: every box gets the structure rule. */
    public static int spare(int cx, int cz, float[] in, double[] surface, List<int[]> buildings) {
        return spare(cx, cz, in, surface, buildings, List.of(), Band.NONE);
    }

    /**
     * Clears ({@code in[i] = -inf}) every column of chunk (cx, cz) that has road coverage and either lies within
     * {@link #MARGIN} of a building box with its road surface inside the box's height window, or lies inside a street
     * box (no margin, same height window) more than {@link #BAND_REACH} blocks from every street-band column. Columns
     * with no road coverage ({@code -inf}) are left alone.
     *
     * @param in        Country Roads' per-column road coverage (index {@code lz << 4 | lx}); edited in place
     * @param surface   per-column road surface y ({@code ChunkMask.surface(i)}); read only where {@code in[i]} is finite
     * @param buildings non-street piece boxes as {minX, minY, minZ, maxX, maxY, maxZ}
     * @param streets   street piece boxes, same layout
     * @param band      the destinations' street bands
     * @return how many columns that had road coverage were cleared
     */
    public static int spare(int cx, int cz, float[] in, double[] surface, List<int[]> buildings, List<int[]> streets, Band band) {
        int cleared = 0;
        int bx = cx << 4, bz = cz << 4;
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                int i = lz << 4 | lx;
                if (in[i] == Float.NEGATIVE_INFINITY) continue;
                int x = bx + lx, z = bz + lz;
                double top = surface[i];
                boolean clear = within(buildings, x, z, top, MARGIN) || within(streets, x, z, top, 0) && !nearBand(band, x, z);
                if (clear) {
                    in[i] = Float.NEGATIVE_INFINITY;
                    cleared++;
                }
            }
        }
        return cleared;
    }

    /** Keep-off margin of {@code spareAllStructures}: one block around every non-street piece box, at every height. */
    public static final int ALL_MARGIN = 1;

    /** Is column (x, z) inside any box (+ margin), at any height, and not one of the exempt (door / gate) columns? */
    public static boolean inAny(List<int[]> boxes, java.util.function.LongPredicate exempt, int x, int z, int margin) {
        for (int[] b : boxes) {
            if (x < b[0] - margin || x > b[3] + margin || z < b[2] - margin || z > b[5] + margin) continue;
            return exempt == null || !exempt.test(((long) x << 32) | (z & 0xFFFFFFFFL));
        }
        return false;
    }

    /**
     * {@code spareAllStructures}: clears ({@code in[i] = -inf}) every column of chunk (cx, cz) with road coverage that lies within
     * {@link #ALL_MARGIN} of a non-street piece box, at any height (the destination rule above only looks at boxes whose height window
     * holds the road). Exempt columns (a town's door and gate passages) stay. Returns how many covered columns were cleared.
     */
    public static int spareAll(int cx, int cz, float[] in, List<int[]> boxes, java.util.function.LongPredicate exempt) {
        int cleared = 0, bx = cx << 4, bz = cz << 4;
        for (int i = 0; i < 256; i++) {
            if (in[i] == Float.NEGATIVE_INFINITY) continue;
            if (inAny(boxes, exempt, bx + (i & 15), bz + (i >> 4), ALL_MARGIN)) {
                in[i] = Float.NEGATIVE_INFINITY;
                cleared++;
            }
        }
        return cleared;
    }

    /**
     * Real structure starts at paint time ({@link RealStarts}): clears every covered column within {@link #ALL_MARGIN} of a non-street piece
     * box whose road surface lies in the box's height window (minY - 4 .. maxY + 3, Country Roads' structure rule).
     */
    public static int spareReal(int cx, int cz, float[] in, double[] surface, List<int[]> boxes) {
        int cleared = 0, bx = cx << 4, bz = cz << 4;
        for (int i = 0; i < 256; i++) {
            if (in[i] == Float.NEGATIVE_INFINITY) continue;
            if (within(boxes, bx + (i & 15), bz + (i >> 4), surface[i], ALL_MARGIN)) {
                in[i] = Float.NEGATIVE_INFINITY;
                cleared++;
            }
        }
        return cleared;
    }

    /** Is block (x, y, z) inside a box + {@link #ALL_MARGIN} horizontally, within minY - 4 .. maxY + 3? */
    public static boolean inWindow(List<int[]> boxes, int x, int y, int z) {
        for (int[] b : boxes) {
            if (x < b[0] - ALL_MARGIN || x > b[3] + ALL_MARGIN || z < b[2] - ALL_MARGIN || z > b[5] + ALL_MARGIN) continue;
            if (y >= b[1] - BELOW && y <= b[4] + ABOVE) return true;
        }
        return false;
    }

    private static boolean within(List<int[]> boxes, int x, int z, double top, int margin) {
        for (int[] b : boxes) {
            if (x < b[0] - margin || x > b[3] + margin || z < b[2] - margin || z > b[5] + margin) continue;
            if (top < b[1] - BELOW || top > b[4] + ABOVE) continue;
            return true;
        }
        return false;
    }

    private static boolean nearBand(Band band, int x, int z) {
        for (int dx = -BAND_REACH; dx <= BAND_REACH; dx++) {
            for (int dz = -BAND_REACH; dz <= BAND_REACH; dz++) {
                if (band.contains(x + dx, z + dz)) return true;
            }
        }
        return false;
    }
}
