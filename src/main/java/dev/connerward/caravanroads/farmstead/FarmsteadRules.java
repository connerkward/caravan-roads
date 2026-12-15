package dev.connerward.caravanroads.farmstead;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Pure rules of the lone-field farmstead (MM-D507 Q193): where a small farmhouse goes beside a wheat field, which template
 * of the village's set, which way the door faces, and the site rules (MM-D508: no water within 2 blocks, ground range at
 * most 3, sloped fill/cut and never a vertical pad). No Minecraft types, so it is unit-tested directly.
 */
public final class FarmsteadRules {
    private FarmsteadRules() {}

    public static final int WATER_MARGIN = 2;
    public static final int MAX_RANGE = 3;
    public static final int TAPER_REACH = 8;
    /** Smallest and largest footprint side of a farmhouse template. */
    public static final int MIN_SIDE = 3, MAX_SIDE = 12, MAX_HEIGHT = 12;
    /** Blocks between the lot and the field ellipse (fences, hedges) and between the lot and the road core. */
    public static final int FIELD_GAP = 3, ROAD_GAP = 3, ROAD_NEAR = 16;
    /** The road is the door side when it is at most this far from the lot; otherwise the field. */
    public static final int ROAD_DOOR_REACH = 14;

    /** A template of the village set. front = compass index (0 N, 1 E, 2 S, 3 W) of its street jigsaw, -1 none. */
    public record Tpl(String id, int sx, int sy, int sz, boolean bed, boolean composter, int front) {
        public int area() { return sx * sz; }
    }

    /** One planned lot: footprint centre and the road point / field centre it is judged against. */
    public record Lot(int x, int z, double roadDist, int roadX, int roadZ, double score) {}

    /** Field in/out test (block x, z). */
    @FunctionalInterface public interface InField { boolean at(int x, int z); }

    /** A planned field counts as real once at least this many sampled columns near its centre hold farmland or wheat. */
    public static boolean fieldPresent(int cropColumns) { return cropColumns >= 2; }

