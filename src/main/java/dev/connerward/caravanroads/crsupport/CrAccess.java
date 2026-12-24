package dev.connerward.caravanroads.crsupport;

import dev.connerward.caravanroads.mixin.RoadNetworkInvoker;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.RoadNetwork;

import java.util.ArrayList;
import java.util.List;

/**
 * Add-on reconstruction of the fork's {@code RoadNetwork.demandEdge}: force-route an edge between
 * two villages using the exact same terrain-aware retry path every edge gets, WITHOUT caching it,
 * marking it primary, or adding it to any region's edge list. {@code trunkDeps} and {@code plan}
 * are public on Country Roads; {@code planWithRetries} is private, reached through the
 * {@link RoadNetworkInvoker} @Invoker. The returned {@link EdgePlan} has a real, terrain-correct
 * polyline and arc length. Used by endpoint injection and graph backfill.
 */
public final class CrAccess {

    private CrAccess() {}

    // While a demandEdge() call is running planWithRetries, suppress RoadNetworkCaptureMixin's
    // auto-capture: demandEdge is used by backfill (which captures with backfilled=true itself) and
    // by endpoint injection (which captures the edge under its OWN node ids), so letting the mixin
    // ALSO fire onPlanReady here would double-capture and lose the backfilled/own-id distinction.
    private static final ThreadLocal<Boolean> IN_DEMAND = ThreadLocal.withInitial(() -> Boolean.FALSE);

    public static boolean inDemand() {
        return IN_DEMAND.get();
    }

    public static EdgePlan demandEdge(RoadNetwork net, Edge e) {
        List<EdgePlan> trunks = new ArrayList<>();
        for (Edge d : net.trunkDeps(e)) {
            EdgePlan dp = PlanSafe.await(net.plan(d), PlanSafe.WAIT_MS);
            if (dp != null) {
                trunks.add(dp);
            }
        }
        IN_DEMAND.set(Boolean.TRUE);
        try {
            return ((RoadNetworkInvoker) (Object) net).caravanroads$planWithRetries(e, trunks);
        } finally {
            IN_DEMAND.set(Boolean.FALSE);
        }
    }

    /** planWithRetries with caller-supplied trunk plans (no cache, no capture): the ship-water trial plans each mode apart. */
    public static EdgePlan planUncached(RoadNetwork net, Edge e, List<EdgePlan> trunks) {
        IN_DEMAND.set(Boolean.TRUE);
        try {
            return ((RoadNetworkInvoker) (Object) net).caravanroads$planWithRetries(e, trunks);
        } finally {
            IN_DEMAND.set(Boolean.FALSE);
        }
    }
}
