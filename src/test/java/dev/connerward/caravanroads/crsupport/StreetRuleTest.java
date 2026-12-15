package dev.connerward.caravanroads.crsupport;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class StreetRuleTest {
    private static final List<String> PACK = List.of("mymod:village/street", "mymod:navy_outpost/lane",
            "!mymod:navy_outpost/lane_end_");

    private static String single(String id) {
        return "Single[Left[" + id + "]]";                        // SinglePoolElement.toString in 1.21.1
    }

    @Test
    void lanesAreStreetsLaneEndsAndGateAreNot() {
        assertEquals(Boolean.TRUE, StreetRule.verdict(PACK, single("mymod:navy_outpost/lane")));
        assertEquals(Boolean.TRUE, StreetRule.verdict(PACK, single("mymod:navy_outpost/lane_bend_right")));
        assertEquals(Boolean.TRUE, StreetRule.verdict(PACK, single("mymod:navy_outpost/lane_stairs_3")));
        assertEquals(Boolean.FALSE, StreetRule.verdict(PACK, single("mymod:navy_outpost/lane_end_store")));
        assertNull(StreetRule.verdict(PACK, single("mymod:navy_outpost/fort_gate")));
        assertNull(StreetRule.verdict(PACK, single("mymod:navy_outpost/parade_ground")));
        assertEquals(Boolean.TRUE, StreetRule.verdict(PACK, single("mymod:village/street_long")));
    }

    @Test
    void exclusionWinsRegardlessOfOrderAndEmptyEntriesAreIgnored() {
        List<String> l = List.of("!x/a_end", "", "!", "x/a");
        assertEquals(Boolean.FALSE, StreetRule.verdict(l, "x/a_end_1"));
        assertEquals(Boolean.TRUE, StreetRule.verdict(l, "x/a_1"));
        assertNull(StreetRule.verdict(l, "y/b"));
    }
}
