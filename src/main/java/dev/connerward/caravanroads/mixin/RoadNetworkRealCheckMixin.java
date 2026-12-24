package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.OracleStore;
import dev.connerward.caravanroads.crsupport.RealCheck;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import io.github.profetgit.countryroads.world.VillageOracle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code oracleRunsRealGenerate} (MM-D616), the cheap form. Country Roads scans every candidate village of a region with
 * {@code findValidGenerationPoint} on predicted terrain, then chooses the region's edges. Real generation runs {@code Structure.generate} on real
 * terrain, and 46 of the 86 villages gen11's plan expected in generated chunks do not exist. Running the real check on every candidate costs a start
 * layout each (hours on a region); here it runs only for the villages that the chosen edges keep as road nodes, after the edges are chosen, on
 * Country Roads' scan pool: a refused village is replaced by what real generation keeps at that chunk (the next entry of its set, or nothing), the
 * edges are chosen again without it, and the verdicts are saved with the oracle store so a restart pays nothing.
 */
@Mixin(value = RoadNetwork.class, remap = false)
public abstract class RoadNetworkRealCheckMixin {
    @Shadow @Final public VillageOracle oracle;
    @Shadow protected abstract List<Edge> computeRegion(int rx, int rz);

    private static final ThreadLocal<Boolean> CARAVANROADS$INSIDE = new ThreadLocal<>();
    private static final AtomicInteger CARAVANROADS$CHECKED = new AtomicInteger(), CARAVANROADS$REFUSED = new AtomicInteger(), CARAVANROADS$CACHED = new AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicLong CARAVANROADS$NANOS = new java.util.concurrent.atomic.AtomicLong();

    @Inject(method = "computeRegion(II)Ljava/util/List;", at = @At("RETURN"), cancellable = true)
    private void caravanroads$realCheck(int rx, int rz, CallbackInfoReturnable<List<Edge>> cir) {
        if (!CaravanConfig.get().oracleRunsRealGenerate || CARAVANROADS$INSIDE.get() != null || !((Object) oracle instanceof RealCheck)) return;
        RealCheck rc = (RealCheck) (Object) oracle;
        CARAVANROADS$INSIDE.set(Boolean.TRUE);
        try {
            long t0 = System.nanoTime();
            List<Edge> out = cir.getReturnValue();
            ConcurrentHashMap<Long, Boolean>[] verdicts = OracleStore.verdicts(oracle);
            ConcurrentHashMap<Long, Optional<VillageOracle.Village>>[] memo = ((VillageOracleAccess) (Object) oracle).caravanroads$memo();
            int checked = 0, refused = 0, cached = 0;
            for (int round = 0; round < 8; round++) {
                Set<VillageOracle.Village> kept = new LinkedHashSet<>();
                for (Edge e : out) { kept.add(e.a()); kept.add(e.b()); }
                List<CompletableFuture<Boolean>> jobs = new ArrayList<>();
                for (VillageOracle.Village v : kept) {
                    int set = -1;
                    for (int i = 0; i < memo.length && set < 0; i++) { Optional<VillageOracle.Village> m = memo[i].get(v.key()); if (m != null && m.isPresent() && m.get().equals(v)) set = i; }
                    if (set < 0) continue;
                    if (verdicts[set].containsKey(v.key())) { cached++; continue; }
                    final int fs = set;
                    jobs.add(CompletableFuture.supplyAsync(() -> {
                        try {
                            Optional<VillageOracle.Village> real = rc.caravanroads$verify(fs, v.chunk());
                            memo[fs].put(v.key(), real);
                            verdicts[fs].put(v.key(), Boolean.TRUE);
                            return !(real.isPresent() && real.get().equals(v));
                        } catch (RuntimeException ex) {
                            CaravanRoads.LOG.warn("CR-ORACLE real check skipped for {}: {}", v.chunk(), ex.toString());
                            return false;
                        }
                    }, VillageOracleScanAccess.caravanroads$scan()));
                }
                if (jobs.isEmpty()) break;
                int changed = 0;
                for (CompletableFuture<Boolean> j : jobs) { checked++; if (j.join()) { refused++; changed++; } }
                if (changed == 0) break;
                out = computeRegion(rx, rz);   // the guard above keeps this call from checking again; the refused villages are gone from the memo
            }
            cir.setReturnValue(out);
            long ns = System.nanoTime() - t0;
            CARAVANROADS$CHECKED.addAndGet(checked); CARAVANROADS$REFUSED.addAndGet(refused); CARAVANROADS$CACHED.addAndGet(cached); CARAVANROADS$NANOS.addAndGet(ns);
            CaravanRoads.LOG.info("CR-ORACLE region {},{}: {} kept villages checked against real generation ({} saved verdicts reused), {} replaced or dropped, {} ms; total {} checked, {} refused, {} s",
                    rx, rz, checked, cached, refused, ns / 1_000_000L, CARAVANROADS$CHECKED.get(), CARAVANROADS$REFUSED.get(), CARAVANROADS$NANOS.get() / 1_000_000_000L);
        } finally {
            CARAVANROADS$INSIDE.remove();
        }
    }
}
