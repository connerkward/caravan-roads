// Conner Ward via Opus 5.5 2026
package dev.connerward.caravanroads.mixin;

import io.github.profetgit.countryroads.world.StructureOracle;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** Country Roads' obstacle-site memo (per structure set: chunk -> sites) and its set list, for {@code OracleStore}. */
@Mixin(value = StructureOracle.class, remap = false)
public interface StructureOracleAccess {
    @Accessor("memo")
    ConcurrentHashMap<Long, List<StructureOracle.Site>>[] caravanroads$memo();

    @Accessor("sets")
    List<Holder<StructureSet>> caravanroads$sets();
}
