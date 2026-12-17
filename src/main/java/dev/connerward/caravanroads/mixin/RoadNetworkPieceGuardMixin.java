package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.KeepOut;
import dev.connerward.caravanroads.crsupport.PieceGuard;
import dev.connerward.caravanroads.crsupport.Spared;
import dev.connerward.caravanroads.crsupport.WatersideIndex;
import io.github.profetgit.countryroads.plan.ChunkMask;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import io.github.profetgit.countryroads.world.StreetBands;
import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * {@code CaravanConfig.spareDestinationPieces} (default on; only acts when {@code roadDestinations}/{@code roadTiers} list
 * something). Country Roads must not paint road, verge, bank or fill on a configured destination's own pieces: it uses
 * the solid blocks there (walls, crates, floors) as ground and piled dirt on a modded fort gate
 * (docs/experiments/2026-12-05-road-fill-on-structures.md). Every chunk mask Country Roads hands out passes through
 * {@code RoadNetwork.mask}; on return, {@link PieceGuard} clears the columns on a destination's building pieces and, inside its street pieces, every column more than 1 block from
 * the street band, using the predicted footprint Country Roads plans against. The road still meets the street band, so it
 * joins the destination's lanes and streets (docs/experiments/2026-12-05-road-joins-lanes.md). Routing is unchanged.
 *
 * <p>Then the port keep-out ({@code CaravanConfig.portKeepOutRadius}): every column within the radius of a waterside
 * piece of any village Country Roads knows here, or of a box registered through {@code api.KeepOutApi}, is cleared
 * (docs/experiments/2026-12-05-port-keepout.md). {@code DockingKeepOutMixin} has already moved the dock to a land-side
 * street where the town has one.
 */
@Mixin(value = RoadNetwork.class, remap = false)
public abstract class RoadNetworkPieceGuardMixin {

    @Shadow @Final public VillageOracle oracle;
    @Shadow public abstract List<BoundingBox> structureBoxes(int cx, int cz);

    @Unique private static final Set<ChunkMask> CARAVANROADS$DONE = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    @Unique private static final AtomicLong CARAVANROADS$CLEARED = new AtomicLong();
    @Unique private static final AtomicLong CARAVANROADS$CHUNKS = new AtomicLong();
    @Unique private static final AtomicLong CARAVANROADS$ALL = new AtomicLong();
    @Unique private static final AtomicLong CARAVANROADS$ALL_CHUNKS = new AtomicLong();
    @Unique private static final AtomicLong CARAVANROADS$KEPT_OUT = new AtomicLong();
    @Unique private static final AtomicLong CARAVANROADS$KEPT_OUT_CHUNKS = new AtomicLong();

    @Inject(method = "mask(II)Lio/github/profetgit/countryroads/plan/ChunkMask;", at = @At("RETURN"))
    private void caravanroads$spareDestinationPieces(int cx, int cz, CallbackInfoReturnable<ChunkMask> cir) {
        ChunkMask m = cir.getReturnValue();
        if (m == null || !m.any() || m == ChunkMask.EMPTY) return;
        CaravanConfig cfg = CaravanConfig.get();
        Set<String> ids = cfg.spareDestinationPieces ? cfg.allDestinationIds() : Set.of();
        int r = cfg.portKeepOutRadius;
        if (ids.isEmpty() && r <= 0 && !cfg.spareAllStructures) return;
        // The mask is already in Country Roads' cache, so another generation thread can be handed it now. Every hand-out
        // returns through this method, so holding the mask's lock until it is guarded makes every caller see the result.
        synchronized (m) {
            if (CARAVANROADS$DONE.contains(m)) return;
            if (cfg.spareAllStructures) caravanroads$spareAll(m, cx, cz);
            if (!ids.isEmpty()) caravanroads$apply(m, cx, cz, ids);
            if (r > 0) caravanroads$keepOut(m, cx, cz, r);
            CARAVANROADS$DONE.add(m);
        }
    }

