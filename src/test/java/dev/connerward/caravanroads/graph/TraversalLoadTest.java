package dev.connerward.caravanroads.graph;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** MM-389: a FULL load must be skipped when any chunk in the loading radius would need generating. */
class TraversalLoadTest {
    // vanilla 1.21.1 indices: INITIALIZE_LIGHT = 8, LIGHT = 9, FULL = 11; LOADING_PYRAMID FULL needs FULL at 0 and INITIALIZE_LIGHT at 1
    private static final int INIT_LIGHT = 8, FULL = 11, NOISE = 4;
    private static final int[] NEED = {FULL, INIT_LIGHT};

    @Test void allFullLoads() {
        assertTrue(LoadGate.loadsWithoutGeneration(NEED, (dx, dz) -> FULL));
    }

    @Test void neighboursAtInitLightLoad() {
        assertTrue(LoadGate.loadsWithoutGeneration(NEED, (dx, dz) -> dx == 0 && dz == 0 ? FULL : INIT_LIGHT));
    }

    @Test void centreNotFullIsSkipped() {
        assertFalse(LoadGate.loadsWithoutGeneration(NEED, (dx, dz) -> dx == 0 && dz == 0 ? INIT_LIGHT : FULL));
    }

    @Test void oneNeighbourMidGenerationIsSkipped() {
        // the gen11 stall: centre FULL on disk, a corner neighbour still a proto chunk
        assertFalse(LoadGate.loadsWithoutGeneration(NEED, (dx, dz) -> dx == 1 && dz == -1 ? NOISE : FULL));
    }

    @Test void missingNeighbourIsSkipped() {
        assertFalse(LoadGate.loadsWithoutGeneration(NEED, (dx, dz) -> dx == -1 && dz == 0 ? -1 : FULL));
    }

    @Test void beyondRadiusIgnored() {
        assertTrue(LoadGate.loadsWithoutGeneration(NEED, (dx, dz) -> Math.abs(dx) > 1 || Math.abs(dz) > 1 ? -1 : FULL));
    }
}
