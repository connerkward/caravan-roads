// Sonnet · Claude Code · local
package dev.connerward.caravanroads.api.impl;

import dev.connerward.caravanroads.api.BiomeSegment;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;

import java.util.ArrayList;
import java.util.List;

/**
 * Samples biomes along a polyline and groups consecutive same-biome runs into {@link BiomeSegment}s.
 * Shared by {@link GraphEdgeView#biomeSpan()} and {@link PathViewImpl#biomeSpan(String)} so both API
 * surfaces agree on exactly one sampling method.
 *
 * <p>Sampling is strided (every {@link #STRIDE} blocks of arc length) rather than per-polyline-vertex:
 * a long edge can have thousands of stored vertices, and {@code ServerLevel#getBiome} can force chunk
 * access, so sampling every vertex would be needlessly expensive. The stride is coarse enough to be
 * cheap and fine enough to catch real biome-crossing boundaries on a road-scale polyline.
 */
final class BiomeSampler {

    private static final double STRIDE = 16.0;

    private BiomeSampler() {}

    static List<BiomeSegment> sample(ServerLevel level, List<BlockPos> polyline) {
        List<BiomeSegment> out = new ArrayList<>();
        if (polyline.isEmpty()) return out;
        if (polyline.size() == 1) {
            out.add(new BiomeSegment(biomeAt(level, polyline.get(0)), 0.0));
            return out;
        }

        double[] cum = new double[polyline.size()];
        for (int i = 1; i < polyline.size(); i++) {
            cum[i] = cum[i - 1] + Math.sqrt(polyline.get(i - 1).distSqr(polyline.get(i)));
        }
        double total = cum[cum.length - 1];

        ResourceLocation currentBiome = null;
        double runStart = 0;
        double lastSample = 0;
        int idx = 0;
        for (double d = 0; d <= total; d += STRIDE) {
            while (idx < cum.length - 1 && cum[idx + 1] < d) idx++;
            ResourceLocation biome = biomeAt(level, polyline.get(idx));
            if (currentBiome == null) {
                currentBiome = biome;
                runStart = d;
            } else if (!biome.equals(currentBiome)) {
                out.add(new BiomeSegment(currentBiome, d - runStart));
                currentBiome = biome;
                runStart = d;
            }
            lastSample = d;
        }
        if (currentBiome != null) {
            out.add(new BiomeSegment(currentBiome, Math.max(total, lastSample) - runStart));
        }
        return out;
    }

    static ResourceLocation biomeAt(ServerLevel level, BlockPos pos) {
        Holder<Biome> holder = level.getBiome(pos);
        return holder.unwrapKey().map(k -> k.location()).orElse(ResourceLocation.fromNamespaceAndPath("minecraft", "unknown"));
    }
}
