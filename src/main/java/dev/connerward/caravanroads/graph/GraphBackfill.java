package dev.connerward.caravanroads.graph;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.crsupport.CrAccess;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phase-1 capture-only recovery pass: for every already-generated MCA region file (a proxy for
 * "this part of the world predates graph capture, or predates the Caravan Fork entirely"),
 * re-run Country Roads' own oracle + primary-edge admission ({@link RoadNetwork#edgesInRegion}
 * + {@link RoadNetwork#isPrimary}) and, for any PRIMARY edge not already in
 * {@link CaravanGraphState}, force a real route via {@link RoadNetwork#demandEdge} and capture it
 * with {@code CaravanHooks.onPlanReady(level, plan, true)} (backfilled=true). Paints nothing,
 * never touches {@code Retrofit}, and is idempotent: ids are deterministic
 * ({@code "cr:" + village-chunk-key}), so re-running only fills gaps.
 *
 * <p><b>Best-effort scope</b> (per the Phase-1 task notes, explicitly sanctioned when a full
 * region re-plan is too complex): only PRIMARY edges are recovered. The rarer fallback/substitute
 * roads (painted instead of a primary edge whose direct route failed) are not re-derived — doing
 * so correctly would require replaying RoadNetwork's full async fallback-resolution chain
 * ({@code fallbackFor}/{@code pickFallback}/{@code tryFallbacks}), which is deterministic but
 * substantially more involved than a capture-only recovery pass warrants here.
 *
 * <p>This also does not pre-filter by "has RoadColumns actually painted" (that would require
 * loading every chunk in every region — expensive). Every region whose {@code .mca} file exists
 * is scanned. Edges recovered here are always persisted as {@code EdgeStatus.PLANNED} (never
 * {@code PAINTED}) regardless of whether the chunks were ever actually painted — honest, since
 * {@code CaravanHooks.onChunkPainted} is the only thing that ever flips an edge to
 * {@code PAINTED}, and it will do so normally the next time any of this edge's chunks is
 * loaded/saved, whether that chunk's roads were painted originally or get painted later.
 */
public final class GraphBackfill {

    private static final Logger LOG = LoggerFactory.getLogger("countryroads/caravan");
    private static final Pattern REGION_FILE = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");

    private GraphBackfill() {}

    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    /**
     * Start the backfill on a background thread and return at once. Routing an edge
     * ({@link CrAccess#demandEdge}) waits on Country Roads' planner and village oracle, which takes
     * seconds per edge; done on the server thread it froze the tick, and at server start on a world
     * with a few dozen region files it ran past the 60 s watchdog and killed the server
     * (docs/experiments/2026-12-05-combined-boot.md). The worker only calls what Country Roads'
     * own planner threads call; {@link CaravanHooks#onPlanReady} marshals the graph write back to
     * the server thread.
     *
     * @return false when backfill is disabled, there is no road network, or a run is in progress
     */
    public static boolean start(ServerLevel level) {
        if (!CaravanConfig.get().backfill) {
            return false;
        }
        RoadNetwork net = RoadNetwork.get(level);
        if (net == null) {
            LOG.info("Caravan graph backfill: no RoadNetwork for {} (off-dimension or disabled); nothing to do", level.dimension().location());
            return false;
        }
        if (!RUNNING.compareAndSet(false, true)) {
            return false;
        }
        // Server thread: snapshot what is already captured, so the worker never reads the saved data.
        Set<String> known = new HashSet<>();
        for (EdgeRecord e : CaravanGraphState.get(level).edges()) {
            known.add(e.id);
        }
        // Assumes `level` is the overworld (the only call sites today); the overworld's region
        // files live directly under the world root's "region" folder.
        Path regionDir = level.getServer().getWorldPath(LevelResource.ROOT).resolve("region");
        Thread t = new Thread(() -> {
            try {
                scan(level, net, regionDir, known);
            } catch (Throwable ex) {
                LOG.warn("Caravan graph backfill failed", ex);
            } finally {
                RUNNING.set(false);
            }
        }, "Caravan-backfill");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
        return true;
    }

    private static void scan(ServerLevel level, RoadNetwork net, Path regionDir, Set<String> known) {
        long t0 = System.currentTimeMillis();
        int regions = 0, candidates = 0, added = 0, failed = 0;
        for (int[] rc : listRegions(regionDir)) {
            if (!level.getServer().isRunning()) {
                return; // server stopping: the next start picks up where this left off (idempotent)
            }
            regions++;
            for (Edge e : net.edgesInRegion(rc[0], rc[1])) {
                if (!net.isPrimary(e)) {
                    continue; // best-effort scope: primary edges only, see class javadoc
                }
                if (!dev.connerward.caravanroads.crsupport.Thinning.keep(e)) {
                    continue; // honour tiered thinning — don't repopulate an edge the live gate dropped
                }
                candidates++;
                String idA = CaravanHooks.nodeId(e.a());
                String idB = CaravanHooks.nodeId(e.b());
                if (!known.add(EdgeRecord.edgeId(idA, idB))) {
                    continue; // already captured — idempotent
                }
                EdgePlan plan;
                try {
                    plan = CrAccess.demandEdge(net, e);
                } catch (Exception ex) {
                    failed++;
                    continue;
                }
                if (plan == null) {
                    failed++;
                    continue;
                }
                CaravanHooks.onPlanReady(level, plan, true);
                added++;
            }
        }
        LOG.info("Caravan graph backfill: scanned {} region file(s), {} primary candidate(s), {} new edge(s) captured, {} failed to route, {} ms (background)",
                new Object[]{regions, candidates, added, failed, System.currentTimeMillis() - t0});
    }

    private static List<int[]> listRegions(Path dir) {
        List<int[]> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.mca")) {
            for (Path p : stream) {
                Matcher m = REGION_FILE.matcher(p.getFileName().toString());
                if (m.matches()) {
                    out.add(new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))});
                }
            }
        } catch (IOException ex) {
            LOG.warn("Caravan graph backfill: could not list region files in {}: {}", dir, ex.toString());
        }
        return out;
    }
}
