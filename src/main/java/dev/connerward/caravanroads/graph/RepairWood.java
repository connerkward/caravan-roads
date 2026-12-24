package dev.connerward.caravanroads.graph;

import java.util.List;
import java.util.function.BiFunction;

/**
 * The wood of a mended road gap over water, taken from the land around it (MM-518): the same rule as Tradewind Lib's {@code LocalWood},
 * which mends broken bridges. Kept here as well because Caravan Roads runs without Tradewind Lib; change both together.
 * Plain Java; {@link TraversalChecker} reads the biomes and holds the blocks.
 */
enum RepairWood {
    OAK, ACACIA, DARK_OAK, JUNGLE, SPRUCE;

    private static final int REACH = 24;
    private static final float COLD = 0.35f;

    /** What the rule reads of a biome: its id path, whether tags call it water or shore, jungle, savanna, and its base temperature. */
    record Land(String path, boolean water, boolean jungle, boolean savanna, float temperature) {}

    /** One wood for a whole mend: the most common one on a ring round the middle of its deck. Oak when no land is in reach. */
    static RepairWood forEdits(List<RoadRepair.Edit> edits, BiFunction<Integer, Integer, Land> land) {
        List<RoadRepair.Edit> deck = edits.stream().filter(e -> e.op() == RoadRepair.Op.DECK || e.op() == RoadRepair.Op.PIER).toList();
        if (deck.isEmpty()) return OAK;   // nothing wooden to write
        var x = deck.stream().mapToInt(RoadRepair.Edit::x).summaryStatistics();
        var z = deck.stream().mapToInt(RoadRepair.Edit::z).summaryStatistics();
        return around(land, (x.getMin() + x.getMax()) / 2, (z.getMin() + z.getMax()) / 2);
    }

    static RepairWood around(BiFunction<Integer, Integer, Land> land, int x, int z) {
        int[] votes = new int[values().length];
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8;
            RepairWood w = of(land.apply(x + (int) Math.round(Math.cos(a) * REACH), z + (int) Math.round(Math.sin(a) * REACH)));
            if (w != null) votes[w.ordinal()]++;
        }
        RepairWood best = OAK;
        for (RepairWood w : values()) if (votes[w.ordinal()] > votes[best.ordinal()]) best = w;
        return best;
    }

    /** The wood of one biome; null for water and shore, which say nothing about the land. */
    static RepairWood of(Land l) {
        String n = l.path();
        if (l.water() || n.contains("river") || n.contains("ocean") || n.contains("beach") || n.contains("shore")) return null;
        if (l.jungle() || n.contains("jungle")) return JUNGLE;
        if (l.savanna() || n.contains("savanna")) return ACACIA;
        if (n.contains("dark_forest") || n.contains("swamp")) return DARK_OAK;
        if (n.contains("badlands") || n.contains("desert")) return OAK;
        if (n.contains("stony") || n.contains("peaks") || n.contains("ice_spikes")) return SPRUCE;
        return l.temperature() < COLD ? SPRUCE : OAK;
    }
}
