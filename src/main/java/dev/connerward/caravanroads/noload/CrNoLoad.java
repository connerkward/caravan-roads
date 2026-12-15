package dev.connerward.caravanroads.noload;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.github.profetgit.countryroads.world.RoadColumns;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Country Roads' road-column lookups without waiting for chunk generation on the server thread.
 *
 * <p>{@code RoadColumns.at} and {@code RoadColumns.mark} call {@code Level.getChunk(x, z, FULL, false)}. "false" only
 * means "do not add a ticket": if the chunk already has a ticket and is still generating (a player just arrived), the
 * server thread waits in {@code ServerChunkCache.getChunk} until worldgen finishes. {@code RoadSpeed} calls {@code at}
 * for every player every 4 ticks, so a player standing in such a chunk froze the server for tens of seconds in the
 * 2026-12-05 stall test. {@code getChunkNow} returns the chunk only when it is FULL and never waits.
 *
 * <ul>
 *   <li>{@code at}: a chunk that is not ready answers "no road data" (the same answer Country Roads already gives for an
 *       unloaded chunk). Callers re-ask on their own schedule (RoadSpeed every 4 ticks), so nothing is stored.</li>
 *   <li>{@code mark} (the only road-column write after worldgen: house paths, player-broken roads): if the chunk is still
 *       generating, the write is queued and applied by {@link #tick} once the chunk is FULL, in order. Before, the write
 *       waited for the chunk; a chunk with no ticket at all is left to Country Roads, which drops that write as before.</li>
 * </ul>
 * Worldgen painting does not go through these methods (it writes the proto-chunk directly) and is unchanged.
 */
public final class CrNoLoad {
    private CrNoLoad() { }

    private static final Logger LOG = LoggerFactory.getLogger("caravanroads/noload");
    private static final int REPORT_EVERY_TICKS = 6000;
    private static final int DRAIN_EVERY_TICKS = 20;
    private static final int MAX_PENDING = 100_000;

    /** {@code at} calls answered "no data" because the chunk was still generating (each was a server-thread wait). */
    public static final AtomicLong SKIPPED_READS = new AtomicLong();
    public static final AtomicLong QUEUED_MARKS = new AtomicLong();
    public static final AtomicLong APPLIED_MARKS = new AtomicLong();
    public static final AtomicLong DROPPED_MARKS = new AtomicLong();
    /** Same counters, never reset (for the status command). */
    private static long totalSkipped, totalQueued, totalApplied, totalDropped;

    private record Pending(ResourceKey<Level> dim, int x, int z, boolean road) { }

    /** Server thread only. */
    private static final ArrayDeque<Pending> PENDING = new ArrayDeque<>();
    private static int ticks;

    /** True when the chunk holding block x/z is FULL and in memory. Off a server level: vanilla behaviour. */
    public static boolean ready(Level level, int x, int z) {
        return !(level instanceof ServerLevel sl) || sl.getChunkSource().getChunkNow(x >> 4, z >> 4) != null;
    }

    /** True when the chunk has a FULL ticket but is not FULL yet: the state in which getChunk(.., false) waits. */
    public static boolean generating(Level level, int x, int z) {
        return level instanceof ServerLevel sl && sl.getChunkSource().getChunkNow(x >> 4, z >> 4) == null
                && sl.getChunkSource().hasChunk(x >> 4, z >> 4);
    }

    public static void queueMark(Level level, int x, int z, boolean road) {
        if (PENDING.size() >= MAX_PENDING) {
            DROPPED_MARKS.incrementAndGet();
            return;
        }
        PENDING.addLast(new Pending(level.dimension(), x, z, road));
        QUEUED_MARKS.incrementAndGet();
    }

    /** Applies queued marks whose chunk is now FULL, in queue order; logs the counters every 5 minutes. */
    public static void tick(MinecraftServer server) {
        ticks++;
        if (ticks % DRAIN_EVERY_TICKS == 0 && !PENDING.isEmpty()) {
            for (Iterator<Pending> it = PENDING.iterator(); it.hasNext(); ) {
                Pending p = it.next();
                ServerLevel level = server.getLevel(p.dim());
                if (level == null) {
                    it.remove();
                    DROPPED_MARKS.incrementAndGet();
                } else if (ready(level, p.x(), p.z())) {
                    it.remove();
                    RoadColumns.mark(level, p.x(), p.z(), p.road());
                    APPLIED_MARKS.incrementAndGet();
                }
            }
        }
        if (ticks % REPORT_EVERY_TICKS == 0) {
            long s = SKIPPED_READS.getAndSet(0), q = QUEUED_MARKS.getAndSet(0), a = APPLIED_MARKS.getAndSet(0),
                    d = DROPPED_MARKS.getAndSet(0);
            totalSkipped += s; totalQueued += q; totalApplied += a; totalDropped += d;
            if (s + q + a + d > 0) {
                LOG.info("Country Roads road-column reads skipped on generating chunks: {}; writes queued {}, applied {},"
                        + " dropped {}, pending {} (last {} ticks)", s, q, a, d, PENDING.size(), REPORT_EVERY_TICKS);
            }
        }
    }

    public static void clear() {
        PENDING.clear();
    }

    /** {@code /countryroads noload status | mark <x> <z> | isroad <x> <z>} (op level 2; the last two are test hooks). */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("countryroads").requires(s -> s.hasPermission(2))
                .then(Commands.literal("noload")
                        .then(Commands.literal("status").executes(CrNoLoad::status))
                        .then(Commands.literal("mark")
                                .then(Commands.argument("x", IntegerArgumentType.integer())
                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                .executes(CrNoLoad::testMark))))
                        .then(Commands.literal("isroad")
                                .then(Commands.argument("x", IntegerArgumentType.integer())
                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                .executes(CrNoLoad::testIsRoad))))));
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        String msg = String.format("noload: skipped reads %d, marks queued %d applied %d dropped %d, pending %d",
                totalSkipped + SKIPPED_READS.get(), totalQueued + QUEUED_MARKS.get(),
                totalApplied + APPLIED_MARKS.get(), totalDropped + DROPPED_MARKS.get(), PENDING.size());
        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
        LOG.info(msg);
        return 1;
    }

    private static int testMark(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        int x = IntegerArgumentType.getInteger(ctx, "x"), z = IntegerArgumentType.getInteger(ctx, "z");
        String state = ready(level, x, z) ? "ready" : generating(level, x, z) ? "generating" : "unloaded";
        long t0 = System.nanoTime();
        RoadColumns.mark(level, x, z, true);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        String msg = String.format("noload test: mark %d %d (chunk %s) returned in %d ms, pending %d", x, z, state, ms,
                PENDING.size());
        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
        LOG.info(msg);
        return 1;
    }

    private static int testIsRoad(CommandContext<CommandSourceStack> ctx) {
        ServerLevel level = ctx.getSource().getLevel();
        int x = IntegerArgumentType.getInteger(ctx, "x"), z = IntegerArgumentType.getInteger(ctx, "z");
        String state = ready(level, x, z) ? "ready" : generating(level, x, z) ? "generating" : "unloaded";
        boolean road = RoadColumns.isRoad(level, x, z);
        String msg = String.format("noload test: isroad %d %d (chunk %s) = %s", x, z, state, road);
        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
        LOG.info(msg);
        return 1;
    }
}
