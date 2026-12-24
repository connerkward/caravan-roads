package dev.connerward.caravanroads.graph;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import dev.connerward.caravanroads.api.EdgeStatus;

/**
 * The persisted caravan graph: nodes, edges, and edge-stops, saved with the world. Capture (Phase 1)
 * and endpoint injection (Phase 2) write here; the API views (Phase 2) and Inns queries (Phase 3)
 * read. A change feed fires registered listeners once per capture/backfill/injection batch.
 */
public final class CaravanGraphState extends SavedData {

    public static final SavedData.Factory<CaravanGraphState> FACTORY = new SavedData.Factory<>(CaravanGraphState::new, CaravanGraphState::load, null);
    public static final String NAME = "countryroads_caravan_graph";
    public static final int SCHEMA = 1;

    /** One arc-length edge-stop (waymark / rest) registered on an edge, for gapsAlong. */
    public record Stop(double dist, String typeId) {}

    /** Change-feed listener; fired on the server thread after each write batch. */
    public interface Listener {
        void onChanged(ServerLevel level, Set<String> changedNodes, Set<String> changedEdges);
    }

    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    public static void addListener(Listener l) { LISTENERS.addIfAbsent(l); }

    private final Map<String, NodeRecord> nodes = new LinkedHashMap<>();
    private final Map<String, EdgeRecord> edges = new LinkedHashMap<>();
    private final Map<String, List<Stop>> edgeStops = new LinkedHashMap<>();

    /** Paint index (non-PAINTED edges only); derived data, rebuilt on load, never persisted. */
    private final PaintIndex paint = new PaintIndex();

    /** Bumped on every structural change (node/edge added or replaced, clear, load) so views can cache. */
    private volatile long version;

    /** Lazily rebuilt node-id -> incident edges adjacency, valid while {@link #adjVersion} == version. */
    private Map<String, List<EdgeRecord>> adjacency;
    private long adjVersion = -1;

    public CaravanGraphState() {}

    public static CaravanGraphState get(ServerLevel level) {
        CaravanGraphState g = level.getDataStorage().computeIfAbsent(FACTORY, NAME);
        if (level.dimension() == net.minecraft.world.level.Level.OVERWORLD) live = g;
        return g;
    }

    /** The overworld graph, once loaded; read by the planner-thread name hook (Country Roads plans the overworld only). */
    private static volatile CaravanGraphState live;

    public static void clearLive() { live = null; }

    /** The overworld node's current name, or null. Safe from planner threads (synchronized with the writes). */
    public static String liveNodeName(String nodeId) {
        CaravanGraphState g = live;
        if (g == null) return null;
        synchronized (g) {
            NodeRecord n = g.nodes.get(nodeId);
            return n == null ? null : n.name;
        }
    }

    // --- reads ---
    public Collection<NodeRecord> nodes() { return nodes.values(); }
    public Collection<EdgeRecord> edges() { return edges.values(); }
    public NodeRecord node(String id) { return nodes.get(id); }
    public EdgeRecord edge(String id) { return edges.get(id); }
    public List<Stop> stops(String edgeId) { return edgeStops.getOrDefault(edgeId, List.of()); }

    /** Structural version: changes whenever a node/edge is added or replaced (not on in-place field edits). */
    public long version() { return version; }

    public List<EdgeRecord> edgesOf(String nodeId) {
        Map<String, List<EdgeRecord>> adj = adjacency;
        if (adj == null || adjVersion != version) {
            synchronized (this) {
                adj = new java.util.HashMap<>();
                for (EdgeRecord e : edges.values()) {
                    adj.computeIfAbsent(e.nodeA, k -> new ArrayList<>(2)).add(e);
                    if (!e.nodeB.equals(e.nodeA)) adj.computeIfAbsent(e.nodeB, k -> new ArrayList<>(2)).add(e);
                }
                adjacency = adj;
                adjVersion = version;
            }
        }
        List<EdgeRecord> l = adj.get(nodeId);
        return l == null ? new ArrayList<>() : new ArrayList<>(l);
    }

    // --- paint index ---

    /** Ids of non-PAINTED edges whose polyline crosses {@code chunk}; empty if none. Do not mutate. */
    public Set<String> unpaintedEdgesAt(long chunk) { return paint.edgesAt(chunk); }

    /** Chunks of a non-PAINTED edge not yet confirmed painted, or null if the edge isn't indexed. */
    public long[] unpaintedChunksOf(String edgeId) {
        Set<Long> r = paint.remaining(edgeId);
        return r == null ? null : r.stream().mapToLong(Long::longValue).toArray();
    }

    /** Flip an edge to PAINTED and drop it from the paint index. */
    public synchronized void markPainted(EdgeRecord e) {
        e.status = EdgeStatus.PAINTED;
        paint.remove(e.id);
        setDirty();
    }

