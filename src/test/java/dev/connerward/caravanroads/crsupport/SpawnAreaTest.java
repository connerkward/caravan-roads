package dev.connerward.caravanroads.crsupport;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SpawnAreaTest {
    @Test
    void withinUsesChunkCentreAndChebyshevRadius() {
        assertTrue(SpawnArea.within(0, 0, 8, 8, 0));
        assertTrue(SpawnArea.within(16, 0, 8, 8, 256));     // centre x = 264, 256 from 8
        assertFalse(SpawnArea.within(17, 0, 8, 8, 256));
        assertTrue(SpawnArea.within(-16, -16, 8, 8, 256));  // centre -248
        assertFalse(SpawnArea.within(-17, 0, 8, 8, 256));
        assertTrue(SpawnArea.within(16, 16, 8, 8, 256));    // corner counts (Chebyshev)
        assertFalse(SpawnArea.within(5, 5, 8, 8, -1));
    }

    @Test
    void keysDifferByMargin() {
        assertNotEquals(SpawnArea.key(3, 4, 80), SpawnArea.key(3, 4, 180));
        assertNotEquals(SpawnArea.key(3, 4, 80), SpawnArea.key(4, 3, 80));
    }
}
