package dev.connerward.caravanroads.crsupport;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure rule behind {@code villagesIntegrateRoads}: what happens to the pieces of a village start that a planned road runs through, so the
 * road becomes a street of the village.
 *
 * <ol>
 *   <li>A non-street piece whose x/z box comes within road half width + margin of the corridor is <b>moved</b> off the road when it can be:
 *       the smallest shift (whole blocks, at most {@code maxShift}, across the road first, then along the four axes) that clears the corridor
 *       does not overlap a street and leaves at least {@link #TOUCH} + 1 blocks to every other building. Only movable pieces (whole buildings, not chunk slices) move.</li>
 *   <li>A hit piece that cannot move is dropped. Street pieces (and terminators) are never touched: the road joins them.</li>
 *   <li>Orphans: when the village has street pieces, a non-street, unmoved piece that was connected to a street (through touching boxes, gap
 *       of at most {@link #TOUCH} blocks) before and is cut off from every street after is dropped too (a house's own children). Moved
 *       pieces are kept even when they no longer touch a street.</li>
 *   <li>Loss cap: if the dropped pieces cover more than {@code maxLoss} of the x/z area of the non-street pieces, nothing changes (the
 *       village keeps every piece in place and the spare-all guard stops the road at its edge, the fallback).</li>
 * </ol>
 * The same function is run on the real start's pieces at structure start and on the oracle's predicted footprint at mask time, so the box
 * the generator moves or skips is the box the road mask no longer protects.
 */
public final class PieceSkip {
    private PieceSkip() {}

    /** Two boxes touch when their x/z rectangles are at most this far apart. */
    public static final int TOUCH = 1;

    public record Piece(int[] box, boolean street, boolean movable) {
        public Piece(int[] box, boolean street) { this(box, street, false); }
    }

    /** drop[i]: piece i is not placed; shift[i]: {dx, dz} piece i is moved by (null = stays). Nothing changed = all false / null. */
    public record Plan(boolean[] drop, int[][] shift) {
        public int dropped() { return count(drop); }
        public int moved() { int c = 0; for (int[] s : shift) if (s != null) c++; return c; }
        public boolean changes() { return dropped() + moved() > 0; }
    }

    /** Drop-only plan (no piece moves): kept for callers and tests of the original rule. */
    public static boolean[] drop(List<Piece> pieces, List<RoadCorridor.Seg> corridor, double margin, double maxLoss) {
        return plan(pieces, corridor, margin, maxLoss, 0).drop();
    }

    public static Plan plan(List<Piece> pieces, List<RoadCorridor.Seg> corridor, double margin, double maxLoss, int maxShift) {
        int n = pieces.size();
        boolean[] drop = new boolean[n];
        int[][] shift = new int[n][];
        Plan none = new Plan(new boolean[n], new int[n][]);
        if (n == 0 || corridor.isEmpty()) return none;
        boolean[] hit = new boolean[n];
        boolean any = false;
        for (int i = 0; i < n; i++) {
            Piece p = pieces.get(i);
            if (!p.street() && RoadCorridor.hits(p.box(), corridor, margin)) { hit[i] = true; any = true; }
        }
        if (!any) return none;
        // current boxes: hit pieces are not obstacles until placed (each will move or go)
        int[][] now = new int[n][];
        for (int i = 0; i < n; i++) now[i] = hit[i] ? null : pieces.get(i).box();
        for (int i = 0; i < n; i++) {
            if (!hit[i]) continue;
            int[] s = pieces.get(i).movable() && maxShift > 0 ? findShift(pieces, pieces.get(i).box(), i, now, corridor, margin, maxShift) : null;
            if (s == null) { drop[i] = true; continue; }
            shift[i] = s;
            now[i] = moved(pieces.get(i).box(), s[0], s[1]);
        }
        boolean anyStreet = pieces.stream().anyMatch(Piece::street);
        if (anyStreet) {
            List<int[]> orig = new ArrayList<>(), after = new ArrayList<>();
            for (int i = 0; i < n; i++) { orig.add(pieces.get(i).box()); after.add(now[i] == null ? pieces.get(i).box() : now[i]); }
            boolean[] before = reach(pieces, orig, new boolean[n]);
            boolean[] reached = reach(pieces, after, drop);
            for (int i = 0; i < n; i++)
                if (!pieces.get(i).street() && !drop[i] && shift[i] == null && before[i] && !reached[i]) drop[i] = true;
        }
        long all = 0, lost = 0;
        for (int i = 0; i < n; i++) {
            if (pieces.get(i).street()) continue;
            long a = area(pieces.get(i).box());
            all += a;
            if (drop[i]) lost += a;
        }
        if (all > 0 && lost > maxLoss * all) return none;
        return new Plan(drop, shift);
    }

    /** Smallest whole-block shift of {@code box} that clears the corridor and every placed box; null when none within {@code maxShift}. */
    static int[] findShift(List<Piece> pieces, int[] box, int self, int[][] placed, List<RoadCorridor.Seg> corridor, double margin, int maxShift) {
        // directions: the two normals of the nearest segment (across the road), then the four axes
        RoadCorridor.Seg near = null; double best = Double.MAX_VALUE;
        for (RoadCorridor.Seg s : corridor) { double d = RoadCorridor.distance(box, s); if (d < best) { best = d; near = s; } }
        List<double[]> dirs = new ArrayList<>();
        if (near != null) {
            double vx = near.x1() - near.x0(), vz = near.z1() - near.z0(), l = Math.hypot(vx, vz);
            if (l > 0) {
                double nx = -vz / l, nz = vx / l;
                double cx = (box[0] + box[3] + 1) / 2.0, cz = (box[2] + box[5] + 1) / 2.0;
                // away from the road first: the normal pointing from the line to the box centre
                double side = (cx - near.x0()) * nx + (cz - near.z0()) * nz;
                if (side < 0) { nx = -nx; nz = -nz; }
                dirs.add(new double[]{nx, nz}); dirs.add(new double[]{-nx, -nz});
            }
        }
        dirs.add(new double[]{1, 0}); dirs.add(new double[]{-1, 0}); dirs.add(new double[]{0, 1}); dirs.add(new double[]{0, -1});
        for (int d = 1; d <= maxShift; d++) {
            for (double[] dir : dirs) {
                int dx = (int) Math.round(dir[0] * d), dz = (int) Math.round(dir[1] * d);
                if (dx == 0 && dz == 0) continue;
                int[] b = moved(box, dx, dz);
                if (RoadCorridor.hits(b, corridor, margin)) continue;
                boolean free = true;
                for (int j = 0; j < placed.length && free; j++) {
                    if (j == self || placed[j] == null) continue;
                    // a street may stay alongside (the house slides along it), but not under; other buildings keep a gap
                    if (pieces.get(j).street() ? overlaps(b, placed[j]) : touches(b, placed[j])) free = false;
                }
                if (free) return new int[]{dx, dz};
            }
        }
        return null;
    }

    static int[] moved(int[] b, int dx, int dz) { return new int[]{b[0] + dx, b[1], b[2] + dz, b[3] + dx, b[4], b[5] + dz}; }

    static long area(int[] b) { return (long) (b[3] - b[0] + 1) * (b[5] - b[2] + 1); }

    /** Pieces connected to a (kept) street through kept pieces, using {@code boxes} as each piece's box. */
    static boolean[] reach(List<Piece> pieces, List<int[]> boxes, boolean[] dropped) {
        int n = pieces.size();
        boolean[] seen = new boolean[n];
        List<Integer> queue = new ArrayList<>();
        for (int i = 0; i < n; i++) if (pieces.get(i).street() && !dropped[i]) { seen[i] = true; queue.add(i); }
        for (int q = 0; q < queue.size(); q++) {
            int[] a = boxes.get(queue.get(q));
            for (int j = 0; j < n; j++) {
                if (seen[j] || dropped[j]) continue;
                if (touches(a, boxes.get(j))) { seen[j] = true; queue.add(j); }
            }
        }
        return seen;
    }

    static boolean overlaps(int[] a, int[] b) {
        return a[0] <= b[3] && b[0] <= a[3] && a[2] <= b[5] && b[2] <= a[5];
    }

    static boolean touches(int[] a, int[] b) {
        return a[0] - TOUCH <= b[3] && b[0] - TOUCH <= a[3] && a[2] - TOUCH <= b[5] && b[2] - TOUCH <= a[5];
    }

    public static int count(boolean[] drop) {
        int c = 0;
        for (boolean b : drop) if (b) c++;
        return c;
    }
}
