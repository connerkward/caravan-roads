package dev.connerward.caravanroads.crsupport;

import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.function.Supplier;

/**
 * Soft link to the structure-start veto ({@code io.github.connerkward.tradewindlib.StartVeto.check}, formerly canal-towns', MM-D511 Q207),
 * resolved by reflection so caravan-roads loads without canal-towns (then nothing is vetoed). Thread-safe; the handle is
 * resolved once.
 */
public final class CanalVeto {
    private CanalVeto() {}

    private static volatile MethodHandle handle;
    private static volatile boolean resolved;

    private static MethodHandle handle() {
        if (!resolved) {
            synchronized (CanalVeto.class) {
                if (!resolved) {
                    // Tradewind Lib owns StartVeto since canal-towns 0.4.0; canal-towns before that carried it itself
                    for (String cn : new String[]{"io.github.connerkward.tradewindlib.StartVeto", "io.github.connerkward.canaltowns.StartVeto"}) {
                        try {
                            Class<?> c = Class.forName(cn, true, CanalVeto.class.getClassLoader());
                            handle = MethodHandles.publicLookup().findStatic(c, "check", MethodType.methodType(String.class, RegistryAccess.class,
                                    ChunkGenerator.class, BiomeSource.class, RandomState.class, long.class, ChunkPos.class, Structure.class,
                                    Supplier.class, LevelHeightAccessor.class));
                            break;
                        } catch (ReflectiveOperationException | LinkageError e) {
                            handle = null;   // not this one; none present = no veto
                        }
                    }
                    resolved = true;
                }
            }
        }
        return handle;
    }

    public static boolean available() { return handle() != null; }

    private static final java.util.concurrent.ConcurrentHashMap<Class<?>, Boolean> REAL_VETOES = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * True when real generation runs canal-towns' veto for this structure. The veto is a mixin on {@code Structure.generate}, so a
     * structure class that overrides {@code generate} (canal towns, windmill hills) never reaches it in real generation and always
     * generates; the oracle must not veto those either, or every such town vanishes from the road plan although it exists in the world
     * (run 3: the canal town at chunk -19,12 was vetoed by the oracle and generated for real, and 0 edges were planned).
     */
    public static boolean realGenerationVetoes(Structure s) {
        return REAL_VETOES.computeIfAbsent(s.getClass(), c -> !overridesGenerate(c, Structure.class));
    }

    /** True when {@code c} or a superclass below {@code base} declares a method named {@code generate}. */
    public static boolean overridesGenerate(Class<?> c, Class<?> base) {
        for (Class<?> k = c; k != null && k != base && k != Object.class; k = k.getSuperclass()) {
            for (var m : k.getDeclaredMethods()) if (m.getName().equals("generate") && !m.isSynthetic() && !m.isBridge()) return true;
        }
        return false;
    }

    /** The reason canal-towns would veto this start, or null (keep it, or canal-towns absent / failing). */
    public static String check(RegistryAccess access, ChunkGenerator gen, BiomeSource biomes, RandomState rs, long seed, ChunkPos cp,
                               Structure self, Supplier<BoundingBox> bb, LevelHeightAccessor lha) {
        MethodHandle h = handle();
        if (h == null) return null;
        try {
            return (String) h.invoke(access, gen, biomes, rs, seed, cp, self, bb, lha);
        } catch (RuntimeException | LinkageError e) {
            return null;
        } catch (Throwable t) {
            return null;
        }
    }
}
