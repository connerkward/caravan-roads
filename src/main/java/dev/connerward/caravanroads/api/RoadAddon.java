package dev.connerward.caravanroads.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.List;
import java.util.Set;

/**
 * An addon registered via {@link RoadAddons#registerAddon(RoadAddon)}, mirroring an earlier road-graph API's
 * {@code RoadAddon}. All hooks fire on the server thread. {@link #onPathReady} fires after the edge
 * is committed to the graph, never during chunk generation.
 */
public interface RoadAddon {

    /** Stable addon id (namespaced), used to key the per-addon {@link PersistentStore}. */
    String id();

    default void onRegister(AddonContext ctx) {}

    /**
     * Fired when an edge's realised route is captured. {@code backfilled} is true for edges recovered
     * by the capture-only re-plan backfill, so addons can distinguish them from fresh captures.
     */
    default void onPathReady(ServerLevel level, String edgeId, List<BlockPos> polyline, boolean backfilled) {}

    default void onServerTick(ServerLevel level) {}

    default void onChunkLoad(ServerLevel level, ChunkPos chunkPos) {}

    /**
     * Change feed (Phase 3): fired once per capture, backfill, or injection batch after the graph is
     * updated, so a consumer can sync incrementally instead of re-reading the world.
     */
    default void onGraphChanged(ServerLevel level, Set<String> changedNodeIds, Set<String> changedEdgeIds) {}
}
