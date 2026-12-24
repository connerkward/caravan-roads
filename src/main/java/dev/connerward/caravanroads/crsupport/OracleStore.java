// Conner Ward via Opus 5.5 2026
package dev.connerward.caravanroads.crsupport;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.mixin.VillageOracleAccess;
import io.github.profetgit.countryroads.world.StructureOracle;
import io.github.profetgit.countryroads.world.VillageOracle;
import dev.connerward.caravanroads.mixin.StructureOracleAccess;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Saved site oracles (MM-383, flag {@code villageOracleStore}, default ON).
 *
 * <p>Country Roads decides which villages exist (its {@code VillageOracle}: the road destinations) and where other surface
 * structures stand (its {@code StructureOracle}: the obstacles roads route around) by running each candidate start's
 * {@code findValidGenerationPoint}, with all of the pack's site rules, over an ~11 km box per 512-block region. Both answers live
 * only in memory ({@code memo}), so every boot redid the searches on the {@code CountryRoads-scan} thread before the spawn area
 * could generate (MM-383: 14 min on a gen11 restart). This keeps both memos in {@code <world>/data/caravanroads/oracle-<dim>.bin}
 * and seeds the oracles from it when the road network is created. Region edge lists are derived from the village memo in
 * milliseconds and are not kept; edge plans are not kept (docs/experiments/2026-12-18-cr-plan-persist.md says why).
 *
 * <p>Correctness: the file carries a fingerprint per part (world seed and dimension, the oracles' structure-set lists, the loaded
 * mods with versions plus every jar's name, size and modified time, the content of the config files whose names start with one of
 * {@code villageOracleStoreConfigs}, and the selected datapacks plus the files of the world's and global datapack folders).
 * Any difference discards the whole file and the oracles recompute (logged with the part that changed). Writes go to a temp file
 * that is forced to disk and renamed over the old one; a file that cannot be read is ignored with a log line, never an error.
 */
public final class OracleStore {
    private OracleStore() {}

    private static final Logger LOG = LoggerFactory.getLogger("caravanroads/oracle-store");
    private static final int MAGIC = 0x43524f53, END = 0x454e4421, VERSION = 1;
    private static final Map<ServerLevel, Live> LIVE = new ConcurrentHashMap<>();
    private static volatile ScheduledExecutorService saver;

    /** How one memo value is written, read, and described for the digest. */
    private interface Codec<V> {
        void write(DataOutputStream out, V v) throws IOException;
        V read(DataInputStream in) throws IOException;
        /** Text for the digest; null = an empty answer (no village / no site), counted as such. */
        String describe(V v);
    }

    private static final Codec<Optional<VillageOracle.Village>> VILLAGE = new Codec<>() {
        public void write(DataOutputStream out, Optional<VillageOracle.Village> v) throws IOException {
            out.writeBoolean(v.isPresent());
            if (v.isEmpty()) return;
            VillageOracle.Village vv = v.get();
            out.writeUTF(vv.structure().toString());
            out.writeLong(vv.chunk().toLong());
            out.writeInt(vv.pos().getX());
            out.writeInt(vv.pos().getY());
            out.writeInt(vv.pos().getZ());
        }

        public Optional<VillageOracle.Village> read(DataInputStream in) throws IOException {
            if (!in.readBoolean()) return Optional.empty();
            ResourceLocation id = ResourceLocation.parse(in.readUTF());
            ChunkPos c = new ChunkPos(in.readLong());
            return Optional.of(new VillageOracle.Village(id, c, new BlockPos(in.readInt(), in.readInt(), in.readInt())));
        }

        public String describe(Optional<VillageOracle.Village> v) {
            return v.map(x -> x.structure() + " " + x.chunk().x + "," + x.chunk().z + " " + x.pos().toShortString()).orElse(null);
        }
    };

    /** MM-D616: the real-generation verdict of a village answer (true = checked with Structure.generate, the memo holds what real generation keeps there). */
    private static final Codec<Boolean> VERDICT = new Codec<>() {
        public void write(DataOutputStream out, Boolean v) throws IOException { out.writeBoolean(v); }
        public Boolean read(DataInputStream in) throws IOException { return in.readBoolean(); }
        public String describe(Boolean v) { return null; }
    };

    /** MM-399: the real start's layout of a kept village (vanilla StructureStart NBT), so the footprint is built from it and a restart generates nothing. */
    private static final Codec<byte[]> LAYOUT = new Codec<>() {
        public void write(DataOutputStream out, byte[] v) throws IOException { out.writeInt(v.length); out.write(v); }
        public byte[] read(DataInputStream in) throws IOException { byte[] b = new byte[in.readInt()]; in.readFully(b); return b; }
        public String describe(byte[] v) { return null; }
    };

    private static final Map<VillageOracle, ConcurrentHashMap<Long, byte[]>[]> LAYOUTS = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** Slot 0: village chunk -> its real start's NBT. (One array per structure set to fit the table shape; only slot 0 is used.) Saved with the oracle store. */
    @SuppressWarnings("unchecked")
    public static ConcurrentHashMap<Long, byte[]>[] layouts(VillageOracle oracle) {
        return LAYOUTS.computeIfAbsent(oracle, o -> {
            int n = ((VillageOracleAccess) (Object) o).caravanroads$sets().size();
            ConcurrentHashMap<Long, byte[]>[] a = new ConcurrentHashMap[n];
            for (int i = 0; i < n; i++) a[i] = new ConcurrentHashMap<>();
            return a;
        });
    }

    private static final Map<VillageOracle, ConcurrentHashMap<Long, Boolean>[]> VERDICTS = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /** Per structure set, chunk -> true once the oracle's answer there was checked against real generation. Saved with the oracle store. */
    @SuppressWarnings("unchecked")
    public static ConcurrentHashMap<Long, Boolean>[] verdicts(VillageOracle oracle) {
        return VERDICTS.computeIfAbsent(oracle, o -> {
            int n = ((VillageOracleAccess) (Object) o).caravanroads$sets().size();
            ConcurrentHashMap<Long, Boolean>[] a = new ConcurrentHashMap[n];
            for (int i = 0; i < n; i++) a[i] = new ConcurrentHashMap<>();
            return a;
        });
    }

    private static final Codec<List<StructureOracle.Site>> SITES = new Codec<>() {
        public void write(DataOutputStream out, List<StructureOracle.Site> v) throws IOException {
            out.writeInt(v.size());
            for (StructureOracle.Site s : v) {
                out.writeUTF(s.id());
                out.writeBoolean(s.route());
                out.writeInt(s.boxes().size());
                for (BoundingBox b : s.boxes()) {
                    out.writeInt(b.minX()); out.writeInt(b.minY()); out.writeInt(b.minZ());
                    out.writeInt(b.maxX()); out.writeInt(b.maxY()); out.writeInt(b.maxZ());
                }
            }
        }

        public List<StructureOracle.Site> read(DataInputStream in) throws IOException {
            int n = in.readInt();
            if (n == 0) return List.of();
            List<StructureOracle.Site> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                String id = in.readUTF();
                boolean route = in.readBoolean();
                int m = in.readInt();
                List<BoundingBox> boxes = new ArrayList<>(m);
                for (int j = 0; j < m; j++) boxes.add(new BoundingBox(in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt()));
                out.add(new StructureOracle.Site(id, List.copyOf(boxes), route));
            }
            return List.copyOf(out);
        }

        public String describe(List<StructureOracle.Site> v) {
            if (v.isEmpty()) return null;
            StringBuilder sb = new StringBuilder();
            for (StructureOracle.Site s : v) {
                sb.append(s.id()).append(s.route() ? " r" : " -");
                for (BoundingBox b : s.boxes()) sb.append(' ').append(b.minX()).append(',').append(b.minY()).append(',').append(b.minZ())
                        .append(':').append(b.maxX()).append(',').append(b.maxY()).append(',').append(b.maxZ());
                sb.append(';');
            }
            return sb.toString();
        }
    };

    /** One memo of one oracle: its kind, set names (index = memo index), and the live maps. */
    private record Table<V>(String kind, List<String> sets, ConcurrentHashMap<Long, V>[] memo, Codec<V> codec) {
        int size() {
            int n = 0;
            for (var m : memo) n += m.size();
            return n;
        }
    }

    /** One attached road network: where it saves, its fingerprint, its tables, how many answers the file holds. */
    private static final class Live {
        final Path file;
        final LinkedHashMap<String, String> fingerprint;
        final List<Table<?>> tables;
        volatile int saved;

        Live(Path file, LinkedHashMap<String, String> fingerprint, List<Table<?>> tables) {
            this.file = file;
            this.fingerprint = fingerprint;
            this.tables = tables;
        }

        int size() {
            int n = 0;
            for (Table<?> t : tables) n += t.size();
            return n;
        }
    }

    /** Hook from RoadNetwork's constructor (structures may be null). Never throws. */
    public static void attach(ServerLevel level, VillageOracle oracle, StructureOracle structures) {
        verdicts(oracle);
        layouts(oracle);
        if (!CaravanConfig.get().villageOracleStore) return;
        try {
            MinecraftServer server = level.getServer();
            List<Table<?>> tables = new ArrayList<>();
            VillageOracleAccess va = (VillageOracleAccess) (Object) oracle;
            tables.add(new Table<>("village", names(va.caravanroads$sets()), va.caravanroads$memo(), VILLAGE));
            tables.add(new Table<>("real", names(va.caravanroads$sets()), verdicts(oracle), VERDICT));
            tables.add(new Table<>("layout", names(va.caravanroads$sets()), layouts(oracle), LAYOUT));
            if (structures != null) {
                StructureOracleAccess sa = (StructureOracleAccess) (Object) structures;
                tables.add(new Table<>("structure", names(sa.caravanroads$sets()), sa.caravanroads$memo(), SITES));
            }
            if (tables.get(0).sets().isEmpty()) return;   // no destinations: Country Roads plans nothing in this level
            long t0 = System.nanoTime();
            List<String> allSets = new ArrayList<>();
            for (Table<?> t : tables) for (String n : t.sets()) allSets.add(t.kind() + " " + n);
            LinkedHashMap<String, String> fp = fingerprint(server, level, allSets);
            String dim = level.dimension().location().toString().replaceAll("[^a-zA-Z0-9_.-]", "_");
            Path file = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("caravanroads").resolve("oracle-" + dim + ".bin");
            Live live = new Live(file, fp, tables);
            int loaded = load(file, fp, tables);
            live.saved = live.size();
            LIVE.put(level, live);
            LOG.info("oracle store: {} ({} ms; fingerprint {})", loaded > 0 ? "seeded " + loaded + " saved site answers, no search needed for them"
                    : "nothing usable saved, the oracles compute", (System.nanoTime() - t0) / 1_000_000L, shortFp(fp));
            startSaver();
        } catch (Throwable t) {
            LOG.warn("oracle store: not used this run ({})", t.toString());
        }
    }

    private static List<String> names(List<Holder<StructureSet>> sets) {
        List<String> out = new ArrayList<>();
        for (Holder<StructureSet> s : sets) out.add(s.unwrapKey().map(k -> k.location().toString()).orElse("?"));
        return out;
    }

    private static synchronized void startSaver() {
        if (saver != null) return;
        saver = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "caravanroads-oracle-store");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        int every = Math.max(15, CaravanConfig.get().villageOracleStoreSaveSeconds);
        // Server ticks do not run during "Preparing spawn area", which is exactly when most answers are computed: save on a timer.
        saver.scheduleWithFixedDelay(() -> saveAll("timer"), every, every, TimeUnit.SECONDS);
    }

    /** ServerStoppingEvent: final save, then forget the levels. */
    public static void stop() {
        ScheduledExecutorService s;
        synchronized (OracleStore.class) {
            s = saver;
            saver = null;
        }
        if (s != null) s.shutdownNow();
        saveAll("server stop");
        LIVE.clear();
    }

    private static void saveAll(String why) {
        for (Live l : LIVE.values()) {
            try {
                save(l, why);
            } catch (Throwable t) {
                LOG.warn("oracle store: save of {} failed ({}); the previous file is kept", l.file.getFileName(), t.toString());
            }
        }
    }

    // ---------------------------------------------------------------- file

    private static void save(Live l, String why) throws IOException {
        synchronized (l) {   // one save of one level at a time: size/saved are read, the file written and saved set as one step
            if (l.size() == l.saved) return;
            long t0 = System.nanoTime();
            int[] written = {0};
            StringBuilder summary = new StringBuilder();
            AtomicFile.write(l.file, os -> {
                GZIPOutputStream gz = new GZIPOutputStream(new BufferedOutputStream(os, 1 << 16));
                DataOutputStream out = new DataOutputStream(gz);
                out.writeInt(MAGIC);
                out.writeInt(VERSION);
                out.writeInt(l.fingerprint.size());
                for (var e : l.fingerprint.entrySet()) {
                    out.writeUTF(e.getKey());
                    out.writeUTF(e.getValue());
                }
                out.writeInt(l.tables.size());
                for (Table<?> t : l.tables) {
                    int[] n = writeTable(out, t);
                    written[0] += n[0];
                    summary.append(summary.length() > 0 ? ", " : "").append(t.kind()).append(' ').append(n[0]).append(" (").append(n[1])
                            .append(" found, digest ").append(Integer.toHexString(n[2])).append(')');
                }
                out.writeInt(END);
                out.flush();
                gz.finish();
                gz.flush();
            });
            l.saved = written[0];
            LOG.info("oracle store: saved {} on {} in {} ms", summary, why, (System.nanoTime() - t0) / 1_000_000L);
        }
    }

    /** Returns {answers, non-empty answers, digest}. Entries are sorted, so the digest is order-free. */
    private static <V> int[] writeTable(DataOutputStream out, Table<V> t) throws IOException {
        out.writeUTF(t.kind());
        out.writeInt(t.memo().length);
        int count = 0, found = 0;
        MessageDigest d = sha();
        for (int i = 0; i < t.memo().length; i++) {
            List<Map.Entry<Long, V>> entries = new ArrayList<>(t.memo()[i].entrySet());
            entries.sort(Map.Entry.comparingByKey());
            out.writeUTF(t.sets().get(i));
            out.writeInt(entries.size());
            for (var e : entries) {
                out.writeLong(e.getKey());
                t.codec().write(out, e.getValue());
                String desc = t.codec().describe(e.getValue());
                if (desc != null) {
                    found++;
                    d.update((t.sets().get(i) + " " + e.getKey() + " " + desc + "\n").getBytes(StandardCharsets.UTF_8));
                }
                count++;
            }
        }
        byte[] h = d.digest();
        return new int[]{count, found, ((h[0] & 0xff) << 24) | ((h[1] & 0xff) << 16) | ((h[2] & 0xff) << 8) | (h[3] & 0xff)};
    }

    /** Seeds the memos from the file; returns the number of answers seeded (0 = none, file missing, stale or unreadable). */
    private static int load(Path file, LinkedHashMap<String, String> want, List<Table<?>> tables) {
        if (!Files.isRegularFile(file)) return 0;
        Map<String, Map<String, Map<Long, Object>>> read = new HashMap<>();   // kind -> set -> chunk -> answer
        try (InputStream in0 = Files.newInputStream(file);
             DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(in0, 1 << 16)))) {
            if (in.readInt() != MAGIC) throw new IOException("not an oracle store");
            int version = in.readInt();
            if (version != VERSION) {
                LOG.info("oracle store: {} is format {} (this build reads {}), discarded; the oracles recompute", file.getFileName(), version, VERSION);
                return 0;
            }
            int n = in.readInt();
            LinkedHashMap<String, String> have = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) have.put(in.readUTF(), in.readUTF());
            if (!have.equals(want)) {
                List<String> changed = new ArrayList<>();
                for (String k : want.keySet()) if (!want.get(k).equals(have.get(k))) changed.add(k);
                for (String k : have.keySet()) if (!want.containsKey(k)) changed.add(k);
                LOG.info("oracle store: saved answers are for a different setup (changed: {}), discarded; the oracles recompute", changed);
                return 0;
            }
            int nt = in.readInt();
            for (int ti = 0; ti < nt; ti++) {
                String kind = in.readUTF();
                Codec<?> codec = kind.equals("village") ? VILLAGE : kind.equals("structure") ? SITES : kind.equals("real") ? VERDICT : kind.equals("layout") ? LAYOUT : null;
                if (codec == null) throw new IOException("unknown table " + kind);
                Map<String, Map<Long, Object>> bySet = new HashMap<>();
                int sets = in.readInt();
                for (int s = 0; s < sets; s++) {
                    String name = in.readUTF();
                    int m = in.readInt();
                    Map<Long, Object> map = new HashMap<>(Math.max(16, m * 2));
                    for (int j = 0; j < m; j++) {
                        long key = in.readLong();
                        map.put(key, codec.read(in));
                    }
                    bySet.put(name, map);
                }
                read.put(kind, bySet);
            }
            if (in.readInt() != END) throw new IOException("no end marker (truncated)");
        } catch (Throwable t) {
            LOG.warn("oracle store: {} is unreadable ({}), ignored; the oracles recompute and the file is rewritten", file.getFileName(), t.toString());
            return 0;
        }
        int seeded = 0;
        StringBuilder summary = new StringBuilder();
        for (Table<?> t : tables) {
            int[] n = seed(t, read.get(t.kind()));
            seeded += n[0];
            summary.append(summary.length() > 0 ? ", " : "").append(t.kind()).append(' ').append(n[0]).append(" (").append(n[1])
                    .append(" found, digest ").append(Integer.toHexString(n[2])).append(')');
        }
        LOG.info("oracle store: read {} from {}", summary, file.getFileName());
        return seeded;
    }

    @SuppressWarnings("unchecked")
    private static <V> int[] seed(Table<V> t, Map<String, Map<Long, Object>> bySet) {
        if (bySet == null) return new int[]{0, 0, 0};
        int count = 0, found = 0;
        MessageDigest d = sha();
        for (int i = 0; i < t.sets().size(); i++) {
            Map<Long, Object> m = bySet.get(t.sets().get(i));
            if (m == null) continue;
            List<Long> keys = new ArrayList<>(m.keySet());
            keys.sort(null);
            for (Long k : keys) {
                V v = (V) m.get(k);
                if (t.memo()[i].putIfAbsent(k, v) != null) continue;
                String desc = t.codec().describe(v);
                if (desc != null) {
                    found++;
                    d.update((t.sets().get(i) + " " + k + " " + desc + "\n").getBytes(StandardCharsets.UTF_8));
                }
                count++;
            }
        }
        byte[] h = d.digest();
        return new int[]{count, found, ((h[0] & 0xff) << 24) | ((h[1] & 0xff) << 16) | ((h[2] & 0xff) << 8) | (h[3] & 0xff)};
    }

    // ---------------------------------------------------------------- fingerprint

    static LinkedHashMap<String, String> fingerprint(MinecraftServer server, ServerLevel level, List<String> setNames) throws IOException {
        LinkedHashMap<String, String> fp = new LinkedHashMap<>();
        fp.put("world", level.getSeed() + " " + level.dimension().location());
        fp.put("sets", hashOf(String.join("\n", setNames)));

        StringBuilder mods = new StringBuilder();
        ModList.get().getMods().stream().map(m -> m.getModId() + "@" + m.getVersion()).sorted().forEach(s -> mods.append(s).append('\n'));
        listing(FMLPaths.MODSDIR.get(), p -> p.toString().endsWith(".jar"), mods);
        fp.put("mods", hashOf(mods.toString()));

        List<String> prefixes = new ArrayList<>();
        for (String p : CaravanConfig.get().villageOracleStoreConfigs) prefixes.add(p.toLowerCase(Locale.ROOT));
        Path world = server.getWorldPath(LevelResource.ROOT);
        StringBuilder cfg = new StringBuilder();
        contents(FMLPaths.CONFIGDIR.get(), prefixes, cfg);
        contents(world.resolve("serverconfig"), prefixes, cfg);
        // Country Roads' per-world settings as in effect now (world/countryroads.json is only written after the spawn area, so on a
        // first boot the file does not exist yet while the oracles already run with the same values).
        cfg.append("countryroads world ").append(new com.google.gson.Gson().toJson(io.github.profetgit.countryroads.Config.world())).append('\n');
        fp.put("configs", hashOf(cfg.toString()));

        StringBuilder packs = new StringBuilder();
        for (String id : server.getPackRepository().getSelectedIds()) packs.append(id).append('\n');
        listing(world.resolve("datapacks"), p -> true, packs);
        Path root = server.getServerDirectory();
        if (root != null && Files.isDirectory(root)) {
            try (Stream<Path> s = Files.list(root)) {
                for (Path d : s.sorted().toList()) {
                    String n = d.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (Files.isDirectory(d) && (n.contains("datapack") || n.contains("global_packs") || n.equals("kubejs"))) {
                        packs.append("[").append(n).append("]\n");
                        listing(d, p -> true, packs);
                    }
                }
            }
        }
        fp.put("datapacks", hashOf(packs.toString()));
        return fp;
    }

    /** Relative path, size and modified time of every regular file under dir (sorted); nothing if dir is missing. */
    private static void listing(Path dir, java.util.function.Predicate<Path> keep, StringBuilder out) throws IOException {
        if (dir == null || !Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.filter(Files::isRegularFile).filter(keep).sorted().toList()) {
                out.append(dir.relativize(p)).append(' ').append(Files.size(p)).append(' ').append(Files.getLastModifiedTime(p).toMillis()).append('\n');
            }
        }
    }

    /** Relative path and content hash of every regular file under dir whose relative path starts with a prefix (no .bak copies). */
    private static void contents(Path dir, List<String> prefixes, StringBuilder out) throws IOException {
        if (dir == null || !Files.isDirectory(dir) || prefixes.isEmpty()) return;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.filter(Files::isRegularFile).sorted().toList()) {
                String rel = dir.relativize(p).toString().replace('\\', '/');
                String low = rel.toLowerCase(Locale.ROOT);
                if (low.contains(".bak")) continue;
                boolean match = false;
                for (String pre : prefixes) if (low.startsWith(pre)) { match = true; break; }
                if (match) out.append(rel).append(' ').append(hashOf(Files.readAllBytes(p))).append('\n');
            }
        }
    }

    private static MessageDigest sha() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hashOf(String s) {
        return hashOf(s.getBytes(StandardCharsets.UTF_8));
    }

    private static String hashOf(byte[] b) {
        return hex(sha().digest(b)).substring(0, 24);
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static String shortFp(Map<String, String> fp) {
        StringBuilder sb = new StringBuilder();
        for (var e : fp.entrySet()) {
            if (sb.length() > 0) sb.append(", ");
            String v = e.getValue();
            sb.append(e.getKey()).append('=').append(e.getKey().equals("world") ? v : v.substring(0, Math.min(8, v.length())));
        }
        return sb.toString();
    }
}
