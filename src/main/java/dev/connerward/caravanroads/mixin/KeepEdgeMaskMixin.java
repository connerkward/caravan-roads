package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.KeepEdge;
import io.github.profetgit.countryroads.plan.ChunkMask;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** keepEdgeBufferChunks, painting backstop: every road column of a chunk in the band around the kept boundary is cleared. */
@Mixin(value = RoadNetwork.class, remap = false)
public abstract class KeepEdgeMaskMixin {
    @Inject(method = "mask(II)Lio/github/profetgit/countryroads/plan/ChunkMask;", at = @At("RETURN"))
    private void caravanroads$keepEdgeMask(int cx, int cz, CallbackInfoReturnable<ChunkMask> cir) {
        ChunkMask m = cir.getReturnValue();
        KeepEdge k = KeepEdge.current();
        if (m == null || k == null || m == ChunkMask.EMPTY || !m.any() || !k.inBand(cx, cz)) return;
        synchronized (m) { k.clear(cx, cz, m.in); }
    }
}
