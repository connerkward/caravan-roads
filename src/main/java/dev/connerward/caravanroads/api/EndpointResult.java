package dev.connerward.caravanroads.api;

import java.util.Optional;

/**
 * Outcome of an endpoint registration. The node is always created and persisted; {@code linked}
 * reports whether an auto-connect spur was attached. When nothing was in reach the node is kept with
 * {@code noLink} set (the {@code NO_LINK} flag) — never silently dropped.
 */
public record EndpointResult(String nodeId, boolean linked, Optional<String> spurEdgeId, boolean noLink) {

    public static EndpointResult linked(String nodeId, String spurEdgeId) {
        return new EndpointResult(nodeId, true, Optional.of(spurEdgeId), false);
    }

    /** Node created but nothing was within injection reach to auto-connect to. */
    public static EndpointResult noLink(String nodeId) {
        return new EndpointResult(nodeId, false, Optional.empty(), true);
    }

    /** Node created with no auto-connect requested. */
    public static EndpointResult unconnected(String nodeId) {
        return new EndpointResult(nodeId, false, Optional.empty(), false);
    }
}
