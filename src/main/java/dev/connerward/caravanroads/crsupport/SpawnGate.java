package dev.connerward.caravanroads.crsupport;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.connerward.caravanroads.CaravanConfig;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * SPAWN GATE (MM-223; flag {@code spawnGateNoWait}, default OFF, live: {@code /countryroads spawngate <true|false>}).
 *
 * <p>Country Roads' {@code RoadNetwork.plansReady(cx, cz, margin)} is called on chunk-worker threads (the wayside-camp hook in
 * {@code generateStructureStarts}, {@code RoadGate.campStep}, {@code GenContext.begin} via {@code maskNow}). Its first call
 * for a region computes that region's candidate edges and their trunk dependencies synchronously, and that runs the
 * village/structure oracle over sites up to ~7 km away on the single {@code CountryRoads-scan} thread. Country Roads' own
 * 2 s wait cap ({@code RoadGate.release}) cannot help, because the worker is not parked on a gate future but blocked inside
 * {@code computeIfAbsent}. On a fresh a fresh world world the server thread waited ~1,000 s in {@code setInitialSpawn} for this
 * (docs/experiments/2026-12-14-mm133-worldgen-profile.md).
 *
 * <p>With the flag on, for a chunk within {@code spawnGateRadius} blocks of spawn (the climate spawn point the world picks
 * its spawn around, and the world spawn once the server is up), a {@code plansReady} call from any thread that is not one
 * of Country Roads' own answers {@code false} at once until the same call has completed once in the background (on the
 * {@code caravanroads-spawngate} thread). After that it is the stock call, now cheap because the region data is cached.
 * Answering "not ready" sends those chunks down Country Roads' existing paths for a chunk whose plans are late, and
 * {@code RoadGateSpawnMixin} takes those paths at once: the chunk's wayside camp is marked optional (skipped) and its roads
 * are deferred, then painted in by Country Roads' retrofit once the plans are done. (Country Roads does the same itself
 * after its 2 s cap, but only for a server thread waiting in {@code getChunk}; {@code prepareLevels} waits on spawn
 * tickets, which that cap never sees.) Planning itself is unchanged, so the road network (edges, routes) is the same;
 * what can differ near spawn is that a wayside camp is skipped and roads are painted in after generation.
 * Chunks outside the radius keep the full gate.
 */
public final class SpawnGate {
    private SpawnGate() {}

    private static final Logger LOG = LoggerFactory.getLogger("caravanroads/spawngate");

