// Conner Ward via Opus 5.5 2026
package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.OracleStore;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code villageOracleStore} (MM-383): the road network's village and obstacle oracles start from the answers saved by the last run of this
 * world (same seed, jars, configs and datapacks), so a restart does not re-run every village site search. Hooked on the
 * network, not on {@code VillageOracle}, so Country Roads' dev-command oracles (other set lists) never touch the store.
 */
@Mixin(value = RoadNetwork.class, remap = false)
public abstract class RoadNetworkOracleStoreMixin {
    @Shadow @Final public ServerLevel level;
    @Shadow @Final public VillageOracle oracle;
    @Shadow @Final public io.github.profetgit.countryroads.world.StructureOracle structures;

    @Inject(method = "<init>(Lnet/minecraft/server/level/ServerLevel;)V", at = @At("TAIL"))
    private void caravanroads$oracleStore(ServerLevel l, CallbackInfo ci) {
        OracleStore.attach(level, oracle, structures);
    }
}
