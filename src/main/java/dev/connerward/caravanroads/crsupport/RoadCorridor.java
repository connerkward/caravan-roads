package dev.connerward.caravanroads.crsupport;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure geometry for {@code villagesIntegrateRoads}: the road corridor is the planned centre line (a chain of segments) widened by the
 * road's half width plus a margin. A piece box (x/z, inclusive block coordinates) intersects the corridor when the distance from the
 * box rectangle to any segment is at most half width + margin.
 */
public final class RoadCorridor {
    private RoadCorridor() {}

    /** One centre line segment in block coordinates (continuous) with the road's half width there. */
    public record Seg(double x0, double z0, double x1, double z1, double half) {}

    /** Segments (of consecutive points) that can matter for the box region, padded by {@code pad}. */
    public static List<Seg> clip(double[] xs, double[] zs, float[] hw, double minX, double minZ, double maxX, double maxZ, double pad) {
        List<Seg> out = new ArrayList<>();
        for (int i = 0; i + 1 < xs.length; i++) {
            double h = Math.max(hw == null ? 2 : hw[i], hw == null ? 2 : hw[i + 1]);
            double r = h + pad;
            if (Math.max(xs[i], xs[i + 1]) < minX - r || Math.min(xs[i], xs[i + 1]) > maxX + 1 + r
                    || Math.max(zs[i], zs[i + 1]) < minZ - r || Math.min(zs[i], zs[i + 1]) > maxZ + 1 + r) continue;
            out.add(new Seg(xs[i], zs[i], xs[i + 1], zs[i + 1], h));
        }
        return out;
    }

    /** Does the box {minX, minY, minZ, maxX, maxY, maxZ} come within half + margin of any segment? Heights are ignored. */
    public static boolean hits(int[] box, List<Seg> segs, double margin) {
        for (Seg s : segs) if (distance(box, s) <= s.half() + margin) return true;
        return false;
    }

    /** Distance in the x/z plane from the box rectangle [minX, maxX + 1] x [minZ, maxZ + 1] to the segment. */
    public static double distance(int[] b, Seg s) {
        double rx0 = b[0], rz0 = b[2], rx1 = b[3] + 1.0, rz1 = b[5] + 1.0;
        if (crosses(rx0, rz0, rx1, rz1, s)) return 0;
        double d = Double.MAX_VALUE;
        d = Math.min(d, rectPoint(rx0, rz0, rx1, rz1, s.x0(), s.z0()));
        d = Math.min(d, rectPoint(rx0, rz0, rx1, rz1, s.x1(), s.z1()));
        d = Math.min(d, pointSeg(rx0, rz0, s));
        d = Math.min(d, pointSeg(rx1, rz0, s));
        d = Math.min(d, pointSeg(rx0, rz1, s));
        d = Math.min(d, pointSeg(rx1, rz1, s));
        return d;
    }

    private static double rectPoint(double x0, double z0, double x1, double z1, double px, double pz) {
        double dx = Math.max(Math.max(x0 - px, 0), px - x1), dz = Math.max(Math.max(z0 - pz, 0), pz - z1);
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static double pointSeg(double px, double pz, Seg s) {
        double vx = s.x1() - s.x0(), vz = s.z1() - s.z0(), l2 = vx * vx + vz * vz;
        double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - s.x0()) * vx + (pz - s.z0()) * vz) / l2));
        double dx = px - (s.x0() + t * vx), dz = pz - (s.z0() + t * vz);
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Liang-Barsky: does the segment pass through the rectangle (including an endpoint inside)? */
    private static boolean crosses(double x0, double z0, double x1, double z1, Seg s) {
        double dx = s.x1() - s.x0(), dz = s.z1() - s.z0();
        double t0 = 0, t1 = 1;
        double[] p = {-dx, dx, -dz, dz};
        double[] q = {s.x0() - x0, x1 - s.x0(), s.z0() - z0, z1 - s.z0()};
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0) {
                if (q[i] < 0) return false;
            } else {
                double t = q[i] / p[i];
                if (p[i] < 0) { if (t > t1) return false; t0 = Math.max(t0, t); }
                else { if (t < t0) return false; t1 = Math.min(t1, t); }
            }
        }
        return t0 <= t1;
    }
}
