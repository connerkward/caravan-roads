package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanRoads;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import io.github.profetgit.countryroads.world.VillageOracle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * MM-497: {@code RoadNetwork.pickFallback} threw NullPointerException in {@code root(map, village)}. Its union-find map is seeded from
 * {@code within(edge.a)} + {@code within(edge.b)}, and {@code within} reads the village oracle's memo. The real-generation check
 * ({@code RoadNetworkRealCheckMixin}) replaces or drops a village in that memo after an edge to it was already chosen and cached, so a road
 * can still name a village the oracle no longer returns (gen12 log: "real generation refuses windmill_hill at chunk [103, 10]", then 12 fallbacks for
 * edges naming that windmill_hill failed). The map has no entry for it, {@code Map.get} gives null, {@code null.equals} throws, and the fallback
 * future completes exceptionally ("Fallback for road ... failed").
 *
 * <p>An edge with an endpoint the oracle no longer holds is a road to a village that real generation does not build: there is nothing to
 * fall back from, so the answer is "no fallback" (the same null Country Roads returns when it has no candidate), without the exception.
 */
@Mixin(value = RoadNetwork.class, remap = false)
public abstract class RoadNetworkFallbackGuardMixin {
    @Shadow protected abstract List<VillageOracle.Village> within(VillageOracle.Village v, int r);

    private static final AtomicInteger CARAVANROADS$STALE = new AtomicInteger();

    @Inject(method = "pickFallback", at = @At("HEAD"), cancellable = true)
    private void caravanroads$staleEdge(Edge e, CallbackInfoReturnable<CompletableFuture<Edge>> cir) {
        if (e == null) return;
        boolean liveA = within(e.a(), RoadNetwork.RNG_MAX).contains(e.a());
        boolean liveB = within(e.b(), RoadNetwork.RNG_MAX).contains(e.b());
        if (liveA && liveB) return;
        if (CARAVANROADS$STALE.incrementAndGet() <= 200)
            CaravanRoads.LOG.info("CR-FALLBACK skipped for {}: {} no longer a village in the oracle (refused by the real-generation check)", e, liveA ? "b" : "a");
        cir.setReturnValue(CompletableFuture.completedFuture(null));
    }
}
