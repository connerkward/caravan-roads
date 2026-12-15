package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.ShipWaterGate;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.Planner;
import io.github.profetgit.countryroads.world.TerrainSampler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Ship-water gate, fine half ({@link ShipWaterGate}): a finished plan whose bridge, causeway or boardwalk stands over
 * Small Ship water has those router cells blocked and is planned again (the router then goes round), up to
 * {@link ShipWaterGate#MAX_REPLANS} times; a plan that still crosses is dropped (null = Country Roads' "no route").
 */
@Mixin(Planner.class)
public abstract class PlannerShipWaterMixin {
    @Shadow @Final private TerrainSampler terrain;

    private static final ThreadLocal<int[]> caravanroads$depth = ThreadLocal.withInitial(() -> new int[1]);

    @Inject(method = "plan(Lio/github/profetgit/countryroads/plan/Edge;Ljava/util/List;)Lio/github/profetgit/countryroads/plan/EdgePlan;",
            at = @At("RETURN"), cancellable = true)
    private void caravanroads$shipWater(Edge e, List<EdgePlan> trunks, CallbackInfoReturnable<EdgePlan> cir) {
        EdgePlan p = cir.getReturnValue();
        int[] depth = caravanroads$depth.get();
        if (!ShipWaterGate.enabled || p == null || depth[0] > 0) return;   // inner re-plans are judged by the outer loop
        depth[0]++;
        try {
            for (int round = 0; ; round++) {
                List<Long> cells = ShipWaterGate.crossings(this.terrain, p).stream().filter(ShipWaterGate.Crossing::ship)
                        .flatMap(c -> c.cells().stream()).distinct().toList();
                if (cells.isEmpty()) {
                    if (round > 0) {
                        ShipWaterGate.REROUTED.incrementAndGet();
                        cir.setReturnValue(p);
                    }
                    return;
                }
                if (round >= ShipWaterGate.MAX_REPLANS) {
                    ShipWaterGate.DROPPED.incrementAndGet();
                    CaravanRoads.LOG.info("[caravanroads] ship-water gate: road {} -> {} dropped, still crosses ship water after {} re-plans",
                            e.a().pos().toShortString(), e.b().pos().toShortString(), round);
                    cir.setReturnValue(null);
                    return;
                }
                ShipWaterGate.BLOCKED.addAll(cells);
                ShipWaterGate.REPLANS.incrementAndGet();
                p = ((Planner) (Object) this).plan(e, trunks);
                if (p == null) {
                    ShipWaterGate.DROPPED.incrementAndGet();
                    CaravanRoads.LOG.info("[caravanroads] ship-water gate: road {} -> {} dropped, no route round ship water ({} re-plans)",
                            e.a().pos().toShortString(), e.b().pos().toShortString(), round + 1);
                    cir.setReturnValue(null);
                    return;
                }
            }
        } finally {
            depth[0]--;
        }
    }
}
