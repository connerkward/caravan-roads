package dev.connerward.caravanroads;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/**
 * Holds the running {@link MinecraftServer} so the capture mixins (which run on Country Roads'
 * planner-pool threads, where there is no handy level reference) can resolve the overworld to
 * marshal their graph writes onto. Country Roads plans and paints roads in the overworld only, so
 * the overworld is the correct — and only — level the plan/sign capture needs. Set on
 * {@code ServerStartingEvent}, cleared on {@code ServerStoppingEvent}.
 */
public final class CaravanServer {

    private static volatile MinecraftServer SERVER;

    private CaravanServer() {}

    public static void set(MinecraftServer server) { SERVER = server; }

    public static void clear() { SERVER = null; }

    public static MinecraftServer server() { return SERVER; }

    public static ServerLevel overworld() {
        MinecraftServer s = SERVER;
        return s == null ? null : s.overworld();
    }
}
