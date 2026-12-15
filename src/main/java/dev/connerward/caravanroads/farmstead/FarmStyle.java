package dev.connerward.caravanroads.farmstead;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Template-set (pool prefix such as {@code ctov:village/plains/}) of the village a farmstead belongs to, from the village
 * ITSELF like civ-layer VillageStyle / ports Palettes.styleId (MM-D507): its start pool first (the set the village was
 * built from, MM-D502), then the pool names of its pieces, then its structure id; vanilla plains as the last resort.
 * Pure strings.
 */
public final class FarmStyle {
    private FarmStyle() {}

    public static final String PLAINS = "minecraft:village/plains/";
    private static final Pattern POOL = Pattern.compile("([a-z0-9_.-]+):village/((?:exclusives/)?[a-z0-9_]+)/");

    /** "ns:village/desert/" from "ns:village/desert/town_centers"; a bare path means minecraft. Null without a directory. */
    public static String setPrefix(String startPool) {
        if (startPool == null) return null;
        String sp = startPool.contains(":") ? startPool : "minecraft:" + startPool;
        int slash = sp.lastIndexOf('/');
        if (slash < 0 || slash <= sp.indexOf(':') + 1) return null;
        return sp.substring(0, slash + 1);
    }

    public static boolean inSet(String prefix, String id) {
        if (prefix == null || id == null) return false;
        return (id.contains(":") ? id : "minecraft:" + id).startsWith(prefix);
    }

    /** {@code ctov:small/village_plains} gives {@code ctov:village/plains/}; a style folder only if the id says one. */
    static String fromStructureId(String structureId) {
        if (structureId == null) return null;
        String id = structureId.toLowerCase(Locale.ROOT);
        int c = id.indexOf(':');
        if (c < 0) return null;
        String ns = id.substring(0, c), path = id.substring(c + 1);
        String last = path.substring(path.lastIndexOf('/') + 1).replaceFirst("^village_", "");
        if (last.isEmpty() || last.equals("village")) return null;
        return ns + ":village/" + last + "/";
    }

    /**
     * Prefixes to try, best first, no duplicates, always ending in plains. {@code pools}: jigsaw element strings of the
     * village's pieces (may be null).
     */
    public static List<String> order(String structureId, String startPool, java.util.Collection<String> pools) {
        List<String> out = new ArrayList<>();
        add(out, setPrefix(startPool));
        if (pools != null && !pools.isEmpty()) {
            Matcher m = POOL.matcher(String.join(" ", pools).toLowerCase(Locale.ROOT));
            while (m.find()) {
                if (m.group(2).equals("common")) continue;
                add(out, m.group(1) + ":village/" + m.group(2) + "/");
            }
        }
        add(out, fromStructureId(structureId));
        add(out, PLAINS);
        return out;
    }

    private static void add(List<String> out, String p) { if (p != null && !out.contains(p)) out.add(p); }
}
