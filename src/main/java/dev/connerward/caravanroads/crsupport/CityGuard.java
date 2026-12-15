package dev.connerward.caravanroads.crsupport;

/**
 * Pure rule behind {@code CaravanConfig.lostCitiesKeepOut}: Country Roads paints no road column in a chunk that Lost
 * Cities generates as a city chunk (ruined or intact). The road ends at the city's edge and the city's own streets carry
 * it, instead of a cobblestone band lying on the city floor.
 */
public final class CityGuard {
    private CityGuard() {
    }

    /** True for chunks Lost Cities treats as city. */
    @FunctionalInterface
    public interface Cities {
        boolean isCity(int cx, int cz);
    }

    /** Clears every column of chunk (cx, cz) if it is a city chunk. Returns the number of covered columns cleared. */
    public static int clear(int cx, int cz, float[] in, Cities cities) {
        if (!cities.isCity(cx, cz)) return 0;
        int n = 0;
        for (int i = 0; i < 256; i++) {
            if (in[i] == Float.NEGATIVE_INFINITY) continue;
            in[i] = Float.NEGATIVE_INFINITY;
            n++;
        }
        return n;
    }
}
