package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.RegionWarm;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** {@code prewarmRegions}: see {@link RegionWarm}. Every plan lookup for a chunk goes through the 4-arg pendingNear. */
@Mixin(value = RoadNetwork.class, remap = false)
public abstract class RoadNetworkPrewarmMixin {
    @Inject(method = "pendingNear(IIIJ)Ljava/util/List;", at = @At("HEAD"), require = 0)
    private void caravanroads$prewarm(int cx, int cz, int margin, long rank, CallbackInfoReturnable<List<CompletableFuture<?>>> cir) {
        try {
            RegionWarm.touch((RoadNetwork) (Object) this, cx, cz);
        } catch (Throwable ignored) {
        }
    }
}
