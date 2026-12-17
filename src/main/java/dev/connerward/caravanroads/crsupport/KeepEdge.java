package dev.connerward.caravanroads.crsupport;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.Collection;

/**
 * Keep-edge buffer: nothing Caravan Roads places may lie within {@code buffer} chunks (Chebyshev) of the boundary between
 * kept and new chunks, on either side. The band is computed once from the keep set as a chunk distance transform
 * (multi-source BFS over the padded bounding box of the kept chunks), stored as a bitset; queries are O(1).
 * A chunk is in the band when its Chebyshev distance to the nearest chunk of the other kind is at most {@code buffer}.
 * Pure (no Minecraft types) so it is unit-tested.
 */
public final class KeepEdge {
    private static volatile KeepEdge current;
    public static KeepEdge current() { return current; }
    public static void setCurrent(KeepEdge e) { current = e; }

    /** Edges refused because of the band (all planner threads). */
    public static final java.util.concurrent.atomic.AtomicLong REFUSED = new java.util.concurrent.atomic.AtomicLong();
    /** Edges cut short at the band instead of dropped (all planner threads). */
    public static final java.util.concurrent.atomic.AtomicLong TRUNCATED = new java.util.concurrent.atomic.AtomicLong();
    /** Shortest road piece worth keeping after a cut (blocks). */
    public static final double MIN_PIECE = 24;

    private final int buffer, minCx, minCz, w, h;
    private final BitSet band, keptBits;
    private final int bandCount;

    private KeepEdge(int buffer, int minCx, int minCz, int w, int h, BitSet band, BitSet keptBits) {
        this.buffer = buffer; this.minCx = minCx; this.minCz = minCz; this.w = w; this.h = h;
        this.band = band; this.keptBits = keptBits; this.bandCount = band.cardinality();
    }

    public int buffer() { return buffer; }
    /** Number of chunks in the band (both sides of the boundary). */
    public int bandChunks() { return bandCount; }

