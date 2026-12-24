package dev.connerward.caravanroads.crsupport;

import net.minecraft.world.level.levelgen.structure.StructurePiece;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** The pieces of the real {@code Structure.generate} start of a village, handed from {@code VillageOracle.footprint} (outside FastHeights) to the footprint build (inside it), once. Conner Ward via Sonnet 5.5 2026 */
public final class RealPieces {
    private RealPieces() {}
    private static final ConcurrentHashMap<Long, List<StructurePiece>> MAP = new ConcurrentHashMap<>();

    public static void put(long chunk, List<StructurePiece> pieces) { MAP.put(chunk, pieces); }

    public static List<StructurePiece> take(long chunk) { return MAP.remove(chunk); }
}
