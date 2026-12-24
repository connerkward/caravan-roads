package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.PlanStats;
import io.github.profetgit.countryroads.route.Router;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.LongPredicate;

/** {@code plannerStats}: counts cell-router searches. Observes only. */
@Mixin(value = Router.class, remap = false)
public abstract class RouterStatsMixin {
    private static final String SIG = "route(IIIIDLjava/util/function/LongPredicate;Ljava/util/function/LongPredicate;)Lio/github/profetgit/countryroads/route/Router$Result;";

    @Inject(method = SIG, at = @At("HEAD"), require = 0)
    private void caravanroads$routeIn(int ax, int az, int bx, int bz, double f, LongPredicate t, LongPredicate a, CallbackInfoReturnable<Router.Result> cir) {
        if (PlanStats.on()) PlanStats.T.get()[2] = System.nanoTime();
    }

    @Inject(method = SIG, at = @At("RETURN"), require = 0)
    private void caravanroads$routeOut(int ax, int az, int bx, int bz, double f, LongPredicate t, LongPredicate a, CallbackInfoReturnable<Router.Result> cir) {
        if (!PlanStats.on()) return;
        PlanStats.ROUTES.incrementAndGet();
        PlanStats.ROUTE_NS.addAndGet(System.nanoTime() - PlanStats.T.get()[2]);
        if (cir.getReturnValue() != null) PlanStats.EXPANSIONS.addAndGet(cir.getReturnValue().expansions());
    }
}
