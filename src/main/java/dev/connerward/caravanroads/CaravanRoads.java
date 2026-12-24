package dev.connerward.caravanroads;

import dev.connerward.caravanroads.noload.CrNoLoad;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Caravan Roads — a server-side add-on for <b>Country Roads</b> that exposes its village road
 * network as a persisted, queryable graph with a public add-on API (the layer an earlier road-graph API /
 * Caravan Encounters build on). It observes Country Roads' own planning + painting via capture mixins
 * and never alters how roads are generated or painted. One runtime fix ({@code noload/CrNoLoad}): Country Roads'
 * road-column lookups no longer wait on the server thread for chunks that are still generating. All graph state lives
 * in world SavedData and a {@code graph.json} export.
 *
 * <p>Lifecycle is driven entirely off the NeoForge event bus (no Country Roads code is modified to
 * call us) — the exact hooks the fork wired in-line are reproduced here as independent subscribers.
 */
@Mod(CaravanRoads.MODID)
public final class CaravanRoads {

    public static final String MODID = "tradewind_caravan_roads";
    public static final Logger LOG = LoggerFactory.getLogger("tradewind_caravan_roads");

    public CaravanRoads(net.neoforged.bus.api.IEventBus modBus) {
        NeoForge.EVENT_BUS.register(this);
        // Road graph on the Map Atlases screen: server sends it to clients that have the mod, the client draws it when Map Atlases is loaded.
        dev.connerward.caravanroads.atlas.AtlasOverlay atlas = new dev.connerward.caravanroads.atlas.AtlasOverlay();
        dev.connerward.caravanroads.atlas.AtlasOverlay.init(modBus);
        NeoForge.EVENT_BUS.register(atlas);
        LOG.info("Caravan Roads loaded — graph capture add-on for Country Roads");
    }

    /** Before spawn-area generation (ServerStartingEvent is too late: the spawn roads would be planned without the keep rules). */
    @SubscribeEvent
    public void onServerAboutToStart(ServerAboutToStartEvent event) {
        dev.connerward.caravanroads.crsupport.KeepGround kg = dev.connerward.caravanroads.crsupport.KeepGround.load(
                event.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT));
        dev.connerward.caravanroads.crsupport.KeepGround.setCurrent(kg);
        LOG.info("keep-ground table (MM-D507): {}", kg == null ? "none in this world, keep rules off" : kg.size() + " kept chunks");
        int buf = dev.connerward.caravanroads.CaravanConfig.get().keepEdgeBufferChunks;
        dev.connerward.caravanroads.crsupport.KeepEdge ke = kg == null ? null : dev.connerward.caravanroads.crsupport.KeepEdge.build(kg.keys(), buf);
        dev.connerward.caravanroads.crsupport.KeepEdge.setCurrent(ke);
        dev.connerward.caravanroads.crsupport.KeepEdge.REFUSED.set(0);
        dev.connerward.caravanroads.crsupport.KeepEdge.TRUNCATED.set(0);
        LOG.info("keep-edge buffer: {} chunks ({} blocks), {} buffered chunks{}", buf, buf * 16, ke == null ? 0 : ke.bandChunks(), ke == null ? " (off)" : "");
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        CaravanServer.set(event.getServer());
        CaravanInit.onServerStarting(event.getServer());
        // Load the overworld graph now so the planner-thread name hook sees existing names before the first plan.
        dev.connerward.caravanroads.graph.CaravanGraphState.get(event.getServer().overworld());
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        CaravanInit.registerCommands(event.getDispatcher());
        CrNoLoad.register(event.getDispatcher());
        dev.connerward.caravanroads.bridges.Drawbridges.register(event.getDispatcher());
        dev.connerward.caravanroads.crsupport.SpawnGate.register(event.getDispatcher());
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        if (CaravanServer.server() != null) {
            CaravanInit.serverTick(CaravanServer.server());
            CrNoLoad.tick(CaravanServer.server());
            dev.connerward.caravanroads.crsupport.RoadClear.tick(CaravanServer.server());
            dev.connerward.caravanroads.graph.SpawnRoads.tick(CaravanServer.server());
            dev.connerward.caravanroads.bridges.Drawbridges.tick(CaravanServer.server());
            dev.connerward.caravanroads.farmstead.Farmstead.tick(CaravanServer.server());
            dev.connerward.caravanroads.farmstead.RoadBuilding.tick(CaravanServer.server());
            dev.connerward.caravanroads.graph.TraversalChecker.tick(CaravanServer.server());
        }
    }

    /**
     * A chunk that finished generating (or loading) as a full LevelChunk. Country Roads copies its road
     * columns onto the LevelChunk when the ProtoChunk is promoted, so a chunk generated this session is
     * painted from the graph's view right now, with no save or reload needed. (Country Roads' own
     * {@code ChunkDataHooks.loaded} only fires for chunks read from disk and {@code saved} early-returns.)
     */
    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (event.getChunk() instanceof LevelChunk lc && lc.getLevel() instanceof ServerLevel sl) {
            dev.connerward.caravanroads.graph.CaravanHooks.onChunkPainted(sl, lc);
            dev.connerward.caravanroads.graph.TraversalChecker.onChunkLoad(sl, lc);
            if (sl == sl.getServer().overworld()) dev.connerward.caravanroads.crsupport.RoadClear.touched(lc.getPos());
        }
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        dev.connerward.caravanroads.crsupport.OracleStore.stop();
        dev.connerward.caravanroads.graph.SpawnRoads.clear();
        dev.connerward.caravanroads.graph.TraversalChecker.clear();
        dev.connerward.caravanroads.crsupport.SpawnGate.clear();
        dev.connerward.caravanroads.bridges.Drawbridges.clear();
        dev.connerward.caravanroads.farmstead.Farmstead.clear();
        dev.connerward.caravanroads.farmstead.RoadBuilding.clear();
        CaravanServer.clear();
        dev.connerward.caravanroads.graph.CaravanGraphState.clearLive();
        CrNoLoad.clear();
        dev.connerward.caravanroads.crsupport.RoadClear.clear();
        dev.connerward.caravanroads.crsupport.KeepOut.clearRegistered();
        dev.connerward.caravanroads.crsupport.KeepGround.setCurrent(null);
        dev.connerward.caravanroads.crsupport.KeepEdge.setCurrent(null);
    }
}
