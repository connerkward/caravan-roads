package dev.connerward.caravanroads.crsupport;

import dev.connerward.caravanroads.CaravanConfig;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * {@code villagesIntegrateRoads}: the Country Roads bound half. Turns the road plans near a village into corridor segments and runs
 * {@link PieceSkip} on either the real start's pieces (structure start) or the oracle's predicted footprint (road mask), so both sides skip
 * the same boxes.
 */
public final class VillageIntegrate {
    private VillageIntegrate() {}

    public static boolean idMatches(ResourceLocation id, CaravanConfig cfg) {
        if (id == null) return false;
        String s = id.toString();
        for (String p : cfg.villagesIntegrateIds) if (s.startsWith(p)) return true;
        return false;
    }

    /**
     * Ground, causeway, boardwalk and bridge stretches of every plan near the box region (a road on a bridge over a gorge still runs through
     * the village's pieces: gen7's waterfall village lost 7 of 15 pieces to a deck). Tunnels are underground and skipped.
     */
    public static List<RoadCorridor.Seg> corridor(List<EdgePlan> plans, double minX, double minZ, double maxX, double maxZ, double pad) {
        List<RoadCorridor.Seg> out = new ArrayList<>();
        for (EdgePlan p : plans) {
            int n = p.x.length;
            for (int i = 0; i + 1 < n; i++) {
                if (p.kind[i] == EdgePlan.TUNNEL || p.kind[i + 1] == EdgePlan.TUNNEL) continue;
                out.addAll(RoadCorridor.clip(new double[]{p.x[i], p.x[i + 1]}, new double[]{p.z[i], p.z[i + 1]},
                        new float[]{p.hw[i], p.hw[i + 1]}, minX, minZ, maxX, maxZ, pad));
            }
        }
        return out;
    }

    /**
     * The oracle's footprint with the boxes of the pieces the road corridor skips removed, and the boxes of the pieces it moves shifted, in
     * {@code pieces} and {@code others}.
     */
    public static VillageOracle.Footprint filter(VillageOracle.Footprint f, List<EdgePlan> plans, CaravanConfig cfg) {
        if (f.others().isEmpty() || plans.isEmpty()) return f;
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BoundingBox b : f.pieces()) {
            minX = Math.min(minX, b.minX()); minZ = Math.min(minZ, b.minZ()); maxX = Math.max(maxX, b.maxX()); maxZ = Math.max(maxZ, b.maxZ());
        }
        if (minX == Integer.MAX_VALUE) return f;
        List<RoadCorridor.Seg> corridor = corridor(plans, minX, minZ, maxX, maxZ, cfg.villagesIntegrateMargin);
        if (corridor.isEmpty()) return f;
        Set<BoundingBox> others = new HashSet<>(f.others());
        List<BoundingBox> order = new ArrayList<>(f.pieces());
        List<PieceSkip.Piece> ps = new ArrayList<>();
        for (BoundingBox b : order) { boolean street = !others.contains(b); ps.add(new PieceSkip.Piece(box(b), street, !street)); }
        PieceSkip.Plan plan = PieceSkip.plan(ps, corridor, cfg.villagesIntegrateMargin, cfg.villagesIntegrateMaxLoss, cfg.villagesIntegrateMaxShift);
        if (!plan.changes()) return f;
        java.util.Map<BoundingBox, BoundingBox> to = new java.util.HashMap<>();
        for (int i = 0; i < order.size(); i++) {
            BoundingBox b = order.get(i);
            if (plan.drop()[i]) to.put(b, null);
            else if (plan.shift()[i] != null) to.put(b, b.moved(plan.shift()[i][0], 0, plan.shift()[i][1]));
        }
        List<BoundingBox> pieces = new ArrayList<>(), keptOthers = new ArrayList<>();
        for (BoundingBox b : f.pieces()) { BoundingBox m = to.containsKey(b) ? to.get(b) : b; if (m != null) pieces.add(m); }
        for (BoundingBox b : f.others()) { BoundingBox m = to.containsKey(b) ? to.get(b) : b; if (m != null) keptOthers.add(m); }
        return new VillageOracle.Footprint(pieces, f.streets(), f.bands(), keptOthers, f.doorWalks(), f.doorCols());
    }

    /** Chunk distance in blocks the plans around a village start are read with: the same read at structure start and at mask time. */
    public static final int REACH = 140;

    private static final java.util.Map<Object, VillageOracle.Village> OWNER = new com.google.common.collect.MapMaker().weakKeys().concurrencyLevel(4).makeMap();
    private static final java.util.Map<Object, VillageOracle.Footprint> DONE = new com.google.common.collect.MapMaker().weakKeys().concurrencyLevel(4).makeMap();

    /** Remember which village a footprint belongs to (the footprint itself carries no id or chunk). */
    public static void record(VillageOracle.Footprint f, VillageOracle.Village v) { if (f != null) OWNER.put(f, v); }

    /**
     * {@link #filter} for footprints of a configured village structure, reading the plans around the village's start chunk (as the structure
     * start did) so both make the same decision; any other footprint is returned unchanged. Memoised per footprint.
     */
    public static VillageOracle.Footprint filterKnown(VillageOracle.Footprint f, CaravanConfig cfg) {
        if (!cfg.villagesIntegrateRoads) return f;
        VillageOracle.Village v = OWNER.get(f);
        if (v == null || !idMatches(v.structure(), cfg)) return f;
        VillageOracle.Footprint done = DONE.get(f);
        if (done != null) return done;
        net.minecraft.server.level.ServerLevel level = dev.connerward.caravanroads.CaravanServer.overworld();
        io.github.profetgit.countryroads.plan.RoadNetwork n = level == null ? null : io.github.profetgit.countryroads.plan.RoadNetwork.get(level);
        if (n == null) return f;
        VillageOracle.Footprint out = filter(f, n.plansNear(v.chunk().x, v.chunk().z, REACH), cfg);
        DONE.put(f, out);
        return out;
    }

    /** One line per plan for the log when no corridor was found: points, kinds present, nearest point to the box. */
    public static String describe(List<EdgePlan> plans, double minX, double minZ, double maxX, double maxZ) {
        StringBuilder sb = new StringBuilder();
        for (EdgePlan p : plans) {
            double best = Double.MAX_VALUE; int[] kinds = new int[5];
            for (int i = 0; i < p.x.length; i++) {
                double dx = Math.max(Math.max(minX - p.x[i], 0), p.x[i] - maxX), dz = Math.max(Math.max(minZ - p.z[i], 0), p.z[i] - maxZ);
                best = Math.min(best, Math.sqrt(dx * dx + dz * dz));
                if (p.kind[i] >= 0 && p.kind[i] < 5) kinds[p.kind[i]]++;
            }
            sb.append(" [").append(p.x.length).append(" pts, nearest ").append((int) best).append(" blocks, kinds ").append(java.util.Arrays.toString(kinds)).append("]");
        }
        return sb.toString();
    }

    public static int[] box(BoundingBox b) { return new int[]{b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()}; }
}
