// Sonnet · Claude Code · local
package dev.connerward.caravanroads.api.impl;

import dev.connerward.caravanroads.api.GraphNode;
import dev.connerward.caravanroads.graph.NodeRecord;
import net.minecraft.core.BlockPos;

import java.util.Optional;
import java.util.Set;

/** Adapts a storage {@link NodeRecord} to the public {@link GraphNode} read view. */
final class GraphNodeView implements GraphNode {

    private final NodeRecord n;

    GraphNodeView(NodeRecord n) {
        this.n = n;
    }

    @Override
    public String id() {
        return n.id;
    }

    @Override
    public BlockPos pos() {
        return n.pos;
    }

    @Override
    public String type() {
        return n.type;
    }

    @Override
    public Optional<String> name() {
        return Optional.ofNullable(n.name);
    }

    @Override
    public boolean isWaterAdjacent() {
        return n.waterAdjacent;
    }

    @Override
    public Optional<BlockPos> waterAnchor() {
        return Optional.ofNullable(n.waterAnchor);
    }

    @Override
    public boolean isOvernightCapable() {
        return n.overnightCapable;
    }

    @Override
    public Set<String> tags() {
        return Set.copyOf(n.tags);
    }

    @Override
    public Optional<String> villageKey() {
        // NodeRecord stores the village key as a raw long; the API surfaces it as a String so a
        // future non-numeric key scheme wouldn't need an interface change.
        return n.hasVillageKey ? Optional.of(Long.toString(n.villageKey)) : Optional.empty();
    }

    @Override
    public Optional<BlockPos> gate() {
        return Optional.ofNullable(n.gate);
    }

    @Override
    public Optional<net.minecraft.core.Direction> gateFacing() {
        return n.gateFacing == null ? Optional.empty()
                : Optional.ofNullable(net.minecraft.core.Direction.byName(n.gateFacing));
    }
}
