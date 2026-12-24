package dev.connerward.caravanroads.crsupport;

import java.util.List;

/**
 * MM-D622 (Conner 2026-12-18: "windmill hills and epic villages add to list like canal villages which roads don't mess with"): structured towns,
 * where a road ends at the town's edge and never runs through it. Canal towns get that from their published gates; a jigsaw town gets it here:
 * its street pieces become ordinary building boxes (spared, the road is never painted on them, the dock search cannot cross them) and only its
 * gate pieces, the terminators that end each street, stay street, so the road docks on a terminator and stops there.
 */
public final class StructuredTowns {
    private StructuredTowns() {}

    /** Structure id prefixes of the jigsaw towns that are structured. Canal towns stay with the gate mechanism (TownRoads). */
    public static final List<String> DEFAULT = List.of("tradewind_canal_villages:windmill_hill", "tradewind_epic:");

    public static boolean matches(String structureId, List<String> prefixes) {
        if (structureId == null || prefixes == null) return false;
        for (String p : prefixes) if (structureId.startsWith(p)) return true;
        return false;
    }

    /** A pool element that ends a street (vanilla {@code village/plains/terminators/terminator_04}, ctov {@code village/plains/roads/terminator}): the gate. */
    public static boolean isGate(String element) {
        return element != null && element.contains("terminator");
    }
}
