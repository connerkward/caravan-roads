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
 * Soft link to canal-towns' structure-start veto ({@code io.github.connerkward.canaltowns.StartVeto.check}, MM-D511 Q207),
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
                    try {
                        Class<?> c = Class.forName("io.github.connerkward.canaltowns.StartVeto", true, CanalVeto.class.getClassLoader());
                        handle = MethodHandles.publicLookup().findStatic(c, "check", MethodType.methodType(String.class, RegistryAccess.class,
                                ChunkGenerator.class, BiomeSource.class, RandomState.class, long.class, ChunkPos.class, Structure.class,
                                Supplier.class, LevelHeightAccessor.class));
                    } catch (ReflectiveOperationException | LinkageError e) {
                        handle = null;   // canal-towns absent or older than the StartVeto.check API
                    }
                    resolved = true;
                }
            }
        }
        return handle;
    }

    public static boolean available() { return handle() != null; }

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
