package dev.connerward.caravanroads.bridges;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** Drawbridge operator rules from the in-game check with a real client (2026-12-06). */
class DrawbridgeRulesTest {
    @Test void fishSquidAndBatsNeverHoldTheBridge() {
        for (String c : new String[] {"water_ambient", "water_creature", "underground_water_creature", "axolotls", "ambient"})
            assertTrue(DrawbridgeRules.harmless(c, false, false), c);
    }

    @Test void butterflyHoveringInTheSwingIsHarmless() {        // Naturalist butterfly: creature + FlyingAnimal
        assertTrue(DrawbridgeRules.harmless("creature", true, false));
    }

    @Test void playersMobsAndVillagersStillHoldIt() {
        assertFalse(DrawbridgeRules.harmless("misc", false, false));        // players, armor stands
        assertFalse(DrawbridgeRules.harmless("creature", false, false));    // villagers? (misc), horses, cows
        assertFalse(DrawbridgeRules.harmless("monster", false, false));
    }

    @Test void aBoatIsNeverHarmlessWhateverItsCategory() {
        assertFalse(DrawbridgeRules.harmless("water_creature", true, true));
    }

    @Test void pulseEndsOnlyWhenEveryBlockWasCleared() {
        assertFalse(DrawbridgeRules.pulseFinished(110, 100, false));   // one pulse chunk unloaded: keep trying
        assertTrue(DrawbridgeRules.pulseFinished(110, 100, true));
        assertFalse(DrawbridgeRules.pulseFinished(95, 100, true));     // not due yet
        assertFalse(DrawbridgeRules.pulseFinished(110, -1, true));     // no pulse running
    }

    @Test void leftoverRedstoneBlockIsClearedOnlyWhenWeAreNotPulsing() {
        assertTrue(DrawbridgeRules.strayPulse(false, true));
        assertFalse(DrawbridgeRules.strayPulse(true, true));
        assertFalse(DrawbridgeRules.strayPulse(false, false));
    }

    private static final DrawbridgeRules.Leaf C = DrawbridgeRules.Leaf.CLOSED, O = DrawbridgeRules.Leaf.OPEN,
            M = DrawbridgeRules.Leaf.MOVING;

    @Test void bridgeStateFromBothLeaves() {
        assertEquals("CLOSED", DrawbridgeRules.combine(new DrawbridgeRules.Leaf[] {C, C}));
        assertEquals("OPEN", DrawbridgeRules.combine(new DrawbridgeRules.Leaf[] {O, O}));
        assertEquals("MOVING", DrawbridgeRules.combine(new DrawbridgeRules.Leaf[] {O, M}));
        assertEquals("SPLIT", DrawbridgeRules.combine(new DrawbridgeRules.Leaf[] {O, C}));   // seen in game
        assertEquals("CLOSED", DrawbridgeRules.combine(new DrawbridgeRules.Leaf[] {C}));     // older one-probe record
    }

    @Test void splitLeavesArePulsedTowardsWhatTheChannelNeeds() {
        DrawbridgeRules.Leaf[] split = {O, C};                // north up, south down
        assertArrayEquals(new boolean[] {false, true}, DrawbridgeRules.toPulse(split, true));    // a boat waits: raise south
        assertArrayEquals(new boolean[] {true, false}, DrawbridgeRules.toPulse(split, false));   // nobody: lower north
    }

    @Test
    void leverPulledReportsTheChangedLever() {
        assertNull(DrawbridgeRules.leverPulled(new boolean[]{false, false}, new boolean[]{false, false}));
        assertEquals(Boolean.TRUE, DrawbridgeRules.leverPulled(new boolean[]{false, false}, new boolean[]{false, true}));
        assertEquals(Boolean.FALSE, DrawbridgeRules.leverPulled(new boolean[]{true, true}, new boolean[]{false, true}));
        assertNull(DrawbridgeRules.leverPulled(null, new boolean[]{true}));          // first look after a restart
    }

    @Test
    void leverHoldKeepsItOpenAfterTheBoatIsGone() {
        assertTrue(DrawbridgeRules.wantOpen(true, 10_000, 0, 100));     // lever on, last boat long ago
        assertFalse(DrawbridgeRules.wantOpen(false, 10_000, 0, 100));   // lever off: closes after the delay
        assertTrue(DrawbridgeRules.wantOpen(false, 150, 100, 100));     // boat seen 50 ticks ago
    }

    @Test void boxIntersection() {
        double[] approach = {0, 60, 0, 20, 70, 10};
        assertTrue(DrawbridgeRules.boxesIntersect(new double[] {15, 62, 4, 30, 68, 8}, approach));   // overlaps an end
        assertTrue(DrawbridgeRules.boxesIntersect(new double[] {5, 62, 2, 6, 63, 3}, approach));     // fully inside
        assertTrue(DrawbridgeRules.boxesIntersect(new double[] {-5, 50, -5, 40, 90, 40}, approach)); // contains it
        assertFalse(DrawbridgeRules.boxesIntersect(new double[] {21, 62, 4, 30, 68, 8}, approach));  // beside it
        assertFalse(DrawbridgeRules.boxesIntersect(new double[] {5, 71, 2, 9, 80, 8}, approach));    // above (a flying ship)
        assertFalse(DrawbridgeRules.boxesIntersect(new double[] {20, 62, 4, 30, 68, 8}, approach));  // only touching a face
    }

    @Test void movingShipCountsParkedEmptyShipDoesNot() {
        assertTrue(DrawbridgeRules.shipIsVessel(3.0, false));    // sailing, nobody aboard (a sub-level has no rider)
        assertTrue(DrawbridgeRules.shipIsVessel(0.0, true));     // parked with a crew
        assertFalse(DrawbridgeRules.shipIsVessel(0.0, false));   // parked and empty
        assertFalse(DrawbridgeRules.shipIsVessel(DrawbridgeRules.SHIP_MOVING_SPEED, false)); // jitter at the threshold
    }
}
