package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.farmstead.Farmstead;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.world.TerrainSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observes the wheat fields Country Roads plans for an edge ({@code FieldPlanner.plan} fills {@code EdgePlan.fields}) and
 * queues them for the farmstead service (MM-D507 Q193: a small farmhouse and one farmer beside a lone field). Planner
 * threads only enqueue; all world work happens on the server thread later. Also offers the edge's road-building spots
 * ({@code RoadBuilding}, MM-D558). Does not alter planning or painting.
 */
@Mixin(targets = "io.github.profetgit.countryroads.plan.FieldPlanner", remap = false)
public abstract class FieldPlannerFarmsteadMixin {
    @Inject(method = "plan", at = @At("TAIL"))
    private static void caravanroads$fields(EdgePlan ep, TerrainSampler terrain, CallbackInfo ci) {
        try {
            Farmstead.offer(ep);
        } catch (RuntimeException ignored) {
            // never break road planning
        }
    }

    /** At HEAD, not TAIL: plan returns early for short edges and when fields are off, and road buildings need neither. */
    @Inject(method = "plan", at = @At("HEAD"))
    private static void caravanroads$roadBuildings(EdgePlan ep, TerrainSampler terrain, CallbackInfo ci) {
        try {
            dev.connerward.caravanroads.farmstead.RoadBuilding.offer(ep);
        } catch (RuntimeException ignored) {
            // never break road planning
        }
    }
}
