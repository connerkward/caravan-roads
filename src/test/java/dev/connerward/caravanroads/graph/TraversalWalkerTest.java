package dev.connerward.caravanroads.graph;

import static org.junit.jupiter.api.Assertions.*;

import dev.connerward.caravanroads.graph.TraversalWalker.Cell;
import dev.connerward.caravanroads.graph.TraversalWalker.Pt;
import dev.connerward.caravanroads.api.Traversal.Reason;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The walkability rules, against hand-built columns along a straight road (z = 0, x = 0..n-1). */
class TraversalWalkerTest {

    /** One column: feet height of the floor (null = nothing there), whether the floor is a slab/stair, and an optional ceiling cell. */
    private record Col(Integer floor, boolean step, Integer ceilingAt) {
        static Col flat(int y) { return new Col(y, false, null); }
        static Col slab(int y) { return new Col(y, true, null); }
        static Col hole() { return new Col(null, false, null); }
        static Col roofed(int y, int ceilY) { return new Col(y, false, ceilY); }
    }

    private static TraversalWalker.World world(List<Col> cols) { return world(cols, Set.of()); }

    private static TraversalWalker.World world(List<Col> cols, Set<Integer> unavailable) {
        return (x, z) -> {
            if (z != 0 || x < 0 || x >= cols.size() || unavailable.contains(x)) return null;
            Col c = cols.get(x);
            return y -> {
                if (c.ceilingAt != null && y == c.ceilingAt) return Cell.SOLID;
                if (c.floor == null) return Cell.AIR;
                if (y == c.floor - 1) return c.step ? Cell.STEP : Cell.SOLID;
                if (y < c.floor - 1) return Cell.SOLID;
                return Cell.AIR;
            };
        };
    }

    private static List<Col> repeat(int n, int y) {
        List<Col> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(Col.flat(y));
        return out;
    }

    private static TraversalWalker.Verdict finish(TraversalWalker w, TraversalWalker.World world) {
        TraversalWalker.Outcome o = w.advance(world, Long.MAX_VALUE);
        assertEquals(TraversalWalker.Outcome.Kind.DONE, o.kind());
        return o.result();
    }

    /** Walk with node B exactly at the last column. */
    private static TraversalWalker.Verdict walkTight(List<Col> cols) {
        List<Pt> poly = new ArrayList<>();
        for (int x = 0; x < cols.size(); x++) poly.add(new Pt(x, 64, 0));
        return finish(new TraversalWalker(poly, List.of(new Pt(0, 64, 0)), List.of(new Pt(cols.size() - 1, 64, 0)), 10), world(cols));
    }

    @Test void flatRoadIsWalkable() {
        TraversalWalker.Verdict t = walkTight(repeat(30, 64));
        assertTrue(t.ok(), t.toString());
    }

    @Test void gapOfTwoColumnsCanBeJumped() {
        List<Col> c = repeat(30, 64);
        c.set(10, Col.hole()); c.set(11, Col.hole());
        assertTrue(walkTight(c).ok());
    }

    @Test void gapOfThreeColumnsBreaksTheRoadAtItsFirstColumn() {
        List<Col> c = repeat(30, 64);
        c.set(10, Col.hole()); c.set(11, Col.hole()); c.set(12, Col.hole());
        TraversalWalker.Verdict t = walkTight(c);
        assertFalse(t.ok());
        assertEquals(Reason.GAP, t.reason());
        assertEquals(10, t.at().getX());
    }

    @Test void roadEndingOverAGapIsBroken() {
        List<Col> c = repeat(30, 64);
        c.set(29, Col.hole());
        TraversalWalker.Verdict t = walkTight(c);
        assertEquals(Reason.GAP, t.reason());
        assertEquals(29, t.at().getX());
    }

    @Test void stepUpOfOneBlockIsFine() {
        List<Col> c = repeat(30, 64);
        for (int i = 15; i < 30; i++) c.set(i, Col.flat(65));
        assertTrue(walkTight(c).ok());
    }

    @Test void stepUpOfTwoBlocksWithoutStairsBreaksTheRoad() {
        List<Col> c = repeat(30, 64);
        for (int i = 15; i < 30; i++) c.set(i, Col.flat(66));
        TraversalWalker.Verdict t = walkTight(c);
        assertEquals(Reason.STEP, t.reason());
        assertEquals(15, t.at().getX());
    }

    @Test void dropOfTwoBlocksWithoutStairsBreaksTheRoad() {
        List<Col> c = repeat(30, 64);
        for (int i = 15; i < 30; i++) c.set(i, Col.flat(62));
        assertEquals(Reason.STEP, walkTight(c).reason());
    }

