// Sonnet · Claude Code · local
package dev.connerward.caravanroads.api.impl;

import dev.connerward.caravanroads.api.EdgeKind;
import dev.connerward.caravanroads.api.EdgeStatus;
import dev.connerward.caravanroads.api.EndpointApi;
import dev.connerward.caravanroads.api.EndpointResult;
import dev.connerward.caravanroads.api.GraphIds;
import dev.connerward.caravanroads.api.ReservedKindException;
import dev.connerward.caravanroads.graph.CaravanGraphState;
import dev.connerward.caravanroads.graph.EdgeRecord;
import dev.connerward.caravanroads.graph.NodeRecord;
import dev.connerward.caravanroads.impl.InjectionBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@link EndpointApi} backed by {@link InjectionBridge} (Phase 1 owns the RoadNetwork/RouteSolver
 * coupling the actual spur-painting needs). Every method takes its own {@link ServerLevel}, so one
 * stateless instance serves every level.
 *
 * <p>When no {@link InjectionBridge} is installed (Phase 1 not loaded yet, or disabled), writes are
 * no-ops: {@code registerEndpoint} returns {@link EndpointResult#unconnected}, {@code ensureConnection}
 * returns {@code false}. A warning is logged once, not per call.
 */
public final class EndpointApiImpl implements EndpointApi {

    private static final Logger LOG = LoggerFactory.getLogger("countryroads/caravan");
    private static final AtomicBoolean WARNED = new AtomicBoolean(false);

    public EndpointApiImpl() {}

    private static void warnNoBridge() {
        if (WARNED.compareAndSet(false, true)) {
            LOG.warn("Caravan EndpointApi called with no InjectionBridge installed; endpoint/connection writes are no-ops until Phase 1 installs one.");
        }
    }

    @Override
    public EndpointResult registerEndpoint(ServerLevel level, BlockPos pos, String typeId, boolean autoConnect) {
        String id = typeId + ":" + UUID.randomUUID();
        return registerEndpoint(level, id, pos, typeId, autoConnect);
    }

    @Override
    public EndpointResult registerEndpoint(ServerLevel level, String id, BlockPos pos, String typeId, boolean autoConnect) {
        if (CaravanGraphState.get(level).node(id) != null) {
            throw new IllegalArgumentException("Caravan node id already registered: " + id);
        }
        InjectionBridge bridge = InjectionBridge.Holder.get();
        if (bridge == null) {
            warnNoBridge();
            return EndpointResult.unconnected(id);
        }
        return bridge.registerEndpoint(level, id, pos, typeId, autoConnect);
    }

    @Override
    public boolean ensureConnection(ServerLevel level, String fromId, String toId, boolean planImmediately) {
        InjectionBridge bridge = InjectionBridge.Holder.get();
        if (bridge == null) {
            warnNoBridge();
            return false;
        }
        return bridge.ensureConnection(level, fromId, toId, planImmediately);
    }

    @Override
    public EndpointResult registerEdgeStop(ServerLevel level, String edgeId, double distanceAlong, String typeId) {
        CaravanGraphState.get(level).addStop(edgeId, distanceAlong, typeId);
        // Stops aren't graph nodes; the synthetic id below is reported as "linked" to the edge it
        // sits on, which is the closest existing EndpointResult shape to "stop registered".
        String stopId = edgeId + "@" + distanceAlong;
        return EndpointResult.linked(stopId, edgeId);
    }

    @Override
    public boolean createEdge(ServerLevel level, String fromId, String toId, EdgeKind kind) {
        if (kind == EdgeKind.WATER) {
            throw new ReservedKindException(kind);
        }
        return ensureConnection(level, fromId, toId, true);
    }

    @Override
    public String registerVillage(ServerLevel level, long startChunkLong, BlockPos pos, String structureId, String source) {
        CaravanGraphState g = CaravanGraphState.get(level);
        String id = GraphIds.village(startChunkLong);
        boolean fresh = g.node(id) == null;
        // an existing node keeps its position (Country Roads' value wins)
        NodeRecord n = new NodeRecord(id, fresh && pos != null ? pos.immutable() : null, "VILLAGE");
        n.villageKey = startChunkLong;
        n.hasVillageKey = true;
        n.overnightCapable = true;
        if (structureId != null && !structureId.isEmpty()) n.tags.add("structure:" + structureId);
        if (source != null && !source.isEmpty()) n.tags.add("source:" + source);
        g.upsertNode(n);
        if (fresh) g.fireChanged(level, Set.of(id), Set.of());
        return id;
    }

    @Override
    public boolean markWaterAdjacent(ServerLevel level, String nodeId, BlockPos waterAnchor) {
        CaravanGraphState g = CaravanGraphState.get(level);
        NodeRecord n = g.node(nodeId);
        if (n == null) return false;
        n.waterAdjacent = true;
        n.waterAnchor = waterAnchor == null ? null : waterAnchor.immutable();
        g.upsertNode(n); // setDirty
        g.fireChanged(level, Set.of(nodeId), Set.of());
        return true;
    }

    @Override
    public boolean createWaterEdge(ServerLevel level, String fromId, String toId, List<BlockPos> polyline,
                                   int maxVesselClass, int bottleneckWidth, int bottleneckDepth) {
        CaravanGraphState g = CaravanGraphState.get(level);
        if (g.node(fromId) == null || g.node(toId) == null) return false;
        EdgeRecord e = new EdgeRecord();
        e.id = GraphIds.waterEdge(fromId, toId);
        e.nodeA = fromId;
        e.nodeB = toId;
        e.kind = EdgeKind.WATER;
        e.status = EdgeStatus.PAINTED; // the water already exists; CR neither routes nor paints it
        e.polyline = polyline == null ? new ArrayList<>() : new ArrayList<>(polyline);
        e.recomputeLength();
        e.maxVesselClass = maxVesselClass;
        e.bottleneckWidth = bottleneckWidth;
        e.bottleneckDepth = bottleneckDepth;
        g.upsertEdge(e); // setDirty
        g.fireChanged(level, Set.of(fromId, toId), Set.of(e.id));
        return true;
    }

    @Override
    public boolean addNodeTags(ServerLevel level, String nodeId, java.util.Collection<String> tags) {
        CaravanGraphState g = CaravanGraphState.get(level);
        NodeRecord n = g.node(nodeId);
        if (n == null) return false;
        boolean changed = false;
        for (String t : tags) if (t != null && !t.isEmpty() && n.tags.add(t)) changed = true;
        if (changed) {
            g.upsertNode(n); // setDirty
            g.fireChanged(level, Set.of(nodeId), Set.of());
        }
        return true;
    }
}
