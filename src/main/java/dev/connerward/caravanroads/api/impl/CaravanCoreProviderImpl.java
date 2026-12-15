// Sonnet · Claude Code · local
package dev.connerward.caravanroads.api.impl;

import dev.connerward.caravanroads.api.CoreProvider;
import dev.connerward.caravanroads.api.DecorView;
import dev.connerward.caravanroads.api.EndpointApi;
import dev.connerward.caravanroads.api.PathView;
import dev.connerward.caravanroads.api.RoadGraphView;
import net.minecraft.server.level.ServerLevel;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Concrete {@link CoreProvider} installed via {@link dev.connerward.caravanroads.api.CaravanCore#setProvider}
 * by {@code CaravanInit} at server start. Per-level views are built once and cached; {@link EndpointApi}
 * is stateless (every method takes its own {@link ServerLevel}) so one shared instance serves all levels.
 */
public final class CaravanCoreProviderImpl implements CoreProvider {

    private final Map<ServerLevel, RoadGraphViewImpl> graphViews = new ConcurrentHashMap<>();
    private final Map<ServerLevel, PathViewImpl> pathViews = new ConcurrentHashMap<>();
    private final Map<ServerLevel, DecorViewImpl> decorViews = new ConcurrentHashMap<>();
    private final EndpointApi endpointApi = new EndpointApiImpl();

    @Override
    public RoadGraphView graph(ServerLevel level) {
        return graphViews.computeIfAbsent(level, RoadGraphViewImpl::new);
    }

    @Override
    public PathView paths(ServerLevel level) {
        return pathViews.computeIfAbsent(level, PathViewImpl::new);
    }

    @Override
    public DecorView decor(ServerLevel level) {
        return decorViews.computeIfAbsent(level, DecorViewImpl::new);
    }

    @Override
    public EndpointApi endpoints(ServerLevel level) {
        return endpointApi;
    }
}
