package dev.connerward.caravanroads.crsupport;

import dev.connerward.caravanroads.CaravanRoads;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.common.collect.MapMaker;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;

/**
 * What canal-towns knows about the roads of a town, read through its public {@code io.github.connerkward.canaltowns.TownRoads}
 * by reflection (no compile dependency; an absent or older canal-towns reads as "no towns"). Stored per Country Roads
 * footprint (identity, weak).
 */
public final class TownRoads {
    private TownRoads() {}

    /** The gates (see {@link TownRoadsRule}), the walk columns {x0, z0, x1, z1, ...} and the passable set built from them. */
    public record Town(List<int[]> gates, int[] walk, Set<Long> passable, List<City> cities, List<BoundingBox> bridges,
                        List<BoundingBox> solid, Set<Long> usedGates, boolean portTown, boolean streetEnd) {
        /** The dock-search obstacles of the town: the footprint's non-street boxes without the town's own bridge pieces and city boxes. */
        public Town withSolid(List<BoundingBox> s) { return new Town(gates, walk, passable, cities, bridges, s, usedGates, portTown, streetEnd); }

        public boolean solidAt(int x, int z) {
            for (BoundingBox b : solid) if (x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ()) return true;
            return false;
        }

        /** The gate whose centre column is (x, z), or null. */
        public int[] gateAt(int x, int z) {
            for (int[] g : gates) if (g[0] == x && g[1] == z) return g;
            return null;
        }

        public boolean hasFreeGate() { return usedGates.size() < gates.size(); }
    }

    /** One canal-towns city piece: its (oversized) box and its own walk columns. A bridge town has one per bank. */
    public record City(BoundingBox box, int[] walk) {}

    private static final Map<Object, Town> BY_FOOTPRINT = new MapMaker().weakKeys().concurrencyLevel(4).makeMap();
    private static volatile Method GATES, WALK, PORT_GATES, PORT_WALK, CLIFF_GATES, CLIFF_WALK;
    private static volatile boolean resolved;

    private static void resolve() {
        if (resolved) return;
        synchronized (TownRoads.class) {
            if (resolved) return;
            Class<?> piece;
            try {
                piece = Class.forName("net.minecraft.world.level.levelgen.structure.StructurePiece");
            } catch (ReflectiveOperationException | LinkageError e) {
                resolved = true;
                return;
            }
            try {
                Class<?> c = Class.forName("io.github.connerkward.canaltowns.TownRoads");
                GATES = c.getMethod("gates", piece);
                WALK = c.getMethod("walkColumns", piece);
            } catch (ReflectiveOperationException | LinkageError e) {
                GATES = WALK = null;   // canal-towns not installed (or too old)
            }
            try {
                Class<?> c = Class.forName("io.github.connerkward.ports.TownRoads");
                PORT_GATES = c.getMethod("gates", piece);
                PORT_WALK = c.getMethod("walkColumns", piece);
            } catch (ReflectiveOperationException | LinkageError e) {
                PORT_GATES = PORT_WALK = null;   // ports-mod not installed (or older than 0.6.4)
            }
            try {
                Class<?> c = Class.forName("io.github.connerkward.cliffvillages.TownRoads");
                CLIFF_GATES = c.getMethod("gates", piece);
                CLIFF_WALK = c.getMethod("walkColumns", piece);
            } catch (ReflectiveOperationException | LinkageError e) {
                CLIFF_GATES = CLIFF_WALK = null;   // cliff-villages not installed (or older than 1.2.0)
            }
            resolved = true;
        }
    }

    /**
     * Reads a town from a village's pieces, or null when none of them is a canal-towns wall or city piece. */
    @SuppressWarnings("unchecked")
    public static Town read(List<?> pieces, boolean gatesOn, boolean streetsOn) {
        resolve();
        if (GATES == null || pieces == null) return null;
        List<int[]> gates = new ArrayList<>();
        int[] walk = new int[0];
        List<City> cities = new ArrayList<>();
        List<BoundingBox> bridges = new ArrayList<>();
        try {
            for (Object p : pieces) {
                gates.addAll((List<int[]>) GATES.invoke(null, p));
                String cn = p.getClass().getSimpleName();
                if (cn.equals("DrawbridgePiece") || cn.equals("KitBridgePiece")) bridges.add(((StructurePiece) p).getBoundingBox());
                int[] w = (int[]) WALK.invoke(null, p);
                if (w.length > 0) {
                    cities.add(new City(((StructurePiece) p).getBoundingBox(), w));
                    int[] all = java.util.Arrays.copyOf(walk, walk.length + w.length);
                    System.arraycopy(w, 0, all, walk.length, w.length);
                    walk = all;
                }
            }
        } catch (ReflectiveOperationException e) {
            CaravanRoads.LOG.warn("canal-towns TownRoads read failed: {}", e.toString());
            return null;
        }
        if (gates.isEmpty() && walk.length == 0) return null;
        return new Town(List.copyOf(gates), walk, TownRoadsRule.passable(gates, walk, streetsOn && !(gatesOn && !gates.isEmpty())), List.copyOf(cities), List.copyOf(bridges), List.of(), java.util.concurrent.ConcurrentHashMap.newKeySet(), false, false);
    }

