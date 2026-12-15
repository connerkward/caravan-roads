package dev.connerward.caravanroads.impl;

import dev.connerward.caravanroads.api.EdgeKind;
import dev.connerward.caravanroads.api.Gap;
import dev.connerward.caravanroads.api.OvernightLeg;
import dev.connerward.caravanroads.api.Route;
import dev.connerward.caravanroads.api.ServiceTier;
import dev.connerward.caravanroads.graph.CaravanGraphState;
import dev.connerward.caravanroads.graph.EdgeRecord;
import dev.connerward.caravanroads.graph.NodeRecord;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeSet;

/**
 * Phase-3 pure-graph algorithms over {@link CaravanGraphState}: connectivity/degree, Dijkstra
 * routing, and the two Inns-audit spacing queries (overnight legs, edge-stop gaps).
 *
 * <p>All connectivity/degree/routing here operates over {@link EdgeKind#ROAD} edges only. WATER edges
 * (published by ports, see docs/GRAPH_CONTRACT.md) are counted only by {@code linkCount(id, WATER)}.
 * Every method is null-safe: a missing node/edge id, a null graph, or a null/empty collection
 * argument yields an empty/sentinel result (0, {@code NONE}, {@code false}, {@link Route#EMPTY},
 * a negative distance, or an empty list) — never a {@code NullPointerException} or thrown error.
 *
 * <h2>{@code legsBetweenOvernightStops} — exact definition</h2>
 * An "overnight-capable" node is one where {@code NodeRecord.overnightCapable} is {@code true},
 * or {@code type} is {@code "VILLAGE"} or {@code "INN"} (the OR covers nodes whose flag was never
 * explicitly set but whose type implies capability, and nodes of any other type explicitly
 * flagged capable).
 *
 * <ul>
 *   <li><b>Ordered-route mode</b> ({@code routeNodeIds} non-null/non-empty): walk the given node
 *       ids in order, summing {@code EdgeRecord.lengthBlocks} for the direct edge between each
 *       consecutive pair (looked up via {@code EdgeRecord.edgeId}; a missing edge contributes 0
 *       and is simply not added to the leg's edge list — the walk never throws). Every time an
 *       overnight-capable node is visited, if a previous overnight-capable node was already seen
 *       on this walk, emit one {@link OvernightLeg} from that previous node to this one carrying
 *       the summed distance and edge ids accumulated since the previous overnight node, then reset
 *       the accumulator. This yields exactly the leg-by-leg breakdown of one concrete route.</li>
 *   <li><b>Whole-graph mode</b> ({@code routeNodeIds} null/empty): for every overnight-capable
 *       node {@code s}, run Dijkstra outward over ROAD edges, but treat every OTHER
 *       overnight-capable node reached as a dead end — once such a node is finalized, its
 *       neighbors are never relaxed/expanded. Because Dijkstra finalizes nodes in increasing
 *       distance order, this yields, per branch of the shortest-path tree rooted at {@code s},
 *       the nearest overnight-capable node reachable with no OTHER overnight-capable node
 *       strictly between them on that path — i.e. exactly the direct overnight-to-overnight legs
 *       an Inns-spacing audit needs (the segments that must not exceed the 2,000/3,000-block
 *       standard). Each unordered pair is emitted once (deduped via the sorted node-id pair key),
 *       since the leg from A to B and from B to A on the same stretch is the same leg.</li>
 * </ul>
 */
public final class GraphQueriesImpl implements GraphQueries {

    public GraphQueriesImpl() {}

    // ------------------------------------------------------------------
    // degree / service tier / components
    // ------------------------------------------------------------------

    @Override
    public int linkCount(CaravanGraphState g, String nodeId, EdgeKind kind) {
        if (g == null || nodeId == null || kind == null) return 0;
        int count = 0;
        for (EdgeRecord e : g.edgesOf(nodeId)) {
            if (e != null && e.kind == kind) count++;
        }
        return count;
    }

    @Override
    public List<String> junctions(CaravanGraphState g) {
        if (g == null) return List.of();
        List<String> out = new ArrayList<>();
        for (NodeRecord n : g.nodes()) {
            if (n == null || n.id == null) continue;
            if (linkCount(g, n.id, EdgeKind.ROAD) >= 2) out.add(n.id);
        }
        return out;
    }

    @Override
    public ServiceTier serviceTier(CaravanGraphState g, String nodeId) {
        if (g == null || nodeId == null) return ServiceTier.NONE;
        int degree = linkCount(g, nodeId, EdgeKind.ROAD);
        if (degree >= 2) return ServiceTier.JUNCTION;
        if (degree == 1) return ServiceTier.LINKED;
        return ServiceTier.NONE;
    }

    @Override
    public String componentOf(CaravanGraphState g, String nodeId) {
        if (g == null || nodeId == null) return null;
        Set<String> component = roadComponent(g, nodeId);
        String min = null;
        for (String id : component) {
            if (min == null || id.compareTo(min) < 0) min = id;
        }
        return min;
    }

