package dev.connerward.caravanroads.graph;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Pure paint index (no Minecraft types, unit-tested): per non-painted edge, the chunks (packed
 * {@code ChunkPos.toLong}) its polyline crosses that are not yet confirmed to carry road data, plus the
 * reverse map chunk -> edges. An edge is complete when its chunk set empties.
 */
final class PaintIndex {
    private final Map<Long, Set<String>> chunkEdges = new HashMap<>();
    private final Map<String, Set<Long>> unpainted = new HashMap<>();

    void add(String edgeId, Set<Long> chunks) {
        remove(edgeId);
        if (chunks.isEmpty()) return;
        unpainted.put(edgeId, new HashSet<>(chunks));
        for (long c : chunks) chunkEdges.computeIfAbsent(c, k -> new HashSet<>(2)).add(edgeId);
    }

    void remove(String edgeId) {
        Set<Long> chunks = unpainted.remove(edgeId);
        if (chunks == null) return;
        for (long c : chunks) drop(c, edgeId);
    }

    /** Edges still waiting on {@code chunk}; empty if none. Do not mutate. */
    Set<String> edgesAt(long chunk) {
        Set<String> s = chunkEdges.get(chunk);
        return s == null ? Set.of() : s;
    }

    /** Chunks of the edge not yet confirmed, or null if the edge is not indexed. Do not mutate. */
    Set<Long> remaining(String edgeId) {
        return unpainted.get(edgeId);
    }

    /** Confirm {@code chunk} for the edge; true when no chunks remain (edge unknown -> false). */
    boolean confirm(String edgeId, long chunk) {
        Set<Long> chunks = unpainted.get(edgeId);
        if (chunks == null) return false;
        if (chunks.remove(chunk)) drop(chunk, edgeId);
        return chunks.isEmpty();
    }

    void clear() { chunkEdges.clear(); unpainted.clear(); }

    private void drop(long chunk, String edgeId) {
        Set<String> s = chunkEdges.get(chunk);
        if (s != null && s.remove(edgeId) && s.isEmpty()) chunkEdges.remove(chunk);
    }
}
