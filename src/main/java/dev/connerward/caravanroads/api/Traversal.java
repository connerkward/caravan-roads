package dev.connerward.caravanroads.api;

import net.minecraft.core.BlockPos;

import java.util.Optional;

/**
 * Result of walking a painted road edge block by block: could a caravan actually travel it end to end.
 * {@link EdgeStatus#PAINTED} only says the painter ran; this says the road is walkable.
 *
 * <p>An edge that has not been walked yet is {@link State#UNCHECKED} and counts as NOT traversable.
 * {@link #firstBad()} and {@link #detail()} are set only for {@link State#BROKEN}.
 */
public record Traversal(State state, Reason reason, BlockPos firstBad, String detail, long checkedAt) {

    public enum State { UNCHECKED, OK, BROKEN }

    /** Why an edge failed. */
    public enum Reason {
        NONE,
        /** More than 2 consecutive columns with no floor: broken or missing bridge deck, open water, a drop. */
        GAP,
        /** A rise or drop of more than 1 block between neighbouring columns with no stairs or slab. */
        STEP,
        /** No 2-block headroom: the road runs into a building or solid terrain. */
        HEADROOM,
        /** The polyline ends too far from one of its nodes. */
        SHORT_END
    }

    public static final Traversal UNCHECKED = new Traversal(State.UNCHECKED, Reason.NONE, null, "", 0L);

    public static Traversal ok(long gameTime) { return new Traversal(State.OK, Reason.NONE, null, "", gameTime); }

    public static Traversal broken(Reason reason, BlockPos at, String detail, long gameTime) {
        return new Traversal(State.BROKEN, reason, at, detail == null ? "" : detail, gameTime);
    }

    public boolean ok() { return state == State.OK; }

    public Optional<BlockPos> firstBadPos() { return Optional.ofNullable(firstBad); }

    /** One line for logs and commands, e.g. {@code GAP at 120 64 -33 (3 columns without a floor)}. */
    public String describe() {
        if (state == State.UNCHECKED) return "unchecked";
        if (state == State.OK) return "ok";
        return reason + (firstBad == null ? "" : " at " + firstBad.getX() + " " + firstBad.getY() + " " + firstBad.getZ())
                + (detail.isEmpty() ? "" : " (" + detail + ")");
    }
}
