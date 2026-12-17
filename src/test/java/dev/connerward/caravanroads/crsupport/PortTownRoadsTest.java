package dev.connerward.caravanroads.crsupport;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** A port town's gate (ports-mod TownRoads format) fed through the shared gate rules. */
class PortTownRoadsTest {
    @Test void gateCellsAreTheEndRowAndTheRowOutside() {
        int[] gate = {40, 81, 0, -1, 1, 66};   // end-row centre, step inland (-z), 3 wide
        List<int[]> cells = TownRoadsRule.gateCells(gate);
        assertEquals(6, cells.size());
        for (int[] c : cells) assertEquals(66, c[2]);
        assertTrue(cells.stream().anyMatch(c -> c[0] == 40 && c[1] == 81));
        assertTrue(cells.stream().anyMatch(c -> c[0] == 40 && c[1] == 80));
        assertTrue(cells.stream().anyMatch(c -> c[0] == 39 && c[1] == 80));
        assertTrue(cells.stream().anyMatch(c -> c[0] == 41 && c[1] == 80));
    }

    @Test void passableHoldsStreetsAndGatePassage() {
        var p = TownRoadsRule.passable(List.of(new int[]{40, 81, 0, -1, 1, 66}), new int[]{10, 10, 11, 10}, true);
        assertTrue(p.contains(TownRoadsRule.key(10, 10)));
        assertTrue(p.contains(TownRoadsRule.key(41, 80)));
        assertFalse(p.contains(TownRoadsRule.key(12, 10)));
    }
}
