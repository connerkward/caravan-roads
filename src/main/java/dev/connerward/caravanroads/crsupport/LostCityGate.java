package dev.connerward.caravanroads.crsupport;

import io.github.profetgit.countryroads.world.TerrainSampler;
import net.minecraft.server.level.ServerLevel;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/** Glue for {@link CityRoute}: finds the ServerLevel of a Country Roads TerrainSampler and caches the city lookup per chunk. */
public final class LostCityGate {
    private LostCityGate() {
    }

    private static final Map<ServerLevel, Map<Long, Boolean>> CACHE = new WeakHashMap<>();
    private static volatile Field levelField;
    private static volatile boolean fieldTried;

    public static ServerLevel level(TerrainSampler t) {
        if (!fieldTried) {
            synchronized (LostCityGate.class) {
                if (!fieldTried) {
                    try {
                        Field f = TerrainSampler.class.getDeclaredField("level");
                        f.setAccessible(true);
                        levelField = f;
                    } catch (Throwable ignored) {
                        levelField = null;
                    }
                    fieldTried = true;
                }
            }
        }
        try {
            return levelField != null && levelField.get(t) instanceof ServerLevel sl ? sl : null;
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * Route-around city lookup for {@code level}, cached per chunk: the cheap raw test first, then the real one only for chunks the
     * raw test calls a city (the real one runs Lost Cities' structure avoidance, too costly to ask of every chunk a router explores).
     */
    public static CityGuard.Cities cities(ServerLevel level) {
        Map<Long, Boolean> m;
        synchronized (CACHE) {
            m = CACHE.computeIfAbsent(level, l -> new ConcurrentHashMap<>());
        }
        // not computeIfAbsent: the lookup is slow (Lost Cities runs structure avoidance) and must not hold the map's bin lock
        return (cx, cz) -> {
            long k = (long) cx << 32 ^ (long) cz & 0xFFFFFFFFL;
            Boolean b = m.get(k);
            if (b == null) {
                b = LostCitiesBridge.isCityRaw(level, cx, cz) && LostCitiesBridge.isCity(level, cx, cz);
                m.put(k, b);
            }
            return b;
        };
    }

    /** True while the planner thread is planning an edge whose straight-line band holds a city; the router vetoes city chunks only then. */
    public static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> false);
}
