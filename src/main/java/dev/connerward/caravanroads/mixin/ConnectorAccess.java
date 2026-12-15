package dev.connerward.caravanroads.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Country Roads' package-private {@code Docking.Connector} record: the dock column a connector starts from. */
@Mixin(targets = "io.github.profetgit.countryroads.plan.Docking$Connector", remap = false)
public interface ConnectorAccess {
    @Accessor("dockX") int caravanroads$dockX();
    @Accessor("dockZ") int caravanroads$dockZ();
}
