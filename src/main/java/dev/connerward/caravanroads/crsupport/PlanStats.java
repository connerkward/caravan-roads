package dev.connerward.caravanroads.crsupport;

import dev.connerward.caravanroads.CaravanConfig;
import io.github.profetgit.countryroads.plan.EdgePlan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Planner work counters ({@code plannerStats}). Read-only: nothing here changes what Country Roads plans. */
public final class PlanStats {
    private PlanStats() {}

    private static final Logger LOG = LoggerFactory.getLogger("caravanroads/plan-stats");
    public static final AtomicLong SAMPLES = new AtomicLong(), SPARSE = new AtomicLong(), HITS = new AtomicLong(),
            COMPUTE_N = new AtomicLong(), COMPUTE_NS = new AtomicLong(), FILL_N = new AtomicLong(), FILL_NS = new AtomicLong(),
            ROUTES = new AtomicLong(), ROUTE_NS = new AtomicLong(), EXPANSIONS = new AtomicLong(), EDGES = new AtomicLong(),
            EDGES_NONE = new AtomicLong(), VERIFY_COLUMNS = new AtomicLong(), VERIFY_BAD = new AtomicLong();
    public static final ThreadLocal<long[]> T = ThreadLocal.withInitial(() -> new long[3]);
    /** chunk -> 256-bit set of the columns asked for by non-sparse samples (what a fill would have to serve). */
    private static final java.util.concurrent.ConcurrentHashMap<Long, long[]> TOUCH = new java.util.concurrent.ConcurrentHashMap<>();
    public static final java.util.Set<Long> FILLED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean STARTED = new AtomicBoolean();
    private static final long T0 = System.nanoTime();
    private static volatile Object sampler;

    public static boolean on() {
        if (!CaravanConfig.get().plannerStats) return false;
        if (STARTED.compareAndSet(false, true)) {
            Thread t = new Thread(PlanStats::loop, "caravanroads-plan-stats");
            t.setDaemon(true);
            t.start();
        }
        return true;
    }

    public static void touch(int x, int z) {
        long[] b = TOUCH.computeIfAbsent((long) (x >> 4) << 32 ^ (long) (z >> 4) & 0xFFFFFFFFL, k -> new long[4]);
        int i = (z & 15) << 4 | x & 15;
        synchronized (b) { b[i >> 6] |= 1L << (i & 63); }
    }

    private static String histogram() {
        int[] edges = {1, 2, 4, 7, 11, 16, 32, 64, 128, 257};
        int[][] n = new int[2][edges.length];
        for (java.util.Map.Entry<Long, long[]> e : TOUCH.entrySet()) {
            int m = 0;
            synchronized (e.getValue()) { for (long w : e.getValue()) m += Long.bitCount(w); }
            int k = 0;
            while (m >= edges[k] && k < edges.length - 1) k++;
            n[FILLED.contains(e.getKey()) ? 1 : 0][Math.max(0, k - 1)]++;
        }
        StringBuilder sb = new StringBuilder("touched-columns per chunk [filled/not]:");
        for (int i = 0; i < edges.length - 1; i++) sb.append(' ').append(edges[i]).append('-').append(edges[i + 1] - 1).append('=').append(n[1][i]).append('/').append(n[0][i]);
        return sb.toString();
    }

    public static void watch(Object terrainSampler) {
        sampler = terrainSampler;
    }

    private static long crCpuMs() {
        ThreadMXBean mx = ManagementFactory.getThreadMXBean();
        long ns = 0;
        for (ThreadInfo ti : mx.getThreadInfo(mx.getAllThreadIds())) {
            if (ti == null) continue;
            String n = ti.getThreadName();
            if (n.startsWith("CountryRoads-") || n.startsWith("Caravan-backfill") || n.startsWith("caravanroads-prewarm")) {
                long c = mx.getThreadCpuTime(ti.getThreadId());
                if (c > 0) ns += c;
            }
        }
        return ns / 1_000_000L;
    }

    private static void loop() {
        while (true) {
            try {
                Thread.sleep(30_000L);
                LOG.info(histogram());
                LOG.info("[crplan-stats] t={}s edges={} (none {}) routes={} routeMs={} expansions={} samples={} sparse={} cacheHits={} computeN={} computeMs={} fillN={} fillMs={} crCpuMs={} verified={} mismatches={}",
                        (System.nanoTime() - T0) / 1_000_000_000L, EDGES.get(), EDGES_NONE.get(), ROUTES.get(), ROUTE_NS.get() / 1_000_000L,
                        EXPANSIONS.get(), SAMPLES.get(), SPARSE.get(), HITS.get(), COMPUTE_N.get(), COMPUTE_NS.get() / 1_000_000L,
                        FILL_N.get(), FILL_NS.get() / 1_000_000L, crCpuMs(), VERIFY_COLUMNS.get(), VERIFY_BAD.get());
            } catch (InterruptedException e) {
                return;
            } catch (Throwable ignored) {
            }
        }
    }

    /** One line per planned edge: end points, point count, and a hash of the route geometry (order independent across edges). */
    public static void edge(int ax, int az, int bx, int bz, EdgePlan p) {
        EDGES.incrementAndGet();
        if (p == null) {
            EDGES_NONE.incrementAndGet();
            LOG.info("CR-EDGEHASH {},{} -> {},{} NONE", ax, az, bx, bz);
            return;
        }
        long h = 1125899906842597L;
        for (int i = 0; i < p.x.length; i++) {
            h = 31 * h + Double.doubleToLongBits(p.x[i]);
            h = 31 * h + Double.doubleToLongBits(p.z[i]);
            h = 31 * h + Float.floatToIntBits(p.y[i]);
            h = 31 * h + Float.floatToIntBits(p.hw[i]);
            h = 31 * h + p.kind[i];
        }
        LOG.info("CR-EDGEHASH {},{} -> {},{} n={} h={}", ax, az, bx, bz, p.x.length, Long.toHexString(h));
    }
}