    private void index(EdgeRecord e) {
        if (e.status == EdgeStatus.PAINTED || e.polyline.isEmpty()) return;
        Set<Long> chunks = new java.util.HashSet<>();
        for (BlockPos p : e.polyline) chunks.add(ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4));
        paint.add(e.id, chunks);
    }

    /** Chunk {@code c} of edge {@code edgeId} is confirmed painted; returns true when no chunks remain. */
    public synchronized boolean chunkPainted(String edgeId, long c) { return paint.confirm(edgeId, c); }

    // --- writes (synchronized: capture runs from planner threads) ---
    public synchronized NodeRecord upsertNode(NodeRecord n) {
        NodeRecord existing = nodes.get(n.id);
        if (existing == null) { nodes.put(n.id, n); version++; setDirty(); return n; }
        // merge (docs/GRAPH_CONTRACT.md): either mod may register a village first; fill what is still empty,
        // never clear water adjacency (set by ports), Country Roads' position wins.
        if (n.name != null) existing.name = n.name;
        if (n.pos != null) existing.pos = n.pos;
        if (!"VILLAGE".equals(n.type)) existing.type = n.type;
        if (existing.gate == null && n.gate != null) { existing.gate = n.gate; existing.gateFacing = n.gateFacing; }
        if (!existing.hasVillageKey && n.hasVillageKey) { existing.villageKey = n.villageKey; existing.hasVillageKey = true; }
        if (n.waterAdjacent) { existing.waterAdjacent = true; if (n.waterAnchor != null) existing.waterAnchor = n.waterAnchor; }
        existing.tags.addAll(n.tags);
        setDirty();
        return existing;
    }

    /** MM-434: an edge from a node to itself is not a road (it has no other end); the graph refuses it on write and drops it on load. */
    public static boolean isSelfLoop(EdgeRecord e) {
        return e != null && SelfLoops.is(e.nodeA, e.nodeB);
    }

    /** Insert or replace an edge; a re-plan never turns a PAINTED edge back into a planned one ({@link ReplanRule}). */
    public synchronized EdgeRecord upsertEdge(EdgeRecord e) {
        if (isSelfLoop(e)) return e;   // MM-434: never stored (two villages of one chunk share one node id); callers keep working with the record they built
        EdgeRecord existing = edges.get(e.id);
        if (existing != null && ReplanRule.keepExisting(existing.status, existing.kind, e.status, e.kind)) return existing;
        paint.remove(e.id);
        edges.put(e.id, e);
        index(e);
        version++;
        setDirty();
        return e;
    }

    public synchronized void addStop(String edgeId, double dist, String typeId) {
        edgeStops.computeIfAbsent(edgeId, k -> new ArrayList<>()).add(new Stop(dist, typeId));
        setDirty();
    }

    public synchronized void removeAll() {
        nodes.clear(); edges.clear(); edgeStops.clear();
        paint.clear();
        version++; setDirty();
    }

    /** Fire the change feed for a batch; call on the server thread after a write batch. */
    public void fireChanged(ServerLevel level, Set<String> changedNodes, Set<String> changedEdges) {
        for (Listener l : LISTENERS) {
            try { l.onChanged(level, changedNodes, changedEdges); } catch (Exception ignored) {}
        }
    }

    // --- persistence ---
    public static CaravanGraphState load(CompoundTag t, net.minecraft.core.HolderLookup.Provider registries) {
        CaravanGraphState s = new CaravanGraphState();
        for (Tag tag : t.getList("nodes", Tag.TAG_COMPOUND)) {
            NodeRecord n = NodeRecord.load((CompoundTag) tag); s.nodes.put(n.id, n);
        }
        List<EdgeRecord> saved = new ArrayList<>();
        for (Tag tag : t.getList("edges", Tag.TAG_COMPOUND)) saved.add(EdgeRecord.load((CompoundTag) tag));
        List<EdgeRecord> kept = SelfLoops.withoutSelfLoops(saved, x -> x.nodeA, x -> x.nodeB);   // MM-434: saved by 3.12.2 and earlier
        s.droppedSelfLoops = saved.size() - kept.size();
        for (EdgeRecord e : kept) { s.edges.put(e.id, e); s.index(e); }
        CompoundTag st = t.getCompound("stops");
        for (String edgeId : st.getAllKeys()) {
            if (!s.edges.containsKey(edgeId)) continue;   // stops of a dropped self-loop
            List<Stop> list = new ArrayList<>();
            for (Tag tag : st.getList(edgeId, Tag.TAG_COMPOUND)) {
                CompoundTag c = (CompoundTag) tag;
                list.add(new Stop(c.getDouble("d"), c.getString("t")));
            }
            s.edgeStops.put(edgeId, list);
        }
        if (s.droppedSelfLoops > 0) {
            dev.connerward.caravanroads.CaravanRoads.LOG.warn("CR-GRAPH dropped {} self-loop edge(s) (nodeA == nodeB) on load (MM-434)", s.droppedSelfLoops);
            s.setDirty();
        }
        return s;
    }

    /** Self-loop edges dropped by {@link #load}; for the log line and tests. */
    public transient int droppedSelfLoops;

    @Override
    public CompoundTag save(CompoundTag t, net.minecraft.core.HolderLookup.Provider registries) {
        t.putInt("schema", SCHEMA);
        ListTag ns = new ListTag();
        for (NodeRecord n : nodes.values()) ns.add(n.save());
        t.put("nodes", ns);
        ListTag es = new ListTag();
        for (EdgeRecord e : edges.values()) es.add(e.save());
        t.put("edges", es);
        CompoundTag st = new CompoundTag();
        edgeStops.forEach((edgeId, list) -> {
            ListTag l = new ListTag();
            for (Stop s : list) { CompoundTag c = new CompoundTag(); c.putDouble("d", s.dist()); c.putString("t", s.typeId()); l.add(c); }
            st.put(edgeId, l);
        });
        t.put("stops", st);
        return t;
    }
}
