package dev.connerward.caravanroads.atlas.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.connerward.caravanroads.atlas.AtlasOverlay;
import dev.connerward.caravanroads.atlas.OverlayGraph;
import net.minecraft.client.KeyMapping;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client side of the road graph on the Map Atlases screen. Holds the graph the server last sent, the on/off state and the key;
 * the drawing is {@link AtlasHooks}, registered only when Map Atlases is loaded. Nothing is written into any map. Stays out of
 * the way when Civ Layer is installed (it draws the same graph, with canals and place names).
 */
public final class AtlasClient {
    public static final KeyMapping TOGGLE = new KeyMapping("key.tradewind_caravan_roads.atlas", InputConstants.Type.KEYSYM, InputConstants.KEY_R, "key.categories.tradewind_caravan_roads");
    static volatile OverlayGraph graph = OverlayGraph.EMPTY;
    static volatile boolean enabled = true;

    private AtlasClient() {}

    public static void init(IEventBus modBus) {
        AtlasOverlay.clientReceive = g -> graph = g;
        if (!ModList.get().isLoaded("map_atlases") || AtlasOverlay.civLayerPresent()) return;
        modBus.addListener((RegisterKeyMappingsEvent e) -> e.register(TOGGLE));
        NeoForge.EVENT_BUS.register(new AtlasHooks());
    }
}
