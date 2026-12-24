package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.PlanStats;
import io.github.profetgit.countryroads.world.TerrainSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.ConcurrentHashMap;

/** {@code plannerStats}: counts terrain-column work. Observes only. */
@Mixin(value = TerrainSampler.class, remap = false)
public abstract class TerrainSamplerStatsMixin {
    @Shadow @Final private ConcurrentHashMap<Long, TerrainSampler.Sample> cache;

    @Inject(method = "sample(IIZ)Lio/github/profetgit/countryroads/world/TerrainSampler$Sample;", at = @At("HEAD"), require = 0)
    private void caravanroads$statSample(int x, int z, boolean sparse, CallbackInfoReturnable<TerrainSampler.Sample> cir) {
        if (!PlanStats.on()) return;
        PlanStats.SAMPLES.incrementAndGet();
        if (sparse) PlanStats.SPARSE.incrementAndGet(); else PlanStats.touch(x, z);
        if (cache.containsKey((long) x << 32 ^ (long) z & 0xFFFFFFFFL)) PlanStats.HITS.incrementAndGet();
    }

    @Inject(method = "fillChunk(II)V", at = @At("HEAD"), require = 0)
    private void caravanroads$fillIn(int cx, int cz, CallbackInfo ci) {
        if (PlanStats.on()) { PlanStats.T.get()[1] = System.nanoTime(); PlanStats.FILLED.add((long) cx << 32 ^ (long) cz & 0xFFFFFFFFL); }
    }

    @Inject(method = "fillChunk(II)V", at = @At("RETURN"), require = 0)
    private void caravanroads$fillOut(int cx, int cz, CallbackInfo ci) {
        if (!PlanStats.on()) return;
        PlanStats.FILL_N.incrementAndGet();
        PlanStats.FILL_NS.addAndGet(System.nanoTime() - PlanStats.T.get()[1]);
    }
}
