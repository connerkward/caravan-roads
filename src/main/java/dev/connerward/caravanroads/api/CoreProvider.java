package dev.connerward.caravanroads.api;

import net.minecraft.server.level.ServerLevel;

/**
 * SPI implemented by the mod that owns the graph (the reconstruction fork, or a companion mod) and
 * installed via {@link CaravanCore#setProvider(CoreProvider)}. Consumers never implement this — they
 * call the static {@link CaravanCore} facade.
 */
public interface CoreProvider {

    RoadGraphView graph(ServerLevel level);

    PathView paths(ServerLevel level);

    DecorView decor(ServerLevel level);

    EndpointApi endpoints(ServerLevel level);
}
