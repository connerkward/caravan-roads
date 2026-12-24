package dev.connerward.caravanroads.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.crsupport.FastColumns;
import dev.connerward.caravanroads.crsupport.PlanStats;
import io.github.profetgit.countryroads.compat.UltraTerraForged;
import io.github.profetgit.countryroads.world.ColumnStore;
import io.github.profetgit.countryroads.world.TerrainSampler;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code fastColumns}: see {@link FastColumns} and CaravanConfig. Replaces the planner's per-column {@code compute} by a whole
 * noise cell (non-lattice asks) or a windowed single column (lattice asks), and delays the whole-chunk fill until several cells
 * of the chunk are in use. Every Sample is the one Country Roads' own {@code compute} would return.
 */
@Mixin(value = TerrainSampler.class, remap = false)
public abstract class TerrainSamplerFastMixin {
    @Unique private static final Logger CARAVANROADS$LOG = LoggerFactory.getLogger("caravanroads/fastcolumns");
    @Unique private static final AtomicInteger CARAVANROADS$VERIFIED = new AtomicInteger();
    @Unique private final ConcurrentHashMap<Long, AtomicInteger> caravanroads$cells = new ConcurrentHashMap<>();

    @Shadow @Final private ConcurrentHashMap<Long, TerrainSampler.Sample> cache;
    @Shadow @Final private ChunkGenerator generator;
    @Shadow @Final private RandomState randomState;
    @Shadow @Final private LevelHeightAccessor level;
    @Shadow private volatile boolean batchFailed;
    @Shadow abstract UltraTerraForged utf();

    @Inject(method = "sample(IIZ)Lio/github/profetgit/countryroads/world/TerrainSampler$Sample;", at = @At("HEAD"), require = 0)
    private void caravanroads$mode(int x, int z, boolean sparse, CallbackInfoReturnable<TerrainSampler.Sample> cir) {
        FastColumns.NONSPARSE.set(!sparse);
    }

    private boolean caravanroads$eligible() {
        return CaravanConfig.get().fastColumns && !batchFailed && FastColumns.available(generator) && utf() == null;
    }

    /** Country Roads fills a chunk on its 2nd miss; with cells that is too early: wait until a few cells of it are in use. */
    @WrapMethod(method = "chunkWanted(II)Z")
    private boolean caravanroads$chunkWanted(int cx, int cz, Operation<Boolean> op) {
        if (!caravanroads$eligible()) return op.call(cx, cz);
        AtomicInteger n = caravanroads$cells.get((long) cx << 32 ^ (long) cz & 0xFFFFFFFFL);
        return n != null && n.get() >= Math.max(1, CaravanConfig.get().fastColumnsFillAfterCells);
    }

    @WrapMethod(method = "compute(II)Lio/github/profetgit/countryroads/world/TerrainSampler$Sample;")
    private TerrainSampler.Sample caravanroads$compute(int x, int z, Operation<TerrainSampler.Sample> op) {
        boolean stats = PlanStats.on();
        long t0 = stats ? System.nanoTime() : 0L;
        TerrainSampler.Sample out;
        boolean whole = FastColumns.NONSPARSE.get();
        if (!caravanroads$eligible()) {
            out = op.call(x, z);
        } else {
            try {
                out = caravanroads$fast(x, z, whole, op);
            } catch (RuntimeException e) {
                CARAVANROADS$LOG.warn("fast column ({}, {}) failed, using Country Roads' own: {}", x, z, e.toString());
                out = op.call(x, z);
            }
        }
        if (stats) {
            PlanStats.COMPUTE_N.incrementAndGet();
            PlanStats.COMPUTE_NS.addAndGet(System.nanoTime() - t0);
        }
        return out;
    }

    @Unique
    private int caravanroads$hint(int x, int z) {
        int lo = Integer.MAX_VALUE;
        int[] d = {16, 0, -16, 0, 0, 16, 0, -16, 16, 16, -16, -16, 16, -16, -16, 16, 4, 0, -4, 0, 0, 4, 0, -4, 8, 0, -8, 0, 0, 8, 0, -8};
        for (int i = 0; i < d.length; i += 2) {
            TerrainSampler.Sample s = cache.get((long) (x + d[i]) << 32 ^ (long) (z + d[i + 1]) & 0xFFFFFFFFL);
            if (s != null) lo = Math.min(lo, Math.min(s.ground(), s.water()));
        }
        return lo == Integer.MAX_VALUE ? Integer.MIN_VALUE : lo - 32;
    }

    @Unique
    private TerrainSampler.Sample caravanroads$fast(int x, int z, boolean whole, Operation<TerrainSampler.Sample> op) {
        TerrainSampler self = (TerrainSampler) (Object) this;
        int cw = FastColumns.cellWidth(generator, level);
        int[] g = new int[cw * cw], w = new int[cw * cw];
        if (!FastColumns.cell(generator, level, randomState, x, z, whole, caravanroads$hint(x, z), g, w)) return op.call(x, z);
        int x0 = Math.floorDiv(x, cw) * cw, z0 = Math.floorDiv(z, cw) * cw;
        TerrainSampler.Sample mine = null;
        ColumnStore st = self.store();
        if (whole && cache.size() > 400000) cache.clear();
        java.util.Map<Integer, Holder<Biome>> quarts = new java.util.HashMap<>();
        self.biome(16777216, 64, 16777216);
        for (int zi = 0; zi < cw; zi++) {
            for (int xi = 0; xi < cw; xi++) {
                boolean req = x0 + xi == x && z0 + zi == z;
                if (!whole && !req) continue;
                int c = zi * cw + xi;
                int y = Math.max(g[c], w[c]);
                Holder<Biome> b = quarts.get(y >> 2);
                if (b == null) { b = self.biome(x0 + xi, y, z0 + zi); quarts.put(y >> 2, b); }
                TerrainSampler.Sample s = new TerrainSampler.Sample(g[c], w[c], b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_DEEP_OCEAN), b.is(BiomeTags.IS_RIVER));
                if (req) mine = s;
                else {
                    cache.putIfAbsent((long) (x0 + xi) << 32 ^ (long) (z0 + zi) & 0xFFFFFFFFL, s);
                    if (st != null) st.put(x0 + xi, z0 + zi, s);
                }
            }
        }
        if (whole) caravanroads$cells.computeIfAbsent((long) (x >> 4) << 32 ^ (long) (z >> 4) & 0xFFFFFFFFL, k -> new AtomicInteger()).incrementAndGet();
        int verify = CaravanConfig.get().fastColumnsVerify;
        if (verify > 0 && CARAVANROADS$VERIFIED.get() < verify && CARAVANROADS$VERIFIED.incrementAndGet() <= verify) {
            for (int zi = 0; zi < cw; zi++) {
                for (int xi = 0; xi < cw; xi++) {
                    if (!whole && !(x0 + xi == x && z0 + zi == z)) continue;
                    TerrainSampler.Sample theirs = op.call(x0 + xi, z0 + zi);
                    TerrainSampler.Sample ours = (x0 + xi == x && z0 + zi == z) ? mine : cache.get((long) (x0 + xi) << 32 ^ (long) (z0 + zi) & 0xFFFFFFFFL);
                    PlanStats.VERIFY_COLUMNS.incrementAndGet();
                    if (!theirs.equals(ours)) {
                        PlanStats.VERIFY_BAD.incrementAndGet();
                        CARAVANROADS$LOG.error("FAST COLUMN MISMATCH at ({}, {}): ours {} theirs {}", x0 + xi, z0 + zi, ours, theirs);
                    }
                }
            }
        }
        return mine;
    }
}
