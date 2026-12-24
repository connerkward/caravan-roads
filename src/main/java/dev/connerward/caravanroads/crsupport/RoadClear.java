package dev.connerward.caravanroads.crsupport;

import dev.connerward.caravanroads.CaravanRoads;
import io.github.profetgit.countryroads.gen.GenContext;
import io.github.profetgit.countryroads.paint.TreeClear;
import io.github.profetgit.countryroads.retro.Retrofit;
import io.github.profetgit.countryroads.world.RoadColumns;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * MM-555: no natural log or leaves in the box a wagon needs (1..3 blocks over a road column). Country Roads clears that box while it paints,
 * but trees of neighbour chunks decorated later, and chunks painted by Retrofit around leaves of a trunk it did not cut, leave some behind.
 * After a chunk is painted or loaded (and when a neighbour loads) this pass looks at its road columns: a natural-leaf block in the box is
 * removed, a log in the box fells its whole tree ({@link TreeClear#fell}). Nothing is stored: a chunk that cannot be checked yet (a neighbour
 * is missing) is retried a few times, and any neighbour that loads later queues it again.
 */
public final class RoadClear {
    private static final long BUDGET_NANOS = 2_000_000L;
    /** Columns this near a road column count: a wagon is wider than the road (the audit's width 5). */
    private static final int REACH = 2;
    private static final int RETRY_TICKS = 40, MAX_TRIES = 6;

    private record Entry(long key, int tries, long due) {}

    private static final ConcurrentLinkedQueue<Entry> QUEUE = new ConcurrentLinkedQueue<>();
    private static final java.util.Set<Long> QUEUED = ConcurrentHashMap.newKeySet();
    public static long leaves, trees, deferred, spared, sparedCrafted, checked, noRoad, waited, livedIn, columns, noGround, boxed;
    private static long lastLog;

    private RoadClear() {}

    public static void clear() { QUEUE.clear(); QUEUED.clear(); }

    /** A chunk was loaded or painted: check it and the chunks around it, two deep, as a tree is felled whole (their trees may overhang its roads, or the other way round). */
    public static void touched(ChunkPos p) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                long k = ChunkPos.asLong(p.x + dx, p.z + dz);
                if (QUEUED.add(k)) QUEUE.add(new Entry(k, 0, 0));
            }
        }
    }

    public static void tick(MinecraftServer server) {
        if (server.getTickCount() - lastLog >= 600 && (checked != 0)) {
            lastLog = server.getTickCount();
            CaravanRoads.LOG.debug("CR-ROADCLEAR checked {} (no roads {}, waited {}, lived-in {}) road columns {} (no ground {}, tree in box {}): felled {} trees, {} leaves, spared {} (crafted {}), deferred {}, queue {}",
                    checked, noRoad, waited, livedIn, columns, noGround, boxed, trees, leaves, spared, sparedCrafted, deferred, QUEUE.size());
        }
        if (QUEUE.isEmpty()) return;
        ServerLevel level = server.overworld();
        long now = server.getTickCount(), until = System.nanoTime() + BUDGET_NANOS;
        int n = QUEUE.size();
        while (n-- > 0 && System.nanoTime() < until) {
            Entry e = QUEUE.poll();
            if (e == null) return;
            if (e.due > now) { QUEUE.add(e); continue; }
            QUEUED.remove(e.key);
            try {
                int r = check(level, e.key, until);
                if (r != 0 && e.tries < MAX_TRIES) {
                    if (QUEUED.add(e.key)) QUEUE.add(new Entry(e.key, e.tries + 1, now + (r == 2 ? 1 : RETRY_TICKS)));
                }
            } catch (RuntimeException ex) {
                CaravanRoads.LOG.warn("road clear failed for chunk {}", new ChunkPos(e.key), ex);
            }
        }
    }

    /** 0 done (or nothing to do), 1 try again later (a chunk is missing), 2 out of time, continue next tick. */
    private static int check(ServerLevel level, long key, long until) {
        int cx = ChunkPos.getX(key), cz = ChunkPos.getZ(key);
        var src = level.getChunkSource();
        LevelChunk chunk = src.getChunkNow(cx, cz);
        if (chunk == null) return 0;
        RoadColumns cols = RoadColumns.get(chunk);
        if (cols == null || !cols.any()) { noRoad++; return 0; }
        boolean missing = false, lived = false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                LevelChunk c = src.getChunkNow(cx + dx, cz + dz);
                if (c == null) missing = true;
                else if (c.getInhabitedTime() >= Retrofit.LIVED_IN) lived = true;
            }
        }
        if (lived) { livedIn++; return 0; }
        if (missing) { waited++; return 1; }
        checked++;
        LevelChunk[] near = new LevelChunk[9];
        RoadColumns[] nearCols = new RoadColumns[9];
        for (int j = 0; j < 9; j++) {
            near[j] = src.getChunkNow(cx - 1 + j % 3, cz - 1 + j / 3);
            nearCols[j] = near[j] == null ? null : RoadColumns.get(near[j]);
        }
        java.util.function.BiPredicate<Integer, Integer> isRoad = (x, z) -> {
            RoadColumns rc = nearCols[((x >> 4) - cx + 1) + 3 * ((z >> 4) - cz + 1)];
            return rc != null && rc.road(x & 15, z & 15) && rc.open(x & 15, z & 15);
        };
        List<int[]> boxes = null;
        int wait = 0;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int minY = chunk.getMinBuildHeight();
        for (int i = 0; i < 256; i++) {
            int lx = i & 15, lz = i >> 4;
            int x = (cx << 4) + lx, z = (cz << 4) + lz;
            int d = WagonBox.nearRoad(isRoad, x, z, REACH);
            if (d < 0) continue;
            columns++;
            int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, lx, lz);
            int g = WagonBox.ground(y -> cat(chunk, p.set(x, y, z)), top, minY);
            if (g == Integer.MIN_VALUE) { noGround++; continue; }
            int from = d == 0 ? 1 : 2;
            int hits = WagonBox.hits(y -> cat(chunk, p.set(x, y, z)), g, from);
            if (hits == 0) continue;
            boxed++;
            if (WagonBox.hasLog(hits)) {
                if (System.nanoTime() > until) return 2;
                int ly = g + WagonBox.firstLog(hits);
                if (boxes == null) boxes = RealStarts.collectLoaded(level, new ChunkPos(cx, cz));
                if (PieceGuard.inWindow(boxes, x, ly, z)) { spared++; continue; }
                if (craftedNear(chunk, x, ly, z)) { sparedCrafted++; continue; }
                if (!loaded(level, x, z, 21)) { deferred++; wait = 1; continue; }
                if (!tree(level, new BlockPos(x, ly, z))) { sparedCrafted++; continue; }
                TreeClear.fell(level, new BlockPos(x, ly, z));
                trees++;
                hits = WagonBox.hits(y -> cat(chunk, p.set(x, y, z)), g, from);
            }
            for (int h = 1; h <= WagonBox.HEIGHT; h++) {
                if ((WagonBox.leafBits(hits) >> (h - 1) & 1) != 0) {
                    level.setBlock(p.set(x, g + h, z), Blocks.AIR.defaultBlockState(), 18);
                    leaves++;
                }
            }
        }
        return wait;
    }

    private static boolean loaded(ServerLevel level, int x, int z, int r) {
        for (int cx = (x - r) >> 4; cx <= (x + r) >> 4; cx++) {
            for (int cz = (z - r) >> 4; cz <= (z + r) >> 4; cz++) {
                if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
            }
        }
        return true;
    }

    /**
     * Are the logs joined to this one a tree? {@link TreeClear#fell} takes any joined logs, and a village's palisade or a player's log wall by the road is nothing but logs:
     * a tree has grown leaves on it, is no bigger than {@link WagonBox#MOST_LOGS}, and carries no fence (a palisade post does, also one a tree leans on).
     */
    private static boolean tree(ServerLevel level, BlockPos start) {
        java.util.Set<BlockPos> logs = new java.util.HashSet<>(List.of(start));
        ArrayDeque<BlockPos> open = new ArrayDeque<>(logs);
        java.util.Set<BlockPos> grown = new java.util.HashSet<>();
        while (!open.isEmpty()) {
            BlockPos at = open.poll();
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                BlockPos o = at.offset(dx, dy, dz);
                if (logs.contains(o) || level.getChunkSource().getChunkNow(o.getX() >> 4, o.getZ() >> 4) == null) continue;
                BlockState b = level.getBlockState(o);
                if (GenContext.woody(b)) { logs.add(o); open.add(o); if (logs.size() > WagonBox.MOST_LOGS) return false; }
                else if (b.is(BlockTags.LEAVES) && b.hasProperty(LeavesBlock.PERSISTENT) && !b.getValue(LeavesBlock.PERSISTENT)) grown.add(o);
                else if (dx == 0 && dz == 0 && dy == 1 && b.is(BlockTags.FENCES)) return false;
            }
        }
        return WagonBox.isTree(logs.size(), grown.size(), logs.stream().allMatch(l -> l.getX() == start.getX() && l.getZ() == start.getZ()));
    }

    /** What a house has and a road does not (Country Roads' own paving, slabs, stairs, fences and lanterns do not count). */
    private static boolean housing(BlockState s) {
        return s.is(BlockTags.PLANKS) || s.is(BlockTags.DOORS) || s.is(BlockTags.BEDS) || s.is(BlockTags.WOOL) || s.is(Blocks.BOOKSHELF)
                || s.is(Blocks.CRAFTING_TABLE) || s.is(Blocks.CHEST) || s.is(Blocks.FURNACE) || s.is(Blocks.GLASS) || s.is(Blocks.GLASS_PANE);
    }

    /** Anything built (planks, doors, beds ...) beside the log: a house frame, not a tree. */
    private static boolean craftedNear(LevelChunk chunk, int x, int y, int z) {
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int qx = x + dx, qz = z + dz;
                if ((qx >> 4) != chunk.getPos().x || (qz >> 4) != chunk.getPos().z) continue;
                for (int dy = -1; dy <= 3; dy++) {
                    if (housing(chunk.getBlockState(q.set(qx, y + dy, qz)))) return true;
                }
            }
        }
        return false;
    }

    private static int cat(LevelChunk chunk, BlockPos pos) {
        BlockState s = chunk.getBlockState(pos);
        if (s.isAir()) return WagonBox.AIR;
        if (GenContext.woody(s)) return WagonBox.LOG;
        if (s.is(BlockTags.LEAVES)) {
            return s.hasProperty(LeavesBlock.PERSISTENT) && !s.getValue(LeavesBlock.PERSISTENT) ? WagonBox.LEAF : WagonBox.KEEP_LEAF;
        }
        return s.getCollisionShape(chunk, pos).isEmpty() ? WagonBox.AIR : WagonBox.SOLID;
    }
}
