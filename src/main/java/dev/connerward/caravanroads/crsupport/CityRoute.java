package dev.connerward.caravanroads.crsupport;

/**
 * Pure rules behind {@code CaravanConfig.lostCitiesRouteAround}: Country Roads' coarse router (16-block cells, one cell =
 * one chunk) may not enter a chunk within {@link #MARGIN} chunks of a Lost Cities city chunk, so a road bends round the
 * city instead of being planned through it and having the stretch inside deleted at paint time (two dead-end stubs).
 * Everything here takes a {@link CityGuard.Cities} lookup so it is testable without Lost Cities.
 */
public final class CityRoute {
    private CityRoute() {
    }

    /** Chunks of clearance kept round every city chunk. */
    public static final int MARGIN = 1;
    /** Cells (chunks) round a road's two ends where the block is lifted, so a town beside a city can still be left and reached. */
    public static final int END_EXEMPT = 2;
    /** A plan longer than this multiple of the straight a-to-b distance, where the straight line meets a city, is dropped. */
    public static final double MAX_DETOUR = 2.0;
    /** A paint-time stub within this many blocks of a city is cleared. */
    public static final int STUB_REACH = 16;

    /** Is the router cell (= chunk) (ci, cj) within {@code margin} chunks of a city chunk. */
    public static boolean blocked(int ci, int cj, int margin, CityGuard.Cities cities) {
        for (int i = ci - margin; i <= ci + margin; i++) {
            for (int j = cj - margin; j <= cj + margin; j++) {
                if (cities.isCity(i, j)) return true;
            }
        }
        return false;
    }

    /** Router veto for cell (ci, cj) of a route between cells (ai, aj) and (bi, bj): blocked near a city, never at the ends. */
    public static boolean vetoed(int ci, int cj, int ai, int aj, int bi, int bj, CityGuard.Cities cities) {
        if (Math.max(Math.abs(ci - ai), Math.abs(cj - aj)) <= END_EXEMPT) return false;
        if (Math.max(Math.abs(ci - bi), Math.abs(cj - bj)) <= END_EXEMPT) return false;
        return blocked(ci, cj, MARGIN, cities);
    }

    /** Chunks either side of the straight a-to-b line searched for a city before the router is asked to avoid any (Lost Cities' city lookup is costly). */
    public static final int BAND = 3;

    /** Does the straight line a-to-b (block coordinates) run into a city chunk or its margin. */
    public static boolean straightMeetsCity(double ax, double az, double bx, double bz, CityGuard.Cities cities) {
        return straightMeetsCity(ax, az, bx, bz, MARGIN, cities);
    }

    /** Does a band of {@code margin} chunks either side of the straight line a-to-b (block coordinates) hold a city chunk. */
    public static boolean straightMeetsCity(double ax, double az, double bx, double bz, int margin, CityGuard.Cities cities) {
        double len = Math.hypot(bx - ax, bz - az);
        int n = Math.max(1, (int) Math.ceil(len / 8.0));
        for (int s = 0; s <= n; s++) {
            double t = (double) s / n;
            int cx = Math.floorDiv((int) Math.floor(ax + (bx - ax) * t), 16);
            int cz = Math.floorDiv((int) Math.floor(az + (bz - az) * t), 16);
            if (blocked(cx, cz, margin, cities)) return true;
        }
        return false;
    }

    /** Does any point of a planned polyline stand in a city chunk. */
    public static boolean entersCity(double[] x, double[] z, CityGuard.Cities cities) {
        for (int i = 0; i < x.length; i++) {
            if (cities.isCity(Math.floorDiv((int) Math.floor(x[i]), 16), Math.floorDiv((int) Math.floor(z[i]), 16))) return true;
        }
        return false;
    }

    /** Length of a planned polyline in blocks. */
    public static double length(double[] x, double[] z) {
        double s = 0;
        for (int i = 1; i < x.length; i++) s += Math.hypot(x[i] - x[i - 1], z[i] - z[i - 1]);
        return s;
    }

    /** Why a finished plan is dropped, or null to keep it. */
    public static String dropReason(double[] x, double[] z, double ax, double az, double bx, double bz, CityGuard.Cities cities) {
        if (x.length == 0) return null;
        if (entersCity(x, z, cities)) return "the plan still runs through a city chunk";
        if (straightMeetsCity(ax, az, bx, bz, cities)) {
            double straight = Math.hypot(bx - ax, bz - az);
            double len = length(x, z);
            if (len > MAX_DETOUR * straight) {
                return "detour " + Math.round(len) + " blocks is more than " + MAX_DETOUR + "x the straight " + Math.round(straight);
            }
        }
        return null;
    }

    /**
     * Paint-time stub trim for chunk (cx, cz): a road run that touches the side of a city chunk is a stub the city clear
     * cut off. Flood-fills (8-connected, within this chunk) from the covered columns on the edges facing a city chunk and
     * clears that run, so no dead end is left within {@link #STUB_REACH} blocks of the city. Returns columns cleared.
     */
    public static int trimStubs(int cx, int cz, float[] in, CityGuard.Cities cities) {
        if (cities.isCity(cx, cz)) return 0;
        boolean[] seed = new boolean[256];
        boolean any = false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if ((dx == 0 && dz == 0) || !cities.isCity(cx + dx, cz + dz)) continue;
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        boolean xs = dx < 0 ? x == 0 : dx > 0 ? x == 15 : true;
                        boolean zs = dz < 0 ? z == 0 : dz > 0 ? z == 15 : true;
                        if (xs && zs && in[z * 16 + x] != Float.NEGATIVE_INFINITY) {
                            seed[z * 16 + x] = true;
                            any = true;
                        }
                    }
                }
            }
        }
        if (!any) return 0;
        int[] stack = new int[256];
        boolean[] seen = new boolean[256];
        int sp = 0;
        for (int i = 0; i < 256; i++) if (seed[i]) { stack[sp++] = i; seen[i] = true; }
        int n = 0;
        while (sp > 0) {
            int i = stack[--sp];
            in[i] = Float.NEGATIVE_INFINITY;
            n++;
            int x = i & 15, z = i >> 4;
            for (int ox = -1; ox <= 1; ox++) {
                for (int oz = -1; oz <= 1; oz++) {
                    int nx = x + ox, nz = z + oz;
                    if (nx < 0 || nx > 15 || nz < 0 || nz > 15) continue;
                    int k = nz * 16 + nx;
                    if (!seen[k] && in[k] != Float.NEGATIVE_INFINITY) {
                        seen[k] = true;
                        stack[sp++] = k;
                    }
                }
            }
        }
        return n;
    }
}
