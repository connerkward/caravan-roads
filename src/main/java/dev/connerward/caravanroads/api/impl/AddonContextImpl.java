// Sonnet · Claude Code · local
package dev.connerward.caravanroads.api.impl;

import dev.connerward.caravanroads.api.AddonContext;
import dev.connerward.caravanroads.api.PersistentStore;

/** {@link AddonContext} handed to {@code RoadAddon#onRegister} by {@code CaravanInit}. */
public final class AddonContextImpl implements AddonContext {

    private final String addonId;
    private final PersistentStore store;

    public AddonContextImpl(String addonId, PersistentStore store) {
        this.addonId = addonId;
        this.store = store;
    }

    @Override
    public String addonId() {
        return addonId;
    }

    @Override
    public PersistentStore store() {
        return store;
    }
}
