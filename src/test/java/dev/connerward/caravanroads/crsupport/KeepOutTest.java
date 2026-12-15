package dev.connerward.caravanroads.crsupport;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class KeepOutTest {
    // Fort Blake's pier (fullstack-preview, seed 8675309): x 566..570, z -2579..-2541, deck y 63.
    static final int[] PIER = {566, 60, -2579, 570, 64, -2541};

    static float[] full() {
        float[] in = new float[256];
        Arrays.fill(in, 1f);
        return in;
    }

    @Test
    void distanceIsHorizontalChebyshev() {
        assertEquals(0, KeepOut.dist(PIER, 568, -2560));
        assertEquals(16, KeepOut.dist(PIER, 586, -2560));
        assertEquals(16, KeepOut.dist(PIER, 586, -2595));   // diagonal: max of dx, dz
        assertEquals(17, KeepOut.dist(PIER, 587, -2560));
    }

    @Test
    void clearsExactlyTheColumnsWithinRadius() {
        // chunk 36,-160 = x 576..591, z -2560..-2545; pier max x 570 -> columns x <= 586 are within 16
        float[] in = full();
        int n = KeepOut.clear(36, -160, in, List.of(PIER), 16);
        assertEquals(11 * 16, n);                        // x 576..586
        for (int i = 0; i < 256; i++) {
            int x = 576 + (i & 15);
            assertEquals(x <= 586, in[i] == Float.NEGATIVE_INFINITY, "x=" + x);
        }
    }

    @Test
    void radiusZeroOrNoBoxesIsOff() {
        float[] in = full();
        assertEquals(0, KeepOut.clear(35, -160, in, List.of(PIER), 0));
        assertEquals(0, KeepOut.clear(35, -160, in, List.of(), 16));
        for (float f : in) assertEquals(1f, f);
    }

    @Test
    void unpaintedColumnsAreNotCounted() {
        float[] in = new float[256];
        Arrays.fill(in, Float.NEGATIVE_INFINITY);
        in[0] = 1f;
        assertEquals(1, KeepOut.clear(35, -160, in, List.of(PIER), 16));
    }

    @Test
    void dockOnLandSideStreetWhenThereIsOne() {
        List<int[]> cols = new ArrayList<>(List.of(new int[]{572, -2545}, new int[]{568, -2530}, new int[]{600, -2520}));
        List<int[]> d = KeepOut.dockable(cols, List.of(PIER), 16);
        assertEquals(1, d.size());
        assertArrayEquals(new int[]{600, -2520}, d.getFirst());
        d.sort((a, b) -> a[0] - b[0]);                  // Country Roads sorts the list it gets: must be mutable
    }

    @Test
    void allColumnsInsideKeepsThemSoTheRoadStopsAtTheEdge() {
        List<int[]> cols = new ArrayList<>(List.of(new int[]{572, -2545}, new int[]{568, -2530}));
        assertSame(cols, KeepOut.dockable(cols, List.of(PIER), 16));
    }

    @Test
    void clipKeepsBoxesThatReachTheChunkWithinRadius() {
        List<int[]> out = new ArrayList<>();
        KeepOut.clip(List.of(PIER), out, 586, -2560, 601, -2545, 16);   // 16 away: reaches
        assertEquals(1, out.size());
        out.clear();
        KeepOut.clip(List.of(PIER), out, 587, -2560, 602, -2545, 16);   // 17 away
        assertEquals(0, out.size());
    }

    @Test
    void watersideMatchesPnsPiecesNotStreets() {
        List<String> e = List.of("mymod:village/dock_head", "mymod:village/pier",
                "mymod:village/quay_", "mymod:navy_outpost/quay");
        assertTrue(KeepOut.waterside(e, "Single[Left[mymod:village/pier_extension]]"));
        assertTrue(KeepOut.waterside(e, "Single[Left[mymod:navy_outpost/quay_extension]]"));
        assertTrue(KeepOut.waterside(e, "Single[Left[mymod:village/quay_crane]]"));
        assertFalse(KeepOut.waterside(e, "Single[Left[mymod:village/street_straight]]"));
        assertFalse(KeepOut.waterside(e, "Single[Left[mymod:navy_outpost/fort_gate]]"));
        assertFalse(KeepOut.waterside(List.of("mymod:village/pier", "!pier_extension"),
                "Single[Left[mymod:village/pier_extension]]"));
    }
}
