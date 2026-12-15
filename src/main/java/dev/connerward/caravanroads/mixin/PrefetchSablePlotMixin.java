package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.SablePlotSkip;
import io.github.profetgit.countryroads.plan.Prefetch;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

/**
 * Country Roads' only player-position source: {@code Prefetch.tick} copies the overworld players' chunks into
 * {@code RoadNetwork.players} and queues look-ahead prefetches around them; the scan thread then plans roads and evaluates
 * structure sites (incl. modded towns) there. Both reads go through {@link SablePlotSkip}, so a player seated
 * in Sable's sub-level storage (a ragdoll, 2026-12-07 freeze) is not a scan centre.
 */
@Mixin(value = Prefetch.class, remap = false)
public abstract class PrefetchSablePlotMixin {

    @Redirect(method = "tick(Lnet/minecraft/server/MinecraftServer;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;players()Ljava/util/List;"))
    private static List<ServerPlayer> caravanroads$scanPlayers(ServerLevel level) {
        return SablePlotSkip.filter(level, level.players());
    }
}
