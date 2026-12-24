package dev.connerward.caravanroads.crsupport;

import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/** gen12 stall: two edges in the region list that the primary cache calls non-primary depended on each other (docs/INCIDENTS.md). */
class PlanSafeTest {
    // edge id = its length; the shorter edge has the smaller id
    private static final BiPredicate<Integer, Integer> SHORTER = (p, q) -> p < q;

    /** Country Roads' planRaw recursion: deps first, registered after. Returns max depth, or -1 on stack overflow (the real SOE). */
    private static int walk(int e, Map<Integer, List<Integer>> deps, Set<Integer> registered, int depth) {
        if (depth > 500) return -1;
        if (registered.contains(e)) return depth;
        int max = depth;
        for (int d : deps.getOrDefault(e, List.of())) {
            int r = walk(d, deps, registered, depth + 1);
            if (r < 0) return -1;
            max = Math.max(max, r);
        }
        registered.add(e);
        return max;
    }

    @Test
    void unfilteredStaleCachesRecurseForEver() {
        // 5 and 7 are both listed for the region but isPrimary says false: anyLength makes each depend on the other.
        Map<Integer, List<Integer>> deps = Map.of(5, List.of(7), 7, List.of(5));
        assertEquals(-1, walk(5, deps, new HashSet<>(), 0));
    }

    @Test
    void filteredDepsAreAcyclicWhateverTheCachesHold() {
        Predicate<Integer> primary = x -> x == 2 || x == 9;   // 5 and 7 are not primary
        Map<Integer, List<Integer>> raw = new HashMap<>();
        for (int e : new int[]{2, 5, 7, 9}) {
            List<Integer> all = new ArrayList<>(List.of(2, 5, 7, 9));
            all.remove((Integer) e);
            raw.put(e, PlanSafe.acyclic(e, all, primary, SHORTER));
        }
        assertEquals(List.of(2, 9), raw.get(5));    // non-primary: any primary, any length
        assertEquals(List.of(2, 9), raw.get(7));
        assertEquals(List.of(), raw.get(2));        // primary: only shorter primaries
        assertEquals(List.of(2), raw.get(9));
        for (int e : raw.keySet()) assertTrue(walk(e, raw, new HashSet<>(), 0) >= 0, "terminates from " + e);
    }

    @Test
    void consistentCachesLoseNothing() {
        List<Integer> deps = List.of(1, 2, 3);
        assertSame(deps, PlanSafe.acyclic(9, deps, x -> true, SHORTER));
    }

    @Test
    void neverCompletingPlanIsNoRoadNotAHang() {
        CompletableFuture<String> poisoned = new CompletableFuture<>();
        boolean[] told = {false};
        long t0 = System.nanoTime();
        assertNull(PlanSafe.await(poisoned, 150, () -> told[0] = true));
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 5_000);
        assertTrue(told[0]);
        assertFalse(poisoned.isDone());                      // left alone: a slow plan may still finish
        long t1 = System.nanoTime();
        assertNull(PlanSafe.await(poisoned, 60_000));         // suspect: returns at once, no second wait
        assertTrue((System.nanoTime() - t1) / 1_000_000 < 1_000);
        poisoned.complete("late");
        assertEquals("late", PlanSafe.await(poisoned, 10));  // a plan that does finish is used
    }

    @Test
    void failedOrFinishedPlansPassThrough() {
        assertEquals("p", PlanSafe.await(CompletableFuture.completedFuture("p"), 10));
        assertNull(PlanSafe.await(CompletableFuture.failedFuture(new StackOverflowError()), 10));
    }
}
