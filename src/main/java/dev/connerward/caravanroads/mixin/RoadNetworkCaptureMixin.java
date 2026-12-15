package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanServer;
import dev.connerward.caravanroads.crsupport.CrAccess;
import dev.connerward.caravanroads.graph.CaravanHooks;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Capture-only observer. Fires once per completed {@link EdgePlan} as Country Roads routes it,
 * at the RETURN of {@code planWithRetries}. Filtered to ADMITTED (primary) edges only — {@code
 * planWithRetries} also runs for fallback candidates during fallback testing ({@code isPrimary ==
 * false} then), which must not pollute the graph with roads that never paint. This is the add-on
 * equivalent of the fork's interior {@code CaravanHooks.onPlanReady} call, moved to a named (non-
 * lambda) injection point so it is robust against recompilation. Does not alter the return value;
 * {@link CaravanHooks#onPlanReady} marshals the graph write to the server thread.
 */
@Mixin(RoadNetwork.class)
public abstract class RoadNetworkCaptureMixin {

    @Shadow
    public abstract boolean isPrimary(Edge e);

    @Inject(method = "planWithRetries", at = @At("RETURN"))
    private void caravanroads$onPlanReady(Edge e, List<EdgePlan> trunks, CallbackInfoReturnable<EdgePlan> cir) {
        EdgePlan plan = cir.getReturnValue();
        if (plan == null || CrAccess.inDemand() || !this.isPrimary(e)) {
            return;
        }
        ServerLevel level = CaravanServer.overworld();
        if (level != null) {
            CaravanHooks.onPlanReady(level, plan, false);
        }
    }
}
