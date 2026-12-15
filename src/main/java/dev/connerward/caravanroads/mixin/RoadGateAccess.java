package dev.connerward.caravanroads.mixin;

import io.github.profetgit.countryroads.plan.RoadGate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Set;

/** Country Roads' private camp-optional set and road deferral, for {@link RoadGateSpawnMixin}. */
@Mixin(value = RoadGate.class, remap = false)
public interface RoadGateAccess {
    @Accessor("CAMPS_OFF")
    static Set<Long> caravanroads$campsOff() { throw new AssertionError(); }

    @Invoker("defer")
    static void caravanroads$defer(long key) { throw new AssertionError(); }
}
