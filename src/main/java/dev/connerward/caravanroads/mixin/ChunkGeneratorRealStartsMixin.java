package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.crsupport.RealStarts;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code CaravanConfig.spareAllStructures}, real starts: before Country Roads' own hooks on {@code applyBiomeDecoration} (lower priority runs
 * first) read the structure starts that exist near the chunk from the region's StructureManager, for the paint that follows on the same thread
 * ({@link RoadPainterSparedMixin}).
 */
@Mixin(value = ChunkGenerator.class, priority = 500)
public abstract class ChunkGeneratorRealStartsMixin {

    @Inject(method = "applyBiomeDecoration", at = @At("HEAD"))
    private void caravanroads$realStarts(WorldGenLevel level, ChunkAccess chunk, StructureManager structures, CallbackInfo ci) {
        if (!CaravanConfig.get().spareAllStructures) return;
        try {
            RealStarts.set(new RealStarts.ForChunk(chunk.getPos().x, chunk.getPos().z, RealStarts.collect(structures, chunk.getPos())));
        } catch (RuntimeException e) {
            RealStarts.set(null);
        }
    }
}
