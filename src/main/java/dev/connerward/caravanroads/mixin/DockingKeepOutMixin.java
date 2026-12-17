package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.KeepOut;
import dev.connerward.caravanroads.crsupport.TownRoads;
import dev.connerward.caravanroads.crsupport.TownRoadsRule;
import dev.connerward.caravanroads.crsupport.WatersideIndex;
import io.github.profetgit.countryroads.world.StreetBands;
import io.github.profetgit.countryroads.world.TerrainSampler;
import io.github.profetgit.countryroads.world.VillageOracle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Port keep-out, docking half ({@code CaravanConfig.portKeepOutRadius}). Country Roads docks a road on the street band
 * column nearest the partner village ({@code Docking.connect}); in a modded harbour town that is often a
 * street right beside the dock head or pier. This drops every band column within the keep-out of the town's waterside
 * pieces (and of registered port boxes), so the road docks on a land-side street instead. If no column is left the
 * original list is kept, and {@code RoadNetworkPieceGuardMixin} stops the road at the keep-out edge.
 *
 * <p>The connector search from the chosen band column to the dock exit ({@code Docking.search}) also treats keep-out
 * cells as blocked (like a building), so the exit, where the coarse route starts, is outside the keep-out too. In the
 * 2026-12-05 fresh window at St. Ninian's, without this the connector walked from a land-side street back past the
 * pier toward its south-east partner, and the guard cut it at the keep-out edge.
 */
@Mixin(targets = "io.github.profetgit.countryroads.plan.Docking", remap = false)
public abstract class DockingKeepOutMixin {

    @Unique private static final ThreadLocal<VillageOracle.Footprint> CARAVANROADS$F = new ThreadLocal<>();
    /** Keep-out boxes for the connect call in progress; empty when off or when every band column is inside. */
    @Unique private static final ThreadLocal<List<int[]>> CARAVANROADS$BOXES = ThreadLocal.withInitial(List::of);

    @Inject(method = "connect", at = @At("HEAD"))
    private static void caravanroads$remember(VillageOracle.Footprint f, int partnerX, int partnerZ, TerrainSampler terrain,
                                              CallbackInfoReturnable<Object> cir) {
        CARAVANROADS$F.set(f);
        CARAVANROADS$BOXES.set(List.of());
    }

    @Redirect(method = "connect", at = @At(value = "INVOKE",
            target = "Lio/github/profetgit/countryroads/world/StreetBands;columns()Ljava/util/List;"))
    private static List<int[]> caravanroads$dockable(StreetBands bands) {
        List<int[]> cols = bands.columns();
        CaravanConfig cfg = CaravanConfig.get();
        TownRoads.Town town = TownRoads.of(CARAVANROADS$F.get());
        if (!TownRoads.gatesOn(town, cfg)) town = null;
        if (town != null && !town.gates().isEmpty()) return TownRoadsRule.docks(town.gates());   // roadsEndAtGates: dock at a gate
        int r = cfg.portKeepOutRadius;
        VillageOracle.Footprint f = CARAVANROADS$F.get();
        if (r <= 0 || f == null) return cols;
        List<int[]> boxes = new ArrayList<>(WatersideIndex.of(f));
        if (!KeepOut.registered().isEmpty()) {
            int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
            for (int[] c : cols) { x0 = Math.min(x0, c[0]); z0 = Math.min(z0, c[1]); x1 = Math.max(x1, c[0]); z1 = Math.max(z1, c[1]); }
            KeepOut.clip(KeepOut.registered(), boxes, x0, z0, x1, z1, r);
        }
        List<int[]> out = KeepOut.dockable(cols, boxes, r);
        CARAVANROADS$BOXES.set(out == cols ? List.of() : boxes);
        return out;
    }

    /** With gate docks, Country Roads must not take the empty-band shortcut to door walks. */
    @Redirect(method = "connect", at = @At(value = "INVOKE",
            target = "Lio/github/profetgit/countryroads/world/StreetBands;isEmpty()Z"))
    private static boolean caravanroads$bandsEmpty(StreetBands bands) {
        if (bands.isEmpty()) {
            TownRoads.Town t = TownRoads.of(CARAVANROADS$F.get());
            if (TownRoads.gatesOn(t, CaravanConfig.get()) && !t.gates().isEmpty()) return false;
        }
        return bands.isEmpty();
    }

