package dev.connerward.caravanroads.impl;

import dev.connerward.caravanroads.api.EndpointResult;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * The write-side bridge to Country Roads' own planning/painting machinery, implemented by Phase 1
 * (which owns edits to the reconstructed internals) and called by the Phase-2 {@code EndpointApi}
 * implementation. Keeps all RoadNetwork/RouteSolver coupling on the Phase-1 side.
 */
public interface InjectionBridge {

    /**
     * Register an endpoint node (caller id or generated) and, when autoConnect, attach a CR-painted
     * spur to the nearest node within {@code graph.injectionReach}, or flag NO_LINK. The node is
     * persisted in {@link dev.connerward.caravanroads.graph.CaravanGraphState}.
     */
    EndpointResult registerEndpoint(ServerLevel level, String id, BlockPos pos, String typeId, boolean autoConnect);

    /** Demand a painted edge between two registered nodes regardless of RNG admission. */
    boolean ensureConnection(ServerLevel level, String fromId, String toId, boolean planImmediately);

    /** Installed by Phase 1 at init so the Phase-2 facade can find it. */
    final class Holder {
        private static volatile InjectionBridge instance;
        public static void set(InjectionBridge b) { instance = b; }
        public static InjectionBridge get() { return instance; }
    }
}
