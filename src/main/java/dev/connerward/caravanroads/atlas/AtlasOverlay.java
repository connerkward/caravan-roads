package dev.connerward.caravanroads.atlas;

import com.mojang.logging.LogUtils;
import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.api.CaravanCore;
import dev.connerward.caravanroads.api.EdgeKind;
import dev.connerward.caravanroads.api.EdgeStatus;
import dev.connerward.caravanroads.api.GraphEdge;
import dev.connerward.caravanroads.api.GraphNode;
import dev.connerward.caravanroads.api.RoadGraphView;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The whole road graph on the Map Atlases screen (Conner 2026-12-23), server half; moved here from Civ Layer's trade overlay.
 * Caches an {@link OverlayGraph} of every node and edge of the overworld graph (rebuilt every {@code REBUILD_EVERY} ticks so new
 * roads show up) and sends it to each player whose client has the channel: on join and whenever it differs from what they last got.
 * Clients without the mod simply do not have the channel (it is optional); the server runs the same with or without Map Atlases.
 * Drawn client-side by {@code client.AtlasHooks}; no map pixel or decoration is touched. Off with {@code atlasOverlay=false}.
 */
public final class AtlasOverlay {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int CHECK_EVERY = 100, REBUILD_EVERY = 1200;

    /** Set by the client setup; null on a dedicated server. */
    public static volatile Consumer<OverlayGraph> clientReceive;

    private OverlayGraph full = OverlayGraph.EMPTY;
    private long builtAt = Long.MIN_VALUE;
    private final Map<UUID, Integer> sentHash = new HashMap<>();

    /** Civ Layer ships the same overlay (with canals and registry names); when it is installed it draws and sends, we do not. */
    public static boolean civLayerPresent() {
        return ModList.get() != null && ModList.get().isLoaded("civlayer");
    }

