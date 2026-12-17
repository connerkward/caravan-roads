package dev.connerward.caravanroads.crsupport;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** spareAllStructures: every non-street box +1, at any height; door / gate columns stay. */
class SpareAllTest {
    private static final float NONE = Float.NEGATIVE_INFINITY;

    private static float[] allRoad() {
        float[] in = new float[256];
        Arrays.fill(in, 1f);
        return in;
    }

    private static int idx(int x, int z, int cx, int cz) { return (z - (cz << 4)) << 4 | (x - (cx << 4)); }

    @Test void clearsBoxPlusOneAtEveryHeight() {
        float[] in = allRoad();
        // a house far above and a cellar far below the road: the destination rule (height window) would keep both; this one clears
        List<int[]> boxes = List.of(new int[]{4, 200, 4, 6, 210, 6}, new int[]{10, -40, 10, 11, -30, 11});
        int n = PieceGuard.spareAll(0, 0, in, boxes, null);
        assertEquals(5 * 5 + 4 * 4, n);
        assertEquals(NONE, in[idx(3, 3, 0, 0)]);   // the margin ring
        assertEquals(NONE, in[idx(7, 7, 0, 0)]);
        assertEquals(1f, in[idx(2, 4, 0, 0)]);     // two away: untouched
        assertEquals(1f, in[idx(8, 4, 0, 0)]);
    }

    @Test void doorAndGateColumnsStay() {
        float[] in = allRoad();
        long gate = TownRoadsRule.key(5, 7);
        int n = PieceGuard.spareAll(0, 0, in, List.of(new int[]{4, 60, 4, 6, 70, 6}), k -> k == gate);
        assertEquals(25 - 1, n);
        assertEquals(1f, in[idx(5, 7, 0, 0)]);
    }

    @Test void columnsWithNoCoverageAreNotCounted() {
        float[] in = allRoad();
        Arrays.fill(in, NONE);
        assertEquals(0, PieceGuard.spareAll(0, 0, in, List.of(new int[]{0, 0, 0, 15, 255, 15}), null));
    }

    @Test void boxesOfNeighbouringChunksReachIn() {
        float[] in = allRoad();
        // box ends at x = -1: its margin reaches x = 0 of chunk 0
        int n = PieceGuard.spareAll(0, 0, in, List.of(new int[]{-9, 60, 5, -1, 70, 5}), null);
        assertEquals(3, n);   // x = 0, z 4..6
        assertEquals(NONE, in[idx(0, 5, 0, 0)]);
        assertEquals(1f, in[idx(1, 5, 0, 0)]);
    }

    @Test void spareBoxesBlockWrites() {
        Spared.Boxes b = new Spared.Boxes(List.of(new int[]{4, 60, 4, 6, 70, 6}),
                k -> k == TownRoadsRule.key(5, 7));
        assertTrue(b.blocks(5, 5));
        assertTrue(b.blocks(3, 3));      // margin
        assertFalse(b.blocks(5, 7));     // exempt gate column
        assertFalse(b.blocks(2, 5));
    }

    @Test void realStartsUseTheHeightWindow() {
        float[] in = allRoad();
        double[] surface = new double[256];
        Arrays.fill(surface, 64);
        // a box y 60..70: road at 64 is inside the window; a second box far above (y 200..210) is not
        int n = PieceGuard.spareReal(0, 0, in, surface, List.of(new int[]{4, 60, 4, 6, 70, 6}, new int[]{10, 200, 10, 12, 210, 12}));
        assertEquals(25, n);
        assertEquals(1f, in[idx(11, 11, 0, 0)]);
    }

    @Test void windowIsMinYMinus4ToMaxYPlus3() {
        List<int[]> b = List.of(new int[]{4, 60, 4, 6, 70, 6});
        assertTrue(PieceGuard.inWindow(b, 3, 56, 3));
        assertFalse(PieceGuard.inWindow(b, 3, 55, 3));
        assertTrue(PieceGuard.inWindow(b, 7, 73, 7));
        assertFalse(PieceGuard.inWindow(b, 7, 74, 7));
        assertFalse(PieceGuard.inWindow(b, 8, 65, 5));
    }
}
