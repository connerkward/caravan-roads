// Sonnet · Claude Code · local
package dev.connerward.caravanroads.api.impl;

import dev.connerward.caravanroads.api.PersistentStore;
import net.minecraft.nbt.CompoundTag;

/** Per-addon {@link PersistentStore} view over {@link CaravanAddonStore}, namespaced by addon id. */
public final class PersistentStoreImpl implements PersistentStore {

    private final CaravanAddonStore store;
    private final String addonId;

    public PersistentStoreImpl(CaravanAddonStore store, String addonId) {
        this.store = store;
        this.addonId = addonId;
    }

    @Override
    public CompoundTag data() {
        return store.addonTag(addonId);
    }

    @Override
    public void setDirty() {
        store.setDirty();
    }
}
