package dev.connerward.caravanroads.crsupport;

/** Pure geometry and keys for {@link SpawnGate} (no Minecraft classes, so it is unit-tested). */
public final class SpawnArea {
    private SpawnArea() {}

    /** Chunk (cx, cz) within {@code radius} blocks (Chebyshev, chunk centre) of block (ax, az). */
    public static boolean within(int cx, int cz, int ax, int az, int radius) {
        int x = (cx << 4) + 8, z = (cz << 4) + 8;
        return Math.abs(x - ax) <= radius && Math.abs(z - az) <= radius;
    }

    /** Key of one plansReady(cx, cz, margin) question. */
    static long key(int cx, int cz, int margin) {
        return ((long) cx << 32 ^ (long) cz & 0xFFFFFFFFL) * 31 + margin;
    }
}