    /** Builds the band for kept chunk keys ({@link KeepGround#key}); null when {@code buffer <= 0} or nothing is kept. */
    public static KeepEdge build(Collection<Long> keptKeys, int buffer) {
        if (buffer <= 0 || keptKeys.isEmpty()) return null;
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (long k : keptKeys) {
            int cx = (int) (k >> 32), cz = (int) k;
            x0 = Math.min(x0, cx); x1 = Math.max(x1, cx); z0 = Math.min(z0, cz); z1 = Math.max(z1, cz);
        }
        // pad so every new chunk within buffer of a kept one is inside the grid, plus a ring of guaranteed-new chunks
        int minCx = x0 - buffer - 1, minCz = z0 - buffer - 1;
        int w = x1 - x0 + 1 + 2 * (buffer + 1), h = z1 - z0 + 1 + 2 * (buffer + 1);
        boolean[] kept = new boolean[w * h];
        for (long k : keptKeys) kept[((int) k - minCz) * w + ((int) (k >> 32) - minCx)] = true;
        // distance to the nearest chunk of the other kind: two BFS fronts, seeded by chunks that touch the other kind
        int[] dist = new int[w * h];
        java.util.Arrays.fill(dist, Integer.MAX_VALUE);
        ArrayDeque<Integer> q = new ArrayDeque<>();
        for (int z = 0; z < h; z++) {
            for (int x = 0; x < w; x++) {
                int i = z * w + x;
                boolean touches = false;
                for (int dz = -1; dz <= 1 && !touches; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, nz = z + dz;
                        boolean nk = nx >= 0 && nz >= 0 && nx < w && nz < h && kept[nz * w + nx];
                        if (nk != kept[i]) { touches = true; break; }
                    }
                }
                if (touches) { dist[i] = 1; q.add(i); }
            }
        }
        while (!q.isEmpty()) {
            int i = q.poll();
            int d = dist[i];
            if (d >= buffer) continue;
            int x = i % w, z = i / w;
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx, nz = z + dz;
                    if (nx < 0 || nz < 0 || nx >= w || nz >= h) continue;
                    int j = nz * w + nx;
                    if (dist[j] != Integer.MAX_VALUE) continue;
                    dist[j] = d + 1;
                    q.add(j);
                }
            }
        }
        BitSet band = new BitSet(w * h);
        for (int i = 0; i < dist.length; i++) if (dist[i] <= buffer) band.set(i);
        BitSet keptBits = new BitSet(w * h);
        for (int i = 0; i < kept.length; i++) if (kept[i]) keptBits.set(i);
        return new KeepEdge(buffer, minCx, minCz, w, h, band, keptBits);
    }

    public boolean inBand(int cx, int cz) {
        int x = cx - minCx, z = cz - minCz;
        return x >= 0 && z >= 0 && x < w && z < h && band.get(z * w + x);
    }

    public boolean inBandBlock(int x, int z) { return inBand(x >> 4, z >> 4); }

    /** True for a chunk of the keep set itself (inside the grid). */
    public boolean isKept(int cx, int cz) {
        int x = cx - minCx, z = cz - minCz;
        return x >= 0 && z >= 0 && x < w && z < h && keptBits.get(z * w + x);
    }

    /** True when any point of the polyline (x[i], z[i]) (segments sampled every 8 blocks) lies in a band chunk. */
    public boolean pathHits(double[] x, double[] z) {
        int n = Math.min(x.length, z.length);
        for (int i = 0; i < n; i++) {
            if (inBandBlock((int) Math.floor(x[i]), (int) Math.floor(z[i]))) return true;
            if (i + 1 < n) {
                double dx = x[i + 1] - x[i], dz = z[i + 1] - z[i];
                int steps = (int) (Math.hypot(dx, dz) / 8);
                for (int s = 1; s <= steps; s++) {
                    double t = (double) s / (steps + 1);
                    if (inBandBlock((int) Math.floor(x[i] + dx * t), (int) Math.floor(z[i] + dz * t))) return true;
                }
            }
        }
        return false;
    }

    /** True when the point, or any of the four points {@code pad} blocks around it, lies in a band chunk (the road is hw wide). */
    private boolean padHit(double x, double z, double pad, boolean keptToo) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z), p = (int) Math.ceil(pad);
        return hit(bx, bz, keptToo) || hit(bx - p, bz - p, keptToo) || hit(bx + p, bz - p, keptToo)
                || hit(bx - p, bz + p, keptToo) || hit(bx + p, bz + p, keptToo);
    }

    private boolean hit(int bx, int bz, boolean keptToo) {
        return inBandBlock(bx, bz) || keptToo && isKept(bx >> 4, bz >> 4);
    }

    /**
     * Truncation of a planned polyline at the band. Returns {@code {lo, hi}} (inclusive point indexes to keep), or null when
     * nothing worth keeping is left. {@code {0, n-1}} means the plan never touches the band. Points whose road footprint
     * (half width hw[i] plus 3 blocks) reaches a band chunk are bad (and, once the plan reaches the band at all, kept chunks too); the plan keeps the piece that still holds an end of the
     * edge (a village), the longer one when both ends survive, and the piece is pulled back so it never ends inside a bridge,
     * tunnel or causeway ({@code groundKind}). Pieces shorter than {@link #MIN_PIECE} blocks are dropped.
     */
    public int[] truncate(double[] x, double[] z, float[] hw, byte[] kind, byte groundKind) {
        int n = Math.min(Math.min(x.length, z.length), hw.length);
        if (n == 0) return null;
        boolean[] bad = markBad(x, z, hw, n, false);
        if (!anyTrue(bad)) return new int[]{0, n - 1};  // never reaches the band: left as planned
        bad = markBad(x, z, hw, n, true);                // once it does, kept chunks are off limits too
        int pre = -1, suf = n;  // prefix [0..pre], suffix [suf..n-1]
        if (!bad[0]) { pre = 0; while (pre + 1 < n && !bad[pre + 1]) pre++; }
        if (!bad[n - 1]) { suf = n - 1; while (suf - 1 >= 0 && !bad[suf - 1]) suf--; }
        if (pre >= 0 && suf <= n - 1 && pre >= suf) return new int[]{0, n - 1};  // cannot happen with any == true
        // pull each piece back from a non-ground end
        while (pre > 0 && kind[pre] != groundKind) pre--;
        while (suf < n - 1 && kind[suf] != groundKind) suf++;
        double lenPre = pre >= 0 ? length(x, z, 0, pre) : -1, lenSuf = suf <= n - 1 ? length(x, z, suf, n - 1) : -1;
        boolean usePre = lenPre >= lenSuf;
        double len = usePre ? lenPre : lenSuf;
        if (len < MIN_PIECE) return null;
        return usePre ? new int[]{0, pre} : new int[]{suf, n - 1};
    }

    private static boolean anyTrue(boolean[] a) { for (boolean b : a) if (b) return true; return false; }

    /** Marks points (and their neighbours on segments) whose footprint reaches a band chunk, plus kept chunks when asked. */
    private boolean[] markBad(double[] x, double[] z, float[] hw, int n, boolean keptToo) {
        boolean[] bad = new boolean[n];
        for (int i = 0; i < n; i++) if (padHit(x[i], z[i], hw[i] + 3, keptToo)) bad[i] = true;
        for (int i = 0; i + 1 < n; i++) {
            if (bad[i] && bad[i + 1]) continue;
            double dx = x[i + 1] - x[i], dz = z[i + 1] - z[i];
            int steps = (int) (Math.hypot(dx, dz) / 6);
            for (int s = 1; s <= steps; s++) {
                double t = (double) s / (steps + 1);
                if (padHit(x[i] + dx * t, z[i] + dz * t, Math.max(hw[i], hw[i + 1]) + 3, keptToo)) { bad[i] = true; bad[i + 1] = true; break; }
            }
        }
        return bad;
    }

    private static double length(double[] x, double[] z, int lo, int hi) {
        double l = 0;
        for (int i = lo; i < hi; i++) l += Math.hypot(x[i + 1] - x[i], z[i + 1] - z[i]);
        return l;
    }

    /** Clears every painted column of chunk (cx, cz) when it is in the band; returns the number cleared. */
    public int clear(int cx, int cz, float[] in) {
        if (!inBand(cx, cz)) return 0;
        int n = 0;
        for (int i = 0; i < 256; i++) {
            if (in[i] != Float.NEGATIVE_INFINITY) { in[i] = Float.NEGATIVE_INFINITY; n++; }
        }
        return n;
    }
}
