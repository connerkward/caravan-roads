package dev.connerward.caravanroads.crsupport;

import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.world.level.ChunkPos;

import java.util.Optional;

/** Implemented onto Country Roads' {@code VillageOracle} by {@code VillageOracleVetoMixin}: the oracle's answer for one set chunk with the real-generation check applied. */
public interface RealCheck {
    /** The village (or none) that real {@code Structure.generate} would leave at this chunk of structure set {@code setIndex}: the set's entries in Country Roads' order, the first whose start is valid. */
    Optional<VillageOracle.Village> caravanroads$verify(int setIndex, ChunkPos cp);
}
