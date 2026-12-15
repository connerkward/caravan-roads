package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.noload.CrNoLoad;
import io.github.profetgit.countryroads.world.RoadColumns;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Road-column reads and writes that never wait for a generating chunk on the server thread. See {@link CrNoLoad}.
 * The 2026-12-05 stall test had {@code RoadColumns.at} (via {@code RoadSpeed}) as the waiting caller in 181 of 601
 * server-thread samples.
 */
@Mixin(RoadColumns.class)
public abstract class RoadColumnsNoLoadMixin {

    /** Ready chunk: same lookup as Country Roads. Not ready: "no road data", as for an unloaded chunk. */
    @Inject(method = "at(Lnet/minecraft/world/level/Level;II)Lio/github/profetgit/countryroads/world/RoadColumns;",
            at = @At("HEAD"), cancellable = true)
    private static void caravanroads$atNoLoad(Level level, int x, int z, CallbackInfoReturnable<RoadColumns> cir) {
        if (level instanceof ServerLevel sl) {
            LevelChunk chunk = sl.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null && sl.getChunkSource().hasChunk(x >> 4, z >> 4)) {
                CrNoLoad.SKIPPED_READS.incrementAndGet();
            }
            cir.setReturnValue(chunk == null ? null : RoadColumns.store.get(chunk));
        }
    }

    /** A write to a chunk that is still generating is queued and applied once it is FULL (CrNoLoad.tick). */
    @Inject(method = "mark(Lnet/minecraft/world/level/Level;IIZ)V", at = @At("HEAD"), cancellable = true)
    private static void caravanroads$markNoLoad(Level level, int x, int z, boolean road, CallbackInfo ci) {
        if (CrNoLoad.generating(level, x, z)) {
            CrNoLoad.queueMark(level, x, z, road);
            ci.cancel();
        }
    }
}
