package dev.connerward.caravanroads.crsupport;

import dev.connerward.caravanroads.CaravanConfig;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Region pre-warm. Country Roads plans a whole 512-block region inside {@code regionPrimary.computeIfAbsent} (an ~11x11 km
 * village scan); every worker that needs that region blocks on the bin lock until it is done. When a chunk is asked about
 * near the edge of its region, the neighbouring regions on that side are computed ahead on our own bounded daemon pool
 * (one thread by default), so the first worker that crosses the border rarely waits. Pure additive: only calls the stock
 * {@code edgesInRegion}, whose result is cached; flag {@code prewarmRegions}.
 */
public final class RegionWarm {
    private RegionWarm() {}

    private static final Logger LOG = LoggerFactory.getLogger("caravanroads/regionwarm");
    private static final Set<Object> SEEN = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Boolean> WARMING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static volatile ThreadPoolExecutor pool;
    private static volatile int poolSize;

    private static ThreadPoolExecutor pool(int n) {
        ThreadPoolExecutor p = pool;
        if (p == null || poolSize != n) {
            synchronized (RegionWarm.class) {
                p = pool;
                if (p == null || poolSize != n) {
                    p = new ThreadPoolExecutor(n, n, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(64), r -> {
                        Thread t = new Thread(r, "caravanroads-prewarm");
                        t.setDaemon(true);
                        t.setPriority(Thread.MIN_PRIORITY);
                        return t;
                    }, new ThreadPoolExecutor.DiscardPolicy());
                    p.allowCoreThreadTimeOut(true);
                    pool = p;
                    poolSize = n;
                }
            }
        }
        return p;
    }

    /** Hook from RoadNetwork.pendingNear: a chunk was asked about; warm neighbouring regions near its border. */
    public static void touch(RoadNetwork n, int cx, int cz) {
        CaravanConfig c = CaravanConfig.get();
        if (!c.prewarmRegions || WARMING.get() || Thread.currentThread().getName().startsWith("caravanroads-prewarm")) return;
        for (int[] r : RegionBorder.neighbours(cx, cz, Math.max(1, c.prewarmEdgeChunks))) {
            Object key = List.of(System.identityHashCode(n), r[0], r[1]);
            if (!SEEN.add(key)) continue;
            int rx = r[0], rz = r[1];
            pool(Math.max(1, c.prewarmThreads)).execute(() -> {
                WARMING.set(Boolean.TRUE);
                try {
                    n.edgesInRegion(rx, rz);
                } catch (Throwable t) {
                    SEEN.remove(key);
                    LOG.debug("prewarm region {},{} failed: {}", rx, rz, t.toString());
                } finally {
                    WARMING.set(Boolean.FALSE);
                }
            });
        }
    }

    public static void clear() { SEEN.clear(); }
}
