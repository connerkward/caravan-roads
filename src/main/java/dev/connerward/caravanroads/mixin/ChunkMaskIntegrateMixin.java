package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.crsupport.VillageIntegrate;
import io.github.profetgit.countryroads.plan.ChunkMask;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.Field;
import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code villagesIntegrateRoads}, mask half: Country Roads clears road columns near the oracle's house boxes in {@code ChunkMask.build}. A
 * house that the real start skips (it stands in the road corridor) is taken out of the footprint here, so the corridor stays paintable.
 * {@code near} (the plans around the chunk) is what the structure start read, so both sides skip the same boxes.
 */
@Mixin(value = ChunkMask.class, remap = false)
public abstract class ChunkMaskIntegrateMixin {
    @ModifyVariable(method = "build(IILjava/util/List;Ljava/util/List;Ljava/util/List;Ljava/util/List;Ljava/util/List;)Lio/github/profetgit/countryroads/plan/ChunkMask;",
            at = @At("HEAD"), argsOnly = true, index = 3)
    private static List<VillageOracle.Footprint> caravanroads$integrate(List<VillageOracle.Footprint> villages, int cx, int cz,
            List<EdgePlan> ready, List<VillageOracle.Footprint> v2, List<EdgePlan> near, List<Field> fields, List<BoundingBox> boxes) {
        CaravanConfig cfg = CaravanConfig.get();
        if (!cfg.villagesIntegrateRoads || villages.isEmpty()) return villages;
        List<VillageOracle.Footprint> out = new ArrayList<>(villages.size());
        for (VillageOracle.Footprint f : villages) out.add(VillageIntegrate.filterKnown(f, cfg));
        return out;
    }
}
