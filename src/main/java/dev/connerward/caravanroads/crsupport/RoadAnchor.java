// Conner Ward via Opus 5.5 2026
package dev.connerward.caravanroads.crsupport;

import java.util.List;

/**
 * {@code roadAnchorStructures} (MM-D558): pure geometry. A listed structure (one rigid building) may only stand beside a planned road: the
 * road's centre line must pass within {@code reach} blocks of the building's planned centre, and the building is then turned so its long
 * side runs along the road and slid straight out from the road until it clears the road (half width + {@code gap}) everywhere. If the road is
 * farther than {@code reach}, or the cleared spot would put the building more than {@code reach} from the centre line, there is no fit and
 * the structure does not start.
 */
public final class RoadAnchor {
    private RoadAnchor() {}

    /**
     * A fit: the building's box in x/z (inclusive block coordinates), whether its long side runs along x (road mostly east-west), and the
     * distance from the box to the nearest centre line (to log).
     */
    public record Fit(int minX, int minZ, int maxX, int maxZ, boolean longAlongX, double roadDistance) {
        public int[] box() { return new int[]{minX, 0, minZ, maxX, 0, maxZ}; }
    }

    /** Nearest point on a segment and the distance to it. */
    record Foot(RoadCorridor.Seg seg, double x, double z, double dist) {}

