package dev.connerward.caravanroads.crsupport;

import java.util.List;

/** Pure rule behind {@code CaravanConfig.villagesIntegrateIds}: a structure id is integrated when it starts with a listed prefix. */
public final class IntegrateIds {
    private IntegrateIds() {}

    /** The jigsaw villages whose road corridor is cleared at structure start (MM-D622: epic villages and windmill hills are structured towns instead, see {@link StructuredTowns}). */
    public static final List<String> DEFAULT = List.of("minecraft:village_", "ctov:", "towns_and_towers:");

    public static boolean matches(String id, List<String> prefixes) {
        if (id == null) return false;
        for (String p : prefixes) if (id.startsWith(p)) return true;
        return false;
    }
}
