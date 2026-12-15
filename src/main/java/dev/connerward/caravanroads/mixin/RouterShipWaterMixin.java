package dev.connerward.caravanroads.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.connerward.caravanroads.crsupport.ShipWaterGate;
import io.github.profetgit.countryroads.route.Router;
import io.github.profetgit.countryroads.world.TerrainSampler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Ship-water gate, coarse half ({@link ShipWaterGate}): while the gate is on, Country Roads' cell router may not step
 * into a 16-block cell whose centre is Small Ship water, or one a finished plan was caught crossing ship water in.
 * Gate off: the step cost is returned unchanged.
 */
@Mixin(Router.class)
public abstract class RouterShipWaterMixin {
    @Shadow @Final private TerrainSampler terrain;

    @WrapOperation(
            method = "route(IIIIDLjava/util/function/LongPredicate;Ljava/util/function/LongPredicate;)Lio/github/profetgit/countryroads/route/Router$Result;",
            at = @At(value = "INVOKE", target = "Lio/github/profetgit/countryroads/route/Router;stepCost(Lio/github/profetgit/countryroads/world/TerrainSampler$Sample;Lio/github/profetgit/countryroads/world/TerrainSampler$Sample;ZILio/github/profetgit/countryroads/world/TerrainSampler$Sample;Lio/github/profetgit/countryroads/world/TerrainSampler$Sample;Z)J"))
    private long caravanroads$shipWater(Router self, TerrainSampler.Sample a, TerrainSampler.Sample b, boolean diagonal, int turn,
                                        TerrainSampler.Sample left, TerrainSampler.Sample right, boolean perpDiagonal, Operation<Long> op,
                                        @Local(name = "ni") int ni, @Local(name = "nj") int nj) {
        long c = op.call(self, a, b, diagonal, turn, left, right, perpDiagonal);
        if (c < 0 || !ShipWaterGate.enabled) return c;
        if (ShipWaterGate.BLOCKED.contains(ShipWaterGate.cellKey(ni, nj))
                || b.wet() && ShipWaterGate.shipWater(this.terrain, ni * 16 + 8, nj * 16 + 8)) {
            ShipWaterGate.ROUTER_REFUSED.incrementAndGet();
            return -1L;
        }
        return c;
    }
}
