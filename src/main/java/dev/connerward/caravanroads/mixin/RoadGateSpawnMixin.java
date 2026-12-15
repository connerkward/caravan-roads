package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.SpawnGate;
import io.github.profetgit.countryroads.plan.RoadGate;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/**
 * {@code spawnGateNoWait} (MM-223, default OFF), second half of {@link SpawnGate}: Country Roads' async chunk gates
 * ({@code RoadGate.camp} at STRUCTURE_STARTS, {@code RoadGate.masks} before FEATURES) are only opened by its 2 s cap when the
 * server thread waits in {@code getChunk}; {@code prepareLevels} waits on spawn-chunk tickets instead, so the spawn area
 * would still wait for the full plan. Near spawn, while the plans are not computed, these gates do what the cap does at
 * once: the chunk's wayside camp is marked optional (skipped), and its roads are deferred (painted in by Country Roads'
 * retrofit when the plans are done). No-op while the flag is off and outside the radius.
 */
@Mixin(value = RoadGate.class, remap = false)
public abstract class RoadGateSpawnMixin {
    @Inject(method = "camp", at = @At("HEAD"), cancellable = true)
    private static void caravanroads$spawnCamp(ServerLevel level, ChunkPos pos, long rank, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        RoadNetwork n = SpawnGate.network(level);
        if (n != null && SpawnGate.answerNotReady(n, level, pos.x, pos.z, 80)) {
            RoadGateAccess.caravanroads$campsOff().add(pos.toLong());
            SpawnGate.CAMPS_SKIPPED.incrementAndGet();
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "masks", at = @At("HEAD"), cancellable = true)
    private static void caravanroads$spawnMasks(ServerLevel level, ChunkPos center, int radius, long rank, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        if (radius != 0) return;
        RoadNetwork n = SpawnGate.network(level);
        if (n != null && SpawnGate.answerNotReady(n, level, center.x, center.z, 180)) {
            RoadGateAccess.caravanroads$defer(center.toLong());
            SpawnGate.ROADS_DEFERRED.incrementAndGet();
            cir.setReturnValue(null);
        }
    }
}
