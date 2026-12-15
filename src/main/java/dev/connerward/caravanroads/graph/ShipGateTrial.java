package dev.connerward.caravanroads.graph;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.CrAccess;
import dev.connerward.caravanroads.crsupport.ShipWaterGate;
import dev.connerward.caravanroads.crsupport.Thinning;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import io.github.profetgit.countryroads.world.TerrainSampler;
import io.github.profetgit.countryroads.world.VillageOracle;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@code /countryroads shipgate [true|false]} and {@code /countryroads shipgate trial <x0> <z0> <x1> <z1>}: the H1 trial
 * of {@link ShipWaterGate}. The trial takes the primary, thinning-kept Country Roads edges of every 512-block region in
 * the box (what the network would build there, as {@link GraphBackfill} selects them) and plans each one twice, gate off
 * then gate on, uncached, each mode with its own trunk plans. Planning only: Country Roads' planner on its own terrain
 * sampler, no chunk is generated or loaded. Writes {@code <world>/data/countryroads/shipgate-trial.json}.
 */
public final class ShipGateTrial {
    private ShipGateTrial() {}

    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("countryroads").requires(s -> s.hasPermission(2))
                .then(Commands.literal("shipgate").executes(c -> say(c, ShipWaterGate.stats()))
                        .then(Commands.argument("on", BoolArgumentType.bool()).executes(c -> {
                            ShipWaterGate.enabled = BoolArgumentType.getBool(c, "on");
                            ShipWaterGate.reset();
                            return say(c, ShipWaterGate.stats() + " (caches cleared; plans already cached by Country Roads are kept)");
                        }))
                        .then(Commands.literal("trial")
                                .then(Commands.argument("x0", IntegerArgumentType.integer()).then(Commands.argument("z0", IntegerArgumentType.integer())
                                        .then(Commands.argument("x1", IntegerArgumentType.integer()).then(Commands.argument("z1", IntegerArgumentType.integer())
                                                .executes(ShipGateTrial::trial))))))));
    }

    private static int say(CommandContext<CommandSourceStack> c, String s) {
        c.getSource().sendSuccess(() -> Component.literal(s), false);
        return 1;
    }

    private static int trial(CommandContext<CommandSourceStack> c) {
        ServerLevel level = c.getSource().getServer().overworld();
        int x0 = IntegerArgumentType.getInteger(c, "x0"), z0 = IntegerArgumentType.getInteger(c, "z0");
        int x1 = IntegerArgumentType.getInteger(c, "x1"), z1 = IntegerArgumentType.getInteger(c, "z1");
        RoadNetwork net = RoadNetwork.get(level);
        if (net == null) return say(c, "no Country Roads network");
        if (!RUNNING.compareAndSet(false, true)) return say(c, "a trial is already running");
        Path out = level.getServer().getWorldPath(LevelResource.ROOT).resolve("data/countryroads/shipgate-trial.json");
        Thread t = new Thread(() -> {
            boolean was = ShipWaterGate.enabled;
            try {
                run(level, net, Math.min(x0, x1), Math.min(z0, z1), Math.max(x0, x1), Math.max(z0, z1), out);
            } catch (Throwable ex) {
                CaravanRoads.LOG.warn("[caravanroads] ship-water trial failed", ex);
            } finally {
                ShipWaterGate.enabled = was;
                ShipWaterGate.reset();
                RUNNING.set(false);
            }
        }, "Caravan-shipgate-trial");
        t.setDaemon(true);
        t.start();
        return say(c, "ship-water trial started (async) -> " + out);
    }

    private static void run(ServerLevel level, RoadNetwork net, int x0, int z0, int x1, int z1, Path out) throws Exception {
        long t0 = System.currentTimeMillis();
        Set<Edge> edges = new LinkedHashSet<>();
        for (int rx = Math.floorDiv(x0, 512); rx <= Math.floorDiv(x1, 512); rx++)
            for (int rz = Math.floorDiv(z0, 512); rz <= Math.floorDiv(z1, 512); rz++)
                for (Edge e : net.edgesInRegion(rx, rz))
                    if (net.isPrimary(e) && Thinning.keep(e)) edges.add(e);
        CaravanRoads.LOG.info("[caravanroads] ship-water trial: {} edges in {},{} .. {},{}", edges.size(), x0, z0, x1, z1);
        TerrainSampler terrain = TerrainSampler.shared(level);
        JsonObject root = new JsonObject();
        root.addProperty("box", x0 + "," + z0 + "," + x1 + "," + z1);
        root.addProperty("laneWidth", ShipWaterGate.WIDTH);
        root.addProperty("laneDepth", ShipWaterGate.DEPTH);
        for (boolean on : new boolean[]{false, true}) {
            ShipWaterGate.reset();
            ShipWaterGate.enabled = on;
            Map<Edge, EdgePlan> memo = new HashMap<>();
            JsonArray arr = new JsonArray();
            long m0 = System.currentTimeMillis();
            for (Edge e : edges) {
                long e0 = System.nanoTime();
                EdgePlan p = plan(net, e, memo, new LinkedHashSet<>());
                arr.add(json(e, p, terrain, (System.nanoTime() - e0) / 1_000_000));
            }
            JsonObject mode = new JsonObject();
            mode.addProperty("gate", on);
            mode.addProperty("ms", System.currentTimeMillis() - m0);
            mode.addProperty("stats", ShipWaterGate.stats());
            mode.add("edges", arr);
            root.add(on ? "on" : "off", mode);
            CaravanRoads.LOG.info("[caravanroads] ship-water trial, gate {}: {} ms; {}", on ? "ON" : "off", System.currentTimeMillis() - m0, ShipWaterGate.stats());
        }
        Files.createDirectories(out.getParent());
        Files.writeString(out, new GsonBuilder().create().toJson(root));
        CaravanRoads.LOG.info("[caravanroads] ship-water trial done in {} ms -> {}", System.currentTimeMillis() - t0, out);
    }

    /** Plan e with its trunk dependencies planned the same way (same gate setting), memoised per mode. */
    private static EdgePlan plan(RoadNetwork net, Edge e, Map<Edge, EdgePlan> memo, Set<Edge> path) {
        if (memo.containsKey(e)) return memo.get(e);
        if (!path.add(e)) return null;   // defensive: trunk cycles
        List<EdgePlan> trunks = new ArrayList<>();
        for (Edge d : net.trunkDeps(e)) {
            EdgePlan dp = plan(net, d, memo, path);
            if (dp != null) trunks.add(dp);
        }
        EdgePlan p = CrAccess.planUncached(net, e, trunks);
        memo.put(e, p);
        path.remove(e);
        return p;
    }

    private static JsonObject village(VillageOracle.Village v) {
        JsonObject o = new JsonObject();
        o.addProperty("x", v.pos().getX());
        o.addProperty("z", v.pos().getZ());
        o.addProperty("structure", String.valueOf(v.structure()));
        return o;
    }

    private static JsonObject json(Edge e, EdgePlan p, TerrainSampler terrain, long ms) {
        JsonObject o = new JsonObject();
        o.add("a", village(e.a()));
        o.add("b", village(e.b()));
        o.addProperty("straight", Math.round(e.length()));
        o.addProperty("ms", ms);
        o.addProperty("planned", p != null);
        if (p == null) return o;
        double len = 0;
        JsonArray line = new JsonArray();
        for (int i = 0; i < p.x.length; i++) {
            if (i > 0) len += Math.hypot(p.x[i] - p.x[i - 1], p.z[i] - p.z[i - 1]);
            if (i % 2 == 0 || i == p.x.length - 1) {
                JsonArray pt = new JsonArray();
                pt.add(Math.round(p.x[i]));
                pt.add(Math.round(p.z[i]));
                pt.add(p.kind[i]);
                line.add(pt);
            }
        }
        o.addProperty("length", Math.round(len));
        o.add("polyline", line);
        JsonArray cr = new JsonArray();
        for (ShipWaterGate.Crossing c : ShipWaterGate.crossings(terrain, p)) {
            JsonObject b = new JsonObject();
            b.addProperty("kind", c.kind() == EdgePlan.BRIDGE ? "bridge" : c.kind() == EdgePlan.CAUSEWAY ? "causeway" : "boardwalk");
            b.addProperty("x", c.x());
            b.addProperty("z", c.z());
            b.addProperty("samples", c.to() - c.from() + 1);
            b.addProperty("ship", c.ship());
            if (p.bridge != null && c.kind() == EdgePlan.BRIDGE) {
                int m = (c.from() + c.to()) / 2;
                b.addProperty("style", p.bridge[m] == EdgePlan.STONE ? "stone" : "timber");
                if (p.bridgeRise != null) b.addProperty("rise", p.bridgeRise[m]);
            }
            cr.add(b);
        }
        o.add("crossings", cr);
        return o;
    }
}
