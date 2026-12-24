package dev.connerward.caravanroads.crsupport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * Country Roads' plan scheduler can deadlock or blow the stack (gen12, 2026-12-19: Chunky stalled for 8 h at 6475 chunks, 4903
 * StackOverflowError). Root cause and fix: docs/INCIDENTS.md "gen12 chunk generation stall".
 *
 * <p>{@code RoadNetwork.planRaw(e)} walks {@code trunkDeps(e)} recursively BEFORE it registers e's future. A non-primary edge
 * (anyLength) depends on every edge of {@code primaryInRegion}, and that list is cached apart from {@code isPrimary}'s own cache while the
 * village oracle changes under both (the real check drops villages). Two edges that are in the region list but not primary then depend
 * on each other: one thread recurses until the stack ends, two threads each register half the cycle and then wait on each other with
 * nothing queued. The future never completes and every {@code plansNear} join waits for ever.
 *
 * <p>Pure helpers, no Country Roads types, so they are unit-testable.
 */
public final class PlanSafe {
    private PlanSafe() {}

    /**
     * Keep only dependencies that cannot close a cycle: a dependency must itself be primary, and a primary edge may depend only on a
     * strictly shorter one. Primary edges then form a DAG by the strict length order, and a non-primary edge is never anyone's
     * dependency, so the dependency graph is acyclic whatever the caches hold. Where the caches agree this removes nothing.
     */
    public static <E> List<E> acyclic(E e, List<E> deps, Predicate<E> isPrimary, BiPredicate<E, E> shorter) {
        boolean eIsPrimary = isPrimary.test(e);
        List<E> out = new ArrayList<>(deps.size());
        for (E d : deps) {
            if (!isPrimary.test(d)) continue;
            if (eIsPrimary && !shorter.test(d, e)) continue;
            out.add(d);
        }
        return out.size() == deps.size() ? deps : out;
    }

    /** Plans that timed out: not done and not completed by us. A later caller does not wait again; if the plan does finish, it is used (and Country Roads' retrofit paints the chunks that went without). */
    private static final Set<CompletableFuture<?>> SUSPECT = Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));

    /**
     * Wait at most {@code millis} for a plan. On timeout, or if it failed, the plan is "no road here" (null) for this caller. The future itself is left
     * alone: a plan that is only slow (a cold first-region scan can take 40 min) still completes and is used by the retrofit paint. A suspect future is not waited on twice.
     */
    public static <T> T await(CompletableFuture<T> f, long millis) {
        return await(f, millis, null);
    }

    public static <T> T await(CompletableFuture<T> f, long millis, Runnable onTimeout) {
        if (!f.isDone() && SUSPECT.contains(f)) return null;
        try {
            return f.get(millis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException t) {
            SUSPECT.add(f);
            if (onTimeout != null) onTimeout.run();
            return null;
        } catch (ExecutionException | RuntimeException x) {
            return null;
        } catch (InterruptedException i) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    public static final long WAIT_MS = Long.getLong("caravanroads.planWaitMs", 600_000L);
}
