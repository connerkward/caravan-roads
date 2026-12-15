package dev.connerward.caravanroads.crsupport;

import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.world.TerrainSampler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Trial (Conner H1, 2026-12-05): Country Roads never crosses Small Ship water. Ship water is a lane at least
 * {@link #WIDTH} blocks wide and {@link #DEPTH} deep: the T2 corridor of ports-mod {@code ChannelGuard} and canal-city
 * {@code navcheck.mjs} (Small Ship collision box 3.5 wide + 2.25 each side, WaterSolver T2 depth 3).
 *
 * <p>Two hooks, both no-ops while {@link #enabled} is false:
 * <ul>
 *   <li>the coarse router (16-block cells) may not step into a cell whose centre is ship water, or into a cell an
 *       earlier plan was caught crossing ship water in ({@link #BLOCKED});</li>
 *   <li>a finished plan whose bridge, causeway or boardwalk stands over ship water gets those cells blocked and is
 *       re-planned, up to {@link #MAX_REPLANS} times; still crossing, the edge is dropped (no road).</li>
 * </ul>
 * Water comes from Country Roads' own {@link TerrainSampler} (FastHeights noise, or stored columns), the same source
 * its planner routes on, so no chunk is generated.
 *
 * <p>Width probe: from the point, along x, z and both diagonals, count samples (every {@link #PROBE_STEP} blocks) that
 * are at least {@link #DEPTH} deep; the narrowest of the four spans must reach {@link #WIDTH}. A river 10 wide passes
 * (its cross-axis span is 10), a creek 5 wide does not.
 */
public final class ShipWaterGate {
    private ShipWaterGate() {}

    /**
     * SHIP_WATER_GATE_ENABLED (flag, default OFF): roads avoid Small Ship water instead of bridging it. Off because it is
     * a trial for the H1 comparison (rerouted roads vs tall-arch / drawbridge bridges), not a decided feature;
     * {@code -Dcaravanroads.shipWaterGate=true} or {@code /countryroads shipgate true}.
     */
    public static final boolean SHIP_WATER_GATE_ENABLED = Boolean.getBoolean("tradewind_caravan_roads.shipWaterGate");
    public static volatile boolean enabled = SHIP_WATER_GATE_ENABLED;

    public static final int WIDTH = 8, DEPTH = 3, PROBE_STEP = 2, MAX_REPLANS = 8;
    private static final int[][] AXES = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};

    /** Router cells (Router.cellKey) a plan was caught crossing ship water in. */
    public static final Set<Long> BLOCKED = ConcurrentHashMap.newKeySet();
    private static final Map<Long, Boolean> SHIP = new ConcurrentHashMap<>();

    public static final AtomicLong PROBES = new AtomicLong(), ROUTER_REFUSED = new AtomicLong(), REPLANS = new AtomicLong(),
            DROPPED = new AtomicLong(), REROUTED = new AtomicLong();

    public static void reset() {
        BLOCKED.clear();
        SHIP.clear();
        PROBES.set(0);
        ROUTER_REFUSED.set(0);
        REPLANS.set(0);
        DROPPED.set(0);
        REROUTED.set(0);
    }

    public static long cellKey(int i, int j) {
        return (long) i << 32 ^ (long) j & 0xFFFFFFFFL;
    }

    static boolean deep(TerrainSampler t, int x, int z) {
        TerrainSampler.Sample s = t.sample(x, z);
        return s.wet() && s.depth() >= DEPTH;
    }

    /** Is (x, z) inside water a Small Ship lane fits through? Cached per block. */
    public static boolean shipWater(TerrainSampler t, int x, int z) {
        return SHIP.computeIfAbsent(cellKey(x, z), k -> {
            PROBES.incrementAndGet();
            if (!deep(t, x, z)) return false;
            int need = (WIDTH + PROBE_STEP - 1) / PROBE_STEP;   // steps each side that can matter
            for (int[] a : AXES) {
                double unit = a[0] != 0 && a[1] != 0 ? Math.sqrt(2) : 1;
                int run = 0;
                for (int sgn = -1; sgn <= 1; sgn += 2) {
                    for (int k2 = 1; k2 <= need; k2++) {
                        if (!deep(t, x + sgn * a[0] * k2 * PROBE_STEP, z + sgn * a[1] * k2 * PROBE_STEP)) break;
                        run++;
                    }
                }
                if (run * PROBE_STEP * unit + 1 < WIDTH) return false;
            }
            return true;
        });
    }

    /** A water-crossing run of a plan (bridge, causeway or boardwalk). */
    public record Crossing(int from, int to, byte kind, int x, int z, boolean ship, List<Long> cells) {}

    /** Every water-crossing run of the plan, with whether it stands over ship water and the router cells it does so in. */
    public static List<Crossing> crossings(TerrainSampler t, EdgePlan p) {
        List<Crossing> out = new ArrayList<>();
        int n = p.kind.length, i = 0;
        while (i < n) {
            byte k = p.kind[i];
            int j = i;
            while (j + 1 < n && p.kind[j + 1] == k) j++;
            if (k == EdgePlan.CAUSEWAY || k == EdgePlan.BRIDGE || k == EdgePlan.BOARDWALK) {
                List<Long> cells = new ArrayList<>();
                for (int q = i; q <= j; q++) {
                    int x = (int) Math.floor(p.x[q]), z = (int) Math.floor(p.z[q]);
                    if (shipWater(t, x, z)) {
                        long c = cellKey(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
                        if (!cells.contains(c)) cells.add(c);
                    }
                }
                int m = (i + j) / 2;
                out.add(new Crossing(i, j, k, (int) Math.floor(p.x[m]), (int) Math.floor(p.z[m]), !cells.isEmpty(), cells));
            }
            i = j + 1;
        }
        return out;
    }

    public static String stats() {
        return "ship-water gate " + (enabled ? "ON" : "off") + " (lane " + WIDTH + " wide x " + DEPTH + " deep): "
                + PROBES.get() + " width probes, " + ROUTER_REFUSED.get() + " router steps refused, " + BLOCKED.size()
                + " cells blocked after a crossing, " + REPLANS.get() + " re-plans, " + REROUTED.get() + " edges rerouted, "
                + DROPPED.get() + " edges dropped";
    }
}
