package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.TownRoads;
import dev.connerward.caravanroads.crsupport.TownRoadsRule;
import io.github.profetgit.countryroads.world.StreetBands;
import io.github.profetgit.countryroads.world.VillageOracle;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code CaravanConfig.roadsEndAtGates} and {@code villageStreetsAreRoad}: gives Country Roads' footprint of a
 * canal-towns town what its pieces hide. canal-towns places its streets, canal bridges and walls as custom pieces, not
 * pool elements, so Country Roads sees one big "other" box with no street band and docks a road on a house door.
 *
 * <p>Two hooks, both on the footprint build (a cached, once-per-village computation): the piece list is captured where
 * it is generated ({@code lambda$footprint$11}), and the footprint the build returns ({@code lambda$footprint$14}) is
 * replaced by a copy whose {@code bands} also hold the town's walk columns (streets, market, canal bridges, paths;
 * Country Roads never paints road on a band column, prefers them in the dock search and docks on them) and whose
 * {@code doorCols} hold each gate's passage columns (Country Roads paints road on door columns inside a piece box, at that floor).
 * {@code DockingKeepOutMixin} then lets the dock search enter those columns and, with {@code roadsEndAtGates}, docks only at gates.
 */
@Mixin(value = VillageOracle.class, remap = false)
public abstract class VillageOracleTownMixin {

    @Unique private static final ThreadLocal<List<?>> CARAVANROADS$PIECES = new ThreadLocal<>();

    @Inject(method = "lambda$footprint$11", at = @At("RETURN"))
    private static void caravanroads$pieces(Structure s, Structure.GenerationContext ctx, CallbackInfoReturnable<List<?>> cir) {
        CARAVANROADS$PIECES.set(cir.getReturnValue());
    }

    /**
     * A port town (ports-mod): its street pieces leave the footprint's {@code others} (they are boxes round the street polyline, and a
     * non-street box is blocked to the dock search and clears every road column inside it) and join {@code streets}; their columns and
     * the gate's two rows become band columns / door columns, so a road docks at the gate (the inland end of the main street) and runs
     * onto the street instead of crossing the waterfront row. Every building, the market square and the dock stay in {@code others}.
     */
    @Unique
    private static VillageOracle.Footprint caravanroads$port(VillageOracle.Village v, VillageOracle.Footprint f, TownRoads.Town t) {
        LongOpenHashSet cols = new LongOpenHashSet(((StreetBandsAccess) (Object) f.bands()).caravanroads$cols());
        LongOpenHashSet paint = new LongOpenHashSet(((StreetBandsAccess) (Object) f.bands()).caravanroads$paint());
        for (int i = 0; i + 1 < t.walk().length; i += 2) cols.add(StreetBands.pack(t.walk()[i], t.walk()[i + 1]));
        Long2IntOpenHashMap doors = new Long2IntOpenHashMap(f.doorCols());
        for (int[] g : t.gates()) {
            for (int[] c : TownRoadsRule.gateCells(g)) {
                long k = StreetBands.pack(c[0], c[1]);
                cols.remove(k);
                paint.remove(k);
                doors.put(k, c[2]);
            }
        }
        List<BoundingBox> others = new ArrayList<>(f.others());
        List<BoundingBox> streets = new ArrayList<>(f.streets());
        for (TownRoads.City c : t.cities()) {
            if (others.remove(c.box())) streets.add(c.box());
        }
        VillageOracle.Footprint aug = new VillageOracle.Footprint(f.pieces(), streets, StreetBandsAccess.caravanroads$create(cols, paint), others, f.doorWalks(), doors);
        t = t.withSolid(others);
        CaravanRoads.LOG.info("CR-TOWN {} (port town): {} gate(s) {}, {} street piece(s), {} street columns, {} other boxes", v.pos().toShortString(),
                t.gates().size(), t.gates().isEmpty() ? "" : java.util.Arrays.toString(t.gates().get(0)), t.cities().size(), t.walk().length / 2, others.size());
        TownRoads.put(aug, t, v.key());
        return aug;
    }

    @Inject(method = "lambda$footprint$14", at = @At("RETURN"), cancellable = true)
    private void caravanroads$town(VillageOracle.Village v, Long key, CallbackInfoReturnable<VillageOracle.Footprint> cir) {
        List<?> pieces = CARAVANROADS$PIECES.get();
        CARAVANROADS$PIECES.remove();
        CaravanConfig cfg = CaravanConfig.get();
        if (pieces == null || !(cfg.roadsEndAtGates || cfg.villageStreetsAreRoad || cfg.portTownGates || cfg.streetEndsDock)) return;
        VillageOracle.Footprint f = cir.getReturnValue();
        TownRoads.Town t = cfg.portTownGates ? TownRoads.readPort(pieces) : null;
        if (t == null && (cfg.roadsEndAtGates || cfg.villageStreetsAreRoad)) t = TownRoads.read(pieces, cfg.roadsEndAtGates, cfg.villageStreetsAreRoad);
        if (t == null && cfg.streetEndsDock) t = TownRoads.readStreetEnds(pieces);
        if (f == null || t == null) return;
        if (t.portTown()) {
            cir.setReturnValue(caravanroads$port(v, f, t));
            return;
        }
        StreetBands old = f.bands();
        LongOpenHashSet cols = new LongOpenHashSet(((StreetBandsAccess) (Object) old).caravanroads$cols());
        LongOpenHashSet paint = new LongOpenHashSet(((StreetBandsAccess) (Object) old).caravanroads$paint());
        if (cfg.villageStreetsAreRoad) {
            for (int i = 0; i + 1 < t.walk().length; i += 2) cols.add(StreetBands.pack(t.walk()[i], t.walk()[i + 1]));
        }
        Long2IntOpenHashMap doors = new Long2IntOpenHashMap(f.doorCols());
        for (int[] g : t.gates()) {
            for (int[] c : TownRoadsRule.gateCells(g)) {
                long k = StreetBands.pack(c[0], c[1]);
                cols.remove(k);
                paint.remove(k);
                doors.put(k, c[2]);
            }
        }
        List<BoundingBox> others = new ArrayList<>(f.others());
        List<BoundingBox> pieceBoxes = new ArrayList<>(f.pieces());
        StringBuilder cores = new StringBuilder();
        for (TownRoads.City c : t.cities()) {
            int[] core = TownRoadsRule.core(t.gates(), c.walk());
            if (core == null) continue;
            BoundingBox cb = new BoundingBox(core[0], c.box().minY(), core[1], core[2], c.box().maxY(), core[3]);
            boolean gone = others.removeIf(b -> b.equals(c.box()));
            boolean gone2 = pieceBoxes.removeIf(b -> b.equals(c.box()));
            others.add(cb);
            pieceBoxes.add(cb);
            cores.append(java.util.Arrays.toString(core)).append(gone && gone2 ? "" : "(NOT FOUND)");
        }
        VillageOracle.Footprint aug = new VillageOracle.Footprint(pieceBoxes, f.streets(), StreetBandsAccess.caravanroads$create(cols, paint),
                others, f.doorWalks(), doors);
        List<BoundingBox> solid = new ArrayList<>(others);
        List<BoundingBox> br = t.bridges();
        solid.removeIf(br::contains);
        t = t.withSolid(solid);
        CaravanRoads.LOG.info("CR-TOWN {}: {} gate(s), {} city piece(s), {} bridge piece(s), {} walk columns, core boxes {}", v.pos().toShortString(),
                t.gates().size(), t.cities().size(), t.bridges().size(), t.walk().length / 2, cores);
        TownRoads.put(aug, t, v.key());
        cir.setReturnValue(aug);
    }
}
