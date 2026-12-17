// Sonnet · Claude Code · local
package dev.connerward.caravanroads;

import com.mojang.brigadier.CommandDispatcher;
import dev.connerward.caravanroads.api.AddonContext;
import dev.connerward.caravanroads.api.CaravanCore;
import dev.connerward.caravanroads.api.RoadAddon;
import dev.connerward.caravanroads.api.RoadAddons;
import dev.connerward.caravanroads.api.impl.AddonContextImpl;
import dev.connerward.caravanroads.api.impl.CaravanAddonStore;
import dev.connerward.caravanroads.api.impl.CaravanCoreProviderImpl;
import dev.connerward.caravanroads.api.impl.PersistentStoreImpl;
import dev.connerward.caravanroads.graph.CaravanGraphState;
import dev.connerward.caravanroads.graph.GraphBackfill;
import dev.connerward.caravanroads.graph.GraphCommands;
import dev.connerward.caravanroads.impl.InjectionBridgeImpl;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Caravan Fork (Phase 2) init orchestrator. Wires the {@link CaravanCoreProviderImpl} into the
 * public {@link CaravanCore} facade, installs the Phase-1 {@link InjectionBridgeImpl}, forwards the
 * {@link CaravanGraphState} change feed to every registered {@link RoadAddon}, runs each addon's
 * {@code onRegister}, and (when enabled) runs the Phase-1 backfill. Called additively from
 * {@code CountryRoads}'s own lifecycle methods — never changes Country Roads' own behaviour.
 */
public final class CaravanInit {

    private static final Logger LOG = LoggerFactory.getLogger("countryroads/caravan");

    private CaravanInit() {}

    public static void onServerStarting(MinecraftServer server) {
        CaravanConfig config = CaravanConfig.get();
        dev.connerward.caravanroads.crsupport.DatapackShadow.check(server, LOG);
        InjectionBridgeImpl.install();
        CaravanCore.setProvider(new CaravanCoreProviderImpl());

        CaravanGraphState.addListener((level, changedNodes, changedEdges) -> {
            for (RoadAddon addon : RoadAddons.registered()) {
                try {
                    addon.onGraphChanged(level, changedNodes, changedEdges);
                } catch (Exception ex) {
                    LOG.warn("Caravan addon {} threw in onGraphChanged", addon.id(), ex);
                }
            }
        });

        ServerLevel overworld = server.overworld();
        CaravanAddonStore addonStore = CaravanAddonStore.get(overworld);
        for (RoadAddon addon : RoadAddons.registered()) {
            try {
                AddonContext ctx = new AddonContextImpl(addon.id(), new PersistentStoreImpl(addonStore, addon.id()));
                addon.onRegister(ctx);
            } catch (Exception ex) {
                LOG.warn("Caravan addon {} threw in onRegister", addon.id(), ex);
            }
        }

        if (config.backfill) {
            try {
                GraphBackfill.start(overworld); // background thread; never blocks server start
            } catch (Exception ex) {
                LOG.warn("Caravan graph backfill failed", ex);
            }
        }
    }

    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        GraphCommands.register(dispatcher);
        dev.connerward.caravanroads.graph.ShipGateTrial.register(dispatcher);
    }

    public static void serverTick(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        for (RoadAddon addon : RoadAddons.registered()) {
            try {
                addon.onServerTick(overworld);
            } catch (Exception ex) {
                LOG.warn("Caravan addon {} threw in onServerTick", addon.id(), ex);
            }
        }
    }
}