    /**
     * {@code spareAllStructures}: every non-street piece box of every village and every other structure start near this chunk, +1 block,
     * at all heights. Villages: Country Roads' footprint {@code others} (for a town with custom pieces, as {@code VillageOracleTownMixin}
     * leaves it: streets and gate passages are not in it). Other structures: {@code structureBoxes}. The town's door / gate columns stay.
     */
    @Unique
    private void caravanroads$spareAll(ChunkMask m, int cx, int cz) {
        int x0 = (cx << 4) - PieceGuard.ALL_MARGIN, z0 = (cz << 4) - PieceGuard.ALL_MARGIN;
        int x1 = (cx << 4) + 15 + PieceGuard.ALL_MARGIN, z1 = (cz << 4) + 15 + PieceGuard.ALL_MARGIN;
        List<int[]> boxes = new ArrayList<>();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet exempt = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (VillageOracle.Village v : this.oracle.find(cx - 12, cz - 12, cx + 12, cz + 12)) {
            VillageOracle.Footprint f = this.oracle.footprint(v);
            f = dev.connerward.caravanroads.crsupport.VillageIntegrate.filterKnown(f, CaravanConfig.get());
            int before = boxes.size();
            caravanroads$clip(f.others(), boxes, x0, z0, x1, z1);
            if (boxes.size() > before) exempt.addAll(f.doorCols().keySet());
        }
        caravanroads$clip(this.structureBoxes(cx, cz), boxes, x0, z0, x1, z1);
        if (boxes.isEmpty()) return;
        Spared.put(m, new Spared.Boxes(List.copyOf(boxes), exempt::contains));
        int n = PieceGuard.spareAll(cx, cz, m.in, boxes, exempt::contains);
        if (n > 0) {
            long total = CARAVANROADS$ALL.addAndGet(n);
            long chunks = CARAVANROADS$ALL_CHUNKS.incrementAndGet();
            if (chunks <= 40 || chunks % 100 == 0) {
                CaravanRoads.LOG.info("CR-SPARE-ALL chunk {},{}: {} road columns on structure boxes left unpainted ({} in {} chunks so far)",
                        cx, cz, n, total, chunks);
            }
        }
    }

    @Unique
    private void caravanroads$keepOut(ChunkMask m, int cx, int cz, int r) {
        int x0 = cx << 4, z0 = cz << 4, x1 = x0 + 15, z1 = z0 + 15;
        List<int[]> boxes = new ArrayList<>();
        for (VillageOracle.Village v : this.oracle.find(cx - 12, cz - 12, cx + 12, cz + 12)) {
            KeepOut.clip(WatersideIndex.of(this.oracle.footprint(v)), boxes, x0, z0, x1, z1, r);
        }
        KeepOut.clip(KeepOut.registered(), boxes, x0, z0, x1, z1, r);
        int n = KeepOut.clear(cx, cz, m.in, boxes, r);
        if (n > 0) {
            long total = CARAVANROADS$KEPT_OUT.addAndGet(n);
            long chunks = CARAVANROADS$KEPT_OUT_CHUNKS.incrementAndGet();
            if (chunks <= 40 || chunks % 100 == 0) {
                CaravanRoads.LOG.info("CR-KEEPOUT chunk {},{}: {} road columns within {} of a port or pier left unpainted ({} in {} chunks so far)",
                        cx, cz, n, r, total, chunks);
            }
        }
    }

    @Unique
    private void caravanroads$apply(ChunkMask m, int cx, int cz, Set<String> ids) {
        int x0 = (cx << 4) - PieceGuard.MARGIN, z0 = (cz << 4) - PieceGuard.MARGIN;
        int x1 = (cx << 4) + 15 + PieceGuard.MARGIN, z1 = (cz << 4) + 15 + PieceGuard.MARGIN;
        List<int[]> buildings = new ArrayList<>();
        List<int[]> streets = new ArrayList<>();
        List<StreetBands> bands = new ArrayList<>();
        for (VillageOracle.Village v : this.oracle.find(cx - 12, cz - 12, cx + 12, cz + 12)) {
            if (!ids.contains(v.structure().toString())) continue;
            VillageOracle.Footprint f = this.oracle.footprint(v);
            int before = buildings.size() + streets.size();
            caravanroads$clip(f.others(), buildings, x0, z0, x1, z1);
            caravanroads$clip(f.streets(), streets, x0, z0, x1, z1);
            if (buildings.size() + streets.size() > before && !f.bands().isEmpty()) bands.add(f.bands());
        }
        if (buildings.isEmpty() && streets.isEmpty()) return;
        double[] surface = new double[256];
        for (int i = 0; i < 256; i++) surface[i] = m.in[i] == Float.NEGATIVE_INFINITY ? 0 : m.surface(i);
        PieceGuard.Band band = (x, z) -> {
            for (StreetBands b : bands) if (b.contains(x, z)) return true;
            return false;
        };
        int n = PieceGuard.spare(cx, cz, m.in, surface, buildings, streets, band);
        if (n > 0) {
            long total = CARAVANROADS$CLEARED.addAndGet(n);
            long chunks = CARAVANROADS$CHUNKS.incrementAndGet();
            if (chunks <= 20 || chunks % 100 == 0) {
                CaravanRoads.LOG.info("CR-SPARE chunk {},{}: {} road columns on destination pieces left unpainted ({} in {} chunks so far)",
                        cx, cz, n, total, chunks);
            }
        }
    }

    @Unique
    private static void caravanroads$clip(List<BoundingBox> from, List<int[]> to, int x0, int z0, int x1, int z1) {
        for (BoundingBox b : from) {
            if (b.maxX() >= x0 && b.minX() <= x1 && b.maxZ() >= z0 && b.minZ() <= z1) {
                to.add(new int[]{b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()});
            }
        }
    }
}
