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
}
