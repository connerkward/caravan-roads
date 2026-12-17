package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.CaravanServer;
import dev.connerward.caravanroads.crsupport.PieceSkip;
import dev.connerward.caravanroads.crsupport.RealStarts;
import dev.connerward.caravanroads.crsupport.VillageIntegrate;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.RoadGate;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@code villagesIntegrateRoads}, structure half. At the end of {@code createStructures} (STRUCTURE_STARTS, before any piece is placed) the road
 * plans near a village start are read (Country Roads' own wayside camp does the same read here and waits up to 500 ms for plans that are not
 * ready); a building piece the corridor crosses is moved off the road (re-seated on the ground) when there is room, otherwise removed from the
 * start, so the village is never built there and the gap becomes the road's street (rules: {@link PieceSkip}). Plan not ready in time, or no plan near: nothing changes and {@code spareAllStructures} keeps the road off the houses.
 */
@Mixin(value = ChunkGenerator.class, priority = 1500)
public abstract class ChunkGeneratorIntegrateMixin {
    private static final int REACH = VillageIntegrate.REACH;

    @Inject(method = "createStructures", at = @At("RETURN"))
    private void caravanroads$integrateRoads(RegistryAccess registries, ChunkGeneratorStructureState state, StructureManager structures,
                                             ChunkAccess chunk, StructureTemplateManager templates, CallbackInfo ci) {
        CaravanConfig cfg = CaravanConfig.get();
        if (!cfg.villagesIntegrateRoads) return;
        try {
            List<Map.Entry<Structure, StructureStart>> todo = new ArrayList<>();
            for (Map.Entry<Structure, StructureStart> e : chunk.getAllStarts().entrySet()) {
                StructureStart st = e.getValue();
                if (st == null || !st.isValid() || st.getPieces().isEmpty()) continue;
                ResourceLocation id = registries.registryOrThrow(Registries.STRUCTURE).getKey(e.getKey());
                if (VillageIntegrate.idMatches(id, cfg)) todo.add(e);
            }
            if (todo.isEmpty()) return;
            ServerLevel level = CaravanServer.overworld();
            RoadNetwork n = level == null ? null : RoadNetwork.get(level);
            if (n == null) return;
            int cx = chunk.getPos().x, cz = chunk.getPos().z;
            long t0 = System.nanoTime();
            boolean ready = n.plansReady(cx, cz, REACH) || RoadGate.awaitOrRelease(() -> n.plansReady(cx, cz, REACH), chunk.getPos());
            long ms = (System.nanoTime() - t0) / 1_000_000L;
            if (!ready) {
                CaravanRoads.LOG.info("CR-INTEGRATE chunk {},{}: road plan not ready after {} ms, village keeps every piece (spareAllStructures guard applies)", cx, cz, ms);
                return;
            }
            List<EdgePlan> plans = n.plansNear(cx, cz, REACH);
            for (Map.Entry<Structure, StructureStart> e : todo) {
                StructureStart st = e.getValue();
                BoundingBox bb = st.getBoundingBox();
                var corridor = VillageIntegrate.corridor(plans, bb.minX(), bb.minZ(), bb.maxX(), bb.maxZ(), cfg.villagesIntegrateMargin);
                String id = String.valueOf(registries.registryOrThrow(Registries.STRUCTURE).getKey(e.getKey()));
                if (corridor.isEmpty()) {
                    CaravanRoads.LOG.info("CR-INTEGRATE {} start {},{}: no road plan crosses it ({} plans near, plans ready after {} ms):{}", id, cx, cz, plans.size(), ms,
                            VillageIntegrate.describe(plans, bb.minX(), bb.minZ(), bb.maxX(), bb.maxZ()));
                    continue;
                }
                List<StructurePiece> all = st.getPieces();
                List<PieceSkip.Piece> ps = new ArrayList<>();
                for (StructurePiece p : all) {
                    boolean street = RealStarts.isStreet(p);
                    ps.add(new PieceSkip.Piece(VillageIntegrate.box(p.getBoundingBox()), street, !street && p instanceof PoolElementStructurePiece));
                }
                PieceSkip.Plan plan = PieceSkip.plan(ps, corridor, cfg.villagesIntegrateMargin, cfg.villagesIntegrateMaxLoss, cfg.villagesIntegrateMaxShift);
                if (!plan.changes()) {
                    long hit = ps.stream().filter(q -> !q.street() && dev.connerward.caravanroads.crsupport.RoadCorridor.hits(q.box(), corridor, cfg.villagesIntegrateMargin)).count();
                    CaravanRoads.LOG.info("CR-INTEGRATE {} start {},{}: road corridor ({} segments) changes no piece of {} ({} in the corridor{}; plans ready after {} ms)", id, cx, cz,
                            corridor.size(), ps.size(), hit, hit > 0 ? ", loss cap: spare-all guard applies" : "", ms);
                    continue;
                }
                List<StructurePiece> kept = new ArrayList<>();
                int maxDy = 0;
                for (int i = 0; i < all.size(); i++) {
                    StructurePiece p = all.get(i);
                    if (plan.drop()[i]) continue;
                    int[] s = plan.shift()[i];
                    if (s != null) {
                        // re-seat on the ground: keep the piece's height over the terrain it was assembled on
                        BoundingBox b = p.getBoundingBox();
                        int ox = (b.minX() + b.maxX()) / 2, oz = (b.minZ() + b.maxZ()) / 2;
                        ChunkGenerator gen = (ChunkGenerator) (Object) this;
                        int h0 = gen.getBaseHeight(ox, oz, Heightmap.Types.WORLD_SURFACE_WG, chunk, state.randomState());
                        int h1 = gen.getBaseHeight(ox + s[0], oz + s[1], Heightmap.Types.WORLD_SURFACE_WG, chunk, state.randomState());
                        p.move(s[0], h1 - h0, s[1]);
                        maxDy = Math.max(maxDy, Math.abs(h1 - h0));
                    }
                    kept.add(p);
                }
                chunk.setStartForStructure(e.getKey(), new StructureStart(e.getKey(), st.getChunkPos(), st.getReferences(), new PiecesContainer(kept)));
                CaravanRoads.LOG.info("CR-INTEGRATE {} start {},{}: {} of {} pieces moved off the road (largest height change {}), {} skipped (plans ready after {} ms)",
                        id, cx, cz, plan.moved(), ps.size(), maxDy, plan.dropped(), ms);
            }
        } catch (RuntimeException ex) {
            CaravanRoads.LOG.warn("CR-INTEGRATE failed for chunk {}: {}", chunk.getPos(), ex.toString());
        }
    }
}
