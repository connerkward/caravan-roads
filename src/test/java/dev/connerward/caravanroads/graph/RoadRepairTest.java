package dev.connerward.caravanroads.graph;

import static org.junit.jupiter.api.Assertions.*;

import dev.connerward.caravanroads.api.Traversal.Reason;
import dev.connerward.caravanroads.graph.RoadRepair.Mat;
import dev.connerward.caravanroads.graph.TraversalWalker.Cell;
import dev.connerward.caravanroads.graph.TraversalWalker.Pt;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Repair on a mutable block grid: break a road, repair it pass by pass the way the checker does, walk it again. */
class RoadRepairTest {
    static final int N = 40;

    /** a straight road along x (z -1..1 are the road width); terrain top ground[x] (solid below), water up to wl[x] when above the ground */
    static final class Grid implements TraversalWalker.World, RoadRepair.Ground {
        final int[] ground = new int[N], water = new int[N];
        final Map<Long, Mat> over = new HashMap<>();
        Grid(int y) { java.util.Arrays.fill(ground, y); java.util.Arrays.fill(water, Integer.MIN_VALUE); }
        static long k(int x, int y, int z) { return ((long) x << 40) ^ ((long) (y + 512) << 20) ^ (z + 8); }
        @Override public Mat mat(int x, int y, int z) {
            Mat o = over.get(k(x, y, z));
            if (o != null) return o;
            if (x < 0 || x >= N) return Mat.OPEN;
            if (y < ground[x]) return Mat.NATURAL;
            if (y <= water[x]) return Mat.WATER;
            return Mat.OPEN;
        }
        @Override public TraversalWalker.Column column(int x, int z) {
            if (x < 0 || x >= N || z != 0) return null;
            return y -> switch (mat(x, y, z)) {
                case NATURAL, BUILT, TREE -> Cell.SOLID;
                case WATER -> Cell.LIQUID;
                case OPEN -> Cell.AIR;
            };
        }
        void apply(List<RoadRepair.Edit> edits) {
            for (var e : edits) over.put(k(e.x(), e.y(), e.z()), e.op() == RoadRepair.Op.AIR ? Mat.OPEN : Mat.NATURAL);
        }
    }

    static List<Pt> road(int y) { List<Pt> p = new ArrayList<>(); for (int x = 0; x < N; x++) p.add(new Pt(x, y, 0)); return p; }

    static TraversalWalker.Verdict walk(Grid g, int y) {
        var w = new TraversalWalker(road(y), List.of(new Pt(0, y, 0)), List.of(new Pt(N - 1, y, 0)), 10);
        var o = w.advance(g, Long.MAX_VALUE);
        assertEquals(TraversalWalker.Outcome.Kind.DONE, o.kind());
        return o.result();
    }

    /** the checker's loop: walk, repair the first failure, walk again, until it passes or a repair is impossible */
    static int mend(Grid g, int y, int maxPasses) {
        int passes = 0;
        while (passes < maxPasses) {
            var v = walk(g, y);
            if (v.ok()) return passes;
            var r = RoadRepair.repair(v, road(y), g, g);
            if (!r.repaired()) return -1;
            g.apply(r.edits());
            passes++;
        }
        return -2;
    }

    @Test void riverAcrossTheRoadGetsADeckAndTheWalkerPasses() {
        Grid g = new Grid(64);
        for (int x = 15; x <= 24; x++) { g.ground[x] = 58; g.water[x] = 63; }     // a 10 wide river, 5 deep
        var before = walk(g, 65);
        assertFalse(before.ok(), "red: the unrepaired road is broken");
        assertEquals(Reason.GAP, before.reason());
        assertEquals(1, mend(g, 65, 5), "one pass lays the whole deck");
        assertTrue(walk(g, 65).ok());
        for (int x = 15; x <= 24; x++) for (int z = -1; z <= 1; z++) assertEquals(Mat.NATURAL, g.mat(x, 64, z), "deck block under the road at " + x + "," + z);   // the deck is written across the seam columns 15..24 in one pass
    }

