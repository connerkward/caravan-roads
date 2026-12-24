package dev.connerward.caravanroads.crsupport;

import static dev.connerward.caravanroads.crsupport.WagonBox.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class WagonBoxTest {
    /** column with cats from y=0 up */
    private static java.util.function.IntUnaryOperator col(int... c) {
        return y -> y < 0 ? SOLID : (y < c.length ? c[y] : AIR);
    }

    @Test void groundSkipsCanopyAndTrunk() {
        var c = col(SOLID, SOLID, LOG, LOG, LEAF, LEAF, AIR);
        assertEquals(1, ground(c, 10, 0));
    }

    @Test void noGroundWithinReach() {
        assertEquals(Integer.MIN_VALUE, ground(y -> AIR, 100, 0));
        assertEquals(Integer.MIN_VALUE, ground(y -> y > 20 ? AIR : SOLID, 100, 0));
    }

    @Test void leavesAndLogsInBox() {
        var c = col(SOLID, LEAF, LOG, KEEP_LEAF, LEAF);   // ground 0: h1 leaf, h2 log, h3 persistent leaf, h4 outside
        int h = hits(c, 0);
        assertEquals(1, leafBits(h));
        assertTrue(hasLog(h));
        assertEquals(2, firstLog(h));
    }

    @Test void clearBoxIsZero() {
        assertEquals(0, hits(col(SOLID, AIR, AIR, AIR, LOG, LEAF), 0));
        assertEquals(0, firstLog(0));
    }

    @Test void besideTheRoadTheBankIsSkipped() {
        var c = col(SOLID, LEAF, AIR, LEAF);
        assertEquals(5, leafBits(hits(c, 0)));
        assertEquals(4, leafBits(hits(c, 0, 2)));
    }

    @Test void nearRoadDistance() {
        java.util.function.BiPredicate<Integer, Integer> r = (x, z) -> x == 5 && z == 5;
        assertEquals(0, nearRoad(r, 5, 5, 2));
        assertEquals(1, nearRoad(r, 6, 4, 2));
        assertEquals(2, nearRoad(r, 3, 6, 2));
        assertEquals(-1, nearRoad(r, 8, 5, 2));
    }

    @Test void aLogWallIsNoTree() {
        assertTrue(WagonBox.isTree(7, 40, false));
        assertFalse(WagonBox.isTree(300, 0, false), "a palisade");
        assertFalse(WagonBox.isTree(900, 200, false), "a palisade with a forest leaning on it");
        assertTrue(WagonBox.isTree(700, 900, false), "a dense forest");
        assertTrue(WagonBox.isTree(5, 3, true), "a trunk that lost its crown");
        assertFalse(WagonBox.isTree(5, 0, true), "a post");
    }
}
