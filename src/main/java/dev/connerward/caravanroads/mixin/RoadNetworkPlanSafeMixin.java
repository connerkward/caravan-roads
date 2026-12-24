package dev.connerward.caravanroads.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.PlanSafe;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Plan scheduler hang fix (gen12 stall, docs/INCIDENTS.md). Three layers, see {@link PlanSafe}:
 * 1. {@code trunkDeps} can no longer return a cycle (the cause).
 * 2. {@code planRaw} that throws after registering its future (a StackOverflowError deep in a chain) un-registers it and completes it with
 *    "no road", so no later join waits on a future nobody will complete.
 * 3. {@code plansNear} waits a bounded time per plan (10 min); a plan still missing is "no road here" for that chunk (retrofit paints it if the plan ever finishes), never a hung worker.
 */
@Mixin(value = RoadNetwork.class, remap = false)
public abstract class RoadNetworkPlanSafeMixin {
    @Shadow @Final private ConcurrentHashMap<Edge, CompletableFuture<EdgePlan>> plans;
    @Shadow public abstract boolean isPrimary(Edge e);
    @Shadow private static boolean shorter(Edge p, Edge q) { throw new AssertionError(); }

    @Inject(method = "trunkDeps(Lio/github/profetgit/countryroads/plan/Edge;)Ljava/util/List;", at = @At("RETURN"), cancellable = true)
    private void caravanroads$acyclicDeps(Edge e, CallbackInfoReturnable<List<Edge>> cir) {
        List<Edge> in = cir.getReturnValue();
        List<Edge> out = PlanSafe.acyclic(e, in, this::isPrimary, RoadNetworkPlanSafeMixin::shorter);
        if (out != in) {
            CaravanRoads.LOG.warn("plan deps: dropped {} dependency edge(s) of {} that were not primary or not shorter (they would form a dependency cycle)", in.size() - out.size(), e);
            cir.setReturnValue(out);
        }
    }

    @WrapMethod(method = "planRaw(Lio/github/profetgit/countryroads/plan/Edge;)Ljava/util/concurrent/CompletableFuture;")
    private CompletableFuture<EdgePlan> caravanroads$planRawSafe(Edge e, Operation<CompletableFuture<EdgePlan>> original) {
        try {
            return original.call(e);
        } catch (StackOverflowError | RuntimeException t) {
            CompletableFuture<EdgePlan> f = this.plans.get(e);
            if (f != null && !f.isDone()) {
                this.plans.remove(e, f);   // a later ask plans it again from a shallow stack
                f.complete(null);
                CaravanRoads.LOG.warn("plan {}: scheduling failed ({}), no road for now, will retry on the next ask", e, t.toString());
                return f;
            }
            throw t;
        }
    }

    @WrapOperation(method = "plansNear", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/CompletableFuture;join()Ljava/lang/Object;"))
    @SuppressWarnings("unchecked")
    private Object caravanroads$boundedJoin(CompletableFuture<?> f, Operation<Object> original) {
        return PlanSafe.await((CompletableFuture<Object>) f, PlanSafe.WAIT_MS,
                () -> CaravanRoads.LOG.error("plansNear: a road plan did not finish in {} ms; treating it as no road", PlanSafe.WAIT_MS));
    }
}
