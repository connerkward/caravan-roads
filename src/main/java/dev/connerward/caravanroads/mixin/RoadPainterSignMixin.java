package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.graph.SignCapture;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.paint.Palette;
import io.github.profetgit.countryroads.paint.RoadPainter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Captures the exact block position of each hanging gallows sign Country Roads places. The (x, y, z)
 * passed here is terrain-adjusted inside {@code gallows}, so it is the real sign-block position (not
 * the Decor's planned coords). Reads the ChunkMask stashed by {@link RoadPainterDecorMixin} to resolve
 * the owning edge and destination node. Pure observation — does not alter sign placement or text.
 */
@Mixin(RoadPainter.class)
public abstract class RoadPainterSignMixin {

    @Inject(method = "hangingSign", at = @At("TAIL"))
    private void caravanroads$onHangingSign(Palette.Wood wood, int x, int y, int z, EdgePlan.Decor d, CallbackInfo ci) {
        SignCapture.onSign(x, y, z, d);
    }
}
