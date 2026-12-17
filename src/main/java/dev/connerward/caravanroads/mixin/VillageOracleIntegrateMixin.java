package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.crsupport.VillageIntegrate;
import io.github.profetgit.countryroads.world.VillageOracle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** {@code villagesIntegrateRoads}: remember which structure each footprint belongs to, so the road mask can filter the right ones. */
@Mixin(value = VillageOracle.class, remap = false, priority = 2000)
public abstract class VillageOracleIntegrateMixin {
    @Inject(method = "footprint", at = @At("RETURN"))
    private void caravanroads$integrateId(VillageOracle.Village v, CallbackInfoReturnable<VillageOracle.Footprint> cir) {
        if (CaravanConfig.get().villagesIntegrateRoads) VillageIntegrate.record(cir.getReturnValue(), v);
    }
}
