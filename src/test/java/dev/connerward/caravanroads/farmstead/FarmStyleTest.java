package dev.connerward.caravanroads.farmstead;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class FarmStyleTest {
    @Test void startPoolIsTheSet() {
        assertEquals("ctov:village/plains/", FarmStyle.setPrefix("ctov:village/plains/town_centers"));
        assertEquals("minecraft:village/desert/", FarmStyle.setPrefix("village/desert/town_centers"));
        assertNull(FarmStyle.setPrefix("empty"));
        assertNull(FarmStyle.setPrefix(null));
        assertTrue(FarmStyle.inSet("ctov:village/plains/", "ctov:village/plains/houses/a"));
        assertFalse(FarmStyle.inSet("ctov:village/plains/", "ctov:village/snowy/houses/a"));
    }

    @Test void orderStartPoolThenPoolsThenStructureThenPlains() {
        List<String> o = FarmStyle.order("ctov:small/village_taiga", "ctov:village/taiga/town_centers",
                List.of("ctov:village/taiga/houses/a", "minecraft:village/common/animals/cows"));
        assertEquals(List.of("ctov:village/taiga/", "minecraft:village/plains/"), o);
    }

    @Test void structureIdAloneAndPlainsFallback() {
        assertEquals(List.of("ctov:village/savanna/", "minecraft:village/plains/"), FarmStyle.order("ctov:small/village_savanna", null, null));
        assertEquals(List.of("minecraft:village/desert/", "minecraft:village/plains/"), FarmStyle.order("minecraft:village_desert", null, null));
        assertEquals(List.of("minecraft:village/plains/"), FarmStyle.order(null, null, null));
        assertEquals(List.of("minecraft:village/plains/"), FarmStyle.order("minecraft:village_plains", "minecraft:village/plains/town_centers", null));
    }

    @Test void poolNamesGiveStyleWhenStartPoolMissing() {
        List<String> o = FarmStyle.order(null, null, List.of("kaisyn:village/swedish/houses/h1"));
        assertEquals("kaisyn:village/swedish/", o.get(0));
    }
}
