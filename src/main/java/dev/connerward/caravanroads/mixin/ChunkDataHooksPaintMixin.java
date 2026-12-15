package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.graph.CaravanHooks;
import io.github.profetgit.countryroads.world.ChunkDataHooks;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Capture-only observer: a chunk whose Country Roads road columns were just persisted ({@code saved})
 * or restored from disk ({@code loaded}) is "painted" from the graph's point of view. Resolves the
 * {@link ServerLevel} straight from the chunk (no server-holder needed) and flips any fully-covered
 * edge to PAINTED. {@code loaded} uses TAIL (its early returns mean "nothing restored"); {@code saved}
 * uses HEAD because it early-returns whenever the columns are already in the tag. Generation-time
 * painting is covered by {@code ChunkEvent.Load} in {@code CaravanRoads}.
 */
@Mixin(ChunkDataHooks.class)
public abstract class ChunkDataHooksPaintMixin {

    @Inject(method = "loaded", at = @At("TAIL"))
    private static void caravanroads$onLoaded(ChunkAccess chunk, CompoundTag tag, CallbackInfo ci) {
        caravanroads$notifyPainted(chunk);
    }

    // HEAD, not TAIL: Country Roads' own chunk-write mixin already put the key in the tag, so `saved`
    // takes its early return on every save and a TAIL injector never ran (the "saved never flips" bug).
    @Inject(method = "saved", at = @At("HEAD"))
    private static void caravanroads$onSaved(ChunkAccess chunk, CompoundTag tag, CallbackInfo ci) {
        caravanroads$notifyPainted(chunk);
    }

    @Unique
    private static void caravanroads$notifyPainted(ChunkAccess chunk) {
        if (chunk instanceof LevelChunk lc && lc.getLevel() instanceof ServerLevel sl) {
            CaravanHooks.onChunkPainted(sl, lc);
        }
    }
}
