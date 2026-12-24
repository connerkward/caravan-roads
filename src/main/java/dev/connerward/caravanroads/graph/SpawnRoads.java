package dev.connerward.caravanroads.graph;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.api.EdgeKind;
import dev.connerward.caravanroads.api.EdgeStatus;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Roads near spawn are built when the world is created (ruling Start Q1 = C, docs/DECISIONS.md 2026-12-05 17:01).
 * Off unless {@code spawnRoadRadius > 0} in {@code countryroads-caravan.json} (stock behaviour by default).
 *
 * <ol>
 *   <li><b>Plan.</b> Once per world, ask Country Roads to plan the edges of every 512-block region within the radius,
 *       on its own planner pool (the same calls as its player prefetch: {@code edgesInRegion} + {@code plan}). The
 *       capture mixin records them as PLANNED edges.</li>
 *   <li><b>Generate.</b> Every PLANNED ROAD edge with a polyline point within the radius gets all of its chunks, plus
 *       the chunk of each end node, generated through non-blocking FULL region tickets (like a player arriving: the
 *       work runs on the chunk workers; the server thread never waits). At most {@code spawnRoadTickets} chunks are
 *       in flight; a ticket is removed as soon as its chunk is a loaded LevelChunk. Generation paints the road, and the
 *       {@code ChunkEvent.Load} hook flips the edge to PAINTED.</li>
 * </ol>
 * Edges handled once are remembered in world data ({@code caravanroads_spawn_roads}), so a later boot does no work.
 */
public final class SpawnRoads {
    private static final Logger LOG = LoggerFactory.getLogger("caravanroads/spawn");
    private static final TicketType<ChunkPos> TICKET =
            TicketType.create("caravanroads_spawn", Comparator.comparingLong(ChunkPos::toLong));
    private static final int SCAN_EVERY = 100, PUMP_EVERY = 5, REPORT_EVERY = 600;
    /** Stop waiting for Country Roads' plans after this many ticks (20 min); a plan stuck forever must not keep us on. */
    private static final int PLAN_WAIT_MAX = 24000;

    private static SpawnRoads active;

    private final ServerLevel level;
    private final SpawnRoadQueue queue;
    private final Done done;
    private final int radius, maxInFlight, timeout;
    private final Map<Long, Integer> inFlight = new LinkedHashMap<>();
    private CompletableFuture<Integer> seeding;
    private int tick, chunksDone, timeouts, givenUp, idleScans;
    private final long startNanos = System.nanoTime();
    private boolean finished;

    private SpawnRoads(ServerLevel level, int radius, int maxInFlight, int timeout) {
        this.level = level;
        this.radius = radius;
        this.maxInFlight = maxInFlight;
        this.timeout = timeout;
        BlockPos spawn = level.getSharedSpawnPos();
        this.queue = new SpawnRoadQueue(spawn.getX(), spawn.getZ(), radius);
        this.done = level.getDataStorage().computeIfAbsent(Done.FACTORY, Done.NAME);
        for (String id : done.edges) queue.skip(id);
    }

    /** Server tick (overworld). Cheap no-op when off or finished. */
    public static void tick(MinecraftServer server) {
        CaravanConfig cfg = CaravanConfig.get();
        if (cfg.spawnRoadRadius <= 0) return;
        if (active == null) {
            active = new SpawnRoads(server.overworld(), cfg.spawnRoadRadius, Math.max(1, cfg.spawnRoadTickets),
                    Math.max(100, cfg.spawnRoadTimeoutTicks));
            LOG.info("spawn roads: radius {} around {}, {} chunk tickets at a time{}", cfg.spawnRoadRadius,
                    server.overworld().getSharedSpawnPos().toShortString(), active.maxInFlight,
                    active.done.planned ? " (regions already planned in an earlier session)" : "");
        }
        active.step();
    }

    public static void clear() {
        if (active != null) active.releaseAll();
        active = null;
    }

    private void step() {
        if (finished) return;
        tick++;
        if (seeding == null && !done.planned) seeding = seedPlanning();
        if (tick % PUMP_EVERY == 0) pump();
        if (tick % SCAN_EVERY == 1) scan();
        if (tick % REPORT_EVERY == 0) report("progress");
    }

    /** Ask Country Roads to plan every region within the radius, on its planner pool. */
    private CompletableFuture<Integer> seedPlanning() {
        BlockPos s = level.getSharedSpawnPos();
        int r0x = (s.getX() - radius) >> 9, r1x = (s.getX() + radius) >> 9;
        int r0z = (s.getZ() - radius) >> 9, r1z = (s.getZ() + radius) >> 9;
        RoadNetwork net = RoadNetwork.get(level);
        // Completes when every requested plan has finished (or failed), not when the requests are sent: plans are
        // captured as PLANNED edges only as they finish, so finishing on the requests alone stopped too early (seed
        // 7351902468: requests sent at t+226 s, 0 edges captured by t+240 s, 22 later).
        return CompletableFuture.supplyAsync(() -> {
            List<CompletableFuture<?>> plans = new ArrayList<>();
            for (int rx = r0x; rx <= r1x; rx++) {
                for (int rz = r0z; rz <= r1z; rz++) {
                    try {
                        for (Edge e : net.edgesInRegion(rx, rz)) plans.add(net.plan(e));
                    } catch (Throwable t) {
                        LOG.warn("spawn roads: planning region {},{} failed: {}", rx, rz, t.toString());
                    }
                }
            }
            int regions = (r1x - r0x + 1) * (r1z - r0z + 1);
            LOG.info("spawn roads: asked Country Roads to plan {} edges in {} regions", plans.size(), regions);
            return plans;
        }, RoadNetwork.executor()).thenCompose(plans -> CompletableFuture
                .allOf(plans.stream().map(f -> f.handle((v, t) -> null)).toArray(CompletableFuture[]::new))
                .thenApply(v -> {
                    LOG.info("spawn roads: {} plans finished", plans.size());
                    return plans.size();
                }));
    }