    @Override
    public boolean reachable(CaravanGraphState g, String fromId, String toId) {
        if (g == null || fromId == null || toId == null) return false;
        if (fromId.equals(toId)) return true;
        return roadComponent(g, fromId).contains(toId);
    }

    // ------------------------------------------------------------------
    // routing
    // ------------------------------------------------------------------

    @Override
    public Route route(CaravanGraphState g, String fromId, String toId) {
        if (g == null || fromId == null || toId == null) return Route.EMPTY;
        if (fromId.equals(toId)) return new Route(List.of(), List.of(fromId), 0.0);

        Map<String, List<EdgeRecord>> adj = buildRoadAdjacency(g);
        Map<String, Double> dist = new HashMap<>();
        Map<String, String> prevNode = new HashMap<>();
        Map<String, String> prevEdge = new HashMap<>();
        Set<String> finalized = new HashSet<>();
        PriorityQueue<String> pq = new PriorityQueue<>(
                Comparator.comparingDouble(id -> dist.getOrDefault(id, Double.POSITIVE_INFINITY)));

        dist.put(fromId, 0.0);
        pq.add(fromId);

        while (!pq.isEmpty()) {
            String u = pq.poll();
            if (!finalized.add(u)) continue;
            if (u.equals(toId)) break;
            for (EdgeRecord e : adj.getOrDefault(u, List.of())) {
                String other = other(e, u);
                if (other == null || finalized.contains(other)) continue;
                double candidate = dist.get(u) + Math.max(0.0, e.lengthBlocks);
                if (candidate < dist.getOrDefault(other, Double.POSITIVE_INFINITY)) {
                    dist.put(other, candidate);
                    prevNode.put(other, u);
                    prevEdge.put(other, e.id);
                    pq.add(other);
                }
            }
        }

        if (!dist.containsKey(toId)) return Route.EMPTY;

        List<String> nodeIds = new ArrayList<>();
        List<String> edgeIds = new ArrayList<>();
        String cur = toId;
        nodeIds.add(cur);
        while (!cur.equals(fromId)) {
            String pe = prevEdge.get(cur);
            String pn = prevNode.get(cur);
            if (pe == null || pn == null) return Route.EMPTY; // defensive: broken chain
            edgeIds.add(pe);
            nodeIds.add(pn);
            cur = pn;
        }
        Collections.reverse(nodeIds);
        Collections.reverse(edgeIds);
        return new Route(edgeIds, nodeIds, dist.get(toId));
    }

    @Override
    public double routeDistance(CaravanGraphState g, String fromId, String toId) {
        if (g == null || fromId == null || toId == null) return -1.0;
        if (fromId.equals(toId)) return 0.0;
        Route r = route(g, fromId, toId);
        return r.isEmpty() ? -1.0 : r.distance();
    }

    // ------------------------------------------------------------------
    // overnight legs (Inns audit)
    // ------------------------------------------------------------------

    @Override
    public List<OvernightLeg> legsBetweenOvernightStops(CaravanGraphState g, List<String> routeNodeIds) {
        if (g == null) return List.of();
        if (routeNodeIds != null && !routeNodeIds.isEmpty()) {
            return legsAlongRoute(g, routeNodeIds);
        }
        return legsWholeGraph(g);
    }

    /** Ordered-route mode: see class javadoc. */
    private List<OvernightLeg> legsAlongRoute(CaravanGraphState g, List<String> routeNodeIds) {
        List<OvernightLeg> legs = new ArrayList<>();
        String lastOvernightId = null;
        double accDist = 0.0;
        List<String> accEdges = new ArrayList<>();

        for (int i = 0; i < routeNodeIds.size(); i++) {
            String id = routeNodeIds.get(i);
            if (id == null) continue;

            if (i > 0) {
                String prevId = routeNodeIds.get(i - 1);
                if (prevId != null) {
                    EdgeRecord e = g.edge(EdgeRecord.edgeId(prevId, id));
                    if (e != null) {
                        accDist += Math.max(0.0, e.lengthBlocks);
                        accEdges.add(e.id);
                    }
                }
            }

            NodeRecord node = g.node(id);
            if (isOvernightCapable(node)) {
                if (lastOvernightId != null) {
                    legs.add(new OvernightLeg(lastOvernightId, id, accDist, List.copyOf(accEdges)));
                }
                lastOvernightId = id;
                accDist = 0.0;
                accEdges = new ArrayList<>();
            }
        }
        return legs;
    }

