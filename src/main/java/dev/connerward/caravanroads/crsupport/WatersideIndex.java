package dev.connerward.caravanroads.crsupport;

import com.google.common.collect.MapMaker;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Waterside boxes per Country Roads footprint (keys by identity, weak: Country Roads caches each footprint for the life of
 * its oracle). Filled while {@code VillageOracle.footprint} builds a footprint: {@code isStreet} sees every pool element
 * with its box, and the ones matching {@code portKeepOutElements} are collected on this thread and stored against the
 * footprint returned.
 */
public final class WatersideIndex {
    private WatersideIndex() {}

    private static final Map<Object, List<int[]>> BY_FOOTPRINT = new MapMaker().weakKeys().concurrencyLevel(4).makeMap();
    private static final ThreadLocal<ArrayList<List<int[]>>> BUILDING = ThreadLocal.withInitial(ArrayList::new);

    public static void begin() { BUILDING.get().add(new ArrayList<>()); }

    public static void piece(int[] box) {
        ArrayList<List<int[]>> s = BUILDING.get();
        if (!s.isEmpty()) s.getLast().add(box);
    }

    /** Ends the innermost build; stores its boxes only if this footprint has none yet (a cached footprint built nothing). */
    public static void end(Object footprint) {
        ArrayList<List<int[]>> s = BUILDING.get();
        if (s.isEmpty()) return;
        List<int[]> boxes = s.removeLast();
        if (footprint != null && !boxes.isEmpty()) BY_FOOTPRINT.putIfAbsent(footprint, List.copyOf(boxes));
    }

    public static List<int[]> of(Object footprint) {
        List<int[]> b = footprint == null ? null : BY_FOOTPRINT.get(footprint);
        return b == null ? List.of() : b;
    }
}
