package dev.connerward.caravanroads.api;

import net.minecraft.core.BlockPos;

import java.util.Optional;
import java.util.Set;

/**
 * A read view of one graph node. Village nodes and injected nodes (INN / STABLE / PORT / WAYMARK /
 * namespaced customs) are the same record type; nothing distinguishes them except {@link #type()}.
 */
public interface GraphNode {

    /**
     * Stable string id. Village nodes derive deterministically from Country Roads' village key (the
     * same key {@code NameGen} consumes), so ids survive re-plans; injected nodes use the caller's id.
     */
    String id();

    /** The docking point where the road meets the settlement (not the village centre), when known. */
    BlockPos pos();

    /** Open type string: {@code VILLAGE}, {@code INN}, {@code STABLE}, {@code PORT}, {@code WAYMARK}, or a namespaced {@code modid:name}. */
    String type();

    /** The {@code NameGen} output for village nodes; empty until named. */
    Optional<String> name();

    /** True for PORT nodes and any node registered as water-adjacent; false otherwise in v1. */
    boolean isWaterAdjacent();

    /** The adjacent navigable water body position, when this node is water-adjacent. */
    Optional<BlockPos> waterAnchor();

    /** True for VILLAGE by default and any node flagged overnight-capable. */
    boolean isOvernightCapable();

    /** Open tag set (e.g. future port tags {@code deepWater}, {@code tidal}); needs no schema change to extend. */
    Set<String> tags();

    /** Country Roads' village key for village nodes, so an external registry can cross-reference. */
    Optional<String> villageKey();

    /**
     * Where a road enters this settlement (a point on the road centreline just outside the village),
     * once at least one road has been captured to it. This is the hook for consumers that place
     * things at the village entrance — e.g. a stables/inns mod dropping a building at the gate.
     */
    Optional<BlockPos> gate();

    /** The cardinal direction from the village toward its {@link #gate()} (which way the road leaves). */
    Optional<net.minecraft.core.Direction> gateFacing();
}
