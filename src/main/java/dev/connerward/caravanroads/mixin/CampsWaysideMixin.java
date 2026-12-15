package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import io.github.profetgit.countryroads.plan.Camps;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.world.TerrainSampler;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * {@code CaravanConfig.waysideStructures}: extra structures for Country Roads' wayside spot (one per long road, about 20
 * blocks beside the centreline, chosen from the road plan during structure_starts). {@code Camps.variant(x, z)} picks the
 * structure for a spot: before Country Roads' own camp variants, return the first listed structure whose own biome tag
 * contains the spot's biome. Country Roads then checks its pieces against the road and places it exactly like a camp
 * ({@code Camps.addStart}). Dry spots only (Country Roads' own rule: wet spots get nothing).
 */
@Mixin(value = Camps.class, remap = false)
public abstract class CampsWaysideMixin {
    @Unique private static final Logger CARAVANROADS$LOG = LoggerFactory.getLogger("countryroads/caravan");

    @Shadow @Final private ServerLevel level;
    @Shadow @Final private TerrainSampler terrain;

    @Unique private List<Holder<Structure>> caravanroads$wayside;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void caravanroads$resolve(ServerLevel level, TerrainSampler terrain, CallbackInfo ci) {
        List<Holder<Structure>> out = new ArrayList<>();
        var reg = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (String id : CaravanConfig.get().waysideStructures) {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            var h = rl == null ? null : reg.getHolder(ResourceKey.create(Registries.STRUCTURE, rl)).orElse(null);
            if (h == null) CARAVANROADS$LOG.warn("[caravan] waysideStructures: unknown structure {}", id);
            else out.add(h);
        }
        this.caravanroads$wayside = out;
        if (!out.isEmpty()) {
            boolean on = ((Camps) (Object) this).available();
            CARAVANROADS$LOG.info("[caravan] {}: wayside structures {} ({})", level.dimension().location(),
                    CaravanConfig.get().waysideStructures,
                    on ? "Country Roads wayside spot active" : "INACTIVE: Country Roads found no abandoned_camp structure set or waysideCamps is off");
        }
    }

    @Inject(method = "variant(II)Lnet/minecraft/core/Holder;", at = @At("HEAD"), cancellable = true)
    private void caravanroads$wayside(int x, int z, CallbackInfoReturnable<Holder<Structure>> cir) {
        List<Holder<Structure>> list = this.caravanroads$wayside;
        if (list == null || list.isEmpty()) return;
        TerrainSampler.Sample s = this.terrain.sample(x, z);
        if (s.wet()) return;
        Holder<Biome> biome = this.terrain.biome(x, s.ground(), z);
        for (Holder<Structure> h : list) {
            if (h.value().biomes().contains(biome)) {
                cir.setReturnValue(h);
                return;
            }
        }
    }

    /** One line per wayside spot Country Roads keeps (camp or listed structure): where, on what road, how long the road. */
    @Inject(method = "choose(Lio/github/profetgit/countryroads/plan/EdgePlan;)V", at = @At("RETURN"))
    private void caravanroads$logChoice(EdgePlan p, CallbackInfo ci) {
        if (p.camp == null || this.caravanroads$wayside == null || this.caravanroads$wayside.isEmpty()) return;
        ChunkPos c = new ChunkPos(p.campChunk);
        CARAVANROADS$LOG.info("[caravan] wayside {} at chunk {},{} (block {},{}) on a {}-block road",
                p.camp, c.x, c.z, c.getMiddleBlockX(), c.getMiddleBlockZ(), p.length());
    }

    /** Outcome of each wayside start Country Roads adds during structure_starts (a planned spot can still fail). */
    @Inject(method = "addStart(Lnet/minecraft/world/level/chunk/ChunkAccess;Lio/github/profetgit/countryroads/plan/EdgePlan;)V", at = @At("RETURN"))
    private void caravanroads$logStart(ChunkAccess chunk, EdgePlan p, CallbackInfo ci) {
        if (p.camp == null || this.caravanroads$wayside == null || this.caravanroads$wayside.isEmpty()) return;
        Structure s = this.level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(p.camp);
        StructureStart st = s == null ? null : chunk.getStartForStructure(s);
        CARAVANROADS$LOG.info("[caravan] wayside start {} at chunk {},{}: {}", p.camp, chunk.getPos().x, chunk.getPos().z,
                st != null && st.isValid() ? "placed" : "NOT placed (invalid start)");
    }
}
