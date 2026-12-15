package dev.connerward.caravanroads.farmstead;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashSet;
import java.util.Set;

/** Fields (by {@link FarmsteadRules#fieldKey}) already handled: built, or judged to have no site. Once per field. */
public final class FarmsteadData extends SavedData {
    public static final String NAME = "caravanroads_farmsteads";
    public static final SavedData.Factory<FarmsteadData> FACTORY = new SavedData.Factory<>(FarmsteadData::new, FarmsteadData::load, null);
    public final Set<Long> done = new HashSet<>();

    static FarmsteadData load(CompoundTag t, HolderLookup.Provider p) {
        FarmsteadData d = new FarmsteadData();
        for (long l : t.getLongArray("done")) d.done.add(l);
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag t, HolderLookup.Provider p) {
        t.putLongArray("done", done.stream().mapToLong(Long::longValue).toArray());
        return t;
    }
}