    public static final AtomicLong ANSWERED_NOT_READY = new AtomicLong(), WARMS_STARTED = new AtomicLong(),
            WARMS_DONE = new AtomicLong(), PASSED = new AtomicLong(), CAMPS_SKIPPED = new AtomicLong(),
            ROADS_DEFERRED = new AtomicLong();
    private static final ThreadLocal<Boolean> WARMING = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final Map<Long, CompletableFuture<Void>> WARM = new ConcurrentHashMap<>();
    private static final Map<ServerLevel, BlockPos> CLIMATE_SPAWN = new ConcurrentHashMap<>();
    private static final AtomicBoolean NOTICED = new AtomicBoolean();
    private static volatile long warmNanos;
    private static final ExecutorService WARMER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "caravanroads-spawngate");
        t.setDaemon(true);
        return t;
    });

    /**
     * Mixin hook: {@code true} when the stock {@code plansReady} call should be replaced by "not ready" (the caller then
     * returns {@code false}); {@code false} to run the stock call.
     */
    public static boolean answerNotReady(RoadNetwork n, ServerLevel level, int cx, int cz, int margin) {
        if (!CaravanConfig.get().spawnGateNoWait || WARMING.get()) return false;
        if (Thread.currentThread().getName().startsWith("CountryRoads")) return false;
        int radius = CaravanConfig.get().spawnGateRadius;
        if (radius <= 0 || !nearSpawn(level, cx, cz, radius)) return false;
        long key = SpawnArea.key(cx, cz, margin);
        CompletableFuture<Void> w = WARM.get(key);
        if (w != null && w.isDone()) {
            PASSED.incrementAndGet();
            return false;
        }
        if (w == null) {
            CompletableFuture<Void> mine = new CompletableFuture<>();
            if (WARM.putIfAbsent(key, mine) == null) {
                WARMS_STARTED.incrementAndGet();
                WARMER.execute(() -> warm(n, cx, cz, margin, mine));
            }
        }
        ANSWERED_NOT_READY.incrementAndGet();
        if (NOTICED.compareAndSet(false, true)) {
            LOG.info("spawn gate: chunk {},{} is within {} blocks of spawn and its road plans are not computed yet; it "
                    + "generates without waiting (Country Roads paints its roads in when the plans are done)", cx, cz, radius);
        }
        return true;
    }

    /** Country Roads' network for the level, or null (off, other dimension, no destinations); never throws. */
    public static RoadNetwork network(ServerLevel level) {
        if (!CaravanConfig.get().spawnGateNoWait) return null;
        try {
            return RoadNetwork.get(level);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void warm(RoadNetwork n, int cx, int cz, int margin, CompletableFuture<Void> done) {
        long t0 = System.nanoTime();
        WARMING.set(Boolean.TRUE);
        try {
            n.plansReady(cx, cz, margin);
        } catch (Throwable t) {
            LOG.warn("spawn gate: computing road plans for chunk {},{} failed: {}", cx, cz, t.toString());
        } finally {
            WARMING.set(Boolean.FALSE);
            warmNanos += System.nanoTime() - t0;
            WARMS_DONE.incrementAndGet();
            done.complete(null);
        }
    }

    static boolean nearSpawn(ServerLevel level, int cx, int cz, int radius) {
        BlockPos c = CLIMATE_SPAWN.computeIfAbsent(level, l -> l.getChunkSource().randomState().sampler().findSpawnPosition());
        if (SpawnArea.within(cx, cz, c.getX(), c.getZ(), radius)) return true;
        MinecraftServer s = level.getServer();
        if (s == null || !s.isReady()) return false;
        BlockPos w = level.getSharedSpawnPos();
        return SpawnArea.within(cx, cz, w.getX(), w.getZ(), radius);
    }

    public static void clear() {
        WARM.clear();
        CLIMATE_SPAWN.clear();
        NOTICED.set(false);
    }

    public static String stats() {
        CaravanConfig c = CaravanConfig.get();
        return "spawn gate " + (c.spawnGateNoWait ? "ON" : "off") + ", radius " + c.spawnGateRadius + " blocks: "
                + ANSWERED_NOT_READY.get() + " calls answered not-ready, " + WARMS_STARTED.get() + " background plans started, "
                + WARMS_DONE.get() + " done (" + warmNanos / 1_000_000L + " ms), " + PASSED.get() + " calls passed after warm-up; "
                + CAMPS_SKIPPED.get() + " chunks' wayside camps skipped, " + ROADS_DEFERRED.get() + " chunks' roads deferred to retrofit";
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("countryroads").requires(s -> s.hasPermission(2))
                .then(Commands.literal("spawngate").executes(c -> say(c, stats()))
                        .then(Commands.argument("on", BoolArgumentType.bool()).executes(c -> {
                            CaravanConfig cfg = CaravanConfig.get();
                            cfg.spawnGateNoWait = BoolArgumentType.getBool(c, "on");
                            cfg.save();
                            return say(c, stats());
                        }))
                        .then(Commands.literal("radius").then(Commands.argument("blocks", IntegerArgumentType.integer(0)).executes(c -> {
                            CaravanConfig cfg = CaravanConfig.get();
                            cfg.spawnGateRadius = IntegerArgumentType.getInteger(c, "blocks");
                            cfg.save();
                            return say(c, stats());
                        })))));
    }

    private static int say(CommandContext<CommandSourceStack> c, String s) {
        c.getSource().sendSuccess(() -> Component.literal(s), false);
        return 1;
    }
}
