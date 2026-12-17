package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.KeepEdge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.Camps;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** keepEdgeBufferChunks, structure backstop: no wayside camp start in a band chunk. */
@Mixin(value = Camps.class, remap = false)
public abstract class CampsKeepEdgeMixin {
    @Inject(method = "addStart(Lnet/minecraft/world/level/chunk/ChunkAccess;Lio/github/profetgit/countryroads/plan/EdgePlan;)V",
            at = @At("HEAD"), cancellable = true)
    private void caravanroads$keepEdgeCamp(ChunkAccess chunk, EdgePlan p, CallbackInfo ci) {
        KeepEdge k = KeepEdge.current();
        if (k != null && k.inBand(chunk.getPos().x, chunk.getPos().z)) ci.cancel();
    }
}
