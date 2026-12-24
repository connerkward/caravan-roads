package dev.connerward.caravanroads.crsupport;

import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The structure starts that really exist near a chunk, read at paint time from the generation region's {@link StructureManager} for the
 * chunk and its 8 neighbours (every structure type, jigsaw or custom pieces: Country Roads' village oracle only classifies jigsaw pieces,
 * and predicts the rest). Their non-street piece boxes are what {@code spareAllStructures} keeps road off, +1 block horizontally, over the
 * box's height window (minY - 4 .. maxY + 3). A street piece (jigsaw streets pool or terminator, a port town / canal-towns street) is not a box.
 */
public final class RealStarts {
    private RealStarts() {}

    /** One chunk's boxes {minX, minY, minZ, maxX, maxY, maxZ}, remembered for the painter of the same chunk on the same thread. */
    public record ForChunk(int cx, int cz, List<int[]> boxes) {}

    private static final ThreadLocal<ForChunk> CURRENT = new ThreadLocal<>();

    public static void set(ForChunk f) { CURRENT.set(f); }

    public static ForChunk of(int cx, int cz) {
        ForChunk f = CURRENT.get();
        return f != null && f.cx() == cx && f.cz() == cz ? f : null;
    }

    public static List<int[]> collect(StructureManager sm, ChunkPos cp) {
        Map<StructureStart, Boolean> seen = new IdentityHashMap<>();
        List<int[]> out = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                List<StructureStart> starts;
                try {
                    starts = sm.startsForStructure(new ChunkPos(cp.x + dx, cp.z + dz), s -> true);
                } catch (RuntimeException e) {
                    continue;   // a neighbour outside the generation region
                }
                for (StructureStart st : starts) {
                    if (seen.put(st, Boolean.TRUE) != null || !st.isValid()) continue;
                    boolean whole = structured(sm.registryAccess(), st);
                    for (StructurePiece p : st.getPieces()) {
                        if (whole ? isGate(p) : isStreet(p)) continue;
                        var b = p.getBoundingBox();
                        if (b.maxX() < (cp.x << 4) - 2 || b.minX() > (cp.x << 4) + 17 || b.maxZ() < (cp.z << 4) - 2 || b.minZ() > (cp.z << 4) + 17) continue;
                        out.add(new int[]{b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()});
                    }
                }
            }
        }
        return out;
    }

    /**
     * Retrofit (already generated chunk, another thread): the same boxes from the chunks that are loaded right now. A chunk's structure references
     * name the start chunks; a start whose chunk is not loaded is missed (best effort; the oracle boxes still apply). Never loads or generates.
     */
    public static List<int[]> collectLoaded(net.minecraft.server.level.ServerLevel level, ChunkPos cp) {
        Map<StructureStart, Boolean> seen = new IdentityHashMap<>();
        java.util.Set<Long> startChunks = new java.util.HashSet<>();
        var src = level.getChunkSource();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                var c = src.getChunkNow(cp.x + dx, cp.z + dz);
                if (c == null) continue;
                startChunks.add(ChunkPos.asLong(cp.x + dx, cp.z + dz));
                for (var refs : c.getAllReferences().values()) startChunks.addAll(refs);
            }
        }
        List<int[]> out = new ArrayList<>();
        for (long k : startChunks) {
            var c = src.getChunkNow(ChunkPos.getX(k), ChunkPos.getZ(k));
            if (c == null) continue;
            for (StructureStart st : c.getAllStarts().values()) {
                if (seen.put(st, Boolean.TRUE) != null || !st.isValid()) continue;
                boolean whole = structured(level.registryAccess(), st);
                for (StructurePiece p : st.getPieces()) {
                    if (whole ? isGate(p) : isStreet(p)) continue;
                    var b = p.getBoundingBox();
                    if (b.maxX() < (cp.x << 4) - 2 || b.minX() > (cp.x << 4) + 17 || b.maxZ() < (cp.z << 4) - 2 || b.minZ() > (cp.z << 4) + 17) continue;
                    out.add(new int[]{b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()});
                }
            }
        }
        return out;
    }

    /** MM-D622: is this start a structured town (all its pieces but the gates are spared, the street pieces too)? */
    public static boolean structured(net.minecraft.core.RegistryAccess access, StructureStart st) {
        var cfg = dev.connerward.caravanroads.CaravanConfig.get();
        if (!cfg.structuredTownsEndAtEdge) return false;
        try {
            var key = access.registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE).getKey(st.getStructure());
            return key != null && StructuredTowns.matches(key.toString(), cfg.structuredTownIds);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static boolean isGate(StructurePiece p) {
        return p instanceof PoolElementStructurePiece pe && StructuredTowns.isGate(pe.getElement().toString());
    }

    public static boolean isStreet(StructurePiece p) {
        if (p instanceof PoolElementStructurePiece pe) {
            String el = pe.getElement().toString();
            return io.github.profetgit.countryroads.world.VillageOracle.isStreet(pe, el) || el.contains("/terminators/");
        }
        return TownRoads.isTownStreet(p);
    }
}
