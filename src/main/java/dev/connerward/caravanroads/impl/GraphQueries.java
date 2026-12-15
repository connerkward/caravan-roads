package dev.connerward.caravanroads.impl;

import dev.connerward.caravanroads.api.EdgeKind;
import dev.connerward.caravanroads.api.Gap;
import dev.connerward.caravanroads.api.OvernightLeg;
import dev.connerward.caravanroads.api.Route;
import dev.connerward.caravanroads.api.ServiceTier;
import dev.connerward.caravanroads.graph.CaravanGraphState;

import java.util.List;
import java.util.Set;

/**
 * Phase-3 graph algorithms over a {@link CaravanGraphState}. Implemented by {@code GraphQueriesImpl};
 * the Phase-2 {@code RoadGraphView}/{@code PathView} delegate their connectivity/routing/spacing
 * methods here so the two phases can be built independently against this contract.
 */
public interface GraphQueries {

    /** ROAD-edge degree of a node (pass a kind to count that kind only; WATER = 0 in v1). */
    int linkCount(CaravanGraphState g, String nodeId, EdgeKind kind);

    /** Node ids with ROAD degree ≥ 2. */
    List<String> junctions(CaravanGraphState g);

    /** NONE / LINKED / JUNCTION from ROAD degree (water tier reported separately, false in v1). */
    ServiceTier serviceTier(CaravanGraphState g, String nodeId);

    /** Connected-component id over ROAD edges (e.g. the min node id in the component). */
    String componentOf(CaravanGraphState g, String nodeId);

    boolean reachable(CaravanGraphState g, String fromId, String toId);

    /** Dijkstra over lengthBlocks; {@link Route#EMPTY} when unreachable. */
    Route route(CaravanGraphState g, String fromId, String toId);

    /** Scalar convenience; negative when unreachable. */
    double routeDistance(CaravanGraphState g, String fromId, String toId);

    /** Legs between consecutive overnight-capable nodes; whole graph when routeNodeIds is null/empty. */
    List<OvernightLeg> legsBetweenOvernightStops(CaravanGraphState g, List<String> routeNodeIds);

    /** Arc-length gaps between consecutive capable edge-stops (and edge ends) of the given types. */
    List<Gap> gapsAlong(CaravanGraphState g, String edgeId, Set<String> capableTypes);
}
