package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.crsupport.KeepOut;
import dev.connerward.caravanroads.crsupport.StreetRule;
import dev.connerward.caravanroads.crsupport.WatersideIndex;
import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * {@code CaravanConfig.streetElements}: extra pool elements Country Roads treats as street pieces. Its own test
 * ({@code VillageOracle.isStreet}) only knows {@code /streets/} element paths and {@code *street*} processor lists,
 * so a destination with flat element names (modded towns and forts) gets no street band and its road
 * ends wherever the door-walk fallback puts it (a fort's wall corner in the 2026-12-05 modded-town boot). Listed elements
 * are streets; an entry starting with {@code !} marks matching elements as NOT streets (exclusions win); everything
 * else keeps Country Roads' answer. Empty list (default) = stock behaviour.
 *
 * <p>Also records, per footprint, the boxes of pieces matching {@code portKeepOutElements} ({@link WatersideIndex}):
 * {@code isStreet} is the one call that sees every pool element of a footprint with its box.
 */
@Mixin(value = VillageOracle.class, remap = false)
public abstract class VillageOracleStreetMixin {

    @Inject(method = "isStreet", at = @At("HEAD"), cancellable = true)
    private static void caravanroads$configuredStreets(PoolElementStructurePiece pe, String element,
                                                       CallbackInfoReturnable<Boolean> cir) {
        CaravanConfig cfg = CaravanConfig.get();
        if (cfg.portKeepOutRadius > 0 && element != null && KeepOut.waterside(cfg.portKeepOutElements, element)) {
            BoundingBox b = pe.getBoundingBox();
            WatersideIndex.piece(new int[]{b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()});
        }
        List<String> extra = cfg.streetElements;
        if (extra == null || extra.isEmpty() || element == null) return;
        Boolean verdict = StreetRule.verdict(extra, element);
        if (verdict != null) cir.setReturnValue(verdict);
    }

    @Inject(method = "footprint", at = @At("HEAD"))
    private void caravanroads$watersideBegin(VillageOracle.Village v, CallbackInfoReturnable<VillageOracle.Footprint> cir) {
        WatersideIndex.begin();
    }

    @Inject(method = "footprint", at = @At("RETURN"))
    private void caravanroads$watersideEnd(VillageOracle.Village v, CallbackInfoReturnable<VillageOracle.Footprint> cir) {
        WatersideIndex.end(cir.getReturnValue());
    }
}
