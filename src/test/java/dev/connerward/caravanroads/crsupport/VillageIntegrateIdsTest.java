package dev.connerward.caravanroads.crsupport;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** MM-D622: which village structures get their houses moved for a road (integrated), and which are structured towns (the road ends at the edge). */
class VillageIntegrateIdsTest {
    private static boolean integrated(String id) { return IntegrateIds.matches(id, IntegrateIds.DEFAULT); }
    private static boolean structured(String id) { return StructuredTowns.matches(id, StructuredTowns.DEFAULT); }

    @Test void ordinaryJigsawVillagesAreIntegratedNotStructured() {
        for (String id : new String[]{"minecraft:village_plains", "ctov:small/village_taiga", "towns_and_towers:village_x"}) {
            assertTrue(integrated(id), id); assertFalse(structured(id), id);
        }
    }

    @Test void windmillHillAndEpicVillagesAreStructuredTownsAndNeverIntegrated() {
        for (String id : new String[]{"tradewind_canal_villages:windmill_hill", "tradewind_epic:large/village_taiga", "tradewind_epic:large/village_snowy"}) {
            assertTrue(structured(id), "red: " + id + " was integrated (houses moved for the road) and its streets were painted");
            assertFalse(integrated(id), id);
        }
    }

    @Test void canalTownsCliffAndPortTownsKeepTheirOwnMechanism() {
        for (String id : new String[]{"tradewind_canal_villages:canal_town", "tradewind_cliff_villages:rugged_mine", "tradewind_harbor_villages:port_town"}) {
            assertFalse(structured(id), id); assertFalse(integrated(id), id);
        }
    }

    @Test void terminatorsAreTheGates() {
        assertTrue(StructuredTowns.isGate("Single[Left[minecraft:village/plains/terminators/terminator_04]]"));
        assertTrue(StructuredTowns.isGate("ctov:village/plains/roads/terminator"));
        assertFalse(StructuredTowns.isGate("minecraft:village/plains/streets/straight_02"));
        assertFalse(StructuredTowns.isGate("ctov:village/plains/roads/crossroad"));
        assertFalse(StructuredTowns.isGate(null));
    }
}
