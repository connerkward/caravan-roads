package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.PlanStats;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** {@code plannerStats}: one route hash per planned edge. Observes only. */
@Mixin(value = RoadNetwork.class, remap = false)
public abstract class RoadNetworkStatsMixin {
    @Inject(method = "planWithRetries(Lio/github/profetgit/countryroads/plan/Edge;Ljava/util/List;)Lio/github/profetgit/countryroads/plan/EdgePlan;", at = @At("RETURN"), require = 0)
    private void caravanroads$edgeHash(Edge k, List<EdgePlan> trunks, CallbackInfoReturnable<EdgePlan> cir) {
        if (!PlanStats.on()) return;
        PlanStats.edge(k.a().pos().getX(), k.a().pos().getZ(), k.b().pos().getX(), k.b().pos().getZ(), cir.getReturnValue());
    }
}
