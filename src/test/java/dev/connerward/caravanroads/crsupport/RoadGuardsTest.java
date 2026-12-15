package dev.connerward.caravanroads.crsupport;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class RoadGuardsTest {
    static float[] full() {
        float[] in = new float[256];
        Arrays.fill(in, 1f);
        return in;
    }

    static int covered(float[] in) {
        int n = 0;
        for (float f : in) if (f != Float.NEGATIVE_INFINITY) n++;
        return n;
    }

    // 1479 77 -905 (chunk 92,-57): real ground ~y69 (heightmap 70), road planned at y 118-129.
    @Test
    void viaductOverFlatGroundIsSkipped() {
        float[] in = full();
        byte[] kind = new byte[256];
        boolean[] conn = new boolean[256];
        double[] planned = new double[256];
        int[] real = new int[256];
        for (int i = 0; i < 256; i++) {
            planned[i] = 118 + (i & 15) * 11.0 / 15;   // climbs 118 -> 129 across the chunk
            real[i] = 70;
        }
        assertEquals(256, HeightGuard.guard(in, kind, conn, planned, real, 16, 16, 24));
        assertEquals(0, covered(in));
    }

    @Test
    void roadOnGroundAndSmallFillOrCutAreKept() {
        float[] in = full();
        byte[] kind = new byte[256];
        boolean[] conn = new boolean[256];
        double[] planned = new double[256];
        int[] real = new int[256];
        for (int i = 0; i < 256; i++) {
            real[i] = 70;
            planned[i] = i < 64 ? 69 : i < 128 ? 80 : 58;   // on ground, 10 up (embankment), 11 down (cut)
        }
        assertEquals(0, HeightGuard.guard(in, kind, conn, planned, real, 16, 16, 24));
        assertEquals(256, covered(in));
    }

    @Test
    void bridgesConnectorsAndUncoveredColumnsAreNeverTouched() {
        float[] in = full();
        byte[] kind = new byte[256];
        boolean[] conn = new boolean[256];
        double[] planned = new double[256];
        int[] real = new int[256];
        Arrays.fill(planned, 118);
        Arrays.fill(real, 40);          // a real gorge: deck 78 above the floor
        Arrays.fill(kind, (byte) 2);    // planned bridge
        assertEquals(0, HeightGuard.guard(in, kind, conn, planned, real, 16, 16, 24));
        Arrays.fill(kind, (byte) 0);
        Arrays.fill(conn, true);
        assertEquals(0, HeightGuard.guard(in, kind, conn, planned, real, 16, 16, 24));
        Arrays.fill(conn, false);
        Arrays.fill(in, Float.NEGATIVE_INFINITY);
        assertEquals(0, HeightGuard.guard(in, kind, conn, planned, real, 16, 16, 24));
    }

    @Test
    void vergeColumnsBesideTheRoadAreKept() {
        float[] in = new float[256];
        Arrays.fill(in, -2f);           // negative = verge/bank coverage
        byte[] kind = new byte[256];
        boolean[] conn = new boolean[256];
        double[] planned = new double[256];
        int[] real = new int[256];
        Arrays.fill(planned, 118);
        Arrays.fill(real, 70);
        assertEquals(0, HeightGuard.guard(in, kind, conn, planned, real, 16, 16, 24));
        assertEquals(256, covered(in));
    }

    // 2.9.1 world test: one column over a 51-high pit in a road at y84 (a ravine the road bridges) must stay.
    @Test
    void shortGapPatchIsKept() {
        float[] in = full();
        byte[] kind = new byte[256];
        boolean[] conn = new boolean[256];
        double[] planned = new double[256];
        int[] real = new int[256];
        Arrays.fill(planned, 84);
        Arrays.fill(real, 85);
        for (int i : new int[]{5 * 16 + 5, 5 * 16 + 6, 6 * 16 + 5, 6 * 16 + 6}) real[i] = 52;
        assertEquals(0, HeightGuard.guard(in, kind, conn, planned, real, 16, 16, 24));
        assertEquals(256, covered(in));
    }

    @Test
    void deepTrenchIsSkipped() {
        assertTrue(HeightGuard.mismatch(50, 100, 16, 16));
        assertFalse(HeightGuard.mismatch(95, 100, 16, 16));
    }

    // 362 98 -1846 (chunk 22,-116): Lost Cities city chunk.
    @Test
    void cityChunkRoadColumnsAreCleared() {
        float[] in = full();
        assertEquals(256, CityGuard.clear(22, -116, in, (x, z) -> x == 22 && z == -116));
        assertEquals(0, covered(in));
    }

    @Test
    void nonCityChunkIsUntouched() {
        float[] in = full();
        assertEquals(0, CityGuard.clear(23, -116, in, (x, z) -> x == 22 && z == -116));
        assertEquals(256, covered(in));
    }

    @Test
    void lostCitiesBridgeIsFalseWithoutLostCities() {
        assertFalse(LostCitiesBridge.present());
    }
}
