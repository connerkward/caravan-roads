package dev.connerward.caravanroads.crsupport;

import java.util.List;

/** Pure rule behind {@code CaravanConfig.streetElements} (see {@code VillageOracleStreetMixin}). */
public final class StreetRule {

    private StreetRule() {
    }

    /**
     * TRUE if the pool element matches a listed substring, FALSE if it matches a {@code !}-prefixed one (an exclusion
     * wins, e.g. {@code "!mymod:navy_outpost/lane_end_"} keeps the lane-end buildings out of
     * {@code "mymod:navy_outpost/lane"}), null if neither (Country Roads' own answer stands).
     */
    public static Boolean verdict(List<String> entries, String element) {
        Boolean out = null;
        for (String e : entries) {
            if (e == null || e.isEmpty()) continue;
            if (e.charAt(0) == '!') {
                if (e.length() > 1 && element.contains(e.substring(1))) return Boolean.FALSE;
            } else if (element.contains(e)) {
                out = Boolean.TRUE;
            }
        }
        return out;
    }
}
