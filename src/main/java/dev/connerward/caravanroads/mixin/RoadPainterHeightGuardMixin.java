package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.HeightGuard;
import dev.connerward.caravanroads.crsupport.KeepGround;
import dev.connerward.caravanroads.crsupport.KeepRoads;
import dev.connerward.caravanroads.crsupport.SeaRule;
import io.github.profetgit.countryroads.paint.Canvas;
import io.github.profetgit.countryroads.paint.RoadPainter;
import io.github.profetgit.countryroads.plan.ChunkMask;
import io.github.profetgit.countryroads.world.RoadColumns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntBinaryOperator;

/**
 * {@code CaravanConfig.roadHeightGuard}: before a chunk is painted, ordinary road columns planned far above or below the
 * chunk's real surface are left unpainted (see {@link HeightGuard}). Fixes the "viaduct to nowhere" at 1479 77 -905
 * (pack-candidate-1214): road planned at y 118-129 from a noise estimate over real ground at ~y 69.
 */
@Mixin(value = RoadPainter.class, remap = false)
public abstract class RoadPainterHeightGuardMixin {
    private static final AtomicLong CARAVANROADS$CHUNKS = new AtomicLong();
    private static final AtomicLong CARAVANROADS$COLS = new AtomicLong();

    /** MM-D507: never paint on water columns of kept chunks unless the piece is a real bridge. Runs before the height guard. */
    @Inject(method = "paint(Lio/github/profetgit/countryroads/paint/Canvas;Lio/github/profetgit/countryroads/plan/ChunkMask;Lio/github/profetgit/countryroads/world/RoadColumns;Ljava/util/function/IntBinaryOperator;Lio/github/profetgit/countryroads/paint/RoadPainter$Neighbours;)I",
            at = @At("HEAD"), require = 1)
    private static void caravanroads$keepNoWater(Canvas canvas, ChunkMask m, RoadColumns cols, IntBinaryOperator neighbourTop,
                                                 RoadPainter.Neighbours neighbours, CallbackInfoReturnable<Integer> cir) {
        KeepGround g = KeepGround.current();
        if (g == null || m == null || !m.any() || !g.isKept(m.cx, m.cz) || !CaravanConfig.get().keepNoPaintOnWater) return;
        synchronized (m) {
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    int i = ChunkMask.idx(lx, lz);
                    if (m.in[i] == Float.NEGATIVE_INFINITY) continue;
                    if (KeepRoads.skipPaint(g, (m.cx << 4) + lx, (m.cz << 4) + lz, m.kind[i])) m.in[i] = Float.NEGATIVE_INFINITY;
                }
            }
        }
    }

    /** MM-D511: backstop for the sea rule in every chunk: a ground road column whose real surface is water is never painted (no dirt causeway). */
    @Inject(method = "paint(Lio/github/profetgit/countryroads/paint/Canvas;Lio/github/profetgit/countryroads/plan/ChunkMask;Lio/github/profetgit/countryroads/world/RoadColumns;Ljava/util/function/IntBinaryOperator;Lio/github/profetgit/countryroads/paint/RoadPainter$Neighbours;)I",
            at = @At("HEAD"))
    private static void caravanroads$seaNoFill(Canvas canvas, ChunkMask m, RoadColumns cols, IntBinaryOperator neighbourTop,
                                               RoadPainter.Neighbours neighbours, CallbackInfoReturnable<Integer> cir) {
        if (m == null || !m.any() || !CaravanConfig.get().seaRules) return;
        synchronized (m) {
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    int i = ChunkMask.idx(lx, lz);
                    if (!(m.in[i] >= 0.0f) || m.kind[i] == SeaRule.BRIDGE || m.kind[i] == SeaRule.TUNNEL || m.conn[i]) continue;
                    int x = (m.cx << 4) + lx, z = (m.cz << 4) + lz;
                    int top = canvas.surface(x, z);
                    boolean wet = !canvas.get(new net.minecraft.core.BlockPos(x, top - 1, z)).getFluidState().isEmpty()
                            || !canvas.get(new net.minecraft.core.BlockPos(x, top, z)).getFluidState().isEmpty();
                    if (SeaRule.skipPaint(m.kind[i], wet)) m.in[i] = Float.NEGATIVE_INFINITY;
                }
            }
        }
    }

    @Inject(method = "paint(Lio/github/profetgit/countryroads/paint/Canvas;Lio/github/profetgit/countryroads/plan/ChunkMask;Lio/github/profetgit/countryroads/world/RoadColumns;Ljava/util/function/IntBinaryOperator;Lio/github/profetgit/countryroads/paint/RoadPainter$Neighbours;)I",
            at = @At("HEAD"))
    private static void caravanroads$heightGuard(Canvas canvas, ChunkMask m, RoadColumns cols, IntBinaryOperator neighbourTop,
                                                 RoadPainter.Neighbours neighbours, CallbackInfoReturnable<Integer> cir) {
        CaravanConfig cfg = CaravanConfig.get();
        if (!cfg.roadHeightGuard || m == null || !m.any()) return;
        int[] real = new int[256];
        double[] planned = new double[256];
        for (int lz = 0; lz < 16; lz++) {
            for (int lx = 0; lx < 16; lx++) {
                int i = ChunkMask.idx(lx, lz);
                if (m.in[i] == Float.NEGATIVE_INFINITY) continue;
                real[i] = canvas.surface((m.cx << 4) + lx, (m.cz << 4) + lz);
                planned[i] = m.surface(i);
            }
        }
        int n;
        String sample = null;
        synchronized (m) {
            if (CARAVANROADS$CHUNKS.get() < 12) {
                for (int i = 0; i < 256 && sample == null; i++) {
                    if (m.in[i] >= 0.0f && m.kind[i] == HeightGuard.KIND_ROAD && !m.conn[i]
                            && HeightGuard.mismatch(planned[i], real[i] - 1, cfg.roadHeightGuardAbove, cfg.roadHeightGuardBelow)) {
                        sample = "col " + ((m.cx << 4) + (i & 15)) + "," + ((m.cz << 4) + (i >> 4)) + " in=" + m.in[i] + " planned=" + planned[i] + " real=" + real[i];
                    }
                }
            }
            n = HeightGuard.guard(m.in, m.kind, m.conn, planned, real, cfg.roadHeightGuardAbove, cfg.roadHeightGuardBelow, cfg.roadHeightGuardMinRun);
        }
        if (n > 0) {
            long total = CARAVANROADS$COLS.addAndGet(n);
            long chunks = CARAVANROADS$CHUNKS.incrementAndGet();
            if (chunks <= 40 || chunks % 100 == 0) {
                CaravanRoads.LOG.info("CR-HEIGHTGUARD chunk {},{}: {} road columns planned >{} above or >{} below the real surface left unpainted ({} in {} chunks so far)",
                        m.cx, m.cz, n, cfg.roadHeightGuardAbove, cfg.roadHeightGuardBelow, total, chunks);
            if (sample != null) CaravanRoads.LOG.info("CR-HEIGHTGUARD sample {}", sample);
            }
        }
    }
}
