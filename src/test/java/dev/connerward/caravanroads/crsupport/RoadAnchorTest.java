// Conner Ward via Opus 5.5 2026
package dev.connerward.caravanroads.crsupport;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RoadAnchorTest {
    private static RoadCorridor.Seg seg(double x0, double z0, double x1, double z1) { return new RoadCorridor.Seg(x0, z0, x1, z1, 2); }
    private static final List<RoadCorridor.Seg> EW = List.of(seg(-200, 0, 200, 0));   // road along x at z = 0, half width 2
    private static final List<RoadCorridor.Seg> NS = List.of(seg(0, -200, 0, 200));   // road along z at x = 0

    @Test void noRoadNoFit() {
        assertNull(RoadAnchor.fit(List.of(), 0, 10, 38, 19, 24, 3));
    }

    @Test void roadFartherThanReachRefuses() {
        assertNull(RoadAnchor.fit(EW, 0, 30, 38, 19, 24, 3));     // centre 30 blocks from the centre line
        assertNotNull(RoadAnchor.fit(EW, 0, 20, 38, 19, 24, 3));
    }

    @Test void longSideRunsAlongTheRoad() {
        RoadAnchor.Fit a = RoadAnchor.fit(EW, 0, 10, 38, 19, 24, 3);
        assertTrue(a.longAlongX());
        assertEquals(38, a.maxX() - a.minX() + 1);
        assertEquals(19, a.maxZ() - a.minZ() + 1);
        RoadAnchor.Fit b = RoadAnchor.fit(NS, 10, 0, 38, 19, 24, 3);
        assertFalse(b.longAlongX());
        assertEquals(19, b.maxX() - b.minX() + 1);
        assertEquals(38, b.maxZ() - b.minZ() + 1);
    }

    @Test void clearsTheRoadByGapAndStaysWithinReach() {
        RoadAnchor.Fit a = RoadAnchor.fit(EW, 0, 10, 38, 19, 24, 3);
        assertTrue(RoadAnchor.clearance(a.box(), EW) >= 3, "box must clear the road edge by the gap");
        assertTrue(a.roadDistance() <= 24);
        assertTrue(a.minZ() > 0, "stays on the side its centre was on");
        // snug: one block closer would break the gap
        int[] closer = {a.minX(), 0, a.minZ() - 1, a.maxX(), 0, a.maxZ() - 1};
        assertTrue(RoadAnchor.clearance(closer, EW) < 3);
    }

    @Test void otherSideWhenCentreIsSouth() {
        RoadAnchor.Fit a = RoadAnchor.fit(EW, 0, -10, 38, 19, 24, 3);
        assertTrue(a.maxZ() < 0);
        assertTrue(RoadAnchor.clearance(a.box(), EW) >= 3);
    }

    @Test void bendThatBlocksOneSideFallsBackOrRefuses() {
        // road along x, then a branch going north at x = 0: the north side near x = 0 is boxed in by the branch
        List<RoadCorridor.Seg> tee = List.of(seg(-200, 0, 200, 0), seg(0, 0, 0, 200));
        RoadAnchor.Fit a = RoadAnchor.fit(tee, 0, 4, 38, 19, 24, 3);
        assertNotNull(a);
        assertTrue(RoadAnchor.clearance(a.box(), tee) >= 3, "never overlaps either road");
        assertTrue(a.maxZ() < 0, "the north side is cut by the branch, so it goes south");
    }

    @Test void diagonalRoadStillClearsAndStaysNear() {
        List<RoadCorridor.Seg> diag = List.of(seg(-200, -200, 200, 200));
        RoadAnchor.Fit a = RoadAnchor.fit(diag, 0, 10, 38, 19, 24, 3);
        if (a != null) {
            assertTrue(RoadAnchor.clearance(a.box(), diag) >= 3);
            assertTrue(a.roadDistance() <= 24);
        }
    }

    @Test void plannedPolylineOfShortSegmentsWorks() {
        // a real plan: points about a block apart along a gentle curve
        List<RoadCorridor.Seg> curve = new java.util.ArrayList<>();
        for (int i = -150; i < 150; i++) curve.add(seg(i, 0.002 * i * i, i + 1, 0.002 * (i + 1) * (i + 1)));
        RoadAnchor.Fit a = RoadAnchor.fit(curve, 0, 12, 38, 19, 24, 3);
        assertNotNull(a);
        assertTrue(a.longAlongX());
        assertTrue(RoadAnchor.clearance(a.box(), curve) >= 3);
        assertTrue(a.roadDistance() <= 24);
    }

    private static double[][] straight(int n) {
        double[] xs = new double[n], zs = new double[n];
        for (int i = 0; i < n; i++) { xs[i] = i; zs[i] = 0; }
        return new double[][]{xs, zs};
    }

    @Test void spotsAreSpacedSkipTheEndsAndSitBesideTheRoad() {
        double[][] r = straight(3000);
        List<RoadAnchor.Spot> s = RoadAnchor.spots(r[0], r[1], 10, 20, 42L, 400, 14);
        assertTrue(s.size() >= 6 && s.size() <= 8, "about one per 400 blocks of 2900: " + s.size());
        for (RoadAnchor.Spot p : s) {
            assertTrue(p.x() >= 10 + RoadAnchor.END_SKIP && p.x() <= 3000 - 20 - RoadAnchor.END_SKIP, "ends left free: " + p.x());
            assertEquals(14, Math.abs(p.z()), "offset to one side");
        }
        for (int i = 1; i < s.size(); i++) assertEquals(400, s.get(i).x() - s.get(i - 1).x(), 2);
    }

    @Test void spotsAreDeterministicAndKeyedByPlace() {
        double[][] r = straight(2000);
        assertEquals(RoadAnchor.spots(r[0], r[1], 0, 0, 7L, 300, 14), RoadAnchor.spots(r[0], r[1], 0, 0, 7L, 300, 14));
        List<RoadAnchor.Spot> s = RoadAnchor.spots(r[0], r[1], 0, 0, 7L, 300, 14);
        assertEquals(s.size(), s.stream().map(RoadAnchor.Spot::key).distinct().count());
    }

    @Test void shortEdgeGetsNoSpot() {
        double[][] r = straight(120);
        assertTrue(RoadAnchor.spots(r[0], r[1], 0, 0, 1L, 50, 14).isEmpty());
    }
}
