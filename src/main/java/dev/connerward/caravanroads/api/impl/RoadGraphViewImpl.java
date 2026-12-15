// Sonnet · Claude Code · local
package dev.connerward.caravanroads.api.impl;

import dev.connerward.caravanroads.api.EdgeKind;
import dev.connerward.caravanroads.api.GraphNode;
import dev.connerward.caravanroads.api.GraphEdge;
import dev.connerward.caravanroads.api.OvernightLeg;
import dev.connerward.caravanroads.api.RoadGraphView;
import dev.connerward.caravanroads.api.Route;
import dev.connerward.caravanroads.api.ServiceTier;
import dev.connerward.caravanroads.graph.CaravanGraphState;
import dev.connerward.caravanroads.graph.EdgeRecord;
import dev.connerward.caravanroads.graph.NodeRecord;
import dev.connerward.caravanroads.impl.GraphQueries;
import dev.connerward.caravanroads.impl.GraphQueriesImpl;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * {@link RoadGraphView} backed by {@link CaravanGraphState}. Topology/adapter methods are answered
 * directly from the storage records; connectivity, routing, and overnight-spacing are delegated to
 * one held {@link GraphQueriesImpl} instance (Phase 3) so this class never duplicates that algorithm
 * work.
 */
public final class RoadGraphViewImpl implements RoadGraphView {

    private final ServerLevel level;
    private final GraphQueries queries = new GraphQueriesImpl();

    public RoadGraphViewImpl(ServerLevel level) {
        this.level = level;
    }

    private CaravanGraphState state() {
        return CaravanGraphState.get(level);
    }

    /**
     * Cached view lists, valid while the state object and its structural {@link CaravanGraphState#version()}
     * are unchanged. Views read their record's fields live (status, signs, name...), so in-place field
     * edits need no invalidation; only add/replace of a record bumps the version. Returned lists are
     * unmodifiable (callers previously got a fresh ArrayList — none of the in-repo consumers mutate it).
     */
    private record Cache(CaravanGraphState state, long version, List<GraphNode> nodes, List<GraphEdge> edges,
                         java.util.Map<String, GraphEdge> edgeById) {}

    private volatile Cache cache;

    private Cache cache() {
        CaravanGraphState g = state();
        Cache c = cache;
        long v = g.version();
        if (c != null && c.state() == g && c.version() == v) return c;
        List<GraphNode> ns = new ArrayList<>(g.nodes().size());
        for (NodeRecord n : g.nodes()) ns.add(new GraphNodeView(n));
        List<GraphEdge> es = new ArrayList<>(g.edges().size());
        java.util.Map<String, GraphEdge> byId = new java.util.HashMap<>();
        for (EdgeRecord e : g.edges()) {
            GraphEdge ge = new GraphEdgeView(e, level);
            es.add(ge);
            byId.put(e.id, ge);
        }
        c = new Cache(g, v, java.util.Collections.unmodifiableList(ns), java.util.Collections.unmodifiableList(es), byId);
        cache = c;
        return c;
    }

    @Override
    public Collection<GraphNode> nodes() {
        return cache().nodes();
    }

    @Override
    public Collection<GraphEdge> edges() {
        return cache().edges();
    }

    @Override
    public Optional<GraphEdge> edge(String id) {
        return Optional.ofNullable(cache().edgeById().get(id));
    }

    @Override
    public Optional<GraphNode> node(String id) {
        NodeRecord n = state().node(id);
        return n == null ? Optional.empty() : Optional.of(new GraphNodeView(n));
    }

    @Override
    public Collection<GraphEdge> edgesOf(String nodeId) {
        Cache c = cache();
        List<GraphEdge> out = new ArrayList<>();
        for (EdgeRecord e : c.state().edgesOf(nodeId)) {
            GraphEdge ge = c.edgeById().get(e.id);
            out.add(ge != null ? ge : new GraphEdgeView(e, level));
        }
        return out;
    }

    @Override
    public Collection<GraphNode> neighbors(String nodeId) {
        List<GraphNode> out = new ArrayList<>();
        CaravanGraphState g = state();
        for (EdgeRecord e : g.edgesOf(nodeId)) {
            String otherId = e.nodeA.equals(nodeId) ? e.nodeB : e.nodeA;
            NodeRecord other = g.node(otherId);
            if (other != null) out.add(new GraphNodeView(other));
        }
        return out;
    }

    @Override
    public Optional<GraphNode> nearest(BlockPos pos, double radius) {
        double bestDistSq = radius * radius;
        NodeRecord best = null;
        for (NodeRecord n : state().nodes()) {
            double dSq = n.pos.distSqr(pos);
            if (dSq <= bestDistSq) {
                bestDistSq = dSq;
                best = n;
            }
        }
        return best == null ? Optional.empty() : Optional.of(new GraphNodeView(best));
    }

    @Override
    public int linkCount(String nodeId) {
        return queries.linkCount(state(), nodeId, EdgeKind.ROAD);
    }

    @Override
    public int linkCount(String nodeId, EdgeKind kind) {
        return queries.linkCount(state(), nodeId, kind);
    }

    @Override
    public Collection<GraphNode> junctions() {
        List<GraphNode> out = new ArrayList<>();
        CaravanGraphState g = state();
        for (String id : queries.junctions(g)) {
            NodeRecord n = g.node(id);
            if (n != null) out.add(new GraphNodeView(n));
        }
        return out;
    }

    @Override
    public boolean isJunction(String nodeId) {
        return linkCount(nodeId, EdgeKind.ROAD) >= 2;
    }

    @Override
    public ServiceTier serviceTier(String nodeId) {
        return queries.serviceTier(state(), nodeId);
    }

    @Override
    public String componentOf(String nodeId) {
        return queries.componentOf(state(), nodeId);
    }

    @Override
    public boolean reachable(String fromId, String toId) {
        return queries.reachable(state(), fromId, toId);
    }

    @Override
    public boolean hasWaterLink(String nodeId) {
        return linkCount(nodeId, EdgeKind.WATER) > 0;
    }

    @Override
    public boolean isWaterAdjacent(String nodeId) {
        NodeRecord n = state().node(nodeId);
        return n != null && n.waterAdjacent;
    }

    @Override
    public Route route(String fromId, String toId) {
        return queries.route(state(), fromId, toId);
    }

    @Override
    public double routeDistance(String fromId, String toId) {
        return queries.routeDistance(state(), fromId, toId);
    }

    @Override
    public List<OvernightLeg> legsBetweenOvernightStops() {
        return queries.legsBetweenOvernightStops(state(), null);
    }

    @Override
    public List<OvernightLeg> legsBetweenOvernightStops(List<String> routeNodeIds) {
        return queries.legsBetweenOvernightStops(state(), routeNodeIds);
    }

    @Override
    public Optional<String> destinationName(String nodeId) {
        NodeRecord n = state().node(nodeId);
        return (n == null || n.name == null) ? Optional.empty() : Optional.of(n.name);
    }
}
