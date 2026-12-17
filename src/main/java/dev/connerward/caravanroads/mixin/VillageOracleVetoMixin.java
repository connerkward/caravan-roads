package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.CanalVeto;
import io.github.profetgit.countryroads.world.FastHeights;
import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * MM-D511 Q207 ({@code CaravanConfig.oracleHonorsStartVeto}): Country Roads' village prediction ({@code tryGenerate}) calls the
 * structure's {@code findValidGenerationPoint}, never {@code Structure.generate}, so canal-towns' start veto
 * ({@code StartVeto.check}) did not run for road planning. Here the generated stub is run through the same check; a vetoed
 * start becomes "generation failed" ({@code Optional.empty()} out of {@code FastHeights.with}, which {@code tryGenerate} turns
 * into null = try the set's next entry), exactly what an INVALID_START does in real generation. Razed villages are not vetoed
 * (the razed overlay is not applied here), so a razed ruin still counts as a village for roads.
 *
 * <p>The check runs inside {@code FastHeights.with}, so {@code getBaseHeight} is Country Roads' predicted terrain, the same
 * source its footprints use; real generation uses the noise height (see {@code StartVeto}'s class comment for the cases where
 * the two can differ).
 */
@Mixin(value = VillageOracle.class, remap = false)
public abstract class VillageOracleVetoMixin {
    @Shadow @org.spongepowered.asm.mixin.Final private ServerLevel level;
    @Shadow @org.spongepowered.asm.mixin.Final private ChunkGenerator generator;
    @Shadow @org.spongepowered.asm.mixin.Final private RandomState randomState;
    @Shadow @org.spongepowered.asm.mixin.Final private ChunkGeneratorStructureState state;

    private static final ThreadLocal<Object[]> CARAVANROADS$CALL = new ThreadLocal<>();

    @Inject(method = "tryGenerate", at = @At("HEAD"))
    private void caravanroads$begin(StructureSet.StructureSelectionEntry entry, ChunkPos cp, CallbackInfoReturnable<Optional<VillageOracle.Village>> cir) {
        CARAVANROADS$CALL.set(new Object[]{entry, cp});
    }

    @Inject(method = "tryGenerate", at = @At("RETURN"))
    private void caravanroads$end(StructureSet.StructureSelectionEntry entry, ChunkPos cp, CallbackInfoReturnable<Optional<VillageOracle.Village>> cir) {
        CARAVANROADS$CALL.remove();
    }

    @Redirect(method = "tryGenerate", at = @At(value = "INVOKE",
            target = "Lio/github/profetgit/countryroads/world/FastHeights;with(Ljava/util/function/Supplier;)Ljava/lang/Object;"))
    private Object caravanroads$veto(Supplier<?> gen) {
        Object r = FastHeights.with(gen);
        Object[] call = CARAVANROADS$CALL.get();
        if (call == null || !(r instanceof Optional<?> o) || o.isEmpty() || !CaravanConfig.get().oracleHonorsStartVeto || !CanalVeto.available()) return r;
        try {
            var entry = (StructureSet.StructureSelectionEntry) call[0];
            ChunkPos cp = (ChunkPos) call[1];
            Structure self = entry.structure().value();
            if (!CanalVeto.realGenerationVetoes(self)) return r;   // real generation never vetoes this class (overrides generate), so it exists
            Structure.GenerationStub stub = (Structure.GenerationStub) o.get();
            // memoised: StartVeto.check calls bb.get() up to 4x and each build re-runs jigsaw + bridge generation (cr-deadlock.md)
            Supplier<BoundingBox> bb = new dev.connerward.caravanroads.crsupport.Memo<>(() -> VillageOracle.jigsaw(() -> stub.getPiecesBuilder().build().calculateBoundingBox()));
            String why = FastHeights.with(() -> CanalVeto.check(level.registryAccess(), generator, generator.getBiomeSource(), randomState,
                    state.getLevelSeed(), cp, self, bb, level));
            if (why != null) {
                CaravanRoads.LOG.debug("CR-VETO oracle: {} at chunk {} {}", entry.structure().unwrapKey().map(k -> k.location().toString()).orElse("?"), cp, why);
                return Optional.empty();
            }
        } catch (RuntimeException e) {
            CaravanRoads.LOG.warn("CR-VETO oracle check skipped: {}", e.toString());
        }
        return r;
    }
}
