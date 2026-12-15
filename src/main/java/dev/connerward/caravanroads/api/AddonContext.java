package dev.connerward.caravanroads.api;

/**
 * Handed to a {@link RoadAddon#onRegister(AddonContext)}, mirroring an earlier road-graph API's
 * {@code AddonContext}: the addon's id and its per-addon {@link PersistentStore}. Graph reads go
 * through the static {@link CaravanCore} facade (which needs a {@link net.minecraft.server.level.ServerLevel}).
 */
public interface AddonContext {

    String addonId();

    PersistentStore store();
}
