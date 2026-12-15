package dev.connerward.caravanroads.bridges;

import com.google.gson.Gson;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.connerward.caravanroads.CaravanConfig;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Drawbridge operator (prototype). Runs drawbridges that are already built from Create parts: a mechanical bearing
 * per leaf driven through a sequenced gearshift whose program is "turn 90, wait for the next redstone pulse, turn back"
 * (the in-game test, docs/experiments/2026-12-05-bridge-designs.md). This class only decides WHEN to send that pulse
 * and works the road gates; Create does the moving.
 *
 * <p>Each drawbridge is a record in {@code <world>/data/caravanroads_drawbridges.json} (the same fields the bridge
 * registry will carry for type {@code drawbridge}, docs/specs/bridge-registry.md). Every {@link #PERIOD} ticks, for a
 * bridge whose chunks are loaded:
 * <ul>
 *   <li>its state is READ FROM THE BLOCKS (closed probe solid = closed, open probe solid = open, neither = swinging), so
 *       a restart or chunk unload mid-swing needs no saved state;</li>
 *   <li>a vessel is any {@link Boat} (vanilla boats and every Small Ships ship, which extends Boat) inside the
 *       {@code approach} box, i.e. the channel plus N blocks up- and downstream, that has someone aboard (a player, a
 *       recruit captain, any rider). Empty boats are ignored: in the test an empty cog bobbing at its mooring read as
 *       "moving" now and then and made the bridge open and close every 10 seconds, and an empty Small Ship furls its
 *       sails, so it never sails on its own;</li>
 *   <li>closed + vessel: close the road gates; once every gate is shut and nothing stands on the leaves, pulse (opens);</li>
 *   <li>open + no vessel for {@code closeDelay} ticks: pulse (closes), but only while nothing at all is in the swing
 *       space under and over the leaves (a mast, a boat, a swimmer, a mob);</li>
 *   <li>closed + no vessel: open the road gates.</li>
 * </ul>
 * Fish, bats and small flyers (butterflies, bees) never hold the bridge ({@link DrawbridgeRules#harmless}); a pulse
 * block that could not be removed (chunk unloaded) is retried, and one left by a restart is cleared before the next pulse.
 * Optional bridge-keeper {@code levers} (one per bridgehead, kept in step): ON holds the bridge open until a lever
 * turns it OFF (boats still open it either way); a pull that cannot be obeyed (someone on the deck, something in the
 * swing space) is refused, the levers go back, and the player who pulled is told why.
 * Feature flag: {@link CaravanConfig#drawbridgeController} (default on from 2.6.0). Sable ships (physics
 * sub-levels, not entities) are read through {@link SableShips}. Not handled yet: starting to open early for a ship still out of sight on a known water route.
 */
public final class Drawbridges {

    private static final Logger LOG = LoggerFactory.getLogger("caravanroads/drawbridge");
    private static final Gson GSON = new Gson();
    static final int PERIOD = 5;              // ticks between checks
    static final int PULSE_TICKS = 10;        // redstone block held this long (the test's trigger)
    static final int PULSE_COOLDOWN = 60;

    /** One drawbridge, as stored in the JSON file. Boxes are [x1,y1,z1,x2,y2,z2], inclusive block coordinates. */
    public static final class Spec {
        public String id;
        public String dimension = "minecraft:overworld";
        public int[][] pulse;                 // where the redstone block goes (one per gearshift)
        public int[] closedProbe, openProbe;  // a leaf block when closed / when open
        public int[][] closedProbes, openProbes; // optional, one per leaf in pulse order; then each leaf is read alone
        public int[] approach;                // vessel detection: channel + N blocks up/downstream
        public int[] swing;                   // must be empty of entities before any pulse that CLOSES
        public int[] deck;                    // must be empty of entities before the pulse that OPENS
        public int[][] gates;                 // fence gates across the road at each end
        public int closeDelay = 100;          // ticks with no vessel before closing
        public int[][] levers;                // optional bridge-keeper levers: ON holds it open, OFF = boats only
    }

    enum State { CLOSED, OPEN, MOVING, SPLIT, UNLOADED }   // SPLIT: one leaf up, the other down

    static final class Live {
        long lastVessel = Long.MIN_VALUE / 2, pulseOff = -1, cooldownUntil = -1;
        State last = null;
        String note = "", vessel = "";
        boolean[] leversSeen;                 // lever positions last seen (after we set them in step)
        net.minecraft.server.level.ServerPlayer puller;   // who pulled the last lever, told if it is refused
    }

    private static List<Spec> specs = List.of();
    private static final Map<String, Live> live = new HashMap<>();
    private static Path loadedFrom;

    private Drawbridges() {}

    private static Path file(MinecraftServer s) {
        return s.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("data").resolve("caravanroads_drawbridges.json");
    }

    public static synchronized int reload(MinecraftServer s) {
        Path f = file(s);
        loadedFrom = f;
        live.clear();
        try {
            if (!Files.exists(f)) { specs = List.of(); return 0; }
            Spec[] a = GSON.fromJson(Files.readString(f), Spec[].class);
            specs = a == null ? List.of() : List.of(a);
        } catch (Exception e) {
            LOG.warn("drawbridge file {} unreadable: {}", f, e.toString());
            specs = List.of();
        }
        LOG.info("[drawbridge] {} drawbridge(s) from {} (controller {})", specs.size(), f,
                CaravanConfig.get().drawbridgeController ? "ON" : "OFF");
        return specs.size();
    }

    public static void clear() { specs = List.of(); live.clear(); loadedFrom = null; }

    public static void tick(MinecraftServer s) {
        if (loadedFrom == null) reload(s);
        if (!CaravanConfig.get().drawbridgeController || specs.isEmpty()) return;
        long now = s.overworld().getGameTime();
        for (Spec b : specs) {
            Live l = live.computeIfAbsent(b.id, k -> new Live());
            ServerLevel level = s.getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                    ResourceLocation.parse(b.dimension)));
            if (level == null) continue;
            if (l.pulseOff >= 0 && now >= l.pulseOff) {       // end of a pulse: always, even off-period
                boolean all = true;
                for (int[] p : b.pulse) {
                    if (level.isLoaded(pos(p))) level.setBlockAndUpdate(pos(p), Blocks.AIR.defaultBlockState());
                    else all = false;                           // retried next tick: a pulse block left standing jams the bridge
                }
                if (DrawbridgeRules.pulseFinished(now, l.pulseOff, all)) l.pulseOff = -1;
            }
            if (now % PERIOD != 0) continue;
            try {
                step(level, b, l, now);
            } catch (Exception e) {
                LOG.warn("[drawbridge] {} step failed", b.id, e);
            }
        }
    }

    private static void step(ServerLevel level, Spec b, Live l, long now) {
        State st = state(level, b);
        if (st != l.last) {
            LOG.info("[drawbridge] {}: {} -> {}{}", b.id, l.last, st, l.note.isEmpty() ? "" : " (" + l.note + ")");
            if (st == State.OPEN) l.lastVessel = Math.max(l.lastVessel, now);   // stay open a full delay once open
            l.last = st;
            l.note = "";
        }
        if (st == State.UNLOADED || l.pulseOff >= 0 || now < l.cooldownUntil) return;
        for (int[] p : b.pulse)                                 // left over from a restart inside a pulse
            if (DrawbridgeRules.strayPulse(false, level.getBlockState(pos(p)).is(Blocks.REDSTONE_BLOCK))) {
                level.setBlockAndUpdate(pos(p), Blocks.AIR.defaultBlockState());
                l.cooldownUntil = now + PERIOD;                 // let the gearshift see the low before the next pulse
                LOG.info("[drawbridge] {}: removed a leftover pulse block at {}", b.id, pos(p).toShortString());
                return;
            }
        Boat vessel = firstVessel(level, b);
        String ship = vessel == null ? firstShip(level, b) : null;
        if (vessel != null) { l.lastVessel = now; l.vessel = typeId(vessel) + " at " + vessel.blockPosition().toShortString(); }
        else if (ship != null) { l.lastVessel = now; l.vessel = ship; }
        // levers: read, react to a pull, keep them in step
        boolean[] lv = levers(level, b);
        Boolean pulled = DrawbridgeRules.leverPulled(l.leversSeen, lv);
        boolean hold = lv != null && lv.length > 0 && (pulled != null ? pulled : lv[0]);
        if (pulled != null) {
            l.puller = nearestPlayer(level, b, lv);
            setLevers(level, b, pulled);
            LOG.info("[drawbridge] {}: lever {} by {}", b.id, pulled ? "ON (hold open)" : "OFF (boats only)",
                    l.puller == null ? "?" : l.puller.getGameProfile().getName());
            if (!pulled && vessel == null && ship == null) l.lastVessel = Math.min(l.lastVessel, now - b.closeDelay - 1);   // close now
            if (!pulled && (vessel != null || ship != null)) tell(l, "A boat is in the channel: the bridge closes once it has passed.");
        }
        if (lv != null) l.leversSeen = levers(level, b);
        boolean want = DrawbridgeRules.wantOpen(hold, now, l.lastVessel, b.closeDelay);
        if (st == State.SPLIT) {                                // the leaves are out of step: bring the odd one(s) back
            boolean[] mask = DrawbridgeRules.toPulse(leaves(level, b), want);
            if (want) {
                boolean shut = gates(level, b, false);
                List<Entity> onDeck = others(level, box(b.deck));
                if (!shut || !onDeck.isEmpty()) { l.note = "split, waiting to open: " + (!shut ? "a gate is blocked" : "on the deck: " + names(onDeck)); return; }
            } else {
                gates(level, b, false);
                List<Entity> in = others(level, box(b.swing));
                String sh = shipsIn(level, box(b.swing));
                if (!in.isEmpty() || sh != null) { l.note = "split, waiting to close: in the swing space: " + names(in) + (sh == null ? "" : " " + sh); return; }
            }
            pulse(level, b, l, now, mask, "resync split leaves (" + (want ? "open" : "close") + ")");
            return;
        }
        switch (st) {
            case CLOSED -> {
                if (!want) { gates(level, b, true); return; }
                boolean shut = gates(level, b, false);
                List<Entity> onDeck = others(level, box(b.deck));
                if (!shut || !onDeck.isEmpty()) {
                    l.note = "waiting to open: " + (!shut ? "a gate is blocked" : "on the deck: " + names(onDeck));
                    if (pulled == Boolean.TRUE) refuse(level, b, l, false, "The bridge won't open: "
                            + (!shut ? "something stands in a road gate." : "someone is on the deck (" + who(onDeck) + ")."));
                    return;
                }
                pulse(level, b, l, now, null, "open for " + (hold ? "the lever" : l.vessel));
            }
            case OPEN -> {
                gates(level, b, false);
                if (want) return;
                List<Entity> in = others(level, box(b.swing));
                String sh = shipsIn(level, box(b.swing));
                if (!in.isEmpty() || sh != null) {
                    l.note = "waiting to close: in the swing space: " + names(in) + (sh == null ? "" : " " + sh);
                    if (pulled == Boolean.FALSE && vessel == null && ship == null) {
                        refuse(level, b, l, true, "The bridge won't close: something is under or on the leaves (" + who(in) + (sh == null ? "" : (in.isEmpty() ? "" : ", ") + sh) + ").");
                        return;
                    }
                    l.lastVessel = Math.max(l.lastVessel, now - b.closeDelay);   // close a little after it clears
                    return;
                }
                pulse(level, b, l, now, null, "close, channel clear for " + b.closeDelay + " ticks");
            }
            case MOVING -> gates(level, b, false);
            default -> { }
        }
    }

    /** Lever positions (POWERED), or null if there are none or one is unloaded / not a lever. */
    private static boolean[] levers(ServerLevel level, Spec b) {
        if (b.levers == null || b.levers.length == 0) return null;
        boolean[] out = new boolean[b.levers.length];
        for (int i = 0; i < out.length; i++) {
            BlockPos p = pos(b.levers[i]);
            if (!level.isLoaded(p)) return null;
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof LeverBlock)) return null;
            out[i] = s.getValue(LeverBlock.POWERED);
        }
        return out;
    }

    /** Throw every lever that is not at {@code on} (they act as one control). */
    private static void setLevers(ServerLevel level, Spec b, boolean on) {
        for (int[] q : b.levers) {
            BlockPos p = pos(q);
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof LeverBlock lb && s.getValue(LeverBlock.POWERED) != on) lb.pull(s, level, p, null);
        }
    }

    /** A pulled lever that cannot be obeyed: tell the player why and put the levers back. */
    private static void refuse(ServerLevel level, Spec b, Live l, boolean back, String why) {
        setLevers(level, b, back);
        l.leversSeen = levers(level, b);
        tell(l, why);
        LOG.info("[drawbridge] {}: lever refused: {}", b.id, why);
    }

    private static void tell(Live l, String msg) {
        if (l.puller != null && !l.puller.hasDisconnected()) l.puller.sendSystemMessage(Component.literal(msg));
    }

    private static net.minecraft.server.level.ServerPlayer nearestPlayer(ServerLevel level, Spec b, boolean[] lv) {
        net.minecraft.server.level.ServerPlayer best = null;
        double bd = 64;                                          // within 8 blocks of a lever
        for (int[] q : b.levers)
            for (net.minecraft.server.level.ServerPlayer pl : level.players()) {
                double d = pl.distanceToSqr(q[0] + 0.5, q[1] + 0.5, q[2] + 0.5);
                if (d < bd) { bd = d; best = pl; }
            }
        return best;
    }

    static State state(ServerLevel level, Spec b) {
        for (int[] p : b.pulse) if (!level.isLoaded(pos(p))) return State.UNLOADED;
        DrawbridgeRules.Leaf[] ls = leaves(level, b);
        return ls == null ? State.UNLOADED : State.valueOf(DrawbridgeRules.combine(ls));
    }

    /** Each leaf read from its own probes (or all from the single pair, for an older record); null when unloaded. */
    private static DrawbridgeRules.Leaf[] leaves(ServerLevel level, Spec b) {
        int n = b.closedProbes != null && b.openProbes != null ? Math.min(b.closedProbes.length, b.openProbes.length) : 1;
        DrawbridgeRules.Leaf[] out = new DrawbridgeRules.Leaf[n];
        for (int i = 0; i < n; i++) {
            BlockPos c = pos(n == 1 && b.closedProbes == null ? b.closedProbe : b.closedProbes[i]);
            BlockPos o = pos(n == 1 && b.openProbes == null ? b.openProbe : b.openProbes[i]);
            if (!level.isLoaded(c) || !level.isLoaded(o)) return null;
            out[i] = !level.getBlockState(c).isAir() ? DrawbridgeRules.Leaf.CLOSED
                    : !level.getBlockState(o).isAir() ? DrawbridgeRules.Leaf.OPEN : DrawbridgeRules.Leaf.MOVING;
        }
        return out;
    }

    /** Pulse the gearshifts; {@code mask} (per leaf, pulse order) picks some of them, null = all. */
    private static void pulse(ServerLevel level, Spec b, Live l, long now, boolean[] mask, String why) {
        for (int i = 0; i < b.pulse.length; i++)
            if (mask == null || (i < mask.length && mask[i])) level.setBlockAndUpdate(pos(b.pulse[i]), Blocks.REDSTONE_BLOCK.defaultBlockState());
        l.pulseOff = now + PULSE_TICKS;
        l.cooldownUntil = now + PULSE_COOLDOWN;
        LOG.info("[drawbridge] {}: pulse ({})", b.id, why);
    }

    /** Set every road gate open or shut. A gate is not shut on an entity standing in it. True when all are as asked. */
    private static boolean gates(ServerLevel level, Spec b, boolean open) {
        boolean all = true;
        if (b.gates == null) return true;
        for (int[] g : b.gates) {
            BlockPos p = pos(g);
            if (!level.isLoaded(p)) { all = false; continue; }
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof FenceGateBlock)) continue;
            if (s.getValue(FenceGateBlock.OPEN) == open) continue;
            if (!open && !level.getEntities((Entity) null, new AABB(p), e -> !ignored(e)).isEmpty()) { all = false; continue; }
            level.setBlockAndUpdate(p, s.setValue(FenceGateBlock.OPEN, open));
        }
        return all;
    }

    private static Boat firstVessel(ServerLevel level, Spec b) {
        // only a boat with someone aboard: an empty one is moored or adrift, and bobbing reads as motion
        List<Boat> v = level.getEntitiesOfClass(Boat.class, box(b.approach), e -> e.isAlive() && e.isVehicle());
        return v.isEmpty() ? null : v.get(0);
    }

    /**
     * A Sable sub-level (Create Aeronautics / Atmospherics ship) in the approach box that is moving or has something
     * aboard (an entity inside its world box), as a description; null if none or Sable is absent.
     */
    private static String firstShip(ServerLevel level, Spec b) {
        for (SableShips.Ship sh : SableShips.near(level, box(b.approach))) {
            AABB bx = new AABB(sh.box()[0], sh.box()[1], sh.box()[2], sh.box()[3], sh.box()[4], sh.box()[5]);
            boolean aboard = !level.getEntities((Entity) null, bx, e -> !ignored(e)).isEmpty();
            if (DrawbridgeRules.shipIsVessel(sh.speed(), aboard))
                return "sable ship " + sh.name() + " (" + String.format("%.1f", sh.speed()) + " b/s" + (aboard ? ", crewed" : "") + ")";
        }
        return null;
    }

    /** Any Sable sub-level, moving or parked, in {@code area}: an obstruction, the leaves must not close on it. */
    private static String shipsIn(ServerLevel level, AABB area) {
        List<SableShips.Ship> s = SableShips.near(level, area);
        return s.isEmpty() ? null : "sable ship " + s.get(0).name();
    }

    /** Entities that matter for the swing: everything but Create's own contraptions and glue, items and XP. */
    private static List<Entity> others(ServerLevel level, AABB box) {
        return level.getEntities((Entity) null, box, e -> !ignored(e));
    }

    private static boolean ignored(Entity e) {
        if (e instanceof ItemEntity || e instanceof ExperienceOrb || !e.isAlive()) return true;
        if (DrawbridgeRules.harmless(e.getType().getCategory().getName(), e instanceof FlyingAnimal, e instanceof Boat)) return true;
        return "create".equals(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getNamespace());
    }

    private static String typeId(Entity e) { return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(); }

    /** For chat: display names ("Tester", "Cow"), not registry ids. */
    private static String who(List<Entity> es) {
        List<String> out = new ArrayList<>();
        for (Entity e : es) out.add(e.getName().getString());
        return String.join(", ", out);
    }

    private static String names(List<Entity> es) {
        List<String> out = new ArrayList<>();
        for (Entity e : es) out.add(typeId(e) + "@" + e.blockPosition().toShortString());
        return String.join(", ", out);
    }

    private static BlockPos pos(int[] p) { return new BlockPos(p[0], p[1], p[2]); }

    private static AABB box(int[] a) {
        return new AABB(Math.min(a[0], a[3]), Math.min(a[1], a[4]), Math.min(a[2], a[5]),
                Math.max(a[0], a[3]) + 1, Math.max(a[1], a[4]) + 1, Math.max(a[2], a[5]) + 1);
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("countryroads").requires(s -> s.hasPermission(2))
                .then(Commands.literal("drawbridge")
                        .then(Commands.literal("reload").executes(c -> {
                            int n = reload(c.getSource().getServer());
                            c.getSource().sendSuccess(() -> Component.literal("drawbridge: " + n + " loaded"), true);
                            return n;
                        }))
                        .then(Commands.literal("status").executes(c -> {
                            for (Spec b : specs) {
                                ServerLevel lv = c.getSource().getServer().overworld();
                                Live l = live.get(b.id);
                                String line = b.id + ": " + state(lv, b) + (l != null && !l.note.isEmpty() ? " (" + l.note + ")" : "");
                                c.getSource().sendSuccess(() -> Component.literal(line), false);
                                LOG.info("[drawbridge] status {}", line);
                            }
                            return specs.size();
                        }))
                        // TEST HOOK (op): the real ServerLevel#tickPrecipitation (Ecliptic's freeze wrappers included) over
                        // a box, forced raining, `passes` times; reports ice in the box. Forced chunks get no random or
                        // precipitation ticks without a player near, so a winter freeze needs this to be tested headless.
                        .then(Commands.literal("precip")
                                .then(Commands.argument("x1", IntegerArgumentType.integer())
                                        .then(Commands.argument("z1", IntegerArgumentType.integer())
                                                .then(Commands.argument("x2", IntegerArgumentType.integer())
                                                        .then(Commands.argument("z2", IntegerArgumentType.integer())
                                                                .then(Commands.argument("passes", IntegerArgumentType.integer(1, 500))
                                                                        .executes(c -> precip(c.getSource(),
                                                                                IntegerArgumentType.getInteger(c, "x1"), IntegerArgumentType.getInteger(c, "z1"),
                                                                                IntegerArgumentType.getInteger(c, "x2"), IntegerArgumentType.getInteger(c, "z2"),
                                                                                IntegerArgumentType.getInteger(c, "passes")))))))))));
    }

    private static int precip(CommandSourceStack src, int x1, int z1, int x2, int z2, int passes) {
        ServerLevel level = src.getLevel();
        float rain = level.getRainLevel(1f);
        level.setRainLevel(1f);
        int sea = level.getSeaLevel();
        try {
            for (int i = 0; i < passes; i++)
                for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
                    for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++)
                        if (level.isLoaded(new BlockPos(x, sea, z))) level.tickPrecipitation(new BlockPos(x, sea, z));
        } finally {
            level.setRainLevel(rain);
        }
        int ice = 0, snow = 0;
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
            for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++)
                for (int y = sea - 2; y <= sea + 40; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    if (!level.isLoaded(p)) continue;
                    BlockState s = level.getBlockState(p);
                    if (s.is(Blocks.ICE)) ice++;
                    if (s.is(Blocks.SNOW)) snow++;
                }
        int fi = ice, fs = snow;
        src.sendSuccess(() -> Component.literal("drawbridge precip x" + passes + ": ice " + fi + ", snow layers " + fs), true);
        LOG.info("[drawbridge] precip x{} over {},{} .. {},{}: ice {}, snow layers {}", passes, x1, z1, x2, z2, fi, fs);
        return fi;
    }
}
