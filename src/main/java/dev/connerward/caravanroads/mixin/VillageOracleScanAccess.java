package dev.connerward.caravanroads.mixin;

import io.github.profetgit.countryroads.world.VillageOracle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.concurrent.ExecutorService;

/** Country Roads' scan pool (countryroads.scanThreads), where its village candidates are evaluated: the real-generation check runs there too, never on the server thread. */
@Mixin(value = VillageOracle.class, remap = false)
public interface VillageOracleScanAccess {
    @Accessor("SCAN")
    static ExecutorService caravanroads$scan() { throw new AssertionError(); }
}
