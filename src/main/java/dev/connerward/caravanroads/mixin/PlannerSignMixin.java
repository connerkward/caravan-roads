package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanServer;
import dev.connerward.caravanroads.graph.CaravanHooks;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.Planner;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Capture-only observer of the realised route distance an edge's signs display. Country Roads'
 * {@code Planner.decorate(EdgePlan)} computes {@code dist = round(length/10)*10} for edges of
 * length >= 40 and stamps it on both end signs; this recomputes the identical value (from the
 * public {@code EdgePlan.length()}) and reports it as the edge's sign distance. Does not touch
 * sign placement or text — pure observation.
 */
@Mixin(Planner.class)
public abstract class PlannerSignMixin {

    @Inject(method = "decorate", at = @At("HEAD"))
    private void caravanroads$onSign(EdgePlan p, CallbackInfo ci) {
        if (p == null || p.edge == null) {
            return;
        }
        int n = p.length();
        if (n < 40) {
            return; // matches Planner.decorate's own early-out; no signs placed, nothing to report
        }
        int dist = Math.round((float) n / 10.0f) * 10;
        ServerLevel level = CaravanServer.overworld();
        if (level != null) {
            CaravanHooks.onSign(level, p.edge, dist);
        }
    }
}
