package dev.connerward.caravanroads.atlas;

import java.util.ArrayList;
import java.util.List;

/**
 * The trade graph as the atlas overlay draws it (Conner 2026-12-14, moved here from Civ Layer 2026-12-23). Plain data, no Minecraft types: built on the server from the Caravan Roads graph, sent to the
 * client as a compact payload, projected onto the atlas by {@code client.AtlasClient}.
 */
public record OverlayGraph(List<Node> nodes, List<Edge> edges) {
    public static final OverlayGraph EMPTY = new OverlayGraph(List.of(), List.of());

    /** Node icon kinds. */
    public static final int TOWN = 0, PORT = 1, STOP = 2;
    /** Route types (colour-coded on the atlas). Only BUILT counts for trade; PLANNED exists on the graph but carries no goods. */
    public static final int ROAD_BUILT = 0, ROAD_PLANNED = 1, SEA = 2, CANAL = 3, SEA_ICED = 4;

    public static final int MAX_NODES = 2048, MAX_EDGES = 4096, MAX_POINTS = 32;

    public record Node(String id, String name, int kind, int x, int z) {}

    /** {@code pts} = x0, z0, x1, z1 ... (block coordinates, simplified polyline, at least two points). */
    public record Edge(int type, String a, String b, int[] pts) {}

    /** Ramer-Douglas-Peucker on a flat x,z array, then evenly thinned to at most {@code max} points. Keeps both ends. Pure. */
    public static int[] simplify(int[] pts, double tolerance, int max) {
        int n = pts.length / 2;
        if (n <= 2) return pts;
        boolean[] keep = new boolean[n];
        keep[0] = keep[n - 1] = true;
        rdp(pts, 0, n - 1, tolerance, keep);
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < n; i++) if (keep[i]) idx.add(i);
        while (idx.size() > max) { // thin: drop every other interior point until it fits
            List<Integer> next = new ArrayList<>();
            for (int i = 0; i < idx.size(); i++) if (i == 0 || i == idx.size() - 1 || i % 2 == 0) next.add(idx.get(i));
            if (next.size() == idx.size()) break;
            idx = next;
        }
        int[] out = new int[idx.size() * 2];
        for (int i = 0; i < idx.size(); i++) { out[2 * i] = pts[2 * idx.get(i)]; out[2 * i + 1] = pts[2 * idx.get(i) + 1]; }
        return out;
    }

    private static void rdp(int[] p, int lo, int hi, double tol, boolean[] keep) {
        if (hi <= lo + 1) return;
        double best = -1; int at = -1;
        for (int i = lo + 1; i < hi; i++) {
            double d = segDist(p[2 * i], p[2 * i + 1], p[2 * lo], p[2 * lo + 1], p[2 * hi], p[2 * hi + 1]);
            if (d > best) { best = d; at = i; }
        }
        if (best > tol) { keep[at] = true; rdp(p, lo, at, tol, keep); rdp(p, at, hi, tol, keep); }
    }

    static double segDist(double px, double pz, double ax, double az, double bx, double bz) {
        double dx = bx - ax, dz = bz - az, l2 = dx * dx + dz * dz;
        double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (pz - az) * dz) / l2));
        double cx = ax + t * dx, cz = az + t * dz;
        return Math.hypot(px - cx, pz - cz);
    }

    /**
     * World block -> GUI position inside Map Atlases' map widget. The widget draws {@code zoom * mapBlocksSize} blocks across its
     * {@code width} (measured from its drawAtlas: width/(mapsPerSide*128) * mapsPerSide/zoom / (mapBlocksSize/128)), centred on
     * ({@code cx}, {@code cz}); the atlas is never rotated in the overview screen. Returns {x, y}.
     */
    public static double[] project(double wx, double wz, double cx, double cz, double zoom, int mapBlocksSize, double left, double top, double width, double height) {
        double ppb = width / (zoom * mapBlocksSize);
        return new double[] {left + width / 2 + (wx - cx) * ppb, top + height / 2 + (wz - cz) * ppb};
    }
}
