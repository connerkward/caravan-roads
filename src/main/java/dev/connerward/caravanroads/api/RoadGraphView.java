package dev.connerward.caravanroads.api;

import net.minecraft.core.BlockPos;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Read view of the road graph's topology, connectivity, and routing. Mirrors an earlier road-graph API's
 * {@code RoadCore.graph(world)} surface and extends it with the connectivity/routing queries the
 * Inns and Stables integration contract needs.
 */
public interface RoadGraphView {

    // --- topology (RA-shaped) ---
    Collection<GraphNode> nodes();

    Collection<GraphEdge> edges();

    Optional<GraphNode> node(String id);

    /**
     * Edge by id. Added after 1.0.0 as a default method (binary-compatible for existing implementors
     * and callers); the built-in implementation overrides it with an O(1) lookup.
     */
    default Optional<GraphEdge> edge(String id) {
        for (GraphEdge e : edges()) if (e.id().equals(id)) return Optional.of(e);
        return Optional.empty();
    }

    /** ROAD + WATER edges incident to the node. */
    Collection<GraphEdge> edgesOf(String nodeId);

    Collection<GraphNode> neighbors(String nodeId);

    Optional<GraphNode> nearest(BlockPos pos, double radius);

    // --- connectivity (Dec 2 standard) ---
    /** Degree counting ROAD edges only. */
    int linkCount(String nodeId);

    /** Degree counting edges of the given kind only (WATER counted separately). */
    int linkCount(String nodeId, EdgeKind kind);

    /** Nodes with ROAD degree ≥ 2. */
    Collection<GraphNode> junctions();

    boolean isJunction(String nodeId);

    /** NONE / LINKED / JUNCTION from ROAD degree; the water tier is reported via {@link #hasWaterLink(String)}. */
    ServiceTier serviceTier(String nodeId);

    /** Connected-component identity over ROAD edges. */
    String componentOf(String nodeId);

    boolean reachable(String fromId, String toId);

    /** True when the node has at least one incident WATER edge. */
    boolean hasWaterLink(String nodeId);

    boolean isWaterAdjacent(String nodeId);

    // --- routing ---
    /** Dijkstra over {@link GraphEdge#lengthBlocks()}; {@link Route#EMPTY} when unreachable. */
    Route route(String fromId, String toId);

    /** Scalar convenience; negative when unreachable. */
    double routeDistance(String fromId, String toId);

    // --- overnight spacing ---
    /** Legs between consecutive overnight-capable nodes across the whole graph. */
    List<OvernightLeg> legsBetweenOvernightStops();

    /** Legs between consecutive overnight-capable nodes along an ordered route (node ids). */
    List<OvernightLeg> legsBetweenOvernightStops(List<String> routeNodeIds);

    // --- naming ---
    /** The node's painted {@code NameGen} name, faithfully. */
    Optional<String> destinationName(String nodeId);
}
