package dev.connerward.caravanroads.api;

import net.minecraft.nbt.CompoundTag;

/**
 * A per-addon NBT key/value store, namespaced per addon id and persisted as world saved data,
 * mirroring an earlier road-graph API's {@code PersistentStore}. The implementing mod backs {@link #data()} with
 * a {@code SavedData} and persists it with the world.
 */
public interface PersistentStore {

    /** The mutable root tag. Mutate it and call {@link #setDirty()}, or use the convenience methods. */
    CompoundTag data();

    /** Mark the store changed so it is written with the world. */
    void setDirty();

    default void putString(String key, String value) {
        data().putString(key, value);
        setDirty();
    }

    default String getString(String key) {
        return data().getString(key);
    }

    default void putLong(String key, long value) {
        data().putLong(key, value);
        setDirty();
    }

    default long getLong(String key) {
        return data().getLong(key);
    }

    default void putInt(String key, int value) {
        data().putInt(key, value);
        setDirty();
    }

    default int getInt(String key) {
        return data().getInt(key);
    }

    default void putBoolean(String key, boolean value) {
        data().putBoolean(key, value);
        setDirty();
    }

    default boolean getBoolean(String key) {
        return data().getBoolean(key);
    }

    default void putTag(String key, CompoundTag tag) {
        data().put(key, tag);
        setDirty();
    }

    default CompoundTag getTag(String key) {
        return data().getCompound(key);
    }

    default boolean contains(String key) {
        return data().contains(key);
    }

    default void remove(String key) {
        data().remove(key);
        setDirty();
    }
}
