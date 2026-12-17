package dev.connerward.caravanroads.graph;

import dev.connerward.caravanroads.api.Traversal.Reason;

import java.util.ArrayList;
import java.util.List;

/**
 * Walks the column sequence of a painted road edge the way a caravan would and fails it where it could not go on.
 * Pure (blocks come through {@link World}), resumable (a column in an unavailable chunk pauses the walk), and
 * independent of what the painter claims: it reads the real blocks.
 *
 * <p>Rules, per column, with the walker standing at integer feet height {@code y} on a floor block:
 * <ul>
 *   <li>A floor is a solid or stair/slab block under two passable cells (air, plants, water). Fewer than two
 *       passable cells above a floor is a {@link Reason#HEADROOM} failure (building, terrain).</li>
 *   <li>The next column's floor must be within 1.0 block of this one; stairs and slabs count half a block lower,
 *       so a stair or slab run is a legal climb. A bigger rise or drop is a {@link Reason#STEP}.</li>
 *   <li>Columns with no floor in reach are a gap. Up to {@link #MAX_GAP} in a row can be jumped; longer is a
 *       {@link Reason#GAP} (broken bridge deck, open water, a drop). A path that ends over a gap fails too.</li>
 *   <li>A polyline that ends more than the tolerance from its node fails {@link Reason#SHORT_END}.</li>
 * </ul>
 */
public final class TraversalWalker {

    /** A block position (kept free of Minecraft types so the rules are unit-testable). */
    public record Pt(int x, int y, int z) {
        public int getX() { return x; }
        public int getY() { return y; }
        public int getZ() { return z; }
    }

    /** Pass, or the first failure. */
    public record Verdict(boolean ok, Reason reason, Pt at, String detail) {
        static Verdict pass() { return new Verdict(true, Reason.NONE, null, ""); }
        static Verdict fail(Reason r, Pt at, String detail) { return new Verdict(false, r, at, detail); }
    }

    /** What one block means to a walker. */
    public enum Cell { AIR, LIQUID, SOLID, STEP, HAZARD }

    /** One (x, z) column of the world. */
    public interface Column { Cell at(int y); }

    /** World access; {@code null} means the column's chunk is not available right now. */
    public interface World { Column column(int x, int z); }

    /** One walk call: finished, needs a chunk, or out of time. */
    public record Outcome(Kind kind, int needX, int needZ, Verdict result) {
        public enum Kind { DONE, NEED_COLUMN, YIELD }
    }

    public static final int MAX_GAP = 2;
    private static final double MAX_RISE = 1.0;
    private static final int START_WINDOW = 3;     // polyline y is a hint; look this far each way for the first floor
    private static final int NEAR = 2;             // floors searched around the current height
    private static final int FAR_UP = 3, FAR_DOWN = 4; // wider scan to name a STEP rather than a gap

    private final int[] xs, zs;
    private final int startY;
    private final Verdict early;                 // short-end failure found before walking
    private int idx;
    private boolean started;
    private int curY;
    private double curEff;
    private int gapRun, gapX, gapZ, gapY;

    /**
     * @param polyline   the edge polyline (y of the first point seeds the walk)
     * @param anchorsA   positions that count as "at node A" (node, gate); same for B
     * @param endTol     horizontal tolerance from an end to its anchor
     */
    public TraversalWalker(List<Pt> polyline, List<Pt> anchorsA, List<Pt> anchorsB, double endTol) {
        List<int[]> cols = expand(polyline);
        xs = new int[cols.size()];
        zs = new int[cols.size()];
        for (int i = 0; i < xs.length; i++) { xs[i] = cols.get(i)[0]; zs[i] = cols.get(i)[1]; }
        startY = polyline.isEmpty() ? 0 : polyline.get(0).getY();
        early = polyline.isEmpty()
                ? Verdict.fail(Reason.SHORT_END, null, "empty polyline")
                : endFailure(polyline, anchorsA, anchorsB, endTol);
    }

    /** Every (x, z) column the polyline crosses, in order, one block apart, no repeats. */
    static List<int[]> expand(List<Pt> poly) {
        List<int[]> out = new ArrayList<>();
        int lx = Integer.MIN_VALUE, lz = Integer.MIN_VALUE;
        for (int i = 0; i < poly.size(); i++) {
            Pt p = poly.get(i);
            int x1 = p.getX(), z1 = p.getZ();
            if (i == 0) { out.add(new int[]{x1, z1}); lx = x1; lz = z1; continue; }
            int dx = x1 - lx, dz = z1 - lz;
            int n = Math.max(Math.abs(dx), Math.abs(dz));
            for (int s = 1; s <= n; s++) {
                int x = lx + (int) Math.round(dx * (double) s / n), z = lz + (int) Math.round(dz * (double) s / n);
                int[] last = out.get(out.size() - 1);
                if (last[0] != x || last[1] != z) out.add(new int[]{x, z});
            }
            lx = x1; lz = z1;
        }
        return out;
    }

    /** Ends-too-far check, pure. Null when both ends sit within {@code tol} of their node. */
    static Verdict endFailure(List<Pt> poly, List<Pt> a, List<Pt> b, double tol) {
        Pt f = poly.get(0), l = poly.get(poly.size() - 1);
        double straight = dist(f, a) + dist(l, b), swapped = dist(f, b) + dist(l, a);
                double df, dl;
        if (straight <= swapped) { df = dist(f, a); dl = dist(l, b); } else { df = dist(f, b); dl = dist(l, a); }
        if (df > tol) return Verdict.fail(Reason.SHORT_END, f, "start is " + Math.round(df) + " blocks from its node");
        if (dl > tol) return Verdict.fail(Reason.SHORT_END, l, "end is " + Math.round(dl) + " blocks from its node");
        return null;
    }

