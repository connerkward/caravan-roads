package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.crsupport.TownRoads;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.world.VillageOracle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;

/**
 * {@code roadsEndAtGates}: Country Roads' {@code Planner.sameWay} splices a new road onto an existing trunk that leaves the same
 * village in a similar direction, which skips {@code Docking.connect}, so the second road shares the first one's gate. While the
 * shared village is a gated town with a gate no road has used yet, the road is planned on its own (and {@code DockingKeepOutMixin}
 * then prefers the free gate).
 */
@Mixin(targets = "io.github.profetgit.countryroads.plan.Planner", remap = false)
public abstract class PlannerGateMixin {

    private static volatile Field caravanroads$trunkPlan;

    @Inject(method = "sameWay", at = @At("HEAD"), cancellable = true)
    private static void caravanroads$freeGate(@Coerce Object trunk, VillageOracle.Village a, VillageOracle.Village b, CallbackInfoReturnable<Boolean> cir) {
        CaravanConfig cfg = CaravanConfig.get();
        if (!cfg.roadsEndAtGates && !cfg.portTownGates) return;
        try {
            Field f = caravanroads$trunkPlan;
            if (f == null) { f = trunk.getClass().getDeclaredField("p"); f.setAccessible(true); caravanroads$trunkPlan = f; }
            Edge e = ((EdgePlan) f.get(trunk)).edge;
            for (VillageOracle.Village v : new VillageOracle.Village[]{a, b}) {
                if (!(v.equals(e.a()) || v.equals(e.b()))) continue;
                TownRoads.Town t = TownRoads.ofVillage(v.key());
                if (TownRoads.gatesOn(t, cfg) && !t.gates().isEmpty() && t.hasFreeGate()) { cir.setReturnValue(false); return; }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // leave Country Roads' answer
        }
    }
}
