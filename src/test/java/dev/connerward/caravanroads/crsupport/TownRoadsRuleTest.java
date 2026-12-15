package dev.connerward.caravanroads.crsupport;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TownRoadsRuleTest {
    // gate on the east wall: wall cell (100, 50), outward +x, half width 1, floor y 64
    static final int[] EAST = {100, 50, 1, 0, 1, 64};
    // gate on the back wall: outward +z
    static final int[] SOUTH = {10, 200, 0, 1, 1, 63};

    @Test
    void gateCellsCoverWallCellAndTheColumnOutsideAcrossTheWidth() {
        List<int[]> c = TownRoadsRule.gateCells(EAST);
        assertEquals(6, c.size());
        Set<Long> keys = TownRoadsRule.passable(List.of(EAST), null, false);
        for (int s = 0; s <= 1; s++) for (int t = -1; t <= 1; t++) assertTrue(keys.contains(TownRoadsRule.key(100 + s, 50 + t)), s + "," + t);
        assertFalse(keys.contains(TownRoadsRule.key(102, 50)), "two out is open ground, not the passage");
        assertFalse(keys.contains(TownRoadsRule.key(99, 50)), "inside is the town's own street, not added by the gate");
        for (int[] cell : c) assertEquals(64, cell[2]);
    }

    @Test
    void gateAcrossZSpreadsAlongX() {
        Set<Long> keys = TownRoadsRule.passable(List.of(SOUTH), null, false);
        for (int t = -1; t <= 1; t++) {
            assertTrue(keys.contains(TownRoadsRule.key(10 + t, 200)));
            assertTrue(keys.contains(TownRoadsRule.key(10 + t, 201)));
        }
        assertEquals(6, keys.size());
    }

    @Test
    void docksAreTheGateCentres() {
        List<int[]> d = TownRoadsRule.docks(List.of(EAST, SOUTH));
        assertArrayEquals(new int[]{100, 50}, d.get(0));
        assertArrayEquals(new int[]{10, 200}, d.get(1));
    }

    @Test
    void streetsJoinThePassableSetOnlyWhenAsked() {
        int[] walk = {5, 5, 6, 5, -3, 7};
        assertEquals(6, TownRoadsRule.passable(List.of(EAST), walk, false).size());
        Set<Long> with = TownRoadsRule.passable(List.of(EAST), walk, true);
        assertEquals(9, with.size());
        assertTrue(with.contains(TownRoadsRule.key(-3, 7)));
    }

    @Test
    void keysDoNotCollideAcrossSigns() {
        assertNotEquals(TownRoadsRule.key(-1, 5), TownRoadsRule.key(5, -1));
        assertNotEquals(TownRoadsRule.key(-1, 0), TownRoadsRule.key(0, -1));
    }

    @Test
    void coreBoxHugsWalkColumnsAndGates() {
        int[] walk = {0, 0, 40, 10, -20, 30};
        int[] gate = {-21, 12, -1, 0, 1, 64};     // wall cell one block outside the street box, passage reaches x -22
        int[] c = TownRoadsRule.core(List.of(gate), walk);
        assertArrayEquals(new int[]{-22, 0, 40, 30}, c);
        assertNull(TownRoadsRule.core(List.of(gate), new int[0]));
        int[] farGate = {-300, 12, -1, 0, 1, 64};   // another bank's wall, 250 blocks away: not part of this piece's core
        assertArrayEquals(c, TownRoadsRule.core(List.of(gate, farGate), walk));
    }
}
