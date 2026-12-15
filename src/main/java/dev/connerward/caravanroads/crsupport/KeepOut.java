package dev.connerward.caravanroads.crsupport;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Port keep-out ({@code CaravanConfig.portKeepOutRadius}): no road column within {@code r} blocks (horizontal, Chebyshev)
 * of a waterside box. Pure, so it is unit-tested without Minecraft. Boxes are {@code {minX, minY, minZ, maxX, maxY, maxZ}}
 * like {@link PieceGuard}; only x and z are used, a pier is kept clear at every height.
 *
 * <p>Waterside boxes come from two places: pool elements matching {@code portKeepOutElements} in the villages Country
 * Roads plans (recorded per footprint by {@code VillageOracleStreetMixin}), and {@link #register boxes} other mods add
 * (ports-mod's planned and placed ports, through {@code api.KeepOutApi}). Registered boxes are overworld boxes; the
 * registry is cleared when the server stops.
 */
public final class KeepOut {
    private KeepOut() {}

    private static final List<int[]> REGISTERED = new CopyOnWriteArrayList<>();

    /** Horizontal Chebyshev distance from (x, z) to the box, 0 inside. */
    public static int dist(int[] b, int x, int z) {
        return Math.max(Math.max(b[0] - x, x - b[3]), Math.max(Math.max(b[2] - z, z - b[5]), 0));
    }

    public static boolean near(List<int[]> boxes, int x, int z, int r) {
        for (int[] b : boxes) if (dist(b, x, z) <= r) return true;
        return false;
    }

    /** Boxes from {@code from} that reach within {@code r} of the x/z rectangle, appended to {@code to}. */
    public static void clip(List<int[]> from, List<int[]> to, int x0, int z0, int x1, int z1, int r) {
        for (int[] b : from) {
            if (b[3] >= x0 - r && b[0] <= x1 + r && b[5] >= z0 - r && b[2] <= z1 + r) to.add(b);
        }
    }

    /**
     * Clears every painted column of chunk (cx, cz) within {@code r} of a box ({@code in[i] = -inf}, Country Roads'
     * "not road"). Returns the number cleared.
     */
    public static int clear(int cx, int cz, float[] in, List<int[]> boxes, int r) {
        if (r <= 0 || boxes.isEmpty()) return 0;
        int n = 0;
        for (int i = 0; i < 256; i++) {
            if (in[i] == Float.NEGATIVE_INFINITY) continue;
            int x = (cx << 4) + (i & 15), z = (cz << 4) + (i >> 4);
            if (near(boxes, x, z, r)) {
                in[i] = Float.NEGATIVE_INFINITY;
                n++;
            }
        }
        return n;
    }

    /**
     * Street band columns a road may dock on: those farther than {@code r} from every box. When every column is inside the
     * keep-out the original list is returned, so the road is still planned toward the town and {@link #clear} stops it at
     * the keep-out edge. Returns a new mutable list (Country Roads sorts it).
     */
    public static List<int[]> dockable(List<int[]> cols, List<int[]> boxes, int r) {
        if (r <= 0 || boxes.isEmpty()) return cols;
        List<int[]> out = new ArrayList<>(cols.size());
        for (int[] c : cols) if (!near(boxes, c[0], c[1], r)) out.add(c);
        return out.isEmpty() ? cols : out;
    }

    /** Pool element matches the keep-out list (substring match; an entry starting with "!" excludes, exclusions win). */
    public static boolean waterside(List<String> entries, String element) {
        return Boolean.TRUE.equals(StreetRule.verdict(entries, element));
    }

    public static void register(int[] box) { REGISTERED.add(box); }

    public static void clearRegistered() { REGISTERED.clear(); }

    public static List<int[]> registered() { return REGISTERED; }
}
