package dev.connerward.caravanroads.api;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Static addon registry, mirroring an earlier road-graph API's {@code RoadAddons}. Addons register during mod
 * construction/init; the implementing mod dispatches the {@link RoadAddon} hooks to everything
 * registered here. Registering does not require the implementing mod to be present — a consumer can
 * register unconditionally, and the hooks simply never fire if nothing drives them.
 */
public final class RoadAddons {

    private RoadAddons() {}

    private static final CopyOnWriteArrayList<RoadAddon> REGISTERED = new CopyOnWriteArrayList<>();

    public static void registerAddon(RoadAddon addon) {
        if (addon != null) {
            REGISTERED.addIfAbsent(addon);
        }
    }

    /** The registered addons, in registration order, for the implementing mod to dispatch to. */
    public static List<RoadAddon> registered() {
        return List.copyOf(REGISTERED);
    }
}
