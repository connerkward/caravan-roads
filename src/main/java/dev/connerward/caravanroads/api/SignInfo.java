package dev.connerward.caravanroads.api;

import net.minecraft.core.BlockPos;

/**
 * A read view of one captured Country Roads gallows sign on an edge.
 *
 * <p>{@link #pos()} is the exact sign-block position (terrain-adjusted at paint time).
 * {@link #destNodeId()} is the id of the node whose name the sign's FRONT (destination) line displays
 * — the far end of the edge from the sign. A settlement-naming layer can re-stamp this sign's
 * destination line via {@link CaravanCore#restampSign(net.minecraft.server.level.ServerLevel, BlockPos, String)}.
 */
public interface SignInfo {

    /** The sign block's exact position. */
    BlockPos pos();

    /** Id of the destination node the sign's FRONT line names (the far edge endpoint). */
    String destNodeId();
}