    static Foot nearest(List<RoadCorridor.Seg> segs, double px, double pz) {
        Foot best = null;
        for (RoadCorridor.Seg s : segs) {
            double vx = s.x1() - s.x0(), vz = s.z1() - s.z0(), l2 = vx * vx + vz * vz;
            double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - s.x0()) * vx + (pz - s.z0()) * vz) / l2));
            double fx = s.x0() + t * vx, fz = s.z0() + t * vz, d = Math.hypot(px - fx, pz - fz);
            if (best == null || d < best.dist()) best = new Foot(s, fx, fz, d);
        }
        return best;
    }

    /** Smallest clearance of the box from any segment's road edge (distance to centre line minus half width). */
    static double clearance(int[] box, List<RoadCorridor.Seg> segs) {
        double c = Double.MAX_VALUE;
        for (RoadCorridor.Seg s : segs) c = Math.min(c, RoadCorridor.distance(box, s) - s.half());
        return c;
    }

    static double centreDistance(int[] box, List<RoadCorridor.Seg> segs) {
        double c = Double.MAX_VALUE;
        for (RoadCorridor.Seg s : segs) c = Math.min(c, RoadCorridor.distance(box, s));
        return c;
    }

    /**
     * Fit a building of {@code length} x {@code width} blocks (length = its long side) whose unanchored centre is ({@code cx}, {@code cz}).
     * {@code segs}: ground road centre line segments near it (bridges, tunnels and causeways left out by the caller). Tries the side of the
     * road the centre is on first, then the other side.
     */
    public static Fit fit(List<RoadCorridor.Seg> segs, double cx, double cz, int length, int width, double reach, double gap) {
        return fit(segs, segs, cx, cz, length, width, reach, gap);
    }

    /** As above; {@code obstacles} (every road segment, bridges and causeways too) must be cleared, {@code segs} anchor. */
    public static Fit fit(List<RoadCorridor.Seg> segs, List<RoadCorridor.Seg> obstacles, double cx, double cz, int length, int width, double reach, double gap) {
        // every segment within reach, nearest first: at a junction the nearest one may leave no room, the next one may
        List<Foot> feet = new java.util.ArrayList<>();
        for (RoadCorridor.Seg sg : segs) {
            Foot f = nearest(List.of(sg), cx, cz);
            if (f != null && f.dist() <= reach) feet.add(f);
        }
        feet.sort(java.util.Comparator.comparingDouble(Foot::dist));
        List<Foot> tried = new java.util.ArrayList<>();
        for (Foot f : feet) {
            // a planned road is a chain of short segments: feet a few blocks apart on the same stretch give the same answer
            boolean same = false;
            for (Foot t : tried) if (alongX(t) == alongX(f) && Math.hypot(t.x() - f.x(), t.z() - f.z()) < 6) { same = true; break; }
            if (same) continue;
            tried.add(f);
            Fit fit = fitAt(f, obstacles, segs, cx, cz, length, width, reach, gap);
            if (fit != null) return fit;
        }
        return null;
    }

    private static boolean alongX(Foot f) {
        return Math.abs(f.seg().x1() - f.seg().x0()) >= Math.abs(f.seg().z1() - f.seg().z0());
    }

    private static Fit fitAt(Foot f, List<RoadCorridor.Seg> obstacles, List<RoadCorridor.Seg> segs, double cx, double cz, int length, int width,
                             double reach, double gap) {
        boolean alongX = alongX(f);
        int wx = alongX ? length : width, wz = alongX ? width : length;
        // across-road axis: z when the road runs along x, else x
        double across = alongX ? cz - f.z() : cx - f.x();
        int first = across >= 0 ? 1 : -1;
        for (int side : new int[]{first, -first}) {
            int minAlong = (int) Math.floor((alongX ? f.x() : f.z()) - (alongX ? wx : wz) / 2.0);
            double footAcross = alongX ? f.z() : f.x();
            int depth = alongX ? wz : wx;
            for (int step = 0; step <= (int) Math.ceil(reach); step++) {
                // near edge of the box at footAcross + side * step (box on the far side of that line)
                int near = (int) Math.floor(footAcross) + side * step;
                int lo = side > 0 ? near : near - depth + 1, hi = lo + depth - 1;
                int[] b = alongX ? new int[]{minAlong, 0, lo, minAlong + wx - 1, 0, hi} : new int[]{lo, 0, minAlong, hi, 0, minAlong + wz - 1};
                if (clearance(b, obstacles) < gap) continue;
                double d = centreDistance(b, segs);
                if (d > reach) break;
                return new Fit(b[0], b[2], b[3], b[5], alongX, d);
            }
        }
        return null;
    }

    /** A spot offered for a road building: a point beside the road (block coordinates) and its once-only key. */
    public record Spot(int x, int z, long key) {}

    /** Ends of an edge left free (blocks of road from each connection: the village gate and its approach). */
    public static final int END_SKIP = 64;

    /**
     * Spots along a planned centre line (points about a block apart): one per {@code every} blocks of road between the two ends (each minus
     * {@code connA}/{@code connB} points and {@link #END_SKIP}), the first at a seeded offset, each {@code offset} blocks to a seeded side.
     */
    public static List<Spot> spots(double[] xs, double[] zs, int connA, int connB, long seed, double every, double offset) {
        List<Spot> out = new java.util.ArrayList<>();
        int n = xs.length, lo = Math.max(3, connA + END_SKIP), hi = n - 4 - connB - END_SKIP;
        if (every <= 0 || hi <= lo) return out;
        long h = mix(seed ^ 0x6261726EL);
        double next = Math.floorMod(h, (long) Math.max(1, every)), arc = 0;
        for (int i = lo; i <= hi; i++) {
            arc += Math.hypot(xs[i] - xs[i - 1], zs[i] - zs[i - 1]);
            if (arc < next) continue;
            next += every;
            double tx = xs[i + 3] - xs[i - 3], tz = zs[i + 3] - zs[i - 3], len = Math.hypot(tx, tz);
            if (len == 0) continue;
            h = mix(h);
            int side = (h & 1L) == 0L ? 1 : -1;
            int x = (int) Math.floor(xs[i] - tz / len * side * offset), z = (int) Math.floor(zs[i] + tx / len * side * offset);
            out.add(new Spot(x, z, mix(((long) x << 32) ^ (z & 0xFFFFFFFFL) ^ 0x526F616442L)));
        }
        return out;
    }

    static long mix(long h) {
        h ^= h >>> 33; h *= 0xFF51AFD7ED558CCDL; h ^= h >>> 33; h *= 0xC4CEB9FE1A85EC53L; h ^= h >>> 33;
        return h;
    }

    /** Nearest point (floored) on the segments to (px, pz). */
    public static int[] nearestPoint(List<RoadCorridor.Seg> segs, double px, double pz) {
        Foot f = nearest(segs, px, pz);
        return f == null ? new int[]{(int) px, (int) pz} : new int[]{(int) Math.floor(f.x()), (int) Math.floor(f.z())};
    }
}
