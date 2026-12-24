package dev.connerward.caravanroads.graph;

import dev.connerward.caravanroads.api.Traversal.Reason;
import dev.connerward.caravanroads.graph.TraversalWalker.Cell;
import dev.connerward.caravanroads.graph.TraversalWalker.Column;
import dev.connerward.caravanroads.graph.TraversalWalker.Pt;

import java.util.ArrayList;
import java.util.List;

/**
 * Road repair at FULL (design 2026-12-16 s5.3/5.4): a painted edge the {@link TraversalWalker} fails is mended where it broke, then walked again. It decides how the
 * road is built, it is not a clean-up of something else: a gap over water gets a continuous deck, a step is regraded, a blocked head is cleared. Pure (blocks come
 * through {@link TraversalWalker.World} and {@link Ground}), so the rules are unit-tested on hand-built columns.
 *
 * <ul>
 *   <li>{@link Reason#GAP} over water: a deck 3 wide from the last floor to the next one on the polyline, its height blended between the two shores and never below
 *       the water, piers where the water is deeper than {@value #PIER_DEPTH}. One pass writes the whole run, so a chunk seam in the middle is covered from both sides.</li>
 *   <li>{@link Reason#STEP}: the failing column (3 wide) is cut or filled one block toward the previous column, so repeated passes grade a ramp.</li>
 *   <li>{@link Reason#HEADROOM}: trees and natural ground in the 2 cells over the road are cleared.</li>
 *   <li>A repair never replaces a built block ({@link Mat#BUILT}): the edge is then left broken, and drops out of the trade graph.</li>
 * </ul>
 */
public final class RoadRepair {
    private RoadRepair() {}

    public static final int PIER_DEPTH = 3, MAX_RUN = 40, MAX_STEP = 6;

    /** what a block is, for deciding whether it may be replaced */
    public enum Mat { OPEN, WATER, NATURAL, TREE, BUILT }

    public interface Ground { Mat mat(int x, int y, int z); }

    /** AIR clears a cell; ROAD, DECK and FILL set the road surface, bridge deck and support fill; PIER a bridge post */
    public enum Op { AIR, ROAD, DECK, PIER, FILL }

    public record Edit(int x, int y, int z, Op op) {}

    /** {@code edits} empty = no repair possible; {@code what} is one log line either way */
    public record Result(List<Edit> edits, String what, boolean waiting) {
        public Result(List<Edit> edits, String what) { this(edits, what, false); }
        static Result none(String why) { return new Result(List.of(), why, false); }
        /** the repair needs a column whose chunk is not loaded (yet): not a verdict, ask for the chunk and try again */
        static Result waiting(String why) { return new Result(List.of(), why, true); }
        public boolean repaired() { return !edits.isEmpty(); }
    }

    public static Result repair(TraversalWalker.Verdict v, List<Pt> polyline, TraversalWalker.World w, Ground g) {
        if (v.ok() || v.at() == null || polyline.isEmpty()) return Result.none("nothing to repair");
        List<int[]> cols = TraversalWalker.expand(polyline);
        int i = indexOf(cols, v.at().x(), v.at().z());
        if (i < 0) return Result.none("failure column not on the polyline");
        return switch (v.reason()) {
            case GAP -> gap(cols, i, v.at(), w, g);
            case STEP -> step(cols, i, v.at(), w, g);
            case HEADROOM -> headroom(cols, i, v.at(), g);
            default -> Result.none(v.reason() + " is not repairable in place");
        };
    }

    private static int indexOf(List<int[]> cols, int x, int z) {
        for (int k = 0; k < cols.size(); k++) if (cols.get(k)[0] == x && cols.get(k)[1] == z) return k;
        return -1;
    }

    /** unit step across the road at column k (the road runs along the dominant axis of its neighbours) */
    private static int[] across(List<int[]> cols, int k) {
        int[] a = cols.get(Math.max(0, k - 1)), b = cols.get(Math.min(cols.size() - 1, k + 1));
        return Math.abs(b[0] - a[0]) >= Math.abs(b[1] - a[1]) ? new int[]{0, 1} : new int[]{1, 0};
    }

