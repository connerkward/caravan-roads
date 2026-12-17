package dev.connerward.caravanroads.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.crsupport.CityRoute;
import dev.connerward.caravanroads.crsupport.LostCitiesBridge;
import dev.connerward.caravanroads.crsupport.LostCityGate;
import io.github.profetgit.countryroads.route.Router;
import io.github.profetgit.countryroads.world.TerrainSampler;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * {@code CaravanConfig.lostCitiesRouteAround}: Country Roads' cell router may not step into a chunk within
 * {@link CityRoute#MARGIN} chunks of a Lost Cities city chunk (see {@link CityRoute}). Runs inside the route search, so it
 * is in force before the region's plan is cached. Flag off or no Lost Cities: the step cost is returned unchanged.
 */
@Mixin(Router.class)
public abstract class RouterLostCityMixin {
    @Shadow @Final private TerrainSampler terrain;

    @WrapOperation(
            method = "route(IIIIDLjava/util/function/LongPredicate;Ljava/util/function/LongPredicate;)Lio/github/profetgit/countryroads/route/Router$Result;",
            at = @At(value = "INVOKE", target = "Lio/github/profetgit/countryroads/route/Router;stepCost(Lio/github/profetgit/countryroads/world/TerrainSampler$Sample;Lio/github/profetgit/countryroads/world/TerrainSampler$Sample;ZILio/github/profetgit/countryroads/world/TerrainSampler$Sample;Lio/github/profetgit/countryroads/world/TerrainSampler$Sample;Z)J"))
    private long caravanroads$lostCity(Router self, TerrainSampler.Sample a, TerrainSampler.Sample b, boolean diagonal, int turn,
                                       TerrainSampler.Sample left, TerrainSampler.Sample right, boolean perpDiagonal, Operation<Long> op,
                                       @Local(name = "ni") int ni, @Local(name = "nj") int nj,
                                       @Local(name = "ai") int ai, @Local(name = "aj") int aj,
                                       @Local(name = "bi") int bi, @Local(name = "bj") int bj) {
        long c = op.call(self, a, b, diagonal, turn, left, right, perpDiagonal);
        if (c < 0 || !LostCityGate.ACTIVE.get() || !CaravanConfig.get().lostCitiesRouteAround || !LostCitiesBridge.present()) return c;
        ServerLevel level = LostCityGate.level(this.terrain);
        if (level == null) return c;
        return CityRoute.vetoed(ni, nj, ai, aj, bi, bj, LostCityGate.cities(level)) ? -1L : c;
    }
}