    /**
     * Reads a port town (ports-mod 0.6.4+, {@code io.github.connerkward.ports.TownRoads}) from a village's pieces: every street piece is
     * a "city" (its box and walk columns), the main street's inland end is the one gate. Null when none of the pieces is a port town piece.
     */
    @SuppressWarnings("unchecked")
    public static Town readPort(List<?> pieces) {
        resolve();
        if (PORT_GATES == null || pieces == null) return null;
        List<int[]> gates = new ArrayList<>();
        int[] walk = new int[0];
        List<City> streets = new ArrayList<>();
        try {
            for (Object p : pieces) {
                gates.addAll((List<int[]>) PORT_GATES.invoke(null, p));
                int[] w = (int[]) PORT_WALK.invoke(null, p);
                if (w.length == 0) continue;
                streets.add(new City(((StructurePiece) p).getBoundingBox(), w));
                int[] all = java.util.Arrays.copyOf(walk, walk.length + w.length);
                System.arraycopy(w, 0, all, walk.length, w.length);
                walk = all;
            }
        } catch (ReflectiveOperationException e) {
            CaravanRoads.LOG.warn("ports-mod TownRoads read failed: {}", e.toString());
            return null;
        }
        if (gates.isEmpty() && walk.length == 0) return null;
        return new Town(List.copyOf(gates), walk, TownRoadsRule.passable(gates, walk, true), List.copyOf(streets), List.of(), List.of(),
                java.util.concurrent.ConcurrentHashMap.newKeySet(), true, false);
    }

    /**
     * Reads a village's StreetEnds (design 2026-12-16 s5.2): the road gate and street columns a village type publishes through its own
     * {@code TownRoads} (cliff-villages 1.2.0+: rugged villages). Null when no piece publishes any.
     */
    @SuppressWarnings("unchecked")
    public static Town readStreetEnds(List<?> pieces) {
        resolve();
        if (CLIFF_GATES == null || pieces == null) return null;
        List<int[]> gates = new ArrayList<>();
        int[] walk = new int[0];
        try {
            for (Object p : pieces) {
                gates.addAll((List<int[]>) CLIFF_GATES.invoke(null, p));
                int[] w = (int[]) CLIFF_WALK.invoke(null, p);
                if (w.length == 0) continue;
                int[] all = java.util.Arrays.copyOf(walk, walk.length + w.length);
                System.arraycopy(w, 0, all, walk.length, w.length);
                walk = all;
            }
        } catch (ReflectiveOperationException e) {
            CaravanRoads.LOG.warn("cliff-villages TownRoads read failed: {}", e.toString());
            return null;
        }
        if (gates.isEmpty()) return null;                       // no gate: nothing to dock on (the street bands of the footprint stay as they are)
        // no "city" boxes: a StreetEnd village keeps its own boxes (the structure guard stays as it is), the road only docks on the gate and follows the street columns
        return new Town(List.copyOf(gates), walk, TownRoadsRule.passable(gates, walk, true), List.of(), List.of(), List.of(),
                java.util.concurrent.ConcurrentHashMap.newKeySet(), false, true);
    }

    /** Are gate docks on for this town: canal-towns towns follow {@code roadsEndAtGates}, port towns {@code portTownGates}, StreetEnd villages {@code streetEndsDock}. */
    public static boolean gatesOn(Town t, dev.connerward.caravanroads.CaravanConfig cfg) {
        return t != null && (t.portTown() ? cfg.portTownGates : t.streetEnd() ? cfg.streetEndsDock : cfg.roadsEndAtGates);
    }

    /** Is this a town street piece (a port town street, or a canal-towns city piece with walk columns)? Those stay paintable. */
    public static boolean isTownStreet(Object piece) {
        resolve();
        try {
            if (PORT_WALK != null && ((int[]) PORT_WALK.invoke(null, piece)).length > 0) return true;
            return false;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static final Map<Long, Town> BY_VILLAGE = new java.util.concurrent.ConcurrentHashMap<>();

    public static void put(Object footprint, Town t, long villageKey) { BY_FOOTPRINT.put(footprint, t); BY_VILLAGE.put(villageKey, t); }

    public static Town ofVillage(long villageKey) { return BY_VILLAGE.get(villageKey); }

    public static Town of(Object footprint) { return footprint == null ? null : BY_FOOTPRINT.get(footprint); }
}
