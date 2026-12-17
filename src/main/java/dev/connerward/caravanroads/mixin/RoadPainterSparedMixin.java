package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.GuardedCanvas;
import dev.connerward.caravanroads.crsupport.PieceGuard;
import dev.connerward.caravanroads.crsupport.RealStarts;
import dev.connerward.caravanroads.crsupport.Spared;
import io.github.profetgit.countryroads.paint.Canvas;
import io.github.profetgit.countryroads.paint.RoadPainter;
import io.github.profetgit.countryroads.plan.ChunkMask;
import io.github.profetgit.countryroads.world.RoadColumns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;
import java.util.function.IntBinaryOperator;

/**
 * {@code CaravanConfig.spareAllStructures}, paint half: the painter's canvas is wrapped so that no road, bank, fill, headroom clear or
 * tree cut is written inside the spared boxes {@link RoadNetworkPieceGuardMixin} recorded for the chunk's mask. The mask half already
 * dropped the road columns there; this stops what the painter does BESIDE a road column (banks, verge, scatter, headroom of a
 * neighbouring cut) from reaching a structure.
 */
@Mixin(value = RoadPainter.class, remap = false)
public abstract class RoadPainterSparedMixin {

    @ModifyVariable(method = "paint(Lio/github/profetgit/countryroads/paint/Canvas;Lio/github/profetgit/countryroads/plan/ChunkMask;Lio/github/profetgit/countryroads/world/RoadColumns;Ljava/util/function/IntBinaryOperator;Lio/github/profetgit/countryroads/paint/RoadPainter$Neighbours;)I",
            at = @At("HEAD"), argsOnly = true, index = 0, require = 1)
    private static Canvas caravanroads$guardCanvas(Canvas canvas, Canvas c2, ChunkMask m, RoadColumns cols, IntBinaryOperator neighbourTop,
                                                    RoadPainter.Neighbours neighbours) {
        if (m == null || !CaravanConfig.get().spareAllStructures) return canvas;
        Spared.Boxes b = Spared.of(m);
        RealStarts.ForChunk real = RealStarts.of(m.cx, m.cz);
        List<int[]> rb = real == null ? List.of() : real.boxes();
        if (real == null && canvas.level() != null) {   // retrofit of an already generated chunk: starts from the chunks loaded now
            try {
                rb = RealStarts.collectLoaded(canvas.level(), new net.minecraft.world.level.ChunkPos(m.cx, m.cz));
            } catch (RuntimeException e) {
                rb = List.of();
            }
        }
        if (!rb.isEmpty() && m.any()) {
            // real starts, read by ChunkGeneratorRealStartsMixin: drop the road columns that sit on them (mask half), keep the boxes for the canvas
            double[] surface = new double[256];
            synchronized (m) {
                for (int i = 0; i < 256; i++) surface[i] = m.in[i] == Float.NEGATIVE_INFINITY ? 0 : m.surface(i);
                int n = PieceGuard.spareReal(m.cx, m.cz, m.in, surface, rb);
                if (n > 0) {
                    CaravanRoads.LOG.info("CR-SPARE-REAL chunk {},{}: {} road columns on real structure boxes left unpainted", m.cx, m.cz, n);
                }
            }
        }
        if (b == null && rb.isEmpty()) return canvas;
        Spared.Boxes all = new Spared.Boxes(b == null ? List.of() : b.boxes(), b == null ? k -> false : b.exempt(), rb);
        return new GuardedCanvas(canvas, all);
    }
}
