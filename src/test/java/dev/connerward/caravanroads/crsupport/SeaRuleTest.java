package dev.connerward.caravanroads.crsupport;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class SeaRuleTest {
    static double[] line(int n) { double[] x = new double[n]; for (int i = 0; i < n; i++) x[i] = i; return x; }
    static boolean[] wet(int n, int from, int to) { boolean[] w = new boolean[n]; for (int i = from; i <= to; i++) w[i] = true; return w; }

    @Test void noWaterNoCrossing() {
        assertTrue(SeaRule.crossings(new boolean[50], line(50), new double[50], 12).isEmpty());
    }

    @Test void riverIsOneShortCrossing() {
        var cs = SeaRule.crossings(wet(100, 40, 49), line(100), new double[100], 12);
        assertEquals(1, cs.size());
        assertEquals(9.0, cs.get(0).span(), 1e-9);
        assertFalse(SeaRule.refuse(cs, 64));
    }

    @Test void longSeaRefused() {
        var cs = SeaRule.crossings(wet(300, 20, 200), line(300), new double[300], 12);
        assertTrue(SeaRule.refuse(cs, 64));
        assertFalse(SeaRule.refuse(cs, 0), "0 = rule off");
    }

    @Test void islandDoesNotSplitSea() {
        boolean[] w = wet(300, 20, 100);
        for (int i = 106; i <= 200; i++) w[i] = true;
        var cs = SeaRule.crossings(w, line(300), new double[300], 12);
        assertEquals(1, cs.size());
        assertTrue(SeaRule.refuse(cs, 64));
    }

    @Test void wideLandKeepsCrossingsApart() {
        boolean[] w = wet(300, 20, 40);
        for (int i = 100; i <= 120; i++) w[i] = true;
        var cs = SeaRule.crossings(w, line(300), new double[300], 12);
        assertEquals(2, cs.size());
        assertFalse(SeaRule.refuse(cs, 64));
    }

    @Test void promoteMakesEveryWetPointABridge() {
        byte[] kind = new byte[100];
        kind[41] = 3; kind[42] = 1; kind[44] = SeaRule.TUNNEL; kind[45] = SeaRule.BRIDGE;
        var cs = SeaRule.crossings(wet(100, 40, 49), line(100), new double[100], 12);
        List<Integer> ch = SeaRule.promote(kind, cs);
        for (int i = 40; i <= 49; i++) assertTrue(kind[i] == SeaRule.BRIDGE || kind[i] == SeaRule.TUNNEL);
        assertEquals(0, kind[39]);
        assertEquals(0, kind[50]);
        assertTrue(ch.contains(40) && ch.contains(41) && !ch.contains(45) && !ch.contains(44));
    }

    @Test void deckAboveWater() {
        assertEquals(66f, SeaRule.deckY(63f, 63, 3));
        assertEquals(80f, SeaRule.deckY(80f, 63, 3));
    }

    @Test void chordRiverVersusSea() {
        assertEquals(7, SeaRule.narrowestChord((x, z) -> Math.abs(z) <= 3, 0, 0, 100));
        assertFalse(SeaRule.openSea((x, z) -> Math.abs(z) <= 3, 0, 0, 48));
        assertTrue(SeaRule.openSea((x, z) -> true, 0, 0, 48));
        assertFalse(SeaRule.openSea((x, z) -> true, 0, 0, 0), "0 = off");
        assertEquals(0, SeaRule.narrowestChord((x, z) -> false, 0, 0, 10));
    }

    @Test void paintBackstop() {
        assertTrue(SeaRule.skipPaint((byte) 0, true));
        assertTrue(SeaRule.skipPaint((byte) 3, true));
        assertFalse(SeaRule.skipPaint(SeaRule.BRIDGE, true));
        assertFalse(SeaRule.skipPaint((byte) 0, false));
    }
}
