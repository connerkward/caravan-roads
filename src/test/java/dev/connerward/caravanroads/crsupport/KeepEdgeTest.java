package dev.connerward.caravanroads.crsupport;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class KeepEdgeTest {
    /** Kept square chunks [0..39] x [0..39]. */
    private static KeepEdge square(int buffer) {
        List<Long> keys = new ArrayList<>();
        for (int x = 0; x < 40; x++) for (int z = 0; z < 40; z++) keys.add(KeepGround.key(x, z));
        return KeepEdge.build(keys, buffer);
    }

    @Test void bandIsBothSidesOfBoundary() {
        KeepEdge k = square(8);
        assertTrue(k.inBand(0, 20));      // kept, on the edge
        assertTrue(k.inBand(7, 20));      // kept, 8th chunk in
        assertFalse(k.inBand(8, 20));     // kept, 9th chunk in
        assertTrue(k.inBand(-1, 20));     // new, adjacent
        assertTrue(k.inBand(-8, 20));     // new, 8th chunk out
        assertFalse(k.inBand(-9, 20));
        assertFalse(k.inBand(20, 20));    // deep inside
        assertFalse(k.inBand(500, 500));  // far away
        assertTrue(k.inBand(-8, -8));     // corner (Chebyshev)
        assertFalse(k.inBand(-9, -9));
    }

    @Test void count() {
        KeepEdge k = square(8);
        // outer ring: (40+16)^2 - 40^2 = 1536; inner ring: 40^2 - 24^2 = 1024
        assertEquals(1536 + 1024, k.bandChunks());
    }

    @Test void offAndEmpty() {
        assertNull(KeepEdge.build(List.of(KeepGround.key(0, 0)), 0));
        assertNull(KeepEdge.build(List.of(), 8));
    }

    @Test void routeAcrossBandRefused() {
        KeepEdge k = square(8);
        // a road from far west into the kept square
        double[] x = {-600, -300, 0, 200}, z = {320, 320, 320, 320};
        assertTrue(k.pathHits(x, z));
        // a road passing the square at 10 chunks distance never touches the band
        double[] x2 = {-400, 0, 400, 800}, z2 = {-170, -170, -170, -170};
        assertFalse(k.pathHits(x2, z2));
        // a long segment with sparse points that skips over the band's corner is still caught
        double[] x3 = {-400, 700}, z3 = {320, 320};
        assertTrue(k.pathHits(x3, z3));
    }

    @Test void routeAroundAccepted() {
        KeepEdge k = square(8);
        double[] x = {-600, -300, -145, -145, -300, -600}, z = {-100, -100, -100, 700, 700, 700};
        assertFalse(k.pathHits(x, z));
    }

    @Test void clearEmptiesBandChunksOnly() {
        KeepEdge k = square(8);
        float[] in = new float[256];
        assertEquals(256, k.clear(-3, 5, in));
        for (float f : in) assertEquals(Float.NEGATIVE_INFINITY, f);
        float[] deep = new float[256];
        assertEquals(0, k.clear(20, 20, deep));
        assertEquals(0f, deep[0]);
    }

    private static final byte G = 0, BR = 2;

    /** Points every 4 blocks along z=320 from x0 to x1 (width 3). */
    private static double[][] line(double x0, double x1) {
        int n = (int) ((x1 - x0) / 4) + 1;
        double[] x = new double[n], z = new double[n];
        for (int i = 0; i < n; i++) { x[i] = x0 + 4.0 * i; z[i] = 320; }
        return new double[][]{x, z};
    }
    private static float[] hw(int n) { float[] h = new float[n]; java.util.Arrays.fill(h, 3f); return h; }

    @Test void roadIntoKeptLandIsCutAtBand() {
        KeepEdge k = square(8);
        double[][] l = line(-800, 300); // enters kept square (x 0..639) and ends inside it
        byte[] kind = new byte[l[0].length];
        int[] cut = k.truncate(l[0], l[1], hw(kind.length), kind, G);
        assertNotNull(cut);
        assertEquals(0, cut[0]);
        assertTrue(cut[1] < kind.length - 1);
        // band starts at chunk -8 => block x = -128; the kept piece ends outside it with the footprint margin
        assertTrue(l[0][cut[1]] < -128 - 3, "end " + l[0][cut[1]]);
        assertTrue(l[0][cut[1]] > -128 - 20, "end not within a few blocks of the band: " + l[0][cut[1]]);
        for (int i = 0; i <= cut[1]; i++) assertFalse(k.inBandBlock((int) l[0][i], (int) l[1][i]));
    }

    @Test void roadOutOfKeptLandKeepsTheOutsidePiece() {
        KeepEdge k = square(8);
        double[][] l = line(300, 1500);  // starts inside kept land, ends far outside
        byte[] kind = new byte[l[0].length];
        int[] cut = k.truncate(l[0], l[1], hw(kind.length), kind, G);
        assertNotNull(cut);
        assertEquals(kind.length - 1, cut[1]);
        assertTrue(cut[0] > 0);
        // band outer edge: kept x ends at 640, band reaches chunk 47 => block 768
        assertTrue(l[0][cut[0]] > 768 + 3);
        for (int i = cut[0]; i <= cut[1]; i++) assertFalse(k.inBandBlock((int) l[0][i], (int) l[1][i]));
    }

    @Test void roadClearOfBandIsUntouched() {
        KeepEdge k = square(8);
        double[] x = {-400, 0, 400, 800}, z = {-170, -170, -170, -170};
        byte[] kind = new byte[4];
        assertArrayEquals(new int[]{0, 3}, k.truncate(x, z, hw(4), kind, G));
    }

    @Test void bandCrossingMiddleKeepsLongerEnd() {
        KeepEdge k = square(8);
        // passes the square's west corner region: starts far west, runs east into band, ends far east of band? use a vertical road through the band corner
        double[] x = new double[300], z = new double[300];
        for (int i = 0; i < 300; i++) { x[i] = -100; z[i] = -900 + 4.0 * i; } // x=-100 is in band (chunk -7) for z in [-128, 768]
        byte[] kind = new byte[300];
        int[] cut = k.truncate(x, z, hw(300), kind, G);
        assertNotNull(cut);
        // piece before the band is z -900..-131 (~190 points), after: z>768 .. 299 -> shorter
        assertEquals(0, cut[0]);
        assertTrue(z[cut[1]] < -128);
    }

    @Test void cutNeverEndsInsideBridge() {
        KeepEdge k = square(8);
        double[][] l = line(-800, 300);
        byte[] kind = new byte[l[0].length];
        // bridge over the last stretch before the band
        for (int i = 0; i < kind.length; i++) if (l[0][i] > -200 && l[0][i] < -110) kind[i] = BR;
        int[] cut = k.truncate(l[0], l[1], hw(kind.length), kind, G);
        assertNotNull(cut);
        assertEquals(G, kind[cut[1]]);
        assertTrue(l[0][cut[1]] <= -200);
    }

    @Test void tinyLeftoverIsRefused() {
        KeepEdge k = square(8);
        double[][] l = line(-150, 100); // only ~12 blocks outside the band
        byte[] kind = new byte[l[0].length];
        assertNull(k.truncate(l[0], l[1], hw(kind.length), kind, G));
        // both ends inside the band
        double[] x = {-100, 0, 50}, z = {320, 320, 320};
        assertNull(k.truncate(x, z, hw(3), new byte[3], G));
    }

    @Test void cutPieceNeverEntersKeptChunks() {
        KeepEdge k = square(8);
        // outside village -> deep kept village: the kept stretch beyond the band is not a piece to keep
        double[][] l = line(-800, 300);
        byte[] kind = new byte[l[0].length];
        int[] cut = k.truncate(l[0], l[1], hw(kind.length), kind, G);
        assertNotNull(cut);
        for (int i = cut[0]; i <= cut[1]; i++) assertFalse(k.isKept((int) Math.floor(l[0][i]) >> 4, (int) Math.floor(l[1][i]) >> 4));
        // kept village deep inside -> outside: only the outside piece
        double[][] m = line(300, 1500);
        int[] c2 = k.truncate(m[0], m[1], hw(m[0].length), new byte[m[0].length], G);
        assertNotNull(c2);
        assertTrue(m[0][c2[0]] > 768);
    }

    @Test void roadDeepInsideKeptLandIsLeftAsPlanned() {
        KeepEdge k = square(8);
        double[][] l = line(200, 500); // x 200..500, z 320: chunks 12..31 x 20, band-free interior
        assertArrayEquals(new int[]{0, l[0].length - 1}, k.truncate(l[0], l[1], hw(l[0].length), new byte[l[0].length], G));
    }
}
