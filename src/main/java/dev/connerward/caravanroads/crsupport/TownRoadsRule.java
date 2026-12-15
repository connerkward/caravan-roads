package dev.connerward.caravanroads.crsupport;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure rules behind {@code CaravanConfig.roadsEndAtGates} and {@code villageStreetsAreRoad}: what a canal-towns
 * town (read through {@link TownRoads}) adds to Country Roads' footprint of it. No Country Roads or Minecraft types.
 *
 * <p>A gate is {@code {x, z, outX, outZ, halfWidth, floorY}}: (x, z) the middle wall cell, (out) the unit world step from
 * inside to outside. The wall piece's box reaches one block past the wall cell on every side, so a gate has two columns
 * in the box on its axis: the wall cell (s = 0) and the one outside it (s = 1). Both are passable for the dock search
 * and get a door floor so Country Roads paints road on them (it clears every road column inside a non-street piece box
 * except door-walk columns).
 */
public final class TownRoadsRule {
    /** A gate belongs to a city piece when its passage is within this many blocks of the piece's walk-column box. */
    static final int GATE_REACH = 4;

    private TownRoadsRule() {}

    public static long key(int x, int z) { return ((long) x << 32) | (z & 0xFFFFFFFFL); }

    /** Columns of one gate's passage: {x, z, floorY}, wall cell and the one outside it, across the gate's width. */
    public static List<int[]> gateCells(int[] g) {
        List<int[]> out = new ArrayList<>();
        int x = g[0], z = g[1], ox = g[2], oz = g[3], hw = Math.max(0, g[4]), y = g[5];
        for (int s = 0; s <= 1; s++) {
            for (int t = -hw; t <= hw; t++) out.add(new int[]{x + s * ox - t * oz, z + s * oz + t * ox, y});
        }
        return out;
    }

    /** Dock columns the road may start from: the middle of each gate, on the wall cell. Nearest to the partner is tried first by Country Roads. */
    public static List<int[]> docks(List<int[]> gates) {
        List<int[]> out = new ArrayList<>();
        for (int[] g : gates) out.add(new int[]{g[0], g[1]});
        return out;
    }

    /** Every column the dock search may enter (a walled town docked at its gates passes no street: the road leaves through the gate, it does not cross the town) although it lies in a town piece box: gate passages plus (when streets count) the walk columns. */
    public static Set<Long> passable(List<int[]> gates, int[] walk, boolean streets) {
        Set<Long> s = new HashSet<>();
        for (int[] g : gates) for (int[] c : gateCells(g)) s.add(key(c[0], c[1]));
        if (streets && walk != null) for (int i = 0; i + 1 < walk.length; i += 2) s.add(key(walk[i], walk[i + 1]));
        return s;
    }

    /**
     * The town's own footprint as {minX, minZ, maxX, maxZ}: the walk columns and gate passages, exactly (a gate's outer column is the box edge, so the first free column is the next one). canal-towns' city piece
     * box is the whole 160 x 128 plan area, 30 blocks and more past the walls, and Country Roads treats a whole non-street piece box
     * as blocked (no dock search, no road paint), so a road could never leave the town. This box replaces it in the footprint's
     * "others"; null when the town has no walk columns.
     */
    public static int[] core(List<int[]> gates, int[] walk) {
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        if (walk != null) for (int i = 0; i + 1 < walk.length; i += 2) {
            x0 = Math.min(x0, walk[i]); x1 = Math.max(x1, walk[i]); z0 = Math.min(z0, walk[i + 1]); z1 = Math.max(z1, walk[i + 1]);
        }
        if (x0 == Integer.MAX_VALUE) return null;
        int wx0 = x0, wz0 = z0, wx1 = x1, wz1 = z1;
        for (int[] g : gates) for (int[] c : gateCells(g)) {
            if (c[0] < wx0 - GATE_REACH || c[0] > wx1 + GATE_REACH || c[1] < wz0 - GATE_REACH || c[1] > wz1 + GATE_REACH) continue;   // another bank's gate
            x0 = Math.min(x0, c[0]); x1 = Math.max(x1, c[0]); z0 = Math.min(z0, c[1]); z1 = Math.max(z1, c[1]);
        }
        return new int[]{x0, z0, x1, z1};
    }
}
