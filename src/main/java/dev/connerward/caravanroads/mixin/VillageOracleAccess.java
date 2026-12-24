// Conner Ward via Opus 5.5 2026
package dev.connerward.caravanroads.mixin;

import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Country Roads' village memo (per structure set: chunk -> village or none) and its set list, for {@code OracleStore}. */
@Mixin(value = VillageOracle.class, remap = false)
public interface VillageOracleAccess {
    @Accessor("memo")
    ConcurrentHashMap<Long, Optional<VillageOracle.Village>>[] caravanroads$memo();

    @Accessor("sets")
    List<Holder<StructureSet>> caravanroads$sets();
}
