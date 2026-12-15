package dev.connerward.caravanroads.bridges;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * Soft dependency on Sable (physics "sub-levels": Create Aeronautics / Create Atmospherics ships). Everything goes
 * through reflection / MethodHandles, so caravan-roads loads and runs without Sable.
 *
 * <p>API (decompiled from sable-neoforge-1.21.1-2.0.6, 2026-12-09): {@code SubLevelContainer.getContainer(ServerLevel)}
 * -> {@code ServerSubLevelContainer#getAllSubLevels()} -> {@code ServerSubLevel}; {@code SubLevel#boundingBox()} is the
 * body's WORLD-space AABB ({@code BoundingBox3dc} min/max X/Y/Z); {@code ServerSubLevel#latestLinearVelocity}
 * is a public {@code org.joml.Vector3d} (Sable's physics velocity, blocks per second).
 */
final class SableShips {

    private static final Logger LOG = LoggerFactory.getLogger("caravanroads/drawbridge");

    /** A sub-level seen this tick: world-space box, linear speed, name. */
    record Ship(String name, double[] box, double speed) {}

    private static boolean tried, broken;
    private static MethodHandle getContainer, getAll, bbox, minX, minY, minZ, maxX, maxY, maxZ, name;
    private static Field velocity;

    private SableShips() {}

    /** Sub-levels of this level whose world box touches {@code area}; empty when Sable is absent or unusable. */
    static List<Ship> near(ServerLevel level, AABB area) {
        List<Ship> out = new ArrayList<>();
        if (broken) return out;
        try {
            if (!tried) { tried = true; init(); }
            Object container = getContainer.invoke(level);
            if (container == null) return out;
            for (Object sl : (Iterable<?>) getAll.invoke(container)) {
                Object bb = bbox.invoke(sl);
                if (bb == null) continue;
                double[] box = {(double) minX.invoke(bb), (double) minY.invoke(bb), (double) minZ.invoke(bb),
                        (double) maxX.invoke(bb), (double) maxY.invoke(bb), (double) maxZ.invoke(bb)};
                if (!DrawbridgeRules.boxesIntersect(box, new double[]{area.minX, area.minY, area.minZ, area.maxX, area.maxY, area.maxZ})) continue;
                org.joml.Vector3d v = (org.joml.Vector3d) velocity.get(sl);
                String n = (String) name.invoke(sl);
                out.add(new Ship(n == null || n.isEmpty() ? "sub-level" : n, box, v == null ? 0 : v.length()));
            }
        } catch (ClassNotFoundException | NoClassDefFoundError e) {
            broken = true;   // Sable absent: the normal case without it
        } catch (Throwable e) {
            broken = true;
            LOG.warn("[drawbridge] Sable API not usable ({}); sub-level ships will not open or hold bridges", e.toString());
        }
        return out;
    }

    private static void init() throws Throwable {
        Class<?> c = Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer");
        Class<?> sc = Class.forName("dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer");
        Class<?> sl = Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
        Class<?> ssl = Class.forName("dev.ryanhcode.sable.sublevel.ServerSubLevel");
        Class<?> bb = Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3dc");
        MethodHandles.Lookup lk = MethodHandles.publicLookup();
        getContainer = lk.findStatic(c, "getContainer", MethodType.methodType(sc, ServerLevel.class));
        getAll = lk.findVirtual(sc, "getAllSubLevels", MethodType.methodType(List.class)).asType(MethodType.methodType(Iterable.class, Object.class));
        bbox = lk.findVirtual(sl, "boundingBox", MethodType.methodType(bb)).asType(MethodType.methodType(Object.class, Object.class));
        minX = dbl(lk, bb, "minX"); minY = dbl(lk, bb, "minY"); minZ = dbl(lk, bb, "minZ");
        maxX = dbl(lk, bb, "maxX"); maxY = dbl(lk, bb, "maxY"); maxZ = dbl(lk, bb, "maxZ");
        name = lk.findVirtual(sl, "getName", MethodType.methodType(String.class)).asType(MethodType.methodType(String.class, Object.class));
        velocity = ssl.getField("latestLinearVelocity");
        getAll = getAll.asType(MethodType.methodType(Iterable.class, Object.class));
    }

    private static MethodHandle dbl(MethodHandles.Lookup lk, Class<?> bb, String n) throws Throwable {
        return lk.findVirtual(bb, n, MethodType.methodType(double.class)).asType(MethodType.methodType(double.class, Object.class));
    }
}
