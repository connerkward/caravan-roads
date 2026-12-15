package dev.connerward.caravanroads.crsupport;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

/**
 * MM-D511 Q211: one rule for roads and water, the same in kept and new chunks.
 * <ul>
 *   <li>A <b>crossing</b> is a stretch of a planned road over water (wet points, with dry gaps of at most {@code joinGap}
 *       blocks counted as part of it, so a sandbar or islet does not split an open-sea crossing in two).</li>
 *   <li>A crossing no longer than {@code maxSpan} blocks is built as a bridge along its whole length: every wet point
 *       becomes {@link #BRIDGE}, never fill, causeway or boardwalk.</li>
 *   <li>A longer crossing is open sea (or a lake too wide to span): the plan is refused. The road does not exist.</li>
 *   <li>Water whose narrowest chord is wider than {@code openWidth} is "open sea" for the router, so it routes round the
 *       shore instead of through it.</li>
 *   <li>Painter backstop: a wet column that is not a bridge column is never painted.</li>
 * </ul>
 */
public final class SeaRule {
    private SeaRule() {}

    /** Country Roads' {@code EdgePlan.kind}: 0 ground, 1 causeway, 2 bridge, 3 boardwalk, 4 tunnel. */
    public static final byte BRIDGE = 2;
    public static final byte TUNNEL = 4;

    /** A water crossing: plan point indices {@code from..to} inclusive and its length along the path in blocks. */
    public record Crossing(int from, int to, double span) {}

    /** Crossings of the path: wet runs merged across dry gaps of at most {@code joinGap} blocks. */
    public static List<Crossing> crossings(boolean[] wet, double[] x, double[] z, double joinGap) {
        List<Crossing> out = new ArrayList<>();
        int n = wet.length;
        int i = 0;
        while (i < n) {
            if (!wet[i]) { i++; continue; }
            int from = i, to = i;
            int j = i + 1;
            while (j < n) {
                if (wet[j]) { to = j; j++; continue; }
                // dry stretch: look ahead for more water within joinGap blocks of the last wet point
                int k = j;
                while (k < n && !wet[k]) k++;
                if (k < n && pathLength(x, z, to, k) <= joinGap) { j = k; continue; }
                break;
            }
            out.add(new Crossing(from, to, pathLength(x, z, from, to)));
            i = to + 1;
        }
        return out;
    }

    /** Length along the path between points {@code a..b}. */
    public static double pathLength(double[] x, double[] z, int a, int b) {
        double s = 0;
        for (int i = a + 1; i <= b; i++) s += Math.hypot(x[i] - x[i - 1], z[i] - z[i - 1]);
        return s;
    }

    /** Longest crossing span in blocks (0 when none). */
    public static double longest(List<Crossing> cs) {
        double m = 0;
        for (Crossing c : cs) m = Math.max(m, c.span());
        return m;
    }

    /** True when the plan must be refused: some crossing is longer than {@code maxSpan} blocks. {@code maxSpan <= 0} = rule off. */
    public static boolean refuse(List<Crossing> cs, double maxSpan) {
        return maxSpan > 0 && longest(cs) > maxSpan;
    }

    /**
     * Turns every non-bridge, non-tunnel point inside the crossings into a bridge point.
     * @return indices that were changed (so the caller can raise their deck height)
     */
    public static List<Integer> promote(byte[] kind, List<Crossing> cs) {
        List<Integer> changed = new ArrayList<>();
        for (Crossing c : cs) {
            for (int i = c.from(); i <= c.to(); i++) {
                if (kind[i] == BRIDGE || kind[i] == TUNNEL) continue;
                kind[i] = BRIDGE;
                changed.add(i);
            }
        }
        return changed;
    }

    /** Deck height for a promoted point: at least {@code clearance} above the water surface block {@code waterTop}. */
    public static float deckY(float y, int waterTop, int clearance) {
        return Math.max(y, waterTop + clearance);
    }

    /**
     * Width (blocks) of the narrowest straight chord of water through {@code (x,z)} along four axes, counting at most
     * {@code cap} blocks each way. A dry column is 0.
     */
    public static int narrowestChord(BiPredicate<Integer, Integer> wet, int x, int z, int cap) {
        if (!wet.test(x, z)) return 0;
        int best = Integer.MAX_VALUE;
        int[][] axes = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
        for (int[] a : axes) {
            int len = 1;
            for (int s = 1; s <= cap && wet.test(x + a[0] * s, z + a[1] * s); s++) len++;
            for (int s = 1; s <= cap && wet.test(x - a[0] * s, z - a[1] * s); s++) len++;
            if (a[0] != 0 && a[1] != 0) len = (int) Math.round(len * Math.sqrt(2));   // diagonal steps are sqrt(2) long
            best = Math.min(best, len);
        }
        return best;
    }

    /** Router rule: water is open sea when its narrowest chord exceeds {@code openWidth} blocks. 0 = off. */
    public static boolean openSea(BiPredicate<Integer, Integer> wet, int x, int z, int openWidth) {
        return openWidth > 0 && narrowestChord(wet, x, z, openWidth) > openWidth;
    }

    /** Painter backstop: a ground (non-bridge) road column over water is never painted. */
    public static boolean skipPaint(byte kind, boolean wetColumn) {
        return wetColumn && kind != BRIDGE && kind != TUNNEL;
    }
}
