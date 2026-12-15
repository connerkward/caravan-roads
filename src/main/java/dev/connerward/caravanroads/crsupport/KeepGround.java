package dev.connerward.caravanroads.crsupport;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Reader for {@code <world>/data/keepmask_ground.bin} (MM-D507), written by tools/world-keep/port.py ({@code ground}).
 * Holds the keep set (chunks converted from the older world) and the real per-column ground there.
 * Same file is also kept, identical but for the package, in the sibling mod (caravan-roads / canal-towns): the two
 * mods are separate Gradle builds with no shared library, and a mod-to-mod dependency just for 150 lines is worse.
 *
 * <p>Format: gzip of big-endian: 'KGR1', int32 n, then n x (int32 cx, int32 cz, int16[256] surface, int16[256] floor,
 * int16[256] water); index {@code (z&15)<<4 | (x&15)}. surface/floor/water are "first free y above" heights;
 * water is {@link #NO_WATER} where the column holds none.
 */
public final class KeepGround {
    public static final short NO_WATER = Short.MIN_VALUE;
    public static final String FILE = "data/keepmask_ground.bin";

    private final Map<Long, short[]> chunks = new HashMap<>();

    /** The table of the running world, or null when the world has none (then nothing is kept: all rules are no-ops). */
    private static volatile KeepGround current;
    public static KeepGround current() { return current; }
    public static void setCurrent(KeepGround g) { current = g; }

    public static long key(int cx, int cz) { return (long) cx << 32 ^ cz & 0xFFFFFFFFL; }

    /** Adds a chunk; arrays of 256 (null floor/surface/water = flat 0 / no water). */
    public void put(int cx, int cz, short[] surface, short[] floor, short[] water) {
        short[] d = new short[768];
        System.arraycopy(surface, 0, d, 0, 256);
        System.arraycopy(floor, 0, d, 256, 256);
        System.arraycopy(water, 0, d, 512, 256);
        chunks.put(key(cx, cz), d);
    }

    public int size() { return chunks.size(); }
    public boolean isKept(int cx, int cz) { return chunks.containsKey(key(cx, cz)); }
    public boolean isKeptBlock(int x, int z) { return isKept(x >> 4, z >> 4); }
    public Set<Long> keys() { return chunks.keySet(); }

    private int at(int part, int x, int z) {
        short[] d = chunks.get(key(x >> 4, z >> 4));
        return d == null ? Integer.MIN_VALUE : d[part * 256 + ((z & 15) << 4 | (x & 15))];
    }
    /** Surface height (first free y above the highest non-air non-leaf block); MIN_VALUE outside the keep set. */
    public int surface(int x, int z) { return at(0, x, z); }
    /** Ocean-floor height (first free y above the highest non-fluid solid). */
    public int floor(int x, int z) { return at(1, x, z); }
    /** First free y above the water, or NO_WATER (as int) when dry, MIN_VALUE outside the keep set. */
    public int water(int x, int z) { return at(2, x, z); }
    public boolean wet(int x, int z) { int w = water(x, z); return w != Integer.MIN_VALUE && w != NO_WATER; }

    /** True when any chunk within {@code buffer} chunks (Chebyshev) of the chunk box [minCx..maxCx] x [minCz..maxCz] is kept. */
    public boolean keptNear(int minCx, int minCz, int maxCx, int maxCz, int buffer) {
        for (int cx = minCx - buffer; cx <= maxCx + buffer; cx++)
            for (int cz = minCz - buffer; cz <= maxCz + buffer; cz++)
                if (isKept(cx, cz)) return true;
        return false;
    }

    public static KeepGround read(InputStream in) throws IOException {
        DataInputStream d = new DataInputStream(new BufferedInputStream(new GZIPInputStream(in), 1 << 16));
        byte[] magic = new byte[4];
        d.readFully(magic);
        if (!"KGR1".equals(new String(magic, java.nio.charset.StandardCharsets.US_ASCII))) throw new IOException("bad magic");
        int n = d.readInt();
        KeepGround g = new KeepGround();
        byte[] buf = new byte[1536];
        for (int i = 0; i < n; i++) {
            int cx = d.readInt(), cz = d.readInt();
            d.readFully(buf);
            short[] a = new short[768];
            java.nio.ByteBuffer.wrap(buf).asShortBuffer().get(a);
            g.chunks.put(key(cx, cz), a);
        }
        return g;
    }

    public void write(OutputStream out) throws IOException {
        try (DataOutputStream d = new DataOutputStream(new GZIPOutputStream(out))) {
            d.writeBytes("KGR1");
            d.writeInt(chunks.size());
            for (Map.Entry<Long, short[]> e : new TreeMap<>(chunks).entrySet()) {
                d.writeInt((int) (e.getKey() >> 32));
                d.writeInt((int) (long) e.getKey());
                for (short s : e.getValue()) d.writeShort(s);
            }
        }
    }

    /** Loads {@code <worldRoot>/data/keepmask_ground.bin}; null when absent or unreadable. */
    public static KeepGround load(Path worldRoot) {
        Path f = worldRoot.resolve(FILE);
        if (!Files.isRegularFile(f)) return null;
        try (InputStream in = Files.newInputStream(f)) {
            return read(in);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
