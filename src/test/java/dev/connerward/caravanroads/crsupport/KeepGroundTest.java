package dev.connerward.caravanroads.crsupport;

import static org.junit.jupiter.api.Assertions.*;

import java.io.*;
import org.junit.jupiter.api.Test;

class KeepGroundTest {
    static short[] fill(int v) { short[] a = new short[256]; java.util.Arrays.fill(a, (short) v); return a; }

    /** Kept chunks (0,0) dry at 70 and (1,0) sea: floor 40, water top 63. */
    static KeepGround sample() {
        KeepGround g = new KeepGround();
        g.put(0, 0, fill(70), fill(70), fill(KeepGround.NO_WATER));
        g.put(1, 0, fill(63), fill(40), fill(63));
        return g;
    }

    @Test void roundTrip() throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        sample().write(o);
        KeepGround r = KeepGround.read(new ByteArrayInputStream(o.toByteArray()));
        assertEquals(2, r.size());
        assertTrue(r.isKept(0, 0) && r.isKept(1, 0) && !r.isKept(2, 0) && !r.isKept(-1, 0));
        assertEquals(70, r.surface(5, 5));
        assertEquals(40, r.floor(20, 3));
        assertEquals(63, r.water(20, 3));
        assertFalse(r.wet(5, 5));
        assertTrue(r.wet(20, 3));
        assertEquals(Integer.MIN_VALUE, r.surface(100, 100));
    }

    @Test void negativeChunks() throws IOException {
        KeepGround g = new KeepGround();
        g.put(-3, -7, fill(10), fill(9), fill(KeepGround.NO_WATER));
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        g.write(o);
        KeepGround r = KeepGround.read(new ByteArrayInputStream(o.toByteArray()));
        assertTrue(r.isKeptBlock(-48, -112));
        assertEquals(10, r.surface(-1 - 47, -100));
    }

    @Test void waterFractionRefusal() {
        KeepGround g = sample();
        // 10 points: 6 over dry chunk 0, 4 over sea chunk 1 = 40% water
        double[] x = {1, 2, 3, 4, 5, 6, 17, 18, 19, 20}, z = new double[10];
        assertEquals(40.0, KeepRoads.waterPercent(g, x, z), 1e-9);
        assertTrue(KeepRoads.refuse(g, x, z, 25));
        assertFalse(KeepRoads.refuse(g, x, z, 40));
        // points outside kept chunks do not count; too few kept points -> never refused
        double[] far = {1000, 1001, 1002, 17, 18, 19};
        assertEquals(0.0, KeepRoads.waterPercent(g, far, new double[6]), 1e-9);
        assertFalse(KeepRoads.refuse(null, x, z, 25));
    }

    @Test void paintSkip() {
        KeepGround g = sample();
        assertTrue(KeepRoads.skipPaint(g, 20, 3, (byte) 0));
        assertFalse(KeepRoads.skipPaint(g, 20, 3, KeepRoads.BRIDGE));
        assertFalse(KeepRoads.skipPaint(g, 5, 3, (byte) 0));
        assertFalse(KeepRoads.skipPaint(g, 500, 3, (byte) 0));
    }
}
