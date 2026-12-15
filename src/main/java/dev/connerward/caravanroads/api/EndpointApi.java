package dev.connerward.caravanroads.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/**
 * Write-side endpoint injection with RoadWeaver semantics and Country Roads mechanics. Injected
 * endpoints become persisted graph nodes; auto-connect spurs are routed and painted by CR's normal
 * machinery (a spur is a road like any other).
 */
public interface EndpointApi {

    /** Register an endpoint with a generated id. */
    EndpointResult registerEndpoint(ServerLevel level, BlockPos pos, String typeId, boolean autoConnect);

    /**
     * Register an endpoint with a caller-supplied id (the Inns registry id becomes the node id).
     * Collisions are rejected loudly (implementations should throw {@link IllegalArgumentException}).
     */
    EndpointResult registerEndpoint(ServerLevel level, String id, BlockPos pos, String typeId, boolean autoConnect);

    /**
     * Demand an edge between two registered nodes regardless of RNG admission; routed/painted by the
     * same machinery. {@code planImmediately} forces the route solve now instead of at chunk-gating.
     */
    boolean ensureConnection(ServerLevel level, String fromId, String toId, boolean planImmediately);

    /** Register a stop at an arc-length position on an edge (waymark/rest), for {@link PathView#gapsAlong}. */
    EndpointResult registerEdgeStop(ServerLevel level, String edgeId, double distanceAlong, String typeId);

    /**
     * Create an edge of an explicit kind. {@link EdgeKind#ROAD} delegates to the normal connection
     * machinery; {@link EdgeKind#WATER} is rejected with {@link ReservedKindException} — WATER edges
     * must be created through {@link #createWaterEdge}, which carries the solved polyline + rating.
     */
    boolean createEdge(ServerLevel level, String fromId, String toId, EdgeKind kind);

    // --- maritime (ports -> caravan-roads seam; see caravan-roads/docs/GRAPH_CONTRACT.md) ---

    /**
     * Register (or find) the VILLAGE node for the village whose structure starts in chunk {@code startChunkLong}
     * ({@code ChunkPos.toLong()}). Its id is {@link GraphIds#village}, the same id Country Roads capture produces,
     * so the node merges with a later (or earlier) road capture. Idempotent: an existing node only gains the
     * {@code structure:<id>} / {@code source:<source>} tags. Returns the node id.
     */
    String registerVillage(ServerLevel level, long startChunkLong, BlockPos pos, String structureId, String source);

    /**
     * Mark an existing node water-adjacent — the signal that makes a village a <i>port town</i>
     * (civ-layer then adopts the {@code -port} name). {@code waterAnchor} is the navigable water point.
     * Returns false if the node is absent. Only a <i>placed</i> port should call this; an
     * evaluated-and-rejected village must not, or it would wrongly take the port name.
     */
    boolean markWaterAdjacent(ServerLevel level, String nodeId, BlockPos waterAnchor);

    /**
     * Create a {@link EdgeKind#WATER} edge from a caller-supplied, already-solved polyline plus its
     * vessel rating (the ports mod solved the water path; caravan-roads neither routes nor paints it,
     * so the edge is {@code PAINTED} immediately). {@code maxVesselClass}: 1 boat · 2 small ship · 3
     * Sable hull. The edge id is {@link GraphIds#waterEdge}; an existing edge with that id is replaced.
     * Returns false if either node is absent.
     */
    boolean createWaterEdge(ServerLevel level, String fromId, String toId, List<BlockPos> polyline,
                            int maxVesselClass, int bottleneckWidth, int bottleneckDepth);

    /**
     * Add free-form tags to an existing node (additive; existing tags are kept, nothing is cleared). Used by add-ons
     * that adopt another mod's settlement as a node and keep that mod's own name/ids as labels (e.g.
     * {@code label:mod:Port Marlow}, {@code mod:port:<id>}). Returns false if the node is absent.
     */
    default boolean addNodeTags(ServerLevel level, String nodeId, java.util.Collection<String> tags) {
        return false;
    }
}
