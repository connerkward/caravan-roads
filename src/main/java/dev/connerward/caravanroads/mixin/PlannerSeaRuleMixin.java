package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.SeaRule;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.Planner;
import io.github.profetgit.countryroads.world.TerrainSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * MM-D511 Q211: the sea rule on every finished plan, kept or new chunks (see {@link SeaRule}). Water comes from the same
 * sampler the planner used (the real-ground table in kept chunks, seed noise elsewhere). A crossing longer than
 * seaMaxBridgeSpan refuses the plan; a shorter one is bridge along its whole length (fill, causeway and boardwalk
 * points inside it become bridge points with the deck lifted above the water).
 */
@Mixin(Planner.class)
public abstract class PlannerSeaRuleMixin {
    @Shadow @org.spongepowered.asm.mixin.Final private TerrainSampler terrain;

    @Inject(method = "plan(Lio/github/profetgit/countryroads/plan/Edge;Ljava/util/List;)Lio/github/profetgit/countryroads/plan/EdgePlan;",
            at = @At("RETURN"), cancellable = true)
    private void caravanroads$seaRule(Edge e, List<EdgePlan> trunks, CallbackInfoReturnable<EdgePlan> cir) {
        EdgePlan p = cir.getReturnValue();
        CaravanConfig cfg = CaravanConfig.get();
        if (p == null || !cfg.seaRules) return;
        int n = p.x.length;
        boolean[] wet = new boolean[n];
        TerrainSampler.Sample[] s = new TerrainSampler.Sample[n];
        for (int i = 0; i < n; i++) {
            s[i] = terrain.sample((int) Math.floor(p.x[i]), (int) Math.floor(p.z[i]));
            wet[i] = s[i] != null && s[i].wet();
        }
        List<SeaRule.Crossing> cs = SeaRule.crossings(wet, p.x, p.z, cfg.seaJoinGap);
        if (cs.isEmpty()) return;
        if (SeaRule.refuse(cs, cfg.seaMaxBridgeSpan)) {
            CaravanRoads.LOG.info("[caravanroads] sea rule: road {} -> {} refused, water crossing of {} blocks (max {})",
                    e.a().pos().toShortString(), e.b().pos().toShortString(), Math.round(SeaRule.longest(cs)), cfg.seaMaxBridgeSpan);
            cir.setReturnValue(null);
            return;
        }
        List<Integer> changed = SeaRule.promote(p.kind, cs);
        for (int i : changed) {
            if (s[i] != null && s[i].wet()) p.y[i] = SeaRule.deckY(p.y[i], s[i].water(), 3);
            if (p.bridgeWood != null && i > 0 && p.bridgeWood[i] == 0) p.bridgeWood[i] = p.bridgeWood[i - 1];
        }
        if (!changed.isEmpty()) {
            CaravanRoads.LOG.info("[caravanroads] sea rule: road {} -> {}: {} fill/walkway points over water rebuilt as bridge ({} crossing(s), longest {} blocks)",
                    e.a().pos().toShortString(), e.b().pos().toShortString(), changed.size(), cs.size(), Math.round(SeaRule.longest(cs)));
        }
    }
}
