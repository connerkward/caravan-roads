package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.graph.SignCapture;
import io.github.profetgit.countryroads.plan.ChunkMask;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.paint.RoadPainter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Stashes the owning {@link ChunkMask} for the decor currently being painted into a ThreadLocal, so
 * {@link RoadPainterSignMixin} (at {@code hangingSign} TAIL, where the mask is no longer in scope)
 * can resolve which edge a sign belongs to. Pure observation — does not alter painting.
 */
@Mixin(RoadPainter.class)
public abstract class RoadPainterDecorMixin {

    @Inject(method = "decor", at = @At("HEAD"))
    private void caravanroads$onDecor(EdgePlan.Decor d, ChunkMask m, CallbackInfo ci) {
        SignCapture.CURRENT_MASK.set(m);
    }
}
