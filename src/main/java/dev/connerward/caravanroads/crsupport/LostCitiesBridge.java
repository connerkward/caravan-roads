package dev.connerward.caravanroads.crsupport;

import net.minecraft.world.level.Level;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Soft dependency on Lost Cities' public API ({@code mcjty.lostcities.api.ILostCities / ILostChunkInfo.isCity}), through
 * reflection so this mod loads and runs without Lost Cities. Any failure means "not a city" (logged once).
 */
public final class LostCitiesBridge {
    private static volatile boolean init;
    private static MethodHandle getInfo;   // (Object imp, Level) -> ILostCityInformation
    private static MethodHandle getChunk;  // (Object info, int, int) -> ILostChunkInfo
    private static MethodHandle isCity;    // (Object chunkInfo) -> boolean
    private static MethodHandle dimInfo;   // (Object LostCityInformation) -> Object IDimensionInfo
    private static MethodHandle getProfile; // (Object IDimensionInfo) -> Object LostCityProfile
    private static MethodHandle newCoord;   // (ResourceKey, int, int) -> Object ChunkCoord
    private static MethodHandle isCityRaw;  // (Object ChunkCoord, Object IDimensionInfo, Object LostCityProfile) -> boolean
    private static Object imp;
    private static volatile boolean warned;

    private LostCitiesBridge() {
    }

    private static synchronized void init() {
        if (init) return;
        try {
            Class<?> lc = Class.forName("mcjty.lostcities.LostCities");
            imp = lc.getField("lostCitiesImp").get(null);
            Class<?> api = Class.forName("mcjty.lostcities.api.ILostCities");
            Class<?> info = Class.forName("mcjty.lostcities.api.ILostCityInformation");
            Class<?> chunk = Class.forName("mcjty.lostcities.api.ILostChunkInfo");
            MethodHandles.Lookup l = MethodHandles.publicLookup();
            getInfo = l.findVirtual(api, "getLostInfo", MethodType.methodType(info, Level.class)).asType(MethodType.methodType(Object.class, Object.class, Level.class));
            getChunk = l.findVirtual(info, "getChunkInfo", MethodType.methodType(chunk, int.class, int.class)).asType(MethodType.methodType(Object.class, Object.class, int.class, int.class));
            isCity = l.findVirtual(chunk, "isCity", MethodType.methodType(boolean.class)).asType(MethodType.methodType(boolean.class, Object.class));
        } catch (Throwable t) {
            imp = null;
        }
        if (imp != null) {
            try {   // optional, cheap city test without Lost Cities' structure avoidance; any failure leaves isCityRaw on isCity
                MethodHandles.Lookup l = MethodHandles.publicLookup();
                Class<?> info = Class.forName("mcjty.lostcities.LostCitiesImp$LostCityInformation");
                Class<?> dim = Class.forName("mcjty.lostcities.worldgen.IDimensionInfo");
                Class<?> prof = Class.forName("mcjty.lostcities.config.LostCityProfile");
                Class<?> coord = Class.forName("mcjty.lostcities.varia.ChunkCoord");
                Class<?> bi = Class.forName("mcjty.lostcities.worldgen.lost.BuildingInfo");
                dimInfo = l.findVirtual(info, "dimensionInfo", MethodType.methodType(dim)).asType(MethodType.methodType(Object.class, Object.class));
                getProfile = l.findVirtual(dim, "getProfile", MethodType.methodType(prof)).asType(MethodType.methodType(Object.class, Object.class));
                newCoord = l.findConstructor(coord, MethodType.methodType(void.class, net.minecraft.resources.ResourceKey.class, int.class, int.class))
                        .asType(MethodType.methodType(Object.class, net.minecraft.resources.ResourceKey.class, int.class, int.class));
                isCityRaw = l.findStatic(bi, "isCityRaw", MethodType.methodType(boolean.class, coord, dim, prof))
                        .asType(MethodType.methodType(boolean.class, Object.class, Object.class, Object.class));
            } catch (Throwable t) {
                dimInfo = null;
                dev.connerward.caravanroads.CaravanRoads.LOG.warn("Lost Cities raw city test unavailable, route-around uses the slow isCity: {}", t.toString());
            }
        }
        init = true;
    }

    public static boolean present() {
        init();
        return imp != null;
    }

    /** Whether Lost Cities generates chunk (cx, cz) of {@code level} as a city chunk; false if Lost Cities is absent or errors. */
    public static boolean isCity(Level level, int cx, int cz) {
        init();
        if (imp == null) return false;
        try {
            Object info = (Object) getInfo.invokeExact(imp, level);
            if (info == null) return false;
            Object ci = (Object) getChunk.invokeExact(info, cx, cz);
            return ci != null && (boolean) isCity.invokeExact(ci);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                dev.connerward.caravanroads.CaravanRoads.LOG.warn("Lost Cities city lookup failed, treating chunks as non-city: {}", t.toString());
            }
            return false;
        }
    }

    /**
     * Cheap, conservative city test for routing: Lost Cities' own city-factor test without its structure-avoidance pass
     * ({@code BuildingInfo.isCityRaw}); true for every real city chunk and for chunks a nearby structure turned back into
     * countryside. {@link #isCity} runs that avoidance, which generates the structures around the chunk, far too costly to ask of
     * every cell a router explores. Falls back to {@link #isCity} when the raw test cannot be reached.
     */
    public static boolean isCityRaw(Level level, int cx, int cz) {
        init();
        if (imp == null) return false;
        if (dimInfo == null) return isCity(level, cx, cz);
        try {
            Object info = (Object) getInfo.invokeExact(imp, level);
            if (info == null) return false;
            Object dim = (Object) dimInfo.invokeExact(info);
            Object prof = (Object) getProfile.invokeExact(dim);
            Object coord = (Object) newCoord.invokeExact(level.dimension(), cx, cz);
            return (boolean) isCityRaw.invokeExact(coord, dim, prof);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                dev.connerward.caravanroads.CaravanRoads.LOG.warn("Lost Cities raw city lookup failed, treating chunks as non-city: {}", t.toString());
            }
            return false;
        }
    }
}
