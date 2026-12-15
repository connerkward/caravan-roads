package dev.connerward.caravanroads.bridges;

import java.util.Set;

/**
 * Pure decisions of the drawbridge operator ({@link Drawbridges}), kept free of game classes so they can be unit tested.
 * Found in the in-game check of 2026-12-06 (docs/experiments/2026-12-05-bridge-designs.md, "In-game check with a real
 * client").
 */
final class DrawbridgeRules {

    private DrawbridgeRules() {}

    /**
     * Mob categories ({@code MobCategory#getName}) whose members never hold the bridge: fish, squid, dolphins, axolotls
     * swim below the leaves (a leaf never goes below the deck), bats are ambient. A school of cod in the channel would
     * otherwise keep the bridge open for good.
     */
    static final Set<String> HARMLESS_CATEGORIES =
            Set.of("ambient", "water_ambient", "water_creature", "underground_water_creature", "axolotls");

    /**
     * True when an entity must not hold a gate open, keep the bridge from opening or keep it from closing. Small flyers
     * ({@code FlyingAnimal}: butterflies, bees, parrots, allays) count as harmless too: in the check a Naturalist
     * butterfly hovering in the swing space delayed the closing, and one that kept hovering would have held it open.
     * A leaf closing on one pushes it aside, as Create does with any entity. Boats are never harmless.
     */
    static boolean harmless(String category, boolean flyingAnimal, boolean boat) {
        if (boat) return false;
        return flyingAnimal || HARMLESS_CATEGORIES.contains(category);
    }

    /**
     * A pulse ends (its redstone blocks are removed) only once every pulse block could be cleared. If a pulse block's
     * chunk was unloaded when the pulse was due to end, the block stays, and with the old code the pulse was dropped
     * anyway: the redstone block then stood for good, the gearshift never saw a new rising edge, and the bridge never
     * moved again.
     */
    static boolean pulseFinished(long now, long pulseOff, boolean allCleared) {
        return pulseOff >= 0 && now >= pulseOff && allCleared;
    }

    /**
     * A redstone block found at a pulse position while no pulse of ours is running is left over (a restart or crash
     * inside the 10-tick pulse loses the in-memory timer) and must be removed before the next pulse, or that pulse is no
     * rising edge.
     */
    static boolean strayPulse(boolean pulsing, boolean redstoneThere) {
        return !pulsing && redstoneThere;
    }

    enum Leaf { CLOSED, OPEN, MOVING }

    /**
     * The bridge's state from its leaves: all down = CLOSED, all up = OPEN, any swinging = MOVING, else SPLIT (one up,
     * one down). Seen in the check: a redstone signal next to one gearshift only (a stray block, or a player's lever)
     * turned one leaf; the old single probe read the other leaf, so every later pulse kept the leaves apart.
     */
    static String combine(Leaf[] leaves) {
        boolean closed = false, open = false;
        for (Leaf x : leaves) {
            if (x == Leaf.MOVING) return "MOVING";
            if (x == Leaf.CLOSED) closed = true; else open = true;
        }
        return closed && open ? "SPLIT" : open ? "OPEN" : "CLOSED";
    }

    /** For a SPLIT bridge: the leaves to pulse so all end the same way, up if a vessel wants it open, else down. */
    static boolean[] toPulse(Leaf[] leaves, boolean wantOpen) {
        boolean[] out = new boolean[leaves.length];
        for (int i = 0; i < leaves.length; i++) out[i] = leaves[i] == (wantOpen ? Leaf.CLOSED : Leaf.OPEN);
        return out;
    }

    /**
     * Bridge-keeper levers (Conner, 2026-12-06: "how does one activate the drawbridge? shouldnt there be some kind of
     * lever"). A lever ON holds the bridge open; OFF hands it back to the boats. The levers are kept in step (the
     * controller sets the others to match), so each one always shows what the bridge was told. Returns the new value of
     * the first lever that differs from what was last seen, or null when nobody pulled one.
     */
    static Boolean leverPulled(boolean[] lastSeen, boolean[] now) {
        if (lastSeen == null || now == null || lastSeen.length != now.length) return null;
        for (int i = 0; i < now.length; i++) if (now[i] != lastSeen[i]) return now[i];
        return null;
    }

    /** Should the bridge be open: held by a lever, or a vessel seen within the close delay. */
    static boolean wantOpen(boolean leverHold, long now, long lastVessel, int closeDelay) {
        return leverHold || now - lastVessel <= closeDelay;
    }

    /** Sable ships slower than this (blocks per second, linear velocity) are "parked": floating bodies jitter. */
    static final double SHIP_MOVING_SPEED = 0.5;

    /** Axis-aligned boxes {minX,minY,minZ,maxX,maxY,maxZ} that overlap by more than a touching face. */
    static boolean boxesIntersect(double[] a, double[] b) {
        for (int i = 0; i < 3; i++) if (a[i] >= b[i + 3] || b[i] >= a[i + 3]) return false;
        return true;
    }

    /**
     * A Sable sub-level (physics ship) in the approach box opens the bridge when it is moving, or when something
     * (a player, a mob) is aboard; a parked empty one does not, same as an empty boat.
     */
    static boolean shipIsVessel(double speed, boolean aboard) {
        return aboard || speed > SHIP_MOVING_SPEED;
    }
}