    /** Field identity: the block cell of its centre, packed. Same field is always the same key, so "once per field". */
    public static long fieldKey(int cx, int cz) { return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL); }

    /** Per-field seed, deterministic from the world seed and the field cell. */
    public static long fieldSeed(long worldSeed, int cx, int cz) {
        long h = worldSeed ^ (fieldKey(cx, cz) * 0x9E3779B97F4A7C15L);
        h ^= h >>> 31; h *= 0xBF58476D1CE4E5B9L; h ^= h >>> 29;
        return h;
    }

    /** Lone = the point lies in none of the village piece boxes {minX, minZ, maxX, maxZ}, grown by {@code margin}. */
    public static boolean isLone(Iterable<int[]> pieceBoxes, int x, int z, int margin) {
        for (int[] b : pieceBoxes) if (x >= b[0] - margin && x <= b[2] + margin && z >= b[1] - margin && z <= b[3] + margin) return false;
        return true;
    }

    /**
     * Candidate lot centres on rings round the field centre, outside the field ellipse (plus {@link #FIELD_GAP}), near the
     * road (at least {@link #ROAD_GAP} off its core), best first: close to the road, close to the field. Deterministic in
     * the seed. {@code road} holds {x, z} samples of the field's road.
     */
    public static List<Lot> candidates(double fx, double fz, List<double[]> road, long seed, InField field) {
        List<Lot> out = new ArrayList<>();
        Random rnd = new Random(seed);
        double turn = rnd.nextDouble() * Math.PI * 2;
        for (int r = 22; r <= 50; r += 3) {
            for (int i = 0; i < 24; i++) {
                double a = turn + i * Math.PI * 2 / 24;
                int x = (int) Math.round(fx + Math.cos(a) * r), z = (int) Math.round(fz + Math.sin(a) * r);
                if (field.at(x, z)) continue;
                double best = Double.MAX_VALUE; int bx = x, bz = z;
                for (double[] p : road) {
                    double d = Math.hypot(p[0] - x, p[1] - z);
                    if (d < best) { best = d; bx = (int) Math.round(p[0]); bz = (int) Math.round(p[1]); }
                }
                if (road.isEmpty() || best < ROAD_GAP || best > ROAD_NEAR + 24) continue;
                double score = Math.abs(best - 8) + r * 0.3 + rnd.nextDouble() * 0.5;
                out.add(new Lot(x, z, best, bx, bz, score));
            }
        }
        out.sort(Comparator.comparingDouble(Lot::score));
        return out;
    }

    /** The footprint box (and a {@link #FIELD_GAP} ring) must not touch the field: every border cell is outside it. */
    public static boolean clearOfField(int[] box, InField field) {
        int g = FIELD_GAP;
        for (int x = box[0] - g; x <= box[2] + g; x += 2) {
            if (field.at(x, box[1] - g) || field.at(x, box[3] + g)) return false;
        }
        for (int z = box[1] - g; z <= box[3] + g; z += 2) {
            if (field.at(box[0] - g, z) || field.at(box[2] + g, z)) return false;
        }
        return true;
    }

    /** Compass index (0 N, 1 E, 2 S, 3 W) the door faces: the road when it is close, else the field centre. */
    public static int doorFacing(Lot lot, double fx, double fz) {
        int dx, dz;
        if (lot.roadDist() <= ROAD_DOOR_REACH) { dx = lot.roadX() - lot.x(); dz = lot.roadZ() - lot.z(); }
        else { dx = (int) Math.round(fx) - lot.x(); dz = (int) Math.round(fz) - lot.z(); }
        if (Math.abs(dx) > Math.abs(dz)) return dx > 0 ? 1 : 3;
        return dz > 0 ? 2 : 0;
    }

    /** Clockwise quarter turns that turn a template whose door side is {@code front} to face {@code toward}. */
    public static int rotationSteps(int front, int toward) {
        if (front < 0) return 0;
        return ((toward - front) % 4 + 4) % 4;
    }

    public static int[] rotatedSize(int sx, int sz, int rot) { return rot % 2 == 0 ? new int[] {sx, sz} : new int[] {sz, sx}; }

    public static int[] boxAround(int x, int z, int sx, int sz) {
        int x0 = x - sx / 2, z0 = z - sz / 2;
        return new int[] {x0, z0, x0 + sx - 1, z0 + sz - 1};
    }

    public static int[] waterBox(int[] box) { return new int[] {box[0] - WATER_MARGIN, box[1] - WATER_MARGIN, box[2] + WATER_MARGIN, box[3] + WATER_MARGIN}; }

    /** MM-D508 site rule: no water in the margin box, ground range within the limit. */
    public static boolean siteOk(boolean waterInMarginBox, int lo, int hi, int maxRange) { return !waterInMarginBox && hi - lo <= maxRange; }

    /**
     * Surface height {@code d} blocks outside the pad edge (d >= 1): natural ground within 1:1 of the pad, filled up to
     * {@code padTop - d} when lower, cut down to {@code padTop + d} when higher. Never a vertical wall.
     */
    public static int taperTop(int natTop, int padTop, int d) {
        if (natTop < padTop - d) return padTop - d;
        if (natTop > padTop + d) return padTop + d;
        return natTop;
    }

    /** Pad top for a footprint whose ground spans lo..hi: the middle, so fill and cut stay within half the range. */
    public static int padTop(int lo, int hi) { return (lo + hi + 1) >> 1; }

    /** Is the template a usable farmhouse: small, has a bed. */
    public static boolean usable(Tpl t) {
        return t.bed() && t.sx() >= MIN_SIDE && t.sz() >= MIN_SIDE && t.sx() <= MAX_SIDE && t.sz() <= MAX_SIDE && t.sy() <= MAX_HEIGHT;
    }

    /**
     * The farmhouse template of a village's set: a farm-named piece when the set has one, else a small house (smallest
     * footprints first; a composter inside preferred, as the farmer's workstation). Null when the set has no small house.
     */
    public static Tpl chooseTemplate(List<Tpl> set, long seed) {
        List<Tpl> ok = new ArrayList<>();
        for (Tpl t : set) if (usable(t)) ok.add(t);
        if (ok.isEmpty()) return null;
        List<Tpl> farm = new ArrayList<>();
        for (Tpl t : ok) if (t.id().toLowerCase(java.util.Locale.ROOT).contains("farm")) farm.add(t);
        List<Tpl> from = farm.isEmpty() ? ok : farm;
        from.sort(Comparator.comparingInt((Tpl t) -> t.composter() ? 0 : 1).thenComparingInt(Tpl::area).thenComparing(Tpl::id));
        int n = Math.min(3, from.size());
        return from.get(new Random(seed).nextInt(n));
    }
}
