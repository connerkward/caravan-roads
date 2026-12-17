// Sonnet · Claude Code · local
package dev.connerward.caravanroads.api.impl;

import dev.connerward.caravanroads.api.BiomeSegment;
import dev.connerward.caravanroads.api.EdgeKind;
import dev.connerward.caravanroads.api.EdgeStatus;
import dev.connerward.caravanroads.api.GraphEdge;
import dev.connerward.caravanroads.api.SignInfo;
import dev.connerward.caravanroads.graph.EdgeRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/** Adapts a storage {@link EdgeRecord} to the public {@link GraphEdge} read view. */
final class GraphEdgeView implements GraphEdge {

    private final EdgeRecord e;
    private final ServerLevel level;
    private volatile List<BiomeSegment> biomeSpanCache;

    GraphEdgeView(EdgeRecord e, ServerLevel level) {
        this.e = e;
        this.level = level;
    }

    @Override
    public String id() {
        return e.id;
    }

    @Override
    public String nodeA() {
        return e.nodeA;
    }

    @Override
    public String nodeB() {
        return e.nodeB;
    }

    @Override
    public EdgeKind kind() {
        return e.kind;
    }

    @Override
    public EdgeStatus status() {
        return e.status;
    }

    @Override
    public List<BlockPos> polyline() {
        return List.copyOf(e.polyline);
    }

    @Override
    public double lengthBlocks() {
        return e.lengthBlocks;
    }

    @Override
    public OptionalInt signDistance() {
        return e.signDistanceOpt();
    }

    @Override
    public OptionalInt maxVesselClass() {
        return e.maxVesselClass >= 0 ? OptionalInt.of(e.maxVesselClass) : OptionalInt.empty();
    }

    @Override
    public List<BiomeSegment> biomeSpan() {
        // The polyline is set once at capture and never mutated afterward, so caching per-instance
        // (this view wraps one immutable-in-practice EdgeRecord) is safe for the view's lifetime.
        List<BiomeSegment> cached = biomeSpanCache;
        if (cached != null) return cached;
        cached = BiomeSampler.sample(level, e.polyline);
        biomeSpanCache = cached;
        return cached;
    }

    @Override
    public dev.connerward.caravanroads.api.Traversal traversal() {
        return e.traversal();
    }

    @Override
    public boolean isSharedCorridor() {
        return e.sharedCorridor;
    }

    @Override
    public List<SignInfo> signs() {
        List<SignInfo> out = new ArrayList<>(e.signs.size());
        for (EdgeRecord.SignRef s : e.signs) {
            final BlockPos pos = s.pos == null ? null : s.pos.immutable();
            final String dest = s.destNodeId;
            out.add(new SignInfo() {
                @Override public BlockPos pos() { return pos; }
                @Override public String destNodeId() { return dest; }
            });
        }
        return List.copyOf(out);
    }
}
