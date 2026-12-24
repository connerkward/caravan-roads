package dev.connerward.caravanroads.graph;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

class RepairWoodTest {
    private static RepairWood.Land land(String path, double temperature) { return new RepairWood.Land(path, false, false, false, (float) temperature); }

    /** the same cases as Tradewind Lib's LocalWoodTest (vanilla ids and temperatures), so a mended road matches a mended bridge */
    @Test void eachBiomeGetsItsWood() {
        Map<RepairWood, Map<String, Double>> want = Map.of(
                RepairWood.OAK, Map.of("plains", 0.8, "birch_forest", 0.6, "cherry_grove", 0.5, "meadow", 0.5, "wooded_badlands", 2.0, "desert", 2.0, "badlands", 2.0),
                RepairWood.SPRUCE, Map.of("taiga", 0.25, "old_growth_pine_taiga", 0.3, "windswept_forest", 0.2, "snowy_plains", 0.0, "grove", -0.2, "stony_peaks", 1.0, "ice_spikes", 0.0),
                RepairWood.JUNGLE, Map.of("jungle", 0.95, "sparse_jungle", 0.95, "bamboo_jungle", 0.95),
                RepairWood.ACACIA, Map.of("savanna", 2.0, "savanna_plateau", 2.0, "windswept_savanna", 2.0),
                RepairWood.DARK_OAK, Map.of("dark_forest", 0.7, "swamp", 0.8, "mangrove_swamp", 0.8));
        want.forEach((w, m) -> m.forEach((path, t) -> assertEquals(w, RepairWood.of(land(path, t)), path)));
    }

    @Test void modBiomesAreReadByTheirTags() {
        assertEquals(RepairWood.JUNGLE, RepairWood.of(new RepairWood.Land("tropical_rise", false, true, false, 0.9f)));
        assertEquals(RepairWood.ACACIA, RepairWood.of(new RepairWood.Land("dry_steppe", false, false, true, 1.5f)));
        assertNull(RepairWood.of(new RepairWood.Land("warm_shallows", true, false, false, 0.5f)));
    }

    @Test void aMendOverARiverFollowsItsBanks() {
        var edits = List.of(new RoadRepair.Edit(96, 63, 0, RoadRepair.Op.DECK), new RoadRepair.Edit(104, 63, 0, RoadRepair.Op.DECK), new RoadRepair.Edit(500, 63, 0, RoadRepair.Op.ROAD));
        for (var e : Map.of("taiga", RepairWood.SPRUCE, "jungle", RepairWood.JUNGLE, "savanna", RepairWood.ACACIA).entrySet())
            assertEquals(e.getValue(), RepairWood.forEdits(edits, (x, z) -> land(Math.abs(x - 100) <= 10 ? "river" : e.getKey(), 0.25)));
        assertEquals(RepairWood.OAK, RepairWood.around((x, z) -> land("ocean", 0.5), 0, 0), "no land in reach");
    }
}
