package dev.connerward.caravanroads.mixin;

import io.github.profetgit.countryroads.world.StreetBands;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Country Roads' {@code StreetBands} has a private constructor and private column sets; the town footprint rebuilds one with extra columns. */
@Mixin(value = StreetBands.class, remap = false)
public interface StreetBandsAccess {
    @Accessor("cols") LongOpenHashSet caravanroads$cols();
    @Accessor("paint") LongOpenHashSet caravanroads$paint();
    @Invoker("<init>") static StreetBands caravanroads$create(LongOpenHashSet cols, LongOpenHashSet paint) { throw new AssertionError(); }
}