    /** nearest feet height with a floor in the column within {@code reach} of y, or MIN_VALUE */
    private static int floorNear(Column c, int y, int reach) {
        for (int d = 0; d <= reach; d++) {
            if (TraversalWalker.floor(c, y + d)) return y + d;
            if (TraversalWalker.floor(c, y - d)) return y - d;
        }
        return Integer.MIN_VALUE;
    }

    // ---------------------------------------------------------------- GAP: a deck over water
    private static Result gap(List<int[]> cols, int i, Pt at, TraversalWalker.World w, Ground g) {
        return deck(cols, i, at, at.y(), i + 1, w, g, false);
    }

    /**
     * A deck from column i at feet height y0 to the next floor on the polyline. {@code dryOnly}: a floor under water does not end the run (a road that drops
     * into a lake is bridged to the far shore, not graded down to the lake bed, MM-400); the scan starts at column {@code from}.
     */
    private static Result deck(List<int[]> cols, int i, Pt at, int y0, int from, TraversalWalker.World w, Ground g, boolean dryOnly) {
        int j = -1, y1 = 0;
        for (int k = from; k < cols.size() && k <= i + MAX_RUN; k++) {
            Column c = w.column(cols.get(k)[0], cols.get(k)[1]);
            if (c == null) return Result.waiting("run reaches an unloaded column");
            int f = floorNear(c, y0, 4);
            if (f != Integer.MIN_VALUE && dryOnly && submerged(cols.get(k), f, g)) f = Integer.MIN_VALUE;
            if (f != Integer.MIN_VALUE) { j = k; y1 = f; break; }
        }
        if (j < 0) return Result.none("no floor within " + MAX_RUN + " columns: not a bridgeable gap");
        int len = j - i;
        int[] top = new int[len];
        boolean water = false;
        for (int k = i; k < j; k++) {
            top[k - i] = waterTop(cols.get(k), y0, g);
            if (top[k - i] != Integer.MIN_VALUE) water = true;
        }
        if (!water) return Result.none("the gap at " + at.x() + "," + at.z() + " is not over water");
        List<Edit> out = new ArrayList<>();
        for (int k = i; k < j; k++) {
            double t = (k - i + 1) / (double) (len + 1);
            int feet = (int) Math.round(y0 + (y1 - y0) * t);
            if (top[k - i] != Integer.MIN_VALUE) feet = Math.max(feet, top[k - i] + 2);
            int[] cx = cols.get(k), pr = across(cols, k);
            for (int o = -1; o <= 1; o++) {
                int x = cx[0] + pr[0] * o, z = cx[1] + pr[1] * o, deckY = feet - 1;
                Mat m = g.mat(x, deckY, z);
                // the side columns of the 3-wide deck are optional: a half-built bridge has its own posts and rails there (gen11 -998,958: stripped
                // log posts and fences with the planks missing between them); the walk only needs the middle column. Never replace a post or rail.
                boolean side = o != 0;
                if (side && m != Mat.OPEN && m != Mat.WATER) continue;
                if (m == Mat.BUILT || m == Mat.NATURAL) return Result.none("a built or solid block in the way at " + x + "," + deckY + "," + z);
                out.add(new Edit(x, deckY, z, Op.DECK));
                boolean railed = false;
                for (int dy = 0; dy <= 2; dy++) {
                    Mat above = g.mat(x, feet + dy, z);
                    if (above == Mat.BUILT && side) { out.removeIf(e -> e.x() == x && e.z() == z); railed = true; break; }   // a rail over a side column: leave that column as it is
                    if (above == Mat.BUILT) return Result.none("a built block over the deck at " + x + "," + (feet + dy) + "," + z);
                    if (above == Mat.TREE || above == Mat.NATURAL) out.add(new Edit(x, feet + dy, z, Op.AIR));
                }
                if (railed) continue;
                if (o != 0 && k % 4 == 0) {
                    int bed = deckY - 1;
                    while (bed > deckY - 40 && g.mat(x, bed, z) == Mat.WATER) bed--;
                    if (deckY - 1 - bed > PIER_DEPTH) for (int y = bed + 1; y <= deckY - 1; y++) out.add(new Edit(x, y, z, Op.PIER));
                }
            }
        }
        return new Result(out, "deck over " + len + " columns " + cols.get(i)[0] + "," + cols.get(i)[1] + " to " + cols.get(j)[0] + "," + cols.get(j)[1] + ", feet " + y0 + " to " + y1);
    }

