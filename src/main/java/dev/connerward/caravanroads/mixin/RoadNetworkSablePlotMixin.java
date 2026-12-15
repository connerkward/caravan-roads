package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.SablePlotSkip;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * The other way Country Roads plans in Sable's sub-level storage: chunk generation there (around a player seated in a
 * ragdoll, or anything else that loads those chunks) passes Country Roads' road gate, which computes the 512-block region's
 * edges, and that runs the village/structure oracles (modded town sites included). A region whose centre lies in
 * the plot grid gets no edges (no roads there), so nothing is planned or evaluated. {@link PrefetchSablePlotMixin} covers
 * the player-position scan; both follow {@code sablePlotSkip}.
 */
@Mixin(value = RoadNetwork.class, remap = false)
public abstract class RoadNetworkSablePlotMixin {
    @Shadow @Final public net.minecraft.server.level.ServerLevel level;

    @Inject(method = "computeRegion(II)Ljava/util/List;", at = @At("HEAD"), cancellable = true)
    private void caravanroads$noPlotRegion(int rx, int rz, CallbackInfoReturnable<List<Edge>> cir) {
        if (SablePlotSkip.regionInPlot(level, rx, rz)) cir.setReturnValue(new ArrayList<>());
    }

    @Inject(method = "fallbackCandidates(II)Ljava/util/List;", at = @At("HEAD"), cancellable = true)
    private void caravanroads$noPlotFallbacks(int rx, int rz, CallbackInfoReturnable<List<Edge>> cir) {
        if (SablePlotSkip.regionInPlot(level, rx, rz)) cir.setReturnValue(new ArrayList<>());
    }
}
