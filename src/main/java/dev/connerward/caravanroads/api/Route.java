package dev.connerward.caravanroads.api;

import java.util.List;

/**
 * A routing result: the ordered edge ids and node ids of a shortest path (Dijkstra over
 * {@link GraphEdge#lengthBlocks()}), plus the summed true distance. An unreachable pair yields an
 * empty route ({@link #isEmpty()} true, {@code distance} 0) — never an exception.
 */
public record Route(List<String> edgeIds, List<String> nodeIds, double distance) {
    public static final Route EMPTY = new Route(List.of(), List.of(), 0.0);

    public boolean isEmpty() {
        return edgeIds.isEmpty();
    }
}