    @Test void slabRunClimbsTwoBlocksGradually() {
        List<Col> c = repeat(30, 64);
        c.set(10, Col.slab(65));      // surface 64.5
        c.set(11, Col.flat(65));      // 65.0
        c.set(12, Col.slab(66));      // 65.5
        for (int i = 13; i < 30; i++) c.set(i, Col.flat(66));
        TraversalWalker.Verdict t = walkTight(c);
        assertTrue(t.ok(), t.toString());
    }

    @Test void roadThroughABuildingHasNoHeadroom() {
        List<Col> c = repeat(30, 64);
        for (int i = 12; i < 18; i++) c.set(i, Col.roofed(64, 65));   // ceiling one block above the feet cell
        TraversalWalker.Verdict t = walkTight(c);
        assertEquals(Reason.HEADROOM, t.reason());
        assertEquals(12, t.at().getX());
    }

    @Test void roadIntoAMountainHasNoHeadroom() {
        List<Col> c = repeat(30, 64);
        for (int i = 20; i < 30; i++) c.set(i, Col.flat(75));   // rock face 11 blocks up
        // the floor is far above: neither a step nor a gap, the way is blocked
        TraversalWalker.Verdict t = walkTight(c);
        assertFalse(t.ok());
        assertNotEquals(Reason.GAP, t.reason());
        assertEquals(20, t.at().getX());
    }

    @Test void roadThatStopsShortOfItsNodeIsBroken() {
        List<Col> c = repeat(30, 64);
        List<Pt> poly = new ArrayList<>();
        for (int x = 0; x < 30; x++) poly.add(new Pt(x, 64, 0));
        // node B is 200 blocks beyond the last polyline point; tolerance 10
        TraversalWalker.Verdict t = finish(new TraversalWalker(poly, List.of(new Pt(0, 64, 0)), List.of(new Pt(229, 64, 0)), 10), world(c));
        assertEquals(Reason.SHORT_END, t.reason());
        assertEquals(29, t.at().getX());
    }

    @Test void endsMatchEitherWayRound() {
        List<Pt> poly = new ArrayList<>();
        for (int x = 0; x < 30; x++) poly.add(new Pt(x, 64, 0));
        // anchors listed in the opposite order to the polyline direction still match
        TraversalWalker.Verdict t = finish(new TraversalWalker(poly, List.of(new Pt(29, 64, 0)), List.of(new Pt(0, 64, 0)), 10), world(repeat(30, 64)));
        assertTrue(t.ok(), t.toString());
    }

    @Test void unavailableColumnPausesTheWalkAndItResumesWhereItStopped() {
        List<Col> c = repeat(30, 64);
        List<Pt> poly = new ArrayList<>();
        for (int x = 0; x < 30; x++) poly.add(new Pt(x, 64, 0));
        TraversalWalker w = new TraversalWalker(poly, List.of(new Pt(0, 64, 0)), List.of(new Pt(29, 64, 0)), 10);
        TraversalWalker.Outcome o = w.advance(world(c, Set.of(17)), Long.MAX_VALUE);
        assertEquals(TraversalWalker.Outcome.Kind.NEED_COLUMN, o.kind());
        assertEquals(17, o.needX());
        assertEquals(17, w.position());
        assertTrue(w.advance(world(c), Long.MAX_VALUE).result().ok());
    }

    @Test void sparsePolylineIsWalkedColumnByColumn() {
        List<Col> c = repeat(30, 64);
        c.set(10, Col.hole()); c.set(11, Col.hole()); c.set(12, Col.hole());   // between two polyline points 8 blocks apart
        List<Pt> poly = List.of(new Pt(0, 64, 0), new Pt(8, 64, 0), new Pt(16, 64, 0), new Pt(29, 64, 0));
        TraversalWalker.Verdict t = finish(new TraversalWalker(poly, List.of(new Pt(0, 64, 0)), List.of(new Pt(29, 64, 0)), 10), world(c));
        assertEquals(Reason.GAP, t.reason());
    }

    @Test void expandVisitsEveryColumnOnceInOrder() {
        List<int[]> cols = TraversalWalker.expand(List.of(new Pt(0, 64, 0), new Pt(3, 64, 3), new Pt(3, 64, 3), new Pt(3, 64, 5)));
        Set<String> seen = new HashSet<>();
        for (int[] c : cols) assertTrue(seen.add(c[0] + "," + c[1]), "repeat " + c[0] + "," + c[1]);
        assertArrayEquals(new int[]{0, 0}, cols.get(0));
        assertArrayEquals(new int[]{3, 5}, cols.get(cols.size() - 1));
        assertEquals(6, cols.size());
    }
}
