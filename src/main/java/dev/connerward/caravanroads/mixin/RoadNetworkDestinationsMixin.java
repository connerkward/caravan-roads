package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import io.github.profetgit.countryroads.world.VillageOracle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Lets the add-on register extra structures as road destinations. Country Roads' {@code RoadNetwork}
 * constructor builds its {@code VillageOracle} with {@code new VillageOracle(level, Set.of())} —
 * i.e. it leaves the oracle's {@code extraIds} hook wired to the EMPTY set. This replaces that
 * argument with the ids from {@code CaravanConfig.roadDestinations}, so Country Roads plans and
 * physically paints roads toward those structures too — <b>without</b> adding them to the
 * {@code #minecraft:village} tag (so villager/raid/other village-tag behaviour is untouched).
 *
 * <p>This DOES change Country Roads' road generation (more destinations → more roads) — but only
 * when the user opts in by listing ids. Empty list (the default) = exact stock behaviour.
 */
@Mixin(RoadNetwork.class)
public abstract class RoadNetworkDestinationsMixin {

    @Shadow @Final public VillageOracle oracle;

    @ModifyArg(
        method = "<init>(Lnet/minecraft/server/level/ServerLevel;)V",
        at = @At(value = "INVOKE",
            target = "Lio/github/profetgit/countryroads/world/VillageOracle;<init>(Lnet/minecraft/server/level/ServerLevel;Ljava/util/Set;)V"),
        index = 1)
    private Set<String> caravanroads$extraDestinations(Set<String> original) {
        Set<String> ids = CaravanConfig.get().allDestinationIds();
        if (ids.isEmpty()) {
            return original;
        }
        Set<String> merged = new HashSet<>(original);
        merged.addAll(ids);
        CaravanRoads.LOG.info("Caravan Roads: registering {} extra road destination(s): {}", ids.size(), ids);
        return merged;
    }

    /**
     * The same ids for Country Roads' obstacle oracle. {@code StructureOracle(level, villageExtras)} keeps every
     * surface structure that is NOT a village under {@code VillageOracle.isVillage(s, villageExtras)}; with
     * {@code Set.of()} a listed destination is both the road's goal and an obstacle the road must route around,
     * and its (possibly expensive) site search runs once more per cell. Passing the destination ids makes a
     * destination a destination only. Empty list = stock behaviour.
     */
    @ModifyArg(
        method = "<init>(Lnet/minecraft/server/level/ServerLevel;)V",
        at = @At(value = "INVOKE",
            target = "Lio/github/profetgit/countryroads/world/StructureOracle;<init>(Lnet/minecraft/server/level/ServerLevel;Ljava/util/Set;)V"),
        index = 1)
    private Set<String> caravanroads$destinationsAreNotObstacles(Set<String> original) {
        Set<String> ids = CaravanConfig.get().allDestinationIds();
        if (ids.isEmpty()) {
            return original;
        }
        Set<String> merged = new HashSet<>(original);
        merged.addAll(ids);
        return merged;
    }

    @Inject(method = "<init>(Lnet/minecraft/server/level/ServerLevel;)V", at = @At("TAIL"))
    private void caravanroads$reportDestinations(CallbackInfo ci) {
        if (!CaravanConfig.get().allDestinationIds().isEmpty()) {
            CaravanRoads.LOG.info("Caravan Roads: road destinations now = {} structure set(s): {}",
                this.oracle.setCount(), this.oracle.setNames());
        }
    }
}