    /** Whole-graph mode: see class javadoc. */
    private List<OvernightLeg> legsWholeGraph(CaravanGraphState g) {
        Set<String> overnightIds = new TreeSet<>();
        for (NodeRecord n : g.nodes()) {
            if (isOvernightCapable(n)) overnightIds.add(n.id);
        }
        if (overnightIds.size() < 2) return List.of();

        Map<String, List<EdgeRecord>> adj = buildRoadAdjacency(g);
        Set<String> seenPairs = new HashSet<>();
        List<OvernightLeg> legs = new ArrayList<>();

        for (String s : overnightIds) {
            Map<String, Double> dist = new HashMap<>();
            Map<String, String> prevNode = new HashMap<>();
            Map<String, String> prevEdge = new HashMap<>();
            Set<String> finalized = new HashSet<>();
            PriorityQueue<String> pq = new PriorityQueue<>(
                    Comparator.comparingDouble(id -> dist.getOrDefault(id, Double.POSITIVE_INFINITY)));

            dist.put(s, 0.0);
            pq.add(s);

            while (!pq.isEmpty()) {
                String u = pq.poll();
                if (!finalized.add(u)) continue;

                if (!u.equals(s) && overnightIds.contains(u)) {
                    // Dead end: this is the nearest overnight node on this branch. Record the
                    // leg (once per unordered pair) and do not expand past it.
                    String pairKey = EdgeRecord.edgeId(s, u);
                    if (seenPairs.add(pairKey)) {
                        legs.add(new OvernightLeg(s, u, dist.get(u), reconstructEdges(s, u, prevNode, prevEdge)));
                    }
                    continue;
                }

                for (EdgeRecord e : adj.getOrDefault(u, List.of())) {
                    String other = other(e, u);
                    if (other == null || finalized.contains(other)) continue;
                    double candidate = dist.get(u) + Math.max(0.0, e.lengthBlocks);
                    if (candidate < dist.getOrDefault(other, Double.POSITIVE_INFINITY)) {
                        dist.put(other, candidate);
                        prevNode.put(other, u);
                        prevEdge.put(other, e.id);
                        pq.add(other);
                    }
                }
            }
        }
        return legs;
    }

    private List<String> reconstructEdges(String from, String to, Map<String, String> prevNode, Map<String, String> prevEdge) {
        List<String> edgeIds = new ArrayList<>();
        String cur = to;
        while (!cur.equals(from)) {
            String pe = prevEdge.get(cur);
            String pn = prevNode.get(cur);
            if (pe == null || pn == null) break; // defensive: broken chain
            edgeIds.add(pe);
            cur = pn;
        }
        Collections.reverse(edgeIds);
        return edgeIds;
    }

    private static boolean isOvernightCapable(NodeRecord n) {
        if (n == null) return false;
        return n.overnightCapable || "VILLAGE".equals(n.type) || "INN".equals(n.type);
    }

    // ------------------------------------------------------------------
    // edge-stop gaps (rest/waymark spacing audit)
    // ------------------------------------------------------------------

    @Override
    public List<Gap> gapsAlong(CaravanGraphState g, String edgeId, Set<String> capableTypes) {
        if (g == null || edgeId == null) return List.of();
        EdgeRecord edge = g.edge(edgeId);
        if (edge == null) return List.of();

        Set<String> types = capableTypes == null ? Set.of() : capableTypes;
        double length = Math.max(0.0, edge.lengthBlocks);

        List<Double> stopDists = new ArrayList<>();
        for (CaravanGraphState.Stop stop : g.stops(edgeId)) {
            if (stop == null || stop.typeId() == null) continue;
            if (!types.contains(stop.typeId())) continue;
            stopDists.add(Math.max(0.0, Math.min(length, stop.dist())));
        }
        Collections.sort(stopDists);

        List<Gap> gaps = new ArrayList<>();
        double prev = 0.0;
        for (double d : stopDists) {
            gaps.add(new Gap(prev, d, d - prev));
            prev = d;
        }
        gaps.add(new Gap(prev, length, length - prev));
        return gaps;
    }

    // ------------------------------------------------------------------
    // shared helpers
    // ------------------------------------------------------------------

    private static Map<String, List<EdgeRecord>> buildRoadAdjacency(CaravanGraphState g) {
        Map<String, List<EdgeRecord>> adj = new HashMap<>();
        if (g == null) return adj;
        for (EdgeRecord e : g.edges()) {
            if (e == null || e.kind != EdgeKind.ROAD) continue;
            if (e.nodeA == null || e.nodeB == null) continue;
            adj.computeIfAbsent(e.nodeA, k -> new ArrayList<>()).add(e);
            adj.computeIfAbsent(e.nodeB, k -> new ArrayList<>()).add(e);
        }
        return adj;
    }

    private static String other(EdgeRecord e, String nodeId) {
        if (e == null || nodeId == null) return null;
        if (nodeId.equals(e.nodeA)) return e.nodeB;
        if (nodeId.equals(e.nodeB)) return e.nodeA;
        return null;
    }

    private static Set<String> roadComponent(CaravanGraphState g, String start) {
        Map<String, List<EdgeRecord>> adj = buildRoadAdjacency(g);
        Set<String> visited = new HashSet<>();
        Deque<String> stack = new ArrayDeque<>();
        visited.add(start);
        stack.push(start);
        while (!stack.isEmpty()) {
            String u = stack.pop();
            for (EdgeRecord e : adj.getOrDefault(u, List.of())) {
                String other = other(e, u);
                if (other != null && visited.add(other)) stack.push(other);
            }
        }
        return visited;
    }
}
