package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.KeepGround;
import dev.connerward.caravanroads.crsupport.KeepRoads;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.Planner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** MM-D507: a plan whose points inside kept chunks are more than keepWaterRefusePercent water is refused (no road over the old sea). */
@Mixin(Planner.class)
public abstract class PlannerKeepWaterMixin {
    @Inject(method = "plan(Lio/github/profetgit/countryroads/plan/Edge;Ljava/util/List;)Lio/github/profetgit/countryroads/plan/EdgePlan;",
            at = @At("RETURN"), cancellable = true)
    private void caravanroads$keepWater(Edge e, List<EdgePlan> trunks, CallbackInfoReturnable<EdgePlan> cir) {
        EdgePlan p = cir.getReturnValue();
        KeepGround g = KeepGround.current();
        if (p == null || g == null) return;
        double max = CaravanConfig.get().keepWaterRefusePercent;
        if (max >= 100.0) return;
        if (KeepRoads.refuse(g, p.x, p.z, max)) {
            CaravanRoads.LOG.info("[caravanroads] keep-water: road {} -> {} refused, {}% of its kept-chunk points are water (max {}%)",
                    e.a().pos().toShortString(), e.b().pos().toShortString(), Math.round(KeepRoads.waterPercent(g, p.x, p.z)), max);
            cir.setReturnValue(null);
        }
    }
}
