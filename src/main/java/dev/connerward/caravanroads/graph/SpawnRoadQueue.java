package dev.connerward.caravanroads.graph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure part of {@link SpawnRoads} (no Minecraft types, unit-tested): which chunks to generate, in what order. An edge
 * is taken when any polyline point lies within {@code radius} blocks (XZ) of spawn; all of its chunks are queued, so
 * the whole road to the next town gets built, not just the part inside the radius. Chunks are queued nearest to spawn
 * first and each chunk once.
 */
final class SpawnRoadQueue {
    /** One edge: polyline points (block x/z) and its chunks (packed {@code ChunkPos.toLong}). */
    record EdgeIn(String id, int[] xs, int[] zs, long[] chunks) {}

    private final int spawnX, spawnZ;
    private final long radiusSq;
    private final Set<String> taken = new HashSet<>();
    /** Edges queued by {@link #offer} (not the skipped ones). */
    private final Set<String> queuedEdges = new HashSet<>();
    private final Set<Long> queuedChunks = new HashSet<>();
    private final ArrayDeque<Long> queue = new ArrayDeque<>();

    SpawnRoadQueue(int spawnX, int spawnZ, int radius) {
        this.spawnX = spawnX;
        this.spawnZ = spawnZ;
        this.radiusSq = (long) radius * radius;
    }

    boolean within(EdgeIn e) {
        for (int i = 0; i < e.xs().length; i++) {
            long dx = e.xs()[i] - spawnX, dz = e.zs()[i] - spawnZ;
            if (dx * dx + dz * dz <= radiusSq) return true;
        }
        return false;
    }

    /** Offer edges; those within the radius and not taken before are queued. Returns how many were taken. */
    int offer(List<EdgeIn> edges) {
        List<Long> fresh = new ArrayList<>();
        int n = 0;
        for (EdgeIn e : edges) {
            if (taken.contains(e.id()) || !within(e)) continue;
            taken.add(e.id());
            queuedEdges.add(e.id());
            n++;
            for (long c : e.chunks()) if (queuedChunks.add(c)) fresh.add(c);
        }
        fresh.sort(Comparator.comparingLong(this::chunkDistSq));
        queue.addAll(fresh);
        return n;
    }

    /** Mark an edge as handled (e.g. done in an earlier session) without queueing it. */
    void skip(String edgeId) { taken.add(edgeId); }

    boolean isTaken(String edgeId) { return taken.contains(edgeId); }

    Set<String> queuedEdges() { return queuedEdges; }

    Long poll() { return queue.poll(); }

    /** Times one chunk is asked for again after its ticket ran out (MM-370). */
    static final int RETRIES = 3;
    private final Map<Long, Integer> retried = new HashMap<>();

    /** A chunk that was not ready in time goes to the back of the line, at most {@link #RETRIES} times. Returns false once it is given up. */
    boolean retry(long chunk) {
        if (retried.merge(chunk, 1, Integer::sum) > RETRIES) return false;
        queue.add(chunk);
        return true;
    }

    int queued() { return queue.size(); }

    int totalChunks() { return queuedChunks.size(); }

    long chunkDistSq(long packed) {
        int cx = (int) packed, cz = (int) (packed >> 32);
        long dx = (cx << 4) + 8 - spawnX, dz = (cz << 4) + 8 - spawnZ;
        return dx * dx + dz * dz;
    }
}
