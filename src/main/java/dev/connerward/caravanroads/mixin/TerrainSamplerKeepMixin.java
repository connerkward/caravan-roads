package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.crsupport.KeepGround;
import dev.connerward.caravanroads.crsupport.SeaRule;
import io.github.profetgit.countryroads.world.TerrainSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * MM-D507: inside kept chunks (converted from the older world) the planner reads the real ground from
 * {@code keepmask_ground.bin} instead of the seed's noise prediction. Ground = top solid block (floor - 1), water = top
 * water block (water - 1), as {@code TerrainSampler.computeColumn} reports them. Outside the table: untouched.
 */
@Mixin(value = TerrainSampler.class, remap = false)
public abstract class TerrainSamplerKeepMixin {
    private static final java.util.concurrent.atomic.AtomicBoolean CARAVANROADS$LOGGED = new java.util.concurrent.atomic.AtomicBoolean();

    @Inject(method = "sample(IIZ)Lio/github/profetgit/countryroads/world/TerrainSampler$Sample;", at = @At("RETURN"), cancellable = true, require = 1)
    private void caravanroads$keepSample(int x, int z, boolean sparse, CallbackInfoReturnable<TerrainSampler.Sample> cir) {
        caravanroads$apply(x, z, cir);
    }

    @Inject(method = "sampleColumn(II)Lio/github/profetgit/countryroads/world/TerrainSampler$Sample;", at = @At("RETURN"), cancellable = true, require = 1)
    private void caravanroads$keepColumn(int x, int z, CallbackInfoReturnable<TerrainSampler.Sample> cir) {
        caravanroads$apply(x, z, cir);
    }

    private static void caravanroads$apply(int x, int z, CallbackInfoReturnable<TerrainSampler.Sample> cir) {
        KeepGround g = KeepGround.current();
        if (g == null || !g.isKeptBlock(x, z) || !CaravanConfig.get().keepGroundSampling) return;
        if (CARAVANROADS$LOGGED.compareAndSet(false, true)) {
            org.slf4j.LoggerFactory.getLogger("tradewind_caravan_roads").info("keep sampling active: TerrainSampler mixin overrode its first kept column ({}, {})", x, z);
        }
        TerrainSampler.Sample o = cir.getReturnValue();
        int ground = g.floor(x, z) - 1;
        int w = g.water(x, z);
        int water = w == KeepGround.NO_WATER ? ground : w - 1;
        boolean wet = water > ground;
        boolean ocean = wet && o != null && o.ocean();
        if (wet && !ocean && !(o != null && o.river())) {
            int w2 = CaravanConfig.get().seaOpenWidth;
            // MM-D511: real water wider than seaOpenWidth in every direction is open sea whatever the seed's biome says
            if (CaravanConfig.get().seaRules && w2 > 0) ocean = SeaRule.openSea((a, b) -> g.wet(a, b), x, z, w2);
        }
        cir.setReturnValue(new TerrainSampler.Sample(ground, water, ocean, o != null && o.river() && wet));
    }
}
