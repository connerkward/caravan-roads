package dev.connerward.caravanroads.mixin;

import dev.connerward.caravanroads.CaravanConfig;
import dev.connerward.caravanroads.CaravanRoads;
import dev.connerward.caravanroads.crsupport.CityGuard;
import dev.connerward.caravanroads.crsupport.CityRoute;
import dev.connerward.caravanroads.crsupport.LostCitiesBridge;
import io.github.profetgit.countryroads.plan.ChunkMask;
import io.github.profetgit.countryroads.plan.RoadNetwork;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * {@code CaravanConfig.lostCitiesKeepOut} (default on, no-op without Lost Cities): clears every road column of a chunk
 * Lost Cities generates as a city chunk, so Country Roads ends a road at the city's edge instead of painting a cobblestone
 * band over the city's floors and streets (docs/TODO.md "Lost Cities awareness"; seen at 362 98 -1846, pack-candidate-1214).
 */
@Mixin(value = RoadNetwork.class, remap = false)
public abstract class RoadNetworkLostCitiesMixin {
    @Shadow @Final public ServerLevel level;

    @Unique private static final Set<ChunkMask> CARAVANROADS$DONE = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    @Unique private static final AtomicLong CARAVANROADS$CHUNKS = new AtomicLong();

    @Inject(method = "mask(II)Lio/github/profetgit/countryroads/plan/ChunkMask;", at = @At("RETURN"))
    private void caravanroads$lostCities(int cx, int cz, CallbackInfoReturnable<ChunkMask> cir) {
        ChunkMask m = cir.getReturnValue();
        if (m == null || !m.any() || m == ChunkMask.EMPTY) return;
        if (!CaravanConfig.get().lostCitiesKeepOut || !LostCitiesBridge.present()) return;
        synchronized (m) {
            if (CARAVANROADS$DONE.contains(m)) return;
            CityGuard.Cities cities = (x, z) -> LostCitiesBridge.isCity(this.level, x, z);
            int n = CityGuard.clear(cx, cz, m.in, cities);
            // lostCitiesRouteAround: a run left touching the city's side is a stub; clear it rather than leave a dead end
            int stub = CaravanConfig.get().lostCitiesRouteAround ? CityRoute.trimStubs(cx, cz, m.in, cities) : 0;
            if (stub > 0) {
                CaravanRoads.LOG.info("CR-LOSTCITY stub chunk {},{}: {} road columns of a run ending at a city cleared", cx, cz, stub);
            }
            if (n > 0) {
                long c = CARAVANROADS$CHUNKS.incrementAndGet();
                if (c <= 40 || c % 100 == 0) {
                    CaravanRoads.LOG.info("CR-LOSTCITY chunk {},{}: {} road columns in a Lost Cities city chunk left unpainted ({} chunks so far)", cx, cz, n, c);
                }
            }
            CARAVANROADS$DONE.add(m);
        }
    }
}
