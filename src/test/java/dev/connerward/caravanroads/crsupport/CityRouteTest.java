package dev.connerward.caravanroads.crsupport;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class CityRouteTest {
    // the gen7 city: chunks 116..120 x 41..43
    static final CityGuard.Cities CITY = (x, z) -> x >= 116 && x <= 120 && z >= 41 && z <= 43;

    @Test
    void marginBlocksOneChunkRound() {
        assertTrue(CityRoute.blocked(118, 42, 1, CITY));
        assertTrue(CityRoute.blocked(115, 40, 1, CITY));     // diagonal margin
        assertTrue(CityRoute.blocked(121, 44, 1, CITY));
        assertFalse(CityRoute.blocked(114, 42, 1, CITY));
        assertFalse(CityRoute.blocked(118, 45, 1, CITY));
    }

    @Test
    void endsAreNeverVetoed() {
        // an end cell inside the margin must stay routable
        assertFalse(CityRoute.vetoed(115, 42, 114, 42, 130, 42, CITY));
        assertTrue(CityRoute.vetoed(118, 42, 100, 42, 130, 42, CITY));
        assertFalse(CityRoute.vetoed(110, 42, 100, 42, 130, 42, CITY));
    }

    @Test
    void straightLineMeetsCityOnlyWhenItCrosses() {
        assertTrue(CityRoute.straightMeetsCity(1700, 660, 2100, 680, CITY));   // z 41..42 chunks
        assertFalse(CityRoute.straightMeetsCity(1700, 900, 2100, 900, CITY));
    }

    @Test
    void planThroughCityIsDropped() {
        double[] x = {1700, 1900, 2100}, z = {670, 670, 670};
        assertNotNull(CityRoute.dropReason(x, z, 1700, 670, 2100, 670, CITY));
    }

    @Test
    void shortBendIsKeptLongDetourDropped() {
        double[] x = {1700, 1850, 1950, 2100}, z = {670, 770, 770, 670};   // bends 100 round the city
        assertNull(CityRoute.dropReason(x, z, 1700, 670, 2100, 670, CITY));
        double[] fx = {1700, 1850, 1850, 2100}, fz = {670, 670, 1700, 670};   // 2000+ block loop
        assertNotNull(CityRoute.dropReason(fx, fz, 1700, 670, 2100, 670, CITY));
    }

    @Test
    void detourFarFromAnyCityIsNotJudged() {
        double[] x = {0, 0, 500}, z = {0, 900, 0};   // long but the straight line misses the city
        assertNull(CityRoute.dropReason(x, z, 0, 0, 500, 0, CITY));
    }

    @Test
    void trimClearsRunTouchingCityAndKeepsOthers() {
        float[] in = new float[256];
        Arrays.fill(in, Float.NEGATIVE_INFINITY);
        // chunk 115,42: city lies at +x. stub: row z=5 from x=15 back to x=8; separate run row z=12 x=0..4
        for (int x = 8; x <= 15; x++) in[5 * 16 + x] = 1f;
        for (int x = 0; x <= 4; x++) in[12 * 16 + x] = 1f;
        int n = CityRoute.trimStubs(115, 42, in, CITY);
        assertEquals(8, n);
        for (int x = 8; x <= 15; x++) assertEquals(Float.NEGATIVE_INFINITY, in[5 * 16 + x]);
        for (int x = 0; x <= 4; x++) assertEquals(1f, in[12 * 16 + x]);
    }

    @Test
    void trimLeavesChunksAwayFromCityAndCityChunksAlone() {
        float[] in = new float[256];
        Arrays.fill(in, 1f);
        assertEquals(0, CityRoute.trimStubs(110, 42, in, CITY));
        assertEquals(0, CityRoute.trimStubs(118, 42, in, CITY));
        assertEquals(1f, in[0]);
    }
}
