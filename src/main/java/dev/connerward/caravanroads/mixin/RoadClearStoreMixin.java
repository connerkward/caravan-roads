package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.crsupport.RoadClear;
import io.github.profetgit.countryroads.world.RoadColumns;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** MM-555: Retrofit ends a paint with RoadColumns.store(chunk, cols); that is the moment to look for trees left in the wagon box. */
@Mixin(value = RoadColumns.class, remap = false)
public abstract class RoadClearStoreMixin {
    @Inject(method = "store(Lnet/minecraft/world/level/chunk/ChunkAccess;Lio/github/profetgit/countryroads/world/RoadColumns;)V", at = @At("TAIL"))
    private static void caravanroads$painted(ChunkAccess chunk, RoadColumns cols, CallbackInfo ci) {
        if (chunk instanceof LevelChunk lc && cols != null && cols.any()) RoadClear.touched(lc.getPos());
    }
}