    public record Payload(OverlayGraph graph) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("tradewind_caravan_roads", "road_overlay"));
        public static final StreamCodec<FriendlyByteBuf, Payload> CODEC = StreamCodec.of((b, p) -> write(b, p.graph()), b -> new Payload(read(b)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void init(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent e) -> e.registrar("1").optional().playToClient(Payload.TYPE, Payload.CODEC, (p, ctx) -> {
            Consumer<OverlayGraph> c = clientReceive;
            if (c != null) c.accept(p.graph());
        }));
        if (FMLEnvironment.dist.isClient()) dev.connerward.caravanroads.atlas.client.AtlasClient.init(modBus);
    }

    // ---- wire format: counts, nodes (id, name, kind, x, z), edges (type, a, b, point count, first point, zigzag deltas) ----

    static void write(FriendlyByteBuf b, OverlayGraph g) {
        b.writeVarInt(g.nodes().size());
        for (OverlayGraph.Node n : g.nodes()) {
            b.writeUtf(n.id(), 96); b.writeUtf(n.name(), 64); b.writeByte(n.kind()); b.writeInt(n.x()); b.writeInt(n.z());
        }
        b.writeVarInt(g.edges().size());
        for (OverlayGraph.Edge e : g.edges()) {
            b.writeByte(e.type()); b.writeUtf(e.a(), 96); b.writeUtf(e.b(), 96);
            int n = e.pts().length / 2;
            b.writeVarInt(n);
            int px = 0, pz = 0;
            for (int i = 0; i < n; i++) {
                int x = e.pts()[2 * i], z = e.pts()[2 * i + 1];
                if (i == 0) { b.writeInt(x); b.writeInt(z); }
                else { b.writeVarInt(zig(x - px)); b.writeVarInt(zig(z - pz)); }
                px = x; pz = z;
            }
        }
    }

    static OverlayGraph read(FriendlyByteBuf b) {
        int nn = Math.min(b.readVarInt(), OverlayGraph.MAX_NODES);
        List<OverlayGraph.Node> ns = new ArrayList<>(nn);
        for (int i = 0; i < nn; i++) ns.add(new OverlayGraph.Node(b.readUtf(96), b.readUtf(64), b.readByte(), b.readInt(), b.readInt()));
        int ne = Math.min(b.readVarInt(), OverlayGraph.MAX_EDGES);
        List<OverlayGraph.Edge> es = new ArrayList<>(ne);
        for (int i = 0; i < ne; i++) {
            int type = b.readByte(); String a = b.readUtf(96), c = b.readUtf(96);
            int n = Math.min(b.readVarInt(), OverlayGraph.MAX_POINTS);
            int[] pts = new int[n * 2];
            for (int k = 0; k < n; k++) {
                if (k == 0) { pts[0] = b.readInt(); pts[1] = b.readInt(); }
                else { pts[2 * k] = pts[2 * k - 2] + unzig(b.readVarInt()); pts[2 * k + 1] = pts[2 * k - 1] + unzig(b.readVarInt()); }
            }
            es.add(new OverlayGraph.Edge(type, a, c, pts));
        }
        return new OverlayGraph(ns, es);
    }

    static int zig(int v) { return (v << 1) ^ (v >> 31); }
    static int unzig(int v) { return (v >>> 1) ^ -(v & 1); }

    // ---- build from the graph ----

    /** Every node and every non-failed edge of {@code level}: painted roads, planned roads, sea routes. */
    static OverlayGraph build(ServerLevel level) {
        if (!CaravanCore.isAvailable()) return OverlayGraph.EMPTY;
        RoadGraphView view = CaravanCore.graph(level);
        if (view == null) return OverlayGraph.EMPTY;
        List<OverlayGraph.Node> ns = new ArrayList<>();
        Map<String, GraphNode> byId = new HashMap<>();
        for (GraphNode n : view.nodes()) {
            if (ns.size() >= OverlayGraph.MAX_NODES) break;
            byId.put(n.id(), n);
            String name = view.destinationName(n.id()).or(n::name).filter(s -> !s.isBlank()).orElse(prettyType(n.type()));
            ns.add(new OverlayGraph.Node(n.id(), name, kindOf(n.type()), n.pos().getX(), n.pos().getZ()));
        }
        List<OverlayGraph.Edge> es = new ArrayList<>();
        for (GraphEdge e : view.edges()) {
            if (es.size() >= OverlayGraph.MAX_EDGES) break;
            if (e.status() == EdgeStatus.FAILED || !byId.containsKey(e.nodeA()) || !byId.containsKey(e.nodeB())) continue;
            int type = e.kind() == EdgeKind.WATER ? OverlayGraph.SEA : e.status() == EdgeStatus.PAINTED ? OverlayGraph.ROAD_BUILT : OverlayGraph.ROAD_PLANNED;
            int[] raw = flat(e.polyline(), byId.get(e.nodeA()).pos(), byId.get(e.nodeB()).pos());
            es.add(new OverlayGraph.Edge(type, e.nodeA(), e.nodeB(), OverlayGraph.simplify(raw, 3.0, OverlayGraph.MAX_POINTS)));
        }
        return new OverlayGraph(ns, es);
    }

    static int kindOf(String type) {
        if ("VILLAGE".equals(type)) return OverlayGraph.TOWN;
        if ("PORT".equals(type)) return OverlayGraph.PORT;
        return OverlayGraph.STOP;
    }

    /** "VILLAGE" -> "Village", "WAYSIDE_CAMP" -> "Wayside camp": the label of a place that has no name. */
    static String prettyType(String type) {
        if (type == null || type.isEmpty()) return "Stop";
        String s = type.toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static int[] flat(List<BlockPos> poly, BlockPos a, BlockPos b) {
        if (poly == null || poly.size() < 2) return new int[] {a.getX(), a.getZ(), b.getX(), b.getZ()};
        int[] out = new int[poly.size() * 2];
        for (int i = 0; i < poly.size(); i++) { out[2 * i] = poly.get(i).getX(); out[2 * i + 1] = poly.get(i).getZ(); }
        return out;
    }

    // ---- send ----

    @SubscribeEvent
    public void onTick(ServerTickEvent.Post e) {
        MinecraftServer server = e.getServer();
        int t = server.getTickCount();
        if (t % CHECK_EVERY != 0 || !CaravanConfig.get().atlasOverlay || civLayerPresent()) return;
        List<ServerPlayer> players = new ArrayList<>(server.getPlayerList().getPlayers());
        if (players.isEmpty()) return;
        refresh(server, t);
        for (ServerPlayer p : players) send(p);
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent e) { sentHash.remove(e.getEntity().getUUID()); }

    private void refresh(MinecraftServer server, int tick) {
        if (builtAt != Long.MIN_VALUE && tick - builtAt < REBUILD_EVERY && tick >= builtAt) return;
        builtAt = tick;
        try {
            full = build(server.overworld());
        } catch (RuntimeException ex) {
            LOG.error("[caravanroads/atlas] graph build failed", ex);
        }
    }

    private void send(ServerPlayer p) {
        if (p instanceof FakePlayer || !p.connection.hasChannel(Payload.TYPE)) return;
        OverlayGraph g = full;
        int h = hash(g);
        Integer was = sentHash.put(p.getUUID(), h);
        if (was != null && was == h) return;
        PacketDistributor.sendToPlayer(p, new Payload(g));
        LOG.info("[caravanroads/atlas] sent {} place(s), {} road(s) to {}", g.nodes().size(), g.edges().size(), p.getGameProfile().getName());
    }

    static int hash(OverlayGraph g) {
        int h = 17;
        for (OverlayGraph.Node n : g.nodes()) h = h * 31 + (n.id().hashCode() ^ n.name().hashCode() ^ n.kind());
        for (OverlayGraph.Edge e : g.edges()) h = h * 31 + (e.type() ^ e.a().hashCode() * 7 ^ e.b().hashCode() ^ java.util.Arrays.hashCode(e.pts()));
        return h;
    }
}
