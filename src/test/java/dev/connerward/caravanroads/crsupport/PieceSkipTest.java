package dev.connerward.caravanroads.crsupport;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PieceSkipTest {
    private static int[] box(int x0, int z0, int x1, int z1) { return new int[]{x0, 60, z0, x1, 70, z1}; }
    private static RoadCorridor.Seg seg(double x0, double z0, double x1, double z1) { return new RoadCorridor.Seg(x0, z0, x1, z1, 2); }

    @Test void corridorHitsBoxItCrosses() {
        assertTrue(RoadCorridor.hits(box(10, 10, 20, 20), List.of(seg(0, 15, 40, 15)), 0));
        assertTrue(RoadCorridor.hits(box(10, 10, 20, 20), List.of(seg(15, 0, 15, 40)), 0));
    }

    @Test void corridorHitsOnlyWithinHalfWidthPlusMargin() {
        int[] b = box(10, 10, 20, 20);                  // occupies [10, 21] x [10, 21]
        List<RoadCorridor.Seg> far = List.of(seg(0, 26, 40, 26));      // 5 blocks north of the box edge z = 21
        assertFalse(RoadCorridor.hits(b, far, 2));      // half 2 + margin 2 = 4 < 5
        assertTrue(RoadCorridor.hits(b, far, 3));       // 2 + 3 = 5
    }

    @Test void segmentEndingInsideBoxHits() {
        assertTrue(RoadCorridor.hits(box(10, 10, 20, 20), List.of(seg(0, 0, 15, 15)), 0));
    }

    @Test void diagonalSegmentMissingTheCornerDoesNotHit() {
        // segment from (0,30) to (30,0): passes (15,15)... shift it so it clears the box corner (21,21) by > 4
        assertFalse(RoadCorridor.hits(box(10, 10, 20, 20), List.of(seg(0, 50, 50, 0)), 0));
        assertTrue(RoadCorridor.hits(box(10, 10, 20, 20), List.of(seg(0, 36, 36, 0)), 0));   // passes (18,18): through the box
    }

    @Test void clipKeepsOnlyNearSegments() {
        double[] x = {0, 10, 20, 500, 510}, z = {0, 0, 0, 0, 0};
        var segs = RoadCorridor.clip(x, z, new float[]{2, 2, 2, 2, 2}, 5, -5, 30, 5, 3);
        assertEquals(3, segs.size());   // 500 -> 510 is far
    }

    @Test void housesInTheCorridorAreSkippedStreetStays() {
        // street along z = 30..33 from x = 0..60; houses north (z 20..29) at x 0..9, 20..29, 40..49; road runs N-S at x = 25
        List<PieceSkip.Piece> ps = List.of(
                new PieceSkip.Piece(box(0, 30, 60, 33), true),
                new PieceSkip.Piece(box(0, 20, 9, 29), false),
                new PieceSkip.Piece(box(20, 20, 29, 29), false),
                new PieceSkip.Piece(box(40, 20, 49, 29), false),
                new PieceSkip.Piece(box(20, 34, 29, 43), false));
        boolean[] d = PieceSkip.drop(ps, List.of(seg(25, 0, 25, 80)), 2, 0.9);
        assertArrayEquals(new boolean[]{false, false, true, false, true}, d);
    }

    @Test void childOfASkippedHouseIsPrunedButAnUnconnectedPieceStays() {
        List<PieceSkip.Piece> ps = List.of(
                new PieceSkip.Piece(box(0, 30, 60, 33), true),
                new PieceSkip.Piece(box(20, 20, 29, 29), false),    // on the road
                new PieceSkip.Piece(box(20, 10, 29, 19), false),    // its child, touches only it
                new PieceSkip.Piece(box(100, 100, 109, 109), false));  // never connected: stays
        boolean[] d = PieceSkip.drop(ps, List.of(seg(25, 15, 25, 25)), 0, 0.9);
        assertArrayEquals(new boolean[]{false, true, true, false}, d);
    }

    @Test void lossCapFallsBackToKeepingEverything() {
        List<PieceSkip.Piece> ps = List.of(
                new PieceSkip.Piece(box(0, 0, 9, 9), false), new PieceSkip.Piece(box(10, 0, 19, 9), false), new PieceSkip.Piece(box(20, 0, 29, 9), false));
        boolean[] d = PieceSkip.drop(ps, List.of(seg(0, 5, 30, 5)), 0, 0.5);
        assertEquals(0, PieceSkip.count(d));
        assertEquals(3, PieceSkip.count(PieceSkip.drop(ps, List.of(seg(0, 5, 30, 5)), 0, 1.0)));
    }

    @Test void noCorridorNoDrop() {
        assertEquals(0, PieceSkip.count(PieceSkip.drop(List.of(new PieceSkip.Piece(box(0, 0, 9, 9), false)), List.of(), 2, 0.5)));
    }

    @Test void roadOnAStreetPieceIsAJoinNotASkip() {
        List<PieceSkip.Piece> ps = List.of(new PieceSkip.Piece(box(0, 30, 60, 33), true), new PieceSkip.Piece(box(20, 20, 29, 29), false));
        boolean[] d = PieceSkip.drop(ps, List.of(seg(50, 20, 50, 60)), 2, 0.9);    // crosses the street only
        assertEquals(0, PieceSkip.count(d));
    }

    @Test void movableHouseInTheCorridorMovesAcrossTheRoadNotDropped() {
        // street along z = 30..33; house north at x 20..29 z 20..29; road N-S at x = 31 clips the house's east side
        List<PieceSkip.Piece> ps = List.of(
                new PieceSkip.Piece(box(0, 30, 60, 33), true, false),
                new PieceSkip.Piece(box(20, 20, 29, 29), false, true));
        PieceSkip.Plan p = PieceSkip.plan(ps, List.of(seg(31, 0, 31, 29)), 2, 0.25, 10);
        assertEquals(0, p.dropped());
        assertNotNull(p.shift()[1]);
        assertTrue(p.shift()[1][0] < 0, "moved west, away from the road");
        assertFalse(RoadCorridor.hits(PieceSkip.moved(ps.get(1).box(), p.shift()[1][0], p.shift()[1][1]), List.of(seg(31, 0, 31, 29)), 2));
    }

    @Test void movedHouseNeverLandsOnANeighbour() {
        // neighbour right next to the west: the house cannot move west, so it moves along the road or is dropped, never overlapping
        List<PieceSkip.Piece> ps = List.of(
                new PieceSkip.Piece(box(20, 20, 29, 29), false, true),
                new PieceSkip.Piece(box(8, 20, 18, 29), false, true));
        PieceSkip.Plan p = PieceSkip.plan(ps, List.of(seg(31, 0, 31, 60)), 2, 1.0, 10);
        if (p.shift()[0] != null) assertFalse(PieceSkip.touches(PieceSkip.moved(ps.get(0).box(), p.shift()[0][0], p.shift()[0][1]), ps.get(1).box()));
        else assertTrue(p.drop()[0]);
    }

    @Test void fixedPiecesAreDroppedNotMoved() {
        List<PieceSkip.Piece> ps = List.of(new PieceSkip.Piece(box(20, 20, 29, 29), false, false), new PieceSkip.Piece(box(100, 100, 140, 140), false, false));
        PieceSkip.Plan p = PieceSkip.plan(ps, List.of(seg(31, 0, 31, 60)), 2, 0.9, 10);
        assertTrue(p.drop()[0]);
        assertEquals(0, p.moved());
    }

    @Test void lossCapCountsAreaNotPieces() {
        // one big piece of three is hit: 1/3 of the pieces but most of the area -> nothing changes at cap 0.25
        List<PieceSkip.Piece> ps = List.of(
                new PieceSkip.Piece(box(0, 0, 39, 39), false), new PieceSkip.Piece(box(100, 0, 104, 4), false), new PieceSkip.Piece(box(200, 0, 204, 4), false));
        assertFalse(PieceSkip.plan(ps, List.of(seg(20, -10, 20, 50)), 0, 0.25, 0).changes());
        assertTrue(PieceSkip.plan(ps, List.of(seg(20, -10, 20, 50)), 0, 1.0, 0).changes());
    }
}
