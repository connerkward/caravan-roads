package dev.connerward.caravanroads.api;

import net.minecraft.resources.ResourceLocation;

/** One (biome, run-length) segment of an edge's biome span, in arc-length order along the polyline. */
public record BiomeSegment(ResourceLocation biome, double lengthBlocks) {}
