package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.CityRoute;
import dev.connerward.caravanroads.crsupport.LostCitiesBridge;
import dev.connerward.caravanroads.crsupport.LostCityGate;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.Planner;
import io.github.profetgit.countryroads.world.TerrainSampler;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * {@code CaravanConfig.lostCitiesRouteAround}, plan half ({@link RouterLostCityMixin} bends the route): a finished plan that
 * still runs through a city chunk, or that detours more than {@link CityRoute#MAX_DETOUR}x the straight line to get round
 * a city, is dropped (null = Country Roads' "no route") with a log line, instead of being painted and left as stubs.
 * Plans are per region and cached, so this runs before the plan is cached.
 */
@Mixin(Planner.class)
public abstract class PlannerLostCityMixin {
    @Shadow @Final private TerrainSampler terrain;

    /** Switches the router's city veto on for this edge only when a city lies within {@link CityRoute#BAND} chunks of its straight line. */
    @Inject(method = "plan(Lio/github/profetgit/countryroads/plan/Edge;Ljava/util/List;)Lio/github/profetgit/countryroads/plan/EdgePlan;",
            at = @At("HEAD"))
    private void caravanroads$lostCityBand(Edge e, List<EdgePlan> trunks, CallbackInfoReturnable<EdgePlan> cir) {
        LostCityGate.ACTIVE.set(false);
        if (!CaravanConfig.get().lostCitiesRouteAround || !LostCitiesBridge.present()) return;
        ServerLevel level = LostCityGate.level(this.terrain);
        if (level == null) return;
        LostCityGate.ACTIVE.set(CityRoute.straightMeetsCity(e.a().pos().getX(), e.a().pos().getZ(), e.b().pos().getX(), e.b().pos().getZ(),
                CityRoute.BAND, LostCityGate.cities(level)));
    }

    @Inject(method = "plan(Lio/github/profetgit/countryroads/plan/Edge;Ljava/util/List;)Lio/github/profetgit/countryroads/plan/EdgePlan;",
            at = @At("RETURN"), cancellable = true)
    private void caravanroads$lostCity(Edge e, List<EdgePlan> trunks, CallbackInfoReturnable<EdgePlan> cir) {
        boolean near = LostCityGate.ACTIVE.get();
        LostCityGate.ACTIVE.set(false);
        EdgePlan p = cir.getReturnValue();
        if (!near || p == null || !CaravanConfig.get().lostCitiesRouteAround || !LostCitiesBridge.present()) return;
        ServerLevel level = LostCityGate.level(this.terrain);
        if (level == null) return;
        String why = CityRoute.dropReason(p.x, p.z, e.a().pos().getX(), e.a().pos().getZ(), e.b().pos().getX(), e.b().pos().getZ(),
                LostCityGate.cities(level));
        if (why != null) {
            CaravanRoads.LOG.info("CR-LOSTCITY-ROUTE road {} -> {} dropped: {}", e.a().pos().toShortString(), e.b().pos().toShortString(), why);
            cir.setReturnValue(null);
        }
    }
}
