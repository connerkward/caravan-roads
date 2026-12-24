package dev.connerward.caravanroads.impl;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.api.EdgeStatus;
import dev.connerward.caravanroads.api.EndpointResult;
import dev.connerward.caravanroads.graph.CaravanGraphState;
import dev.connerward.caravanroads.graph.EdgeRecord;
import dev.connerward.caravanroads.graph.GraphJsonExport;
import dev.connerward.caravanroads.graph.NodeRecord;
import dev.connerward.caravanroads.crsupport.CrAccess;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Phase-1 implementation of {@link InjectionBridge}. Node registration is unconditional and
 * always persisted (per {@link EndpointResult}'s contract: "the node is always created and
 * persisted"), independent of {@code graph.capture} — that config only gates CaravanHooks'
 * passive observation of Country Roads' own planning, not an explicit write call from another
 * mod. Auto-connect force-routes a spur via the new, additive {@link RoadNetwork#demandEdge}
 * entry point (synchronous terrain-aware planning, used to persist the edge immediately), and
 * separately kicks off {@link HousePaths#injectSpur} — the real, async Surveyor's Stake
 * survey-then-paint flow — to actually paint the spur into the world; once that lands, the
 * surveyed cells replace the demandEdge polyline and the edge flips to PAINTED (see
 * {@link #demandSpur} and {@link #applySurveyedSpur}).
 */
public final class InjectionBridgeImpl implements InjectionBridge {

    /** Sentinel structure id for injected (non-village) endpoints: resolves to no registered
     *  structure, so {@code VillageOracle.footprint()} returns a footprint with no streets/bands
     *  and Planner routes straight to/from the exact BlockPos (see {@code Planner.joinPoint}'s
     *  {@code best == null} fallback, and {@code Docking.connect} falling through to a no-op
     *  {@code toDoor} with no door walks). Never registered as a real structure anywhere. */
    private static final ResourceLocation INJECTED_STRUCTURE = ResourceLocation.fromNamespaceAndPath("countryroads", "caravan_injected");

    /** Installed by the mod entrypoint (Phase 2) at init. */
    public static void install() {
        InjectionBridge.Holder.set(new InjectionBridgeImpl());
    }

    @Override
    public EndpointResult registerEndpoint(ServerLevel level, String id, BlockPos pos, String typeId, boolean autoConnect) {
        String nodeId = (id == null || id.isBlank()) ? "inj:" + UUID.randomUUID() : id;
        CaravanGraphState g = CaravanGraphState.get(level);
        NodeRecord rec = new NodeRecord(nodeId, pos, typeId);
        g.upsertNode(rec);
        g.fireChanged(level, Set.of(nodeId), Set.of());

        if (!autoConnect) {
            GraphJsonExport.maybeExport(level, g);
            return EndpointResult.unconnected(nodeId);
        }

        NodeRecord nearest = nearestWithin(g, nodeId, pos, CaravanConfig.get().injectionReach);
        String spurEdgeId = nearest == null ? null : demandSpur(level, g, rec, nearest);
        if (spurEdgeId != null && CaravanConfig.get().spurPainting) {
            // v1: physical spur PAINTING is feature-flagged off (CaravanConfig.spurPainting). demandSpur
            // above routes + persists the spur as a PLANNED EdgeRecord (real terrain-aware polyline, no
            // blocks placed). Laying the actual blocks would reuse Country Roads' Surveyor's Stake state
            // machine (HousePaths.injectSpur / surveyNow / advanceInjection), which the fork added as new
            // methods on HousePaths — an add-on can't add them without reproducing that ~100-line tick-
            // driven flow via fragile invoker mixins. Deferred to a future release; see CaravanConfig.
            dev.connerward.caravanroads.CaravanRoads.LOG.info(
                "spurPainting enabled but physical spur painting is not available in this add-on build; "
                + "endpoint {} routed as a PLANNED edge only", nodeId);
        }
        GraphJsonExport.maybeExport(level, g);
        return spurEdgeId != null ? EndpointResult.linked(nodeId, spurEdgeId) : EndpointResult.noLink(nodeId);
    }

    @Override
    public boolean ensureConnection(ServerLevel level, String fromId, String toId, boolean planImmediately) {
        // `planImmediately` is honored trivially: demandSpur/RoadNetwork.demandEdge always plans
        // synchronously inline (there is no deferred/lazy path in this implementation to skip).
        CaravanGraphState g = CaravanGraphState.get(level);
        NodeRecord from = g.node(fromId);
        NodeRecord to = g.node(toId);
        if (from == null || to == null) {
            return false;
        }
        String edgeId = demandSpur(level, g, from, to);
        if (edgeId != null) {
            GraphJsonExport.maybeExport(level, g);
        }
        return edgeId != null;
    }

    /** Force-route + persist a {@link EdgeStatus#PLANNED} edge between {@code a} and {@code b}.
     *  Returns the persisted edge id, or null if routing failed (no path, or no RoadNetwork for
     *  this level — off-dimension/disabled). */
    private static String demandSpur(ServerLevel level, CaravanGraphState g, NodeRecord a, NodeRecord b) {
        if (a.id.equals(b.id)) {
            return null;   // MM-434: no road from a node to itself
        }
        RoadNetwork net = RoadNetwork.get(level);
        if (net == null) {
            return null;
        }
        Edge edge = Edge.of(villageFor(a), villageFor(b));
        EdgePlan plan;
        try {
            plan = CrAccess.demandEdge(net, edge);
        } catch (Exception ex) {
            return null;
        }
        if (plan == null) {
            return null;
        }
        EdgeRecord rec = toEdgeRecord(a.id, b.id, plan);
        g.upsertEdge(rec);
        g.fireChanged(level, Set.of(a.id, b.id), Set.of(rec.id));
        return rec.id;
    }

    /** Builds the persisted EdgeRecord from a real routed EdgePlan, using the graph's own node
     *  ids (NOT CaravanHooks' "cr:"-village-id scheme — see RoadNetwork.demandEdge's javadoc for
     *  why that scheme is deliberately not reused here). Mirrors CaravanHooks.onPlanReady's
     *  polyline-building, independently, for exactly that reason. */
    private static EdgeRecord toEdgeRecord(String idA, String idB, EdgePlan plan) {
        EdgeRecord e = new EdgeRecord();
        e.nodeA = idA;
        e.nodeB = idB;
        e.id = EdgeRecord.edgeId(idA, idB);
        int n = Math.min(plan.x.length, Math.min(plan.z.length, plan.y.length));
        for (int i = 0; i < n; i++) {
            e.polyline.add(new BlockPos((int) Math.round(plan.x[i]), Math.round(plan.y[i]), (int) Math.round(plan.z[i])));
        }
        e.recomputeLength();
        e.signDistance = (int) Math.round(plan.edge.length()); // provisional straight-line; no onSign path exists for injected spurs
        e.sharedCorridor = anyTrue(plan.shared);
        // Starts PLANNED (routed, not yet painted). HousePaths.injectSpur's onSurveyed callback
        // (see registerEndpoint -> applySurveyedSpur below) flips this to PAINTED once the
        // Surveyor's Stake flow actually lays the spur's blocks in the world.
        e.status = EdgeStatus.PLANNED;
        return e;
    }

    // (v1) applySurveyedSpur — the HousePaths.injectSpur onSurveyed callback that rebuilt an injected
    // spur's polyline from the real surveyed route and flipped it to PAINTED — is removed with the
    // physical spur-painting path (see registerEndpoint + CaravanConfig.spurPainting). Injected spurs
    // are persisted as PLANNED edges with their routed polyline; nothing in the add-on flips them to
    // PAINTED. Restore this method together with the stake-painting flow in a future release.

    private static boolean anyTrue(boolean[] a) {
        if (a == null) return false;
        for (boolean b : a) if (b) return true;
        return false;
    }

    /** Nearest existing node to {@code pos} within {@code reach} blocks (2D, excluding {@code excludeId}). */
    private static NodeRecord nearestWithin(CaravanGraphState g, String excludeId, BlockPos pos, int reach) {
        NodeRecord best = null;
        long bestD2 = (long) reach * (long) reach;
        for (NodeRecord n : g.nodes()) {
            if (n.pos == null || n.id.equals(excludeId)) continue;
            long dx = (long) n.pos.getX() - pos.getX();
            long dz = (long) n.pos.getZ() - pos.getZ();
            long d2 = dx * dx + dz * dz;
            if (d2 <= bestD2) {
                bestD2 = d2;
                best = n;
            }
        }
        return best;
    }

    /**
     * Reconstructs a {@link VillageOracle.Village} for a graph node so Planner's existing
     * terrain-routing machinery (which only knows Villages, never graph nodes) can be reused
     * unchanged. A real CR village (hasVillageKey, "structure:" tag from {@code
     * CaravanHooks.villageNode}) reconstructs to the exact structure+chunk+pos it was captured
     * from — same {@code Village.key()}, so it hits the same cached {@code
     * VillageOracle.footprint()} entry as the original. An injected endpoint (or a village node
     * with no recorded structure tag) gets the sentinel {@link #INJECTED_STRUCTURE}, which
     * resolves to no registered structure and routes straight to/from its exact BlockPos.
     *
     * <p>Known minor edge case: two injected endpoints that happen to land in the same 16x16
     * chunk share one cached (empty) footprint keyed by that chunk — harmless (the footprint only
     * trims an ~8-block radius around whichever of them was reconstructed first), but noted.
     */
    private static VillageOracle.Village villageFor(NodeRecord n) {
        if (n.hasVillageKey) {
            ResourceLocation structure = INJECTED_STRUCTURE;
            for (String tag : n.tags) {
                if (tag.startsWith("structure:")) {
                    ResourceLocation parsed = ResourceLocation.tryParse(tag.substring("structure:".length()));
                    if (parsed != null) structure = parsed;
                    break;
                }
            }
            return new VillageOracle.Village(structure, new ChunkPos(n.villageKey), n.pos);
        }
        return new VillageOracle.Village(INJECTED_STRUCTURE, new ChunkPos(n.pos), n.pos);
    }
}