    private static double dist(Pt p, List<Pt> anchors) {
        double best = Double.MAX_VALUE;
        for (Pt q : anchors) best = Math.min(best, Math.hypot(p.getX() - q.getX(), p.getZ() - q.getZ()));
        return best;
    }

    public int columns() { return xs.length; }
    public int position() { return idx; }

    /** Walk until done, a column is unavailable, or {@code deadlineNanos} passes. */
    public Outcome advance(World w, long deadlineNanos) {
        if (early != null) return new Outcome(Outcome.Kind.DONE, 0, 0, early);
        int steps = 0;
        while (idx < xs.length) {
            if ((++steps & 31) == 0 && System.nanoTime() > deadlineNanos) return new Outcome(Outcome.Kind.YIELD, 0, 0, null);
            int x = xs[idx], z = zs[idx];
            Column c = w.column(x, z);
            if (c == null) return new Outcome(Outcome.Kind.NEED_COLUMN, x, z, null);
            Verdict fail = step(c, x, z);
            if (fail != null) return new Outcome(Outcome.Kind.DONE, 0, 0, fail);
            idx++;
        }
        if (gapRun > 0) {
            return new Outcome(Outcome.Kind.DONE, 0, 0, Verdict.fail(Reason.GAP, new Pt(gapX, gapY, gapZ),
                    "road ends over " + gapRun + " column(s) with no floor"));
        }
        return new Outcome(Outcome.Kind.DONE, 0, 0, Verdict.pass());
    }

    private Verdict step(Column c, int x, int z) {
        if (!started) {
            int best = Integer.MIN_VALUE;
            for (int d = 0; d <= START_WINDOW && best == Integer.MIN_VALUE; d++) {
                if (floor(c, startY + d)) best = startY + d;
                else if (floor(c, startY - d)) best = startY - d;
            }
            if (best == Integer.MIN_VALUE) return fail(c, x, z, startY, true);
            started = true;
            land(c, best);
            return null;
        }
        int best = Integer.MIN_VALUE;
        double bestDiff = Double.MAX_VALUE;
        for (int y = curY - NEAR; y <= curY + NEAR; y++) {
            if (!floor(c, y)) continue;
            double diff = Math.abs(eff(c, y) - curEff);
            if (diff <= MAX_RISE && diff < bestDiff) { best = y; bestDiff = diff; }
        }
        if (best != Integer.MIN_VALUE) { land(c, best); return null; }
        return fail(c, x, z, curY, false);
    }

    private void land(Column c, int y) { curY = y; curEff = eff(c, y); gapRun = 0; }

    /** No floor within reach of the current height: name why. */
    private Verdict fail(Column c, int x, int z, int y0, boolean first) {
        // open feet cell under a ceiling: a roof or an overhang, not a step (a roof block also looks like a floor 2 up)
        if (!blocked(c, y0) && blocked(c, y0 + 1)) {
            return Verdict.fail(Reason.HEADROOM, new Pt(x, y0, z), "no 2-block headroom");
        }
        // a floor exists a little further up or down: the step is too big
        int stepY = Integer.MIN_VALUE;
        for (int d = 1; d <= Math.max(FAR_UP, FAR_DOWN) && stepY == Integer.MIN_VALUE; d++) {
            if (d <= FAR_UP && floor(c, y0 + d)) stepY = y0 + d;
            else if (d <= FAR_DOWN && floor(c, y0 - d)) stepY = y0 - d;
        }
        if (stepY != Integer.MIN_VALUE) {
            return Verdict.fail(Reason.STEP, new Pt(x, stepY, z),
                    (stepY > y0 ? "rise" : "drop") + " of " + Math.abs(stepY - y0) + " with no stairs or slab");
        }
        if (blocked(c, y0) || blocked(c, y0 + 1)) {
            return Verdict.fail(Reason.HEADROOM, new Pt(x, y0, z), "no 2-block headroom");
        }
        if (first) return Verdict.fail(Reason.GAP, new Pt(x, y0, z), "no floor under the start of the road");
        if (gapRun == 0) { gapX = x; gapY = curY; gapZ = z; }
        gapRun++;
        if (gapRun > MAX_GAP) {
            return Verdict.fail(Reason.GAP, new Pt(gapX, gapY, gapZ), "more than " + MAX_GAP + " columns without a floor");
        }
        return null;    // jumpable hole: the caller moves on to the next column, keeping the height
    }

    private static boolean passable(Cell c) { return c == Cell.AIR || c == Cell.LIQUID; }
    private static boolean blocked(Column c, int y) { Cell k = c.at(y); return k == Cell.SOLID || k == Cell.STEP || k == Cell.HAZARD; }

    /** Floor under feet height y: solid or stair/slab, with two passable cells above. */
    static boolean floor(Column c, int y) {
        Cell s = c.at(y - 1);
        return (s == Cell.SOLID || s == Cell.STEP) && passable(c.at(y)) && passable(c.at(y + 1));
    }

    /** Standing surface height; a stair or slab is half a block lower than a full block. */
    static double eff(Column c, int y) { return y - (c.at(y - 1) == Cell.STEP ? 0.5 : 0.0); }
}
