package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import io.github.profetgit.countryroads.plan.Edge;
import io.github.profetgit.countryroads.plan.EdgePlan;
import io.github.profetgit.countryroads.plan.Planner;
import io.github.profetgit.countryroads.route.Router;
import io.github.profetgit.countryroads.world.VillageOracle;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Set;

/**
 * {@code CaravanConfig.destinationBuildingsAreObstacles} (flag, default OFF; DECISIONS 2026-12-05 19:05, "Collingwood road:
 * R1"). {@link RoadNetworkDestinationsMixin} lifts every configured road destination out of Country Roads' obstacle oracle,
 * so a destination is not both the goal and something to route around. Side effect: the coarse route ignores the
 * destination's own buildings, and at Fort Collingwood it reached the gate from inside the fort, through five buildings.
 *
 * <p>With the flag on, the coarse route's avoid set for an edge also gets the building pieces of the edge's two ends when
 * they are configured destinations: Country Roads' own footprint {@code others} (every piece that is not a street piece,
 * which includes {@code streetElements} such as modded-town streets, squares and the fort gate, and not a terminator). Streets,
 * squares and the gate stay passable. The cells holding the two dock exits are never added, so the route can always
 * leave and reach its ends. Country Roads charges an avoided cell {@code countryroads.structCost} (3000) instead of
 * blocking it, so a route can never become impossible from this alone; it can only get dearer.
 */
@Mixin(value = Planner.class, remap = false)
public abstract class PlannerDestinationObstaclesMixin {

    @Shadow @Final private VillageOracle oracle;

    private static final ThreadLocal<Edge> CARAVANROADS$EDGE = new ThreadLocal<>();

    @Inject(method = "plan(Lio/github/profetgit/countryroads/plan/Edge;Ljava/util/List;Z[Z)Lio/github/profetgit/countryroads/plan/EdgePlan;",
            at = @At("HEAD"))
    private void caravanroads$rememberEdge(Edge e, List<EdgePlan> trunks, boolean dry, boolean[] picked,
                                          CallbackInfoReturnable<EdgePlan> cir) {
        CARAVANROADS$EDGE.set(e);
    }

    @Inject(method = "avoidCells", at = @At("RETURN"))
    private void caravanroads$destinationBuildings(int[] ja, int[] jb, double ellipse, CallbackInfoReturnable<LongOpenHashSet> cir) {
        CaravanConfig cfg = CaravanConfig.get();
        Edge e = CARAVANROADS$EDGE.get();
        LongOpenHashSet out = cir.getReturnValue();
        if (e == null || out == null) return;
        if (cfg.portKeepOutRadius > 0) caravanroads$keepOut(e, ja, jb, out, cfg.portKeepOutRadius);
        if (!cfg.destinationBuildingsAreObstacles) return;
        Set<String> ids = cfg.allDestinationIds();
        long exitA = Router.cellKey(Math.floorDiv(ja[0], Router.CELL), Math.floorDiv(ja[1], Router.CELL));
        long exitB = Router.cellKey(Math.floorDiv(jb[0], Router.CELL), Math.floorDiv(jb[1], Router.CELL));
        int added = 0;
        for (VillageOracle.Village v : new VillageOracle.Village[]{e.a(), e.b()}) {
            if (!ids.contains(v.structure().toString())) continue;
            for (BoundingBox b : this.oracle.footprint(v).others()) {
                // same cell cover and 4-block margin as Country Roads' own avoidCells (Planner.AVOID_MARGIN)
                for (int i = Math.floorDiv(b.minX() - 4, Router.CELL); i <= Math.floorDiv(b.maxX() + 4, Router.CELL); i++) {
                    for (int j = Math.floorDiv(b.minZ() - 4, Router.CELL); j <= Math.floorDiv(b.maxZ() + 4, Router.CELL); j++) {
                        long k = Router.cellKey(i, j);
                        if (k != exitA && k != exitB && out.add(k)) added++;
                    }
                }
            }
        }
        if (added > 0) {
            CaravanRoads.LOG.info("CR-R1 destination buildings: +{} avoid cells for {} -> {}", added,
                    e.a().pos().toShortString(), e.b().pos().toShortString());
        }
    }

    /**
     * Port keep-out ({@code CaravanConfig.portKeepOutRadius}): the coarse route also avoids the cells within the radius of
     * the two ends' waterside pieces and of every registered port box, so it reaches a harbour town from the land side
     * instead of along its quay. Same rules as above: avoided, not blocked; the dock exit cells are never added.
     */
    @Unique
    private void caravanroads$keepOut(Edge e, int[] ja, int[] jb, LongOpenHashSet out, int r) {
        long exitA = Router.cellKey(Math.floorDiv(ja[0], Router.CELL), Math.floorDiv(ja[1], Router.CELL));
        long exitB = Router.cellKey(Math.floorDiv(jb[0], Router.CELL), Math.floorDiv(jb[1], Router.CELL));
        java.util.List<int[]> boxes = new java.util.ArrayList<>(dev.connerward.caravanroads.crsupport.KeepOut.registered());
        for (VillageOracle.Village v : new VillageOracle.Village[]{e.a(), e.b()}) {
            boxes.addAll(dev.connerward.caravanroads.crsupport.WatersideIndex.of(this.oracle.footprint(v)));
        }
        int added = 0;
        for (int[] b : boxes) {
            for (int i = Math.floorDiv(b[0] - r, Router.CELL); i <= Math.floorDiv(b[3] + r, Router.CELL); i++) {
                for (int j = Math.floorDiv(b[2] - r, Router.CELL); j <= Math.floorDiv(b[5] + r, Router.CELL); j++) {
                    long k = Router.cellKey(i, j);
                    if (k != exitA && k != exitB && out.add(k)) added++;
                }
            }
        }
        if (added > 0) {
            CaravanRoads.LOG.info("CR-KEEPOUT route: +{} avoid cells for {} -> {}", added, e.a().pos().toShortString(),
                    e.b().pos().toShortString());
        }
    }
}
