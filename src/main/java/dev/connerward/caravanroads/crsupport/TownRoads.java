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
                        List<BoundingBox> solid, Set<Long> usedGates) {
        /** The dock-search obstacles of the town: the footprint's non-street boxes without the town's own bridge pieces and city boxes. */
        public Town withSolid(List<BoundingBox> s) { return new Town(gates, walk, passable, cities, bridges, s, usedGates); }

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
    private static volatile Method GATES, WALK;
    private static volatile boolean resolved;

    private static void resolve() {
        if (resolved) return;
        synchronized (TownRoads.class) {
            if (resolved) return;
            try {
                Class<?> c = Class.forName("io.github.connerkward.canaltowns.TownRoads");
                Class<?> piece = Class.forName("net.minecraft.world.level.levelgen.structure.StructurePiece");
                GATES = c.getMethod("gates", piece);
                WALK = c.getMethod("walkColumns", piece);
            } catch (ReflectiveOperationException | LinkageError e) {
                GATES = WALK = null;   // canal-towns not installed (or too old)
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
        return new Town(List.copyOf(gates), walk, TownRoadsRule.passable(gates, walk, streetsOn && !(gatesOn && !gates.isEmpty())), List.copyOf(cities), List.copyOf(bridges), List.of(), java.util.concurrent.ConcurrentHashMap.newKeySet());
    }

    private static final Map<Long, Town> BY_VILLAGE = new java.util.concurrent.ConcurrentHashMap<>();

    public static void put(Object footprint, Town t, long villageKey) { BY_FOOTPRINT.put(footprint, t); BY_VILLAGE.put(villageKey, t); }

    public static Town ofVillage(long villageKey) { return BY_VILLAGE.get(villageKey); }

    public static Town of(Object footprint) { return footprint == null ? null : BY_FOOTPRINT.get(footprint); }
}
