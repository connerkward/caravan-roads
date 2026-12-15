package dev.connerward.caravanroads.crsupport;

import dev.connerward.caravanroads.CaravanConfig;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.world.VillageOracle;

/**
 * Deterministic tiered-priority thinning decision, shared by {@code RoadNetworkThinningMixin} (gates
 * live road planning) and {@code GraphBackfill} (so re-captured edges honour the same thinning rather
 * than repopulating the full network). An edge is kept with chance = the MINIMUM of its two endpoints'
 * configured keep-chances; the roll is seeded off the edge, so the same roads survive every reload.
 */
public final class Thinning {

    private Thinning() {}

    /** True when any thinning is configured; used for a zero-overhead stock fast-path. */
    public static boolean enabled(CaravanConfig cfg) {
        return cfg.villageConnectChance < 1.0 || (cfg.roadTiers != null && !cfg.roadTiers.isEmpty());
    }

    /** Whether Country Roads should build/keep this edge under the current config. */
    public static boolean keep(Edge e) {
        CaravanConfig cfg = CaravanConfig.get();
        if (!enabled(cfg)) {
            return true;
        }
        double keep = Math.min(chance(e.a(), cfg), chance(e.b(), cfg));
        if (keep >= 1.0) {
            return true;
        }
        return roll(e.seed()) < keep;
    }

    private static double chance(VillageOracle.Village v, CaravanConfig cfg) {
        if (v == null || v.structure() == null) {
            return cfg.villageConnectChance;
        }
        return cfg.keepChance(v.structure().toString());
    }

    /** Deterministic [0,1) from the edge seed (SplitMix64 finalizer) — stable across world reloads. */
    private static double roll(long seed) {
        long z = seed + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        return (z >>> 11) * 0x1.0p-53;
    }
}