    /** MM-D616: a deck run that crosses a chunk that is not loaded yet is a wait, not a verdict: the checker asks for the chunk and tries again */
    @Test void aRunOverAnUnloadedChunkWaitsAndThenBridges() {
        Grid g = new Grid(64);
        for (int x = 15; x <= 24; x++) { g.ground[x] = 58; g.water[x] = 63; }
        var broken = walk(g, 65);
        TraversalWalker.World noChunk = (x, z) -> (x >= 18 && x <= 21) ? null : g.column(x, z);     // the middle of the river is in an unloaded chunk
        var r = RoadRepair.repair(broken, road(65), noChunk, g);
        assertFalse(r.repaired());
        assertTrue(r.waiting(), "red: it used to be a final 'not repairable'");
        var again = RoadRepair.repair(broken, road(65), g, g);                                      // the chunks have come in
        assertTrue(again.repaired(), again.what());
        assertFalse(again.waiting());
    }

    /** gen11 -998,958: a half-built bridge has posts and rails on the side columns; the repair decks the middle and leaves them alone */
    @Test void railsAndPostsOnTheSideOfTheDeckDoNotBlockTheRepair() {
        Grid g = new Grid(64);
        for (int x = 15; x <= 24; x++) { g.ground[x] = 58; g.water[x] = 63; }
        for (int x = 15; x <= 24; x++) { g.over.put(Grid.k(x, 66, 1), Mat.BUILT); g.over.put(Grid.k(x, 64, -1), Mat.TREE); }   // a rail over z=+1 and a log post at deck height (y 64) on z=-1
        var r = RoadRepair.repair(walk(g, 65), road(65), g, g);
        assertTrue(r.repaired(), r.what());
        for (var e : r.edits()) assertEquals(0, e.z(), "only the middle column is written: " + e);
    }

    @Test void aRoadThatDropsIntoALakeIsBridgedToTheFarShoreNotGradedDownTheBed() {
        Grid g = new Grid(64);
        for (int x = 15; x <= 24; x++) { g.ground[x] = 61; g.water[x] = 63; }     // a lake 3 deep: the bed is 4 below the road, a STEP drop with water over it
        var before = walk(g, 65);
        assertFalse(before.ok(), "red: the unrepaired road drops into the lake");
        assertEquals(Reason.STEP, before.reason());
        var r = RoadRepair.repair(before, road(65), g, g);
        assertTrue(r.repaired(), r.what());
        assertTrue(r.what().startsWith("deck over"), r.what());
        assertEquals(1, mend(g, 65, 5), "one pass lays the whole deck");
        assertTrue(walk(g, 65).ok());
        for (int x = 15; x <= 24; x++) assertEquals(Mat.NATURAL, g.mat(x, 64, 0), "deck at road height over the lake at " + x);
    }

    @Test void aDropOnDryLandIsStillRegraded() {
        Grid g = new Grid(64);
        for (int x = 20; x < N; x++) g.ground[x] = 61;
        var r = RoadRepair.repair(walk(g, 65), road(65), g, g);
        assertTrue(r.repaired(), r.what());
        assertTrue(r.what().startsWith("fill") || r.what().startsWith("cut"), r.what());
    }

    @Test void aGapOverLandIsNotBridged() {
        Grid g = new Grid(64);
        for (int x = 15; x <= 24; x++) g.ground[x] = 40;                         // a dry ravine
        var r = RoadRepair.repair(walk(g, 65), road(65), g, g);
        assertFalse(r.repaired(), r.what());
        assertFalse(r.waiting(), "a verdict, not a wait");
    }

    @Test void aStepIsRegradedIntoARamp() {
        Grid g = new Grid(64);
        for (int x = 20; x < N; x++) g.ground[x] = 67;                           // a 3 block rise at x = 20
        assertFalse(walk(g, 65).ok());
        int p = mend(g, 65, 10);
        assertTrue(p > 0, "passes: " + p);
        assertTrue(walk(g, 65).ok());
    }

    @Test void treesOverTheRoadAreCleared() {
        Grid g = new Grid(64);
        for (int y = 65; y <= 70; y++) for (int z = -1; z <= 1; z++) g.over.put(Grid.k(20, y, z), Mat.TREE);
        var v = walk(g, 65);
        assertFalse(v.ok());
        assertEquals(1, mend(g, 65, 5));
    }

    @Test void aBuildingIsNeverRemoved() {
        Grid g = new Grid(64);
        for (int y = 65; y <= 70; y++) for (int z = -1; z <= 1; z++) g.over.put(Grid.k(20, y, z), Mat.BUILT);
        assertEquals(-1, mend(g, 65, 5), "no repair: the edge stays broken");
        assertTrue(g.over.get(Grid.k(20, 66, 0)) == Mat.BUILT);
    }
}
