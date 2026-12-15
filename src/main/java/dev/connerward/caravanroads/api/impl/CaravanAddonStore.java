// Sonnet · Claude Code · local
package dev.connerward.caravanroads.api.impl;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * World-persisted NBT store backing every addon's {@link dev.connerward.caravanroads.api.PersistentStore},
 * namespaced by addon id (one compound child per addon id). {@link PersistentStoreImpl} is a thin
 * per-addon view over this.
 */
public final class CaravanAddonStore extends SavedData {

    public static final SavedData.Factory<CaravanAddonStore> FACTORY = new SavedData.Factory<>(CaravanAddonStore::new, CaravanAddonStore::load, null);
    public static final String NAME = "countryroads_caravan_addons";

    private final CompoundTag root = new CompoundTag();

    public CaravanAddonStore() {}

    public static CaravanAddonStore get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    /** The mutable per-addon compound, created empty on first access. Mutate then call {@code setDirty()}. */
    public CompoundTag addonTag(String addonId) {
        if (!root.contains(addonId)) root.put(addonId, new CompoundTag());
        return root.getCompound(addonId);
    }

    public static CaravanAddonStore load(CompoundTag t, net.minecraft.core.HolderLookup.Provider registries) {
        CaravanAddonStore s = new CaravanAddonStore();
        for (String key : t.getAllKeys()) s.root.put(key, t.getCompound(key));
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag t, net.minecraft.core.HolderLookup.Provider registries) {
        for (String key : root.getAllKeys()) t.put(key, root.getCompound(key));
        return t;
    }
}
