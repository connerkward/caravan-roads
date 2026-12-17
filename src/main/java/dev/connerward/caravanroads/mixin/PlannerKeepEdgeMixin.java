package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.KeepEdge;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.Planner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import io.github.profetgit.countryroads.plan.Field;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.Arrays;
import java.util.List;

/**
 * keepEdgeBufferChunks: a plan that reaches the band around the kept/new chunk boundary is cut at the band instead of dropped.
 * The piece that still holds a village end stays (the longer one when both ends survive), pulled back so it ends on plain
 * ground outside the band; a plan with nothing worth keeping is refused. Decor, fields, camp and runs follow the cut.
 */
@Mixin(Planner.class)
public abstract class PlannerKeepEdgeMixin {
    /** Country Roads' package-private static: rebuilds the fence/hedge runs of a plan from its decor and fields. */
    @Shadow static void runs(EdgePlan p) { throw new AssertionError(); }

    @Inject(method = "plan(Lio/github/profetgit/countryroads/plan/Edge;Ljava/util/List;)Lio/github/profetgit/countryroads/plan/EdgePlan;",
            at = @At("RETURN"), cancellable = true)
    private void caravanroads$keepEdge(Edge e, List<EdgePlan> trunks, CallbackInfoReturnable<EdgePlan> cir) {
        EdgePlan p = cir.getReturnValue();
        KeepEdge k = KeepEdge.current();
        if (p == null || k == null) return;
        int n = p.x.length;
        int[] cut = k.truncate(p.x, p.z, p.hw, p.kind, EdgePlan.GROUND);
        if (cut != null && cut[0] == 0 && cut[1] == n - 1) return;
        if (cut == null) {
            long c = KeepEdge.REFUSED.incrementAndGet();
            if (c <= 40 || c % 100 == 0) {
                CaravanRoads.LOG.info("keep-edge: road {} -> {} refused, nothing of it lies outside the {}-chunk band ({} refused so far)",
                        e.a().pos().toShortString(), e.b().pos().toShortString(), k.buffer(), c);
            }
            cir.setReturnValue(null);
            return;
        }
        EdgePlan t = caravanroads$cut(p, cut[0], cut[1], k);
        long c = KeepEdge.TRUNCATED.incrementAndGet();
        if (c <= 40 || c % 100 == 0) {
            CaravanRoads.LOG.info("keep-edge: road {} -> {} cut at the band, kept points {}..{} of {} ({} cut so far); ends at {},{}",
                    e.a().pos().toShortString(), e.b().pos().toShortString(), cut[0], cut[1], n, c,
                    Math.round(cut[0] == 0 ? t.x[t.x.length - 1] : t.x[0]), Math.round(cut[0] == 0 ? t.z[t.z.length - 1] : t.z[0]));
        }
        cir.setReturnValue(t);
    }

    private static double[] caravanroads$s(double[] a, int lo, int hi) { return Arrays.copyOfRange(a, lo, hi + 1); }
    private static float[] caravanroads$s(float[] a, int lo, int hi, int n) { return a != null && a.length == n ? Arrays.copyOfRange(a, lo, hi + 1) : a; }
    private static byte[] caravanroads$s(byte[] a, int lo, int hi, int n) { return a != null && a.length == n ? Arrays.copyOfRange(a, lo, hi + 1) : a; }
    private static boolean[] caravanroads$s(boolean[] a, int lo, int hi, int n) { return a != null && a.length == n ? Arrays.copyOfRange(a, lo, hi + 1) : a; }

    private static EdgePlan caravanroads$cut(EdgePlan p, int lo, int hi, KeepEdge k) {
        int n = p.x.length;
        EdgePlan t = new EdgePlan(p.edge, caravanroads$s(p.x, lo, hi), caravanroads$s(p.z, lo, hi), caravanroads$s(p.y, lo, hi, n),
                caravanroads$s(p.hw, lo, hi, n), caravanroads$s(p.kind, lo, hi, n), caravanroads$s(p.wood, lo, hi, n), p.routeNanos);
        t.bridge = caravanroads$s(p.bridge, lo, hi, n);
        t.bridgeWood = caravanroads$s(p.bridgeWood, lo, hi, n);
        t.bridgeRise = caravanroads$s(p.bridgeRise, lo, hi, n);
        t.shared = caravanroads$s(p.shared, lo, hi, n);
        t.wet = caravanroads$s(p.wet, lo, hi, n);
        t.wetFill = caravanroads$s(p.wetFill, lo, hi, n);
        t.ground = caravanroads$s(p.ground, lo, hi, n);
        t.earth = caravanroads$s(p.earth, lo, hi, n);
        t.nameA = p.nameA; t.nameB = p.nameB; t.connA = p.connA; t.connB = p.connB;
        // decor: keep what stands beside the kept stretch and outside the band
        for (EdgePlan.Decor d : p.decor) {
            int i = caravanroads$nearest(p, d.x(), d.z());
            if (i >= lo && i <= hi && !k.inBandBlock(d.x(), d.z())) t.decor.add(d);
        }
        for (Field f : p.fields) {
            if (k.inBand(f.cx(), f.cz())) continue;
            int i = caravanroads$nearest(p, f.tx, f.tz);
            if (i >= lo && i <= hi) t.fields.add(f);
        }
        if (p.camp != null && t.touches(p.campChunk)) {
            boolean clear = true;
            for (BoundingBox b : p.campBoxes) {
                if (k.inBandBlock(b.minX(), b.minZ()) || k.inBandBlock(b.maxX(), b.maxZ())
                        || k.inBandBlock(b.minX(), b.maxZ()) || k.inBandBlock(b.maxX(), b.minZ())) clear = false;
            }
            if (clear) { t.campChunk = p.campChunk; t.camp = p.camp; t.campBoxes = p.campBoxes; }
        }
        runs(t);
        return t;
    }

    private static int caravanroads$nearest(EdgePlan p, double x, double z) {
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < p.x.length; i++) {
            double d = (p.x[i] - x) * (p.x[i] - x) + (p.z[i] - z) * (p.z[i] - z);
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }
}