    /** the floor at feet height f is under water: the feet cell or the one above holds water */
    private static boolean submerged(int[] c, int f, Ground g) {
        return g.mat(c[0], f, c[1]) == Mat.WATER || g.mat(c[0], f + 1, c[1]) == Mat.WATER;
    }

    /** y of the top water block in the column near the road height, or MIN_VALUE when it has none */
    private static int waterTop(int[] c, int y0, Ground g) {
        for (int y = y0 + 2; y >= y0 - 14; y--) if (g.mat(c[0], y, c[1]) == Mat.WATER) return y;
        return Integer.MIN_VALUE;
    }

    // ---------------------------------------------------------------- STEP: regrade one column toward the previous
    private static Result step(List<int[]> cols, int i, Pt at, TraversalWalker.World w, Ground g) {
        if (i == 0) return Result.none("step at the first column");
        Column pc = w.column(cols.get(i - 1)[0], cols.get(i - 1)[1]);
        if (pc == null) return Result.waiting("previous column not loaded");
        int py = floorNear(pc, at.y(), 6);
        if (py == Integer.MIN_VALUE) return Result.none("no floor under the previous column");
        int diff = at.y() - py;
        // a drop into water is not a slope to grade down the lake bed: bridge it to the far shore
        if (diff < 0 && submerged(cols.get(i), at.y(), g)) return deck(cols, i, at, py, i, w, g, true);
        if (Math.abs(diff) > MAX_STEP) return Result.none("a " + Math.abs(diff) + " block step is a cliff, not a step");
        int target = py + Integer.signum(diff);                    // one block toward the new height: passes build a ramp
        int[] cx = cols.get(i), pr = across(cols, i);
        List<Edit> out = new ArrayList<>();
        for (int o = -1; o <= 1; o++) {
            int x = cx[0] + pr[0] * o, z = cx[1] + pr[1] * o;
            int hi = Math.max(at.y(), target) + 2;
            for (int y = target; y <= hi; y++) {                    // clear from the new feet cell up
                Mat m = g.mat(x, y, z);
                if (m == Mat.BUILT) return Result.none("a built block in the way at " + x + "," + y + "," + z);
                if (m == Mat.NATURAL || m == Mat.TREE) out.add(new Edit(x, y, z, Op.AIR));
            }
            for (int y = Math.min(at.y(), target) - 1; y < target - 1; y++) {   // fill up to the floor block (a drop)
                Mat m = g.mat(x, y, z);
                if (m == Mat.BUILT) return Result.none("a built block in the way at " + x + "," + y + "," + z);
                if (m != Mat.NATURAL) out.add(new Edit(x, y, z, Op.FILL));
            }
            Mat fl = g.mat(x, target - 1, z);
            if (fl == Mat.BUILT) return Result.none("a built block in the way at " + x + "," + (target - 1) + "," + z);
            out.add(new Edit(x, target - 1, z, Op.ROAD));
        }
        return new Result(out, (diff > 0 ? "cut" : "fill") + " column " + cx[0] + "," + cx[1] + " from " + at.y() + " to " + target);
    }

    // ---------------------------------------------------------------- HEADROOM: trees and natural ground over the road
    private static Result headroom(List<int[]> cols, int i, Pt at, Ground g) {
        int[] cx = cols.get(i), pr = across(cols, i);
        List<Edit> out = new ArrayList<>();
        for (int o = -1; o <= 1; o++) {
            int x = cx[0] + pr[0] * o, z = cx[1] + pr[1] * o;
            for (int y = at.y(); y <= at.y() + 2; y++) {
                Mat m = g.mat(x, y, z);
                if (m == Mat.BUILT) return Result.none("a building over the road at " + x + "," + y + "," + z);
                if (m == Mat.TREE || m == Mat.NATURAL) out.add(new Edit(x, y, z, Op.AIR));
            }
        }
        return out.isEmpty() ? Result.none("nothing removable over the road at " + at.x() + "," + at.z()) : new Result(out, "cleared " + out.size() + " blocks over the road at " + cx[0] + "," + cx[1]);
    }
}
