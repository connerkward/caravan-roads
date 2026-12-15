package dev.connerward.caravanroads.graph;

import com.google.gson.stream.JsonWriter;
import dev.connerward.caravanroads.CaravanConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Read-only JSON export of the caravan graph to {@code world/data/countryroads/graph.json} — the
 * human/tooling surface (nothing reads it back at runtime, and nothing in this repo consumes it).
 * Off by default ({@code exportJson=false}); {@code /countryroads graph export} forces one.
 *
 * <p>Server-thread cost is only a scalar snapshot of the graph; serialization and the file write run
 * on a single daemon IO thread. Writes coalesce per file: if a write is already pending, its snapshot
 * is replaced by the newer one instead of queueing another write. Throttled to one per
 * {@link #THROTTLE_TICKS} ticks per level. Compact (non-pretty) JSON, written to a temp file then
 * moved into place so readers never see a half-written file.
 */
public final class GraphJsonExport {

    private static final Logger LOG = LoggerFactory.getLogger("countryroads/caravan");
    private static final long THROTTLE_TICKS = 600;
    private static final Map<ServerLevel, Long> LAST = new ConcurrentHashMap<>();

    /** Latest not-yet-written snapshot per target file; presence means a write task is queued. */
    private static final Map<Path, Snapshot> PENDING = new ConcurrentHashMap<>();
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "caravanroads-graph-export");
        t.setDaemon(true);
        return t;
    });

    private GraphJsonExport() {}

    private record NodeSnap(String id, int x, int y, int z, String type, String name,
                            boolean overnightCapable, boolean waterAdjacent, BlockPos waterAnchor,
                            List<String> tags) {}

    private record EdgeSnap(String id, String a, String b, String kind, String status, long lengthBlocks,
                            int signDistance, boolean sharedCorridor, int maxVesselClass, int bottleneckWidth,
                            int bottleneckDepth, List<BlockPos> polyline) {}

    private record Snapshot(List<NodeSnap> nodes, List<EdgeSnap> edges) {}

    /** Export if enabled and the throttle window has elapsed (call on the server thread). */
    public static void maybeExport(ServerLevel level, CaravanGraphState g) {
        if (!CaravanConfig.get().exportJson) return;
        long now = level.getServer().overworld().getGameTime();
        Long last = LAST.get(level);
        if (last != null && now - last < THROTTLE_TICKS) return;
        LAST.put(level, now);
        export(level, g);
    }

    /** Snapshot on the calling (server) thread, then serialize + write asynchronously. */
    public static void export(ServerLevel level, CaravanGraphState g) {
        Path dir = level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("data").resolve("countryroads");
        Path file = dir.resolve("graph.json");
        Snapshot snap = snapshot(g);
        if (PENDING.put(file, snap) != null) return; // a queued write will pick up this newer snapshot
        IO.execute(() -> {
            Snapshot s = PENDING.remove(file);
            if (s != null) write(dir, file, s);
        });
    }

    private static Snapshot snapshot(CaravanGraphState g) {
        List<NodeSnap> ns = new ArrayList<>(g.nodes().size());
        for (NodeRecord n : g.nodes()) {
            ns.add(new NodeSnap(n.id, n.pos.getX(), n.pos.getY(), n.pos.getZ(), n.type, n.name,
                    n.overnightCapable, n.waterAdjacent, n.waterAnchor, List.copyOf(n.tags)));
        }
        List<EdgeSnap> es = new ArrayList<>(g.edges().size());
        for (EdgeRecord e : g.edges()) {
            // BlockPos in the polyline are immutable; copying the list is a single array copy.
            es.add(new EdgeSnap(e.id, e.nodeA, e.nodeB, e.kind.name(), e.status.name(),
                    Math.round(e.lengthBlocks), e.signDistance, e.sharedCorridor, e.maxVesselClass,
                    e.bottleneckWidth, e.bottleneckDepth, new ArrayList<>(e.polyline)));
        }
        return new Snapshot(ns, es);
    }

    private static void write(Path dir, Path file, Snapshot s) {
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve("graph.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp);
                 JsonWriter j = new JsonWriter(w)) {
                j.beginObject();
                j.name("schema").value(CaravanGraphState.SCHEMA);
                j.name("nodes").beginArray();
                for (NodeSnap n : s.nodes()) {
                    j.beginObject();
                    j.name("id").value(n.id());
                    j.name("pos").beginArray().value(n.x()).value(n.y()).value(n.z()).endArray();
                    j.name("type").value(n.type());
                    if (n.name() != null) j.name("name").value(n.name());
                    j.name("overnightCapable").value(n.overnightCapable());
                    if (n.waterAdjacent()) j.name("waterAdjacent").value(true);
                    if (n.waterAnchor() != null) {
                        BlockPos a = n.waterAnchor();
                        j.name("waterAnchor").beginArray().value(a.getX()).value(a.getY()).value(a.getZ()).endArray();
                    }
                    j.name("tags").beginArray();
                    for (String t : n.tags()) j.value(t);
                    j.endArray();
                    j.endObject();
                }
                j.endArray();
                j.name("edges").beginArray();
                for (EdgeSnap e : s.edges()) {
                    j.beginObject();
                    j.name("id").value(e.id());
                    j.name("a").value(e.a());
                    j.name("b").value(e.b());
                    j.name("kind").value(e.kind());
                    j.name("status").value(e.status());
                    j.name("lengthBlocks").value(e.lengthBlocks());
                    if (e.signDistance() >= 0) j.name("signDistance").value(e.signDistance());
                    j.name("sharedCorridor").value(e.sharedCorridor());
                    // WATER edges (ports-mod, GRAPH_CONTRACT.md): vessel rating + bottleneck; -1 = unset on ROAD edges
                    if (e.maxVesselClass() >= 0) j.name("maxVesselClass").value(e.maxVesselClass());
                    if (e.bottleneckWidth() >= 0) j.name("bottleneckWidth").value(e.bottleneckWidth());
                    if (e.bottleneckDepth() >= 0) j.name("bottleneckDepth").value(e.bottleneckDepth());
                    j.name("polyline").beginArray();
                    for (BlockPos p : e.polyline()) {
                        j.beginArray().value(p.getX()).value(p.getY()).value(p.getZ()).endArray();
                    }
                    j.endArray();
                    j.endObject();
                }
                j.endArray();
                j.endObject();
            }
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            LOG.warn("graph.json export failed: {}", ex.toString());
        }
    }
}
