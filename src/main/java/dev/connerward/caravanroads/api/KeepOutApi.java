package dev.connerward.caravanroads.api;

import dev.connerward.caravanroads.crsupport.KeepOut;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Port keep-out boxes from other mods ({@code CaravanConfig.portKeepOutRadius}). Country Roads paints no road column within
 * the radius of a registered box (horizontal), for chunks generated after the call, and docks roads on street columns
 * outside it. Overworld boxes only. Not persisted: register again from your own saved data on server start; the list is
 * cleared when the server stops. Thread-safe. ports-mod registers its planned ports (when it queues one) and placed ports.
 */
public final class KeepOutApi {
    private KeepOutApi() {}

    public static void add(BoundingBox b) {
        KeepOut.register(new int[]{b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()});
    }

    public static void add(int minX, int minZ, int maxX, int maxZ) {
        KeepOut.register(new int[]{minX, 0, minZ, maxX, 0, maxZ});
    }
}