    @Redirect(method = "search", at = @At(value = "INVOKE",
            target = "Lio/github/profetgit/countryroads/world/VillageOracle$Footprint;inOther(III)Z"))
    private static boolean caravanroads$keepOutBlocks(VillageOracle.Footprint f, int x, int z, int inflate) {
        TownRoads.Town t = inflate == 0 ? TownRoads.of(f) : null;
        if (t != null) {
            if (t.passable().contains(TownRoadsRule.key(x, z))) return false;   // a town's own street or gate passage
            if (t.solidAt(x, z)) return true;                                      // everything but the town's own bridge pieces and city box
        } else if (f.inOther(x, z, inflate)) {
            return true;
        }
        if (inflate != 0) return false;
        List<int[]> boxes = CARAVANROADS$BOXES.get();
        return !boxes.isEmpty() && KeepOut.near(boxes, x, z, CaravanConfig.get().portKeepOutRadius);
    }

    /**
     * Gate choice for {@code roadsEndAtGates}: Country Roads tries dock columns nearest the partner first. For a town's gate columns
     * the sort key becomes the distance plus 400 for a gate facing away from the partner and 150 for a gate another road already
     * left by, so a free gate facing the partner comes first. (A town's gates are within about 100 blocks of each other.)
     */
    @Inject(method = "lambda$connect$0", at = @At("HEAD"), cancellable = true)
    private static void caravanroads$gateKey(int px, int pz, int[] c, CallbackInfoReturnable<Double> cir) {
        TownRoads.Town t = TownRoads.of(CARAVANROADS$F.get());
        if (!TownRoads.gatesOn(t, CaravanConfig.get())) return;
        int[] g = t == null ? null : t.gateAt(c[0], c[1]);
        if (g == null) return;
        double d = Math.hypot(c[0] - px, c[1] - pz);
        boolean facing = g[2] * (px - g[0]) + g[3] * (pz - g[1]) > 0;
        boolean used = t.usedGates().contains(TownRoadsRule.key(c[0], c[1]));
        cir.setReturnValue(d + (facing ? 0 : 400) + (used ? 150 : 0));
    }

    @Inject(method = "connect", at = @At("RETURN"))
    private static void caravanroads$gateUsed(VillageOracle.Footprint f, int px, int pz, TerrainSampler terrain, CallbackInfoReturnable<Object> cir) {
        TownRoads.Town t = TownRoads.of(f);
        Object r = cir.getReturnValue();
        if (t == null || r == null) return;
        ConnectorAccess c = (ConnectorAccess) r;
        if (t.gateAt(c.caravanroads$dockX(), c.caravanroads$dockZ()) != null) t.usedGates().add(TownRoadsRule.key(c.caravanroads$dockX(), c.caravanroads$dockZ()));
    }

    /** A town's connector search may reach farther than Country Roads' 56 blocks: from a gate it has to get round the river-side pieces. */
    @ModifyConstant(method = "search", constant = @Constant(intValue = 56))
    private static int caravanroads$reach(int stock) {
        return TownRoads.of(CARAVANROADS$F.get()) != null ? 128 : stock;
    }

    @Inject(method = "search", at = @At("RETURN"))
    private static void caravanroads$townDebug(VillageOracle.Footprint f, int x, int z, int px, int pz, CallbackInfoReturnable<Object> cir) {
        if (!TOWN_DEBUG || TownRoads.of(f) == null) return;
        CaravanRoads.LOG.info("CR-TOWN-SEARCH from {},{} toward {},{}: {}", x, z, px, pz, cir.getReturnValue() == null ? "NO PATH" : cir.getReturnValue());
    }

    @Inject(method = "search", at = @At("HEAD"))
    private static void caravanroads$townDebugHead(VillageOracle.Footprint f, int x, int z, int px, int pz, CallbackInfoReturnable<Object> cir) {
        if (!TOWN_DEBUG || TownRoads.of(f) == null) return;
        StringBuilder sb = new StringBuilder("CR-TOWN-START ").append(x).append(',').append(z).append(" nbrs:");
        for (int dz = -2; dz <= 2; dz++) {
            for (int dx = -2; dx <= 2; dx++) {
                boolean pass = TownRoads.of(f).passable().contains(TownRoadsRule.key(x + dx, z + dz));
                sb.append(f.inOther(x + dx, z + dz, 0) ? (pass ? 'p' : '#') : (pass ? 'P' : '.'));
            }
            sb.append('/');
        }
        int in = 0;
        for (var b : f.others()) if (b.isInside(x, 70, z)) in++;
        sb.append(" othersContainingStart=").append(in).append(" inflate12-contains(start)=").append(f.contains(x, z, 12));
        for (var b : f.others()) if (b.minX() <= x + 3 && b.maxX() >= x - 3 && b.minZ() <= z + 3 && b.maxZ() >= z - 3) sb.append(" box").append(b);
        CaravanRoads.LOG.info(sb.toString());
    }

    @Unique private static final boolean TOWN_DEBUG = Boolean.getBoolean("tradewind_caravan_roads.townDebug");
}
