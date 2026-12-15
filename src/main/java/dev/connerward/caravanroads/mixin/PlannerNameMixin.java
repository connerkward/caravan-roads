package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.api.GraphIds;
import dev.connerward.caravanroads.graph.CaravanNames;
import io.github.profetgit.countryroads.paint.Palette;
import io.github.profetgit.countryroads.plan.NameGen;
import io.github.profetgit.countryroads.plan.Planner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The name-provider hook (AF6 C). Country Roads' {@code Planner.plan} names both ends of an edge with its own
 * {@code NameGen} right before {@code decorate} bakes the names into the sign decor. This routes each call through
 * {@link CaravanNames}: a registered provider (civ-layer's v2.1 tables) names new villages, existing names are kept,
 * and Country Roads' own name stays the fallback.
 */
@Mixin(Planner.class)
public abstract class PlannerNameMixin {

    @Redirect(method = "plan(Lio/github/profetgit/countryroads/plan/Edge;Ljava/util/List;Z[Z)Lio/github/profetgit/countryroads/plan/EdgePlan;", at = @At(value = "INVOKE",
            target = "Lio/github/profetgit/countryroads/plan/NameGen;name(JLio/github/profetgit/countryroads/paint/Palette$Surface;)Ljava/lang/String;"))
    private String caravanroads$name(long key, Palette.Surface surface) {
        String cr = NameGen.name(key, surface);
        return CaravanNames.resolve(GraphIds.village(key), key, surface == null ? "default" : surface.name(), cr);
    }
}
