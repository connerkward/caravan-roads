// Conner Ward via Opus 5.5 2026
package dev.connerward.caravanroads.crsupport;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Startup warning (MM-D558 incident, 2026-12-16): a world datapack ({@code file/...}) that overrides a mod's data file only wins if it loads
 * AFTER the mod data pack. A world's level.dat keeps the order it was created with, so a test world (spacing-ghosts-test) listed
 * {@code mod_data} after {@code file/rustic-placement}: the mod's own structure sets won and the barns the pack removes came back. This reads
 * every resource stack the server loaded and names each world datapack file that a mod pack loaded on top of.
 */
public final class DatapackShadow {
    private DatapackShadow() {}

    static final String[] ROOTS = {"worldgen", "tags", "loot_table", "recipe", "structure", "advancement", "neoforge"};

    static boolean isMod(String pack) { return pack != null && (pack.equals("mod_data") || pack.startsWith("mod/") || pack.equals("mod_resources")); }

    static boolean isWorld(String pack) { return pack != null && pack.startsWith("file/"); }

    /**
     * For each resource, the pack ids that provide it from bottom to top (the last wins). Returns world pack -> the files of it that a mod
     * pack above it overrides (the world pack's version is not used).
     */
    public static Map<String, List<String>> shadowed(Map<String, List<String>> stacks) {
        Map<String, List<String>> out = new TreeMap<>();
        for (Map.Entry<String, List<String>> e : stacks.entrySet()) {
            List<String> packs = e.getValue();
            for (int i = 0; i < packs.size(); i++) {
                if (!isWorld(packs.get(i))) continue;
                boolean modAbove = false;
                for (int j = i + 1; j < packs.size(); j++) {
                    if (isWorld(packs.get(j))) { modAbove = false; break; }   // a later world pack wins anyway; that is a pack-vs-pack order
                    if (isMod(packs.get(j))) modAbove = true;
                }
                if (modAbove) out.computeIfAbsent(packs.get(i), k -> new ArrayList<>()).add(e.getKey());
            }
        }
        return out;
    }

    /** Files a world pack overrides over a mod pack below it (the working case), to show the check recognised both kinds of pack. */
    public static int overrides(Map<String, List<String>> stacks) {
        int n = 0;
        for (List<String> packs : stacks.values()) {
            if (packs.isEmpty() || !isWorld(packs.get(packs.size() - 1))) continue;
            for (int i = 0; i < packs.size() - 1; i++) if (isMod(packs.get(i))) { n++; break; }
        }
        return n;
    }

    public static void check(MinecraftServer server, Logger log) {
        try {
            Map<String, List<String>> stacks = new LinkedHashMap<>();
            var rm = server.getResourceManager();
            for (String root : ROOTS) {
                for (Map.Entry<ResourceLocation, List<Resource>> e : rm.listResourceStacks(root, rl -> true).entrySet()) {
                    List<String> ids = new ArrayList<>();
                    for (Resource r : e.getValue()) ids.add(r.sourcePackId());
                    stacks.put(e.getKey().toString(), ids);
                }
            }
            Map<String, List<String>> bad = shadowed(stacks);
            if (bad.isEmpty()) {
                log.info("[caravan] datapack order: no world datapack file is overridden by mod data ({} resources checked, {} mod files correctly overridden by world datapacks)",
                        stacks.size(), overrides(stacks));
                return;
            }
            for (Map.Entry<String, List<String>> e : bad.entrySet()) {
                List<String> files = e.getValue();
                log.warn("[caravan] WORLD DATAPACK SHADOWED: {} loads before mod data, so {} of its files are overridden by a mod and do nothing: {}{}."
                                + " Fix: in level.dat Data.DataPacks.Enabled move \"{}\" after \"mod_data\" (or re-add the pack with /datapack enable \"{}\" last).",
                        e.getKey(), files.size(), files.subList(0, Math.min(5, files.size())), files.size() > 5 ? " ..." : "", e.getKey(), e.getKey());
            }
        } catch (RuntimeException ex) {
            log.warn("[caravan] datapack order check failed: {}", ex.toString());
        }
    }
}
