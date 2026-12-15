package dev.connerward.caravanroads.crsupport;

import dev.connerward.caravanroads.CaravanConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Keeps players who sit inside Sable's sub-level storage ("plot" grid) out of Country Roads' scan centres
 * ({@code CaravanConfig.sablePlotSkip}). Sable is optional: its {@code SubLevelContainer} is looked up by reflection, and
 * without it a coordinate bound ({@code farPlayerLimit}) decides.
 */
public final class SablePlotSkip {
    private static final Logger LOG = LoggerFactory.getLogger("countryroads/caravan");
    /** Player-ticks left out of the scan since boot (read by tests via the log line). */
    public static final AtomicLong SKIPPED = new AtomicLong();
    private static final Map<UUID, Boolean> IN_PLOT = new ConcurrentHashMap<>();
    private static MethodHandle getContainer, inBounds;
    private static boolean sableTried, sableBroken;

    private SablePlotSkip() {}

    public static List<ServerPlayer> filter(ServerLevel level, List<ServerPlayer> players) {
        CaravanConfig cfg = CaravanConfig.get();
        if (!cfg.sablePlotSkip || players.isEmpty()) return players;
        List<ServerPlayer> out = null;
        for (int i = 0; i < players.size(); i++) {
            ServerPlayer p = players.get(i);
            boolean skip = inPlot(level, p.getX(), p.getY(), p.getZ(), cfg.farPlayerLimit);
            Boolean was = IN_PLOT.put(p.getUUID(), skip);
            if (was == null ? skip : was != skip) {
                LOG.info("[caravan] planner skip {}: {} at {}, {}, {} ({})", skip ? "ON" : "off", p.getScoreboardName(),
                        (long) p.getX(), (long) p.getY(), (long) p.getZ(),
                        skip ? "inside Sable's sub-level storage; Country Roads / modded-town planning ignores this position"
                             : "back in the world");
            }
            if (skip) {
                SKIPPED.incrementAndGet();
                if (out == null) out = new ArrayList<>(players.subList(0, i));
            } else if (out != null) {
                out.add(p);
            }
        }
        return out == null ? players : out;
    }

    /** Region-level skip (512-block Country Roads regions): true when the flag is on and the region's centre is in the plot. */
    public static boolean regionInPlot(ServerLevel level, int rx, int rz) {
        CaravanConfig cfg = CaravanConfig.get();
        if (!cfg.sablePlotSkip) return false;
        int x = (rx << 9) + 256, z = (rz << 9) + 256;
        if (!inPlot(level, x, 64, z, cfg.farPlayerLimit)) return false;
        long n = SKIPPED_REGIONS.incrementAndGet();
        if (n <= 3 || Long.bitCount(n) == 1)
            LOG.info("[caravan] planner skip: region {}, {} (block {}, {}) is in Sable's sub-level storage: no roads planned there ({} so far)",
                    rx, rz, x, z, n);
        return true;
    }

    public static final AtomicLong SKIPPED_REGIONS = new AtomicLong();

    static boolean inPlot(ServerLevel level, double x, double y, double z, int limit) {
        Boolean sable = sableInBounds(level, BlockPos.containing(x, y, z));
        if (sable != null && sable) return true;
        return Math.abs(x) >= limit || Math.abs(z) >= limit;
    }

    /** Sable's own answer, or null when Sable is absent or its API changed. */
    private static Boolean sableInBounds(ServerLevel level, BlockPos pos) {
        if (sableBroken) return null;
        try {
            if (!sableTried) {
                sableTried = true;
                // MethodHandles resolve exactly one overload. Class.getMethod loads every overload's parameter types,
                // incl. getContainer(ClientLevel), which a dedicated server refuses to load (seen in the 2.5.5 probe).
                Class<?> c = Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer");
                Class<?> sc = Class.forName("dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer");
                MethodHandles.Lookup lk = MethodHandles.publicLookup();
                getContainer = lk.findStatic(c, "getContainer", MethodType.methodType(sc, ServerLevel.class));
                inBounds = lk.findVirtual(c, "inBounds", MethodType.methodType(boolean.class, BlockPos.class));
            }
            if (getContainer == null) return null;
            Object container = getContainer.invoke(level);
            return container == null ? null : (Boolean) (boolean) inBounds.invoke(container, pos);
        } catch (ClassNotFoundException e) {
            sableBroken = true; return null;
        } catch (Throwable e) {
            sableBroken = true;
            LOG.warn("[caravan] planner skip: Sable API not usable ({}); using the |x|,|z| >= farPlayerLimit bound", e.toString());
            return null;
        }
    }
}
