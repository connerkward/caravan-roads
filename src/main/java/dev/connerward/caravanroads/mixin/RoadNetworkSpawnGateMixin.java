package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.SpawnGate;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code spawnGateNoWait} (MM-223, default OFF): near spawn, {@code plansReady} answers "not ready" instead of computing the
 * region's plans on a chunk worker; see {@link SpawnGate}. No-op while the flag is off.
 */
@Mixin(value = RoadNetwork.class, remap = false)
public abstract class RoadNetworkSpawnGateMixin {
    @Shadow @Final public net.minecraft.server.level.ServerLevel level;

    @Inject(method = "plansReady(III)Z", at = @At("HEAD"), cancellable = true)
    private void caravanroads$spawnGate(int cx, int cz, int margin, CallbackInfoReturnable<Boolean> cir) {
        if (SpawnGate.answerNotReady((RoadNetwork) (Object) this, level, cx, cz, margin)) cir.setReturnValue(false);
    }
}
