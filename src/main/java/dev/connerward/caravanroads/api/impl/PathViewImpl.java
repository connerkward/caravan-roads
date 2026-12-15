// Sonnet · Claude Code · local
package dev.connerward.caravanroads.api.impl;

import dev.connerward.caravanroads.api.BiomeSegment;
import dev.connerward.caravanroads.api.EdgeStatus;
import dev.connerward.caravanroads.api.Gap;
import dev.connerward.caravanroads.api.PathView;
import dev.connerward.caravanroads.api.SignData;
import dev.connerward.caravanroads.graph.CaravanGraphState;
import dev.connerward.caravanroads.graph.EdgeRecord;
import dev.connerward.caravanroads.graph.NodeRecord;
import dev.connerward.caravanroads.impl.GraphQueries;
import dev.connerward.caravanroads.impl.GraphQueriesImpl;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link PathView} backed by {@link CaravanGraphState}'s {@link EdgeRecord} arc-length primitives.
 * {@code gapsAlong} is delegated to the held {@link GraphQueriesImpl} (Phase 3); everything else is
 * answered directly from the edge record.
 */
public final class PathViewImpl implements PathView {

    private final ServerLevel level;
    private final GraphQueries queries = new GraphQueriesImpl();
    private final Map<String, List<BiomeSegment>> biomeCache = new ConcurrentHashMap<>();

    public PathViewImpl(ServerLevel level) {
        this.level = level;
    }

    private CaravanGraphState state() {
        return CaravanGraphState.get(level);
    }

    @Override
    public List<BlockPos> path(String edgeId) {
        EdgeRecord e = state().edge(edgeId);
        return e == null ? List.of() : List.copyOf(e.polyline);
    }

    @Override
    public EdgeStatus status(String edgeId) {
        EdgeRecord e = state().edge(edgeId);
        // No edge known under this id: not backed by real data, so this reports FAILED (there is
        // nothing built or plannable) rather than throwing. See report note for callers.
        return e == null ? EdgeStatus.FAILED : e.status;
    }

    @Override
    public double length(String edgeId) {
        EdgeRecord e = state().edge(edgeId);
        return e == null ? 0.0 : e.lengthBlocks;
    }

    @Override
    public Optional<BlockPos> pointAt(String edgeId, double distanceAlong) {
        EdgeRecord e = state().edge(edgeId);
        return e == null ? Optional.empty() : e.pointAt(distanceAlong);
    }

    @Override
    public OptionalInt segmentAt(String edgeId, double distanceAlong) {
        EdgeRecord e = state().edge(edgeId);
        return e == null ? OptionalInt.empty() : e.segmentAt(distanceAlong);
    }

    @Override
    public List<BlockPos> subpath(String edgeId, double fromDist, double toDist) {
        EdgeRecord e = state().edge(edgeId);
        return e == null ? List.of() : e.subpath(fromDist, toDist);
    }

    @Override
    public List<BiomeSegment> biomeSpan(String edgeId) {
        List<BiomeSegment> cached = biomeCache.get(edgeId);
        if (cached != null) return cached;
        EdgeRecord e = state().edge(edgeId);
        List<BiomeSegment> computed = e == null ? List.of() : BiomeSampler.sample(level, e.polyline);
        biomeCache.put(edgeId, computed);
        return computed;
    }

    @Override
    public List<Gap> gapsAlong(String edgeId, Set<String> capableTypes) {
        return queries.gapsAlong(state(), edgeId, capableTypes);
    }

    @Override
    public Optional<SignData> signData(String edgeId, String fromNodeId) {
        EdgeRecord e = state().edge(edgeId);
        if (e == null) return Optional.empty();
        OptionalInt sign = e.signDistanceOpt();
        if (sign.isEmpty()) return Optional.empty(); // no sign captured for this edge yet
        String otherId = fromNodeId.equals(e.nodeA) ? e.nodeB : e.nodeA;
        NodeRecord other = state().node(otherId);
        // Falls back to the raw node id when the destination's NameGen name isn't known yet, since
        // SignData.destinationName() is a plain String (not Optional) — see report note for callers.
        String destName = (other != null && other.name != null) ? other.name : otherId;
        return Optional.of(new SignData(destName, sign.getAsInt()));
    }
}