    /** Queue the chunks of newly captured PLANNED road edges within the radius. */
    private void scan() {
        CaravanGraphState g = CaravanGraphState.get(level);
        List<SpawnRoadQueue.EdgeIn> fresh = new ArrayList<>();
        synchronized (g) { // capture writes come from Country Roads' planner threads
            for (EdgeRecord e : g.edges()) {
                if (e.kind != EdgeKind.ROAD || e.status != EdgeStatus.PLANNED || e.polyline.isEmpty()) continue;
                if (queue.isTaken(e.id)) continue;
                int n = e.polyline.size();
                int[] xs = new int[n], zs = new int[n];
                for (int i = 0; i < n; i++) { xs[i] = e.polyline.get(i).getX(); zs[i] = e.polyline.get(i).getZ(); }
                Set<Long> chunks = new HashSet<>();
                long[] rest = g.unpaintedChunksOf(e.id);
                if (rest != null) for (long c : rest) chunks.add(c);
                for (String nodeId : new String[]{e.nodeA, e.nodeB}) {
                    NodeRecord node = g.node(nodeId);
                    if (node != null && node.pos != null) chunks.add(ChunkPos.asLong(node.pos.getX() >> 4, node.pos.getZ() >> 4));
                    // The structure start chunk (village ids are cr:<start ChunkPos.toLong()>): loading it is what lets
                    // ports evaluate the village for a port and harbour-bridge add-on register a modded-town harbour.
                    if (nodeId != null && nodeId.startsWith("cr:")) {
                        try { chunks.add(Long.parseLong(nodeId.substring(3))); } catch (NumberFormatException ignored) {}
                    }
                }
                fresh.add(new SpawnRoadQueue.EdgeIn(e.id, xs, zs, chunks.stream().mapToLong(Long::longValue).toArray()));
            }
        }
        int taken = queue.offer(fresh);
        if (taken > 0) {
            idleScans = 0;
            LOG.info("spawn roads: +{} edges near spawn, {} chunks queued", taken, queue.queued());
        } else if (queue.queued() == 0 && inFlight.isEmpty()
                && (done.planned || (seeding != null && seeding.isDone()) || tick > PLAN_WAIT_MAX)) {
            // Planning results keep arriving for a while; finish after 3 quiet scans (~15 s) once seeding is done.
            if (++idleScans >= 3) finish();
        }
    }

    private void pump() {
        var src = level.getChunkSource();
        var it = inFlight.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            long c = en.getKey();
            ChunkPos cp = new ChunkPos(c);
            boolean ready = src.getChunkNow(cp.x, cp.z) != null;
            boolean late = tick - en.getValue() > timeout;
            if (ready || late) {
                src.removeRegionTicket(TICKET, cp, 0, cp);
                it.remove();
                if (ready) chunksDone++; else { timeouts++; if (!queue.retry(c)) givenUp++; }   // MM-370: a slow chunk is asked for again
            }
        }
        while (inFlight.size() < maxInFlight) {
            Long c = queue.poll();
            if (c == null) break;
            ChunkPos cp = new ChunkPos(c);
            if (src.getChunkNow(cp.x, cp.z) != null) { chunksDone++; continue; } // already loaded: its Load event fired
            src.addRegionTicket(TICKET, cp, 0, cp);
            inFlight.put(c, tick);
        }
    }

    private void finish() {
        finished = true;
        if (seeding != null && seeding.isDone()) done.planned = true;
        CaravanGraphState g = CaravanGraphState.get(level);
        done.edges.addAll(queue.queuedEdges());
        done.setDirty();
        report("done");
    }

    private void report(String what) {
        CaravanGraphState g = CaravanGraphState.get(level);
        int taken = queue.queuedEdges().size(), painted = 0;
        synchronized (g) {
            for (String id : queue.queuedEdges()) {
                EdgeRecord e = g.edge(id);
                if (e != null && e.status == EdgeStatus.PAINTED) painted++;
            }
        }
        LOG.info("spawn roads {}: {} s, edges {} ({} painted), chunks {}/{} generated, {} in flight, {} timed out, {} given up",
                what, (System.nanoTime() - startNanos) / 1_000_000_000L, taken, painted, chunksDone, queue.totalChunks(),
                inFlight.size(), timeouts, givenUp);
    }

    private void releaseAll() {
        var src = level.getChunkSource();
        for (long c : inFlight.keySet()) { ChunkPos cp = new ChunkPos(c); src.removeRegionTicket(TICKET, cp, 0, cp); }
        inFlight.clear();
    }

    /** World data: regions planned once, and the edges already handled. */
    static final class Done extends SavedData {
        static final String NAME = "caravanroads_spawn_roads";
        static final SavedData.Factory<Done> FACTORY = new SavedData.Factory<>(Done::new, Done::load, null);
        boolean planned;
        final Set<String> edges = new HashSet<>();

        static Done load(CompoundTag t, HolderLookup.Provider p) {
            Done d = new Done();
            d.planned = t.getBoolean("planned");
            for (Tag s : t.getList("edges", Tag.TAG_STRING)) d.edges.add(s.getAsString());
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag t, HolderLookup.Provider p) {
            t.putBoolean("planned", planned);
            ListTag l = new ListTag();
            for (String s : edges) l.add(StringTag.valueOf(s));
            t.put("edges", l);
            return t;
        }
    }
}
