package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.Thinning;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/**
 * Tiered-priority network thinning. Country Roads has no native priority — it routes to every
 * destination by proximity. This gates {@code RoadNetwork.plan(Edge)} with a DETERMINISTIC per-edge
 * dice (seeded off the edge, so the same roads survive every reload): an edge is kept with a chance
 * equal to the MINIMUM of its two endpoints' configured keep-chances (so a village↔ruin road is as
 * rare as ruins). A dropped edge returns a completed-null plan — Country Roads treats it exactly like
 * a route it couldn't build (no road painted, nothing captured). Default config (villageConnectChance
 * = 1.0, empty roadTiers) short-circuits immediately = exact stock behaviour.
 *
 * <p>Thinning is independent per edge, so at low chances some destinations can end up unconnected —
 * that's the intended "don't make the network too big" trade-off.
 */
@Mixin(RoadNetwork.class)
public abstract class RoadNetworkThinningMixin {

    @Inject(
        method = "plan(Lio/github/profetgit/countryroads/plan/Edge;)Ljava/util/concurrent/CompletableFuture;",
        at = @At("HEAD"), cancellable = true)
    private void caravanroads$thin(Edge e, CallbackInfoReturnable<CompletableFuture<EdgePlan>> cir) {
        if (!Thinning.keep(e)) {
            cir.setReturnValue(CompletableFuture.completedFuture(null)); // dropped — no road
        }
    }
}
