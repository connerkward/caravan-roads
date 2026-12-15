package dev.connerward.caravanroads.mixin;

import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/**
 * Exposes Country Roads' private {@code RoadNetwork.planWithRetries(Edge, List&lt;EdgePlan&gt;)} so the
 * add-on can reconstruct the fork's {@code RoadNetwork.demandEdge} (force-route an edge without
 * caching/admitting it) — see {@link dev.connerward.caravanroads.crsupport.CrAccess#demandEdge}.
 * {@code trunkDeps} and {@code plan} are already public on Country Roads; this is the only private
 * member the add-on needs.
 */
@Mixin(RoadNetwork.class)
public interface RoadNetworkInvoker {

    @Invoker("planWithRetries")
    EdgePlan caravanroads$planWithRetries(Edge e, List<EdgePlan> trunks);
}
