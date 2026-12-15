package dev.connerward.caravanroads.graph;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.LinkedHashSet;
import java.util.Set;

/** Mutable storage record for one graph node (village or injected). Persisted in {@link CaravanGraphState}. */
public final class NodeRecord {

    public String id;
    public BlockPos pos;
    public String type = "VILLAGE";
    public String name;                 // NameGen output; null until named
    public long villageKey;             // CR village key for village nodes; 0 for injected
    public boolean hasVillageKey;
    public boolean overnightCapable = true;
    public boolean waterAdjacent;
    public BlockPos waterAnchor;        // nullable
    public BlockPos gate;               // where the road enters this settlement (nullable until an edge is captured)
    public String gateFacing;           // cardinal Direction name (village -> gate); nullable
    public final Set<String> tags = new LinkedHashSet<>();

    public NodeRecord() {}

    public NodeRecord(String id, BlockPos pos, String type) {
        this.id = id;
        this.pos = pos;
        this.type = type;
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("id", id);
        t.putLong("pos", pos.asLong());
        t.putString("type", type);
        if (name != null) t.putString("name", name);
        if (hasVillageKey) t.putLong("villageKey", villageKey);
        t.putBoolean("overnight", overnightCapable);
        t.putBoolean("waterAdjacent", waterAdjacent);
        if (waterAnchor != null) t.putLong("waterAnchor", waterAnchor.asLong());
        if (gate != null) t.putLong("gate", gate.asLong());
        if (gateFacing != null) t.putString("gateFacing", gateFacing);
        ListTag tg = new ListTag();
        for (String s : tags) tg.add(StringTag.valueOf(s));
        t.put("tags", tg);
        return t;
    }

    public static NodeRecord load(CompoundTag t) {
        NodeRecord n = new NodeRecord();
        n.id = t.getString("id");
        n.pos = BlockPos.of(t.getLong("pos"));
        n.type = t.getString("type");
        if (t.contains("name")) n.name = t.getString("name");
        if (t.contains("villageKey")) { n.villageKey = t.getLong("villageKey"); n.hasVillageKey = true; }
        n.overnightCapable = t.getBoolean("overnight");
        n.waterAdjacent = t.getBoolean("waterAdjacent");
        if (t.contains("waterAnchor")) n.waterAnchor = BlockPos.of(t.getLong("waterAnchor"));
        if (t.contains("gate")) n.gate = BlockPos.of(t.getLong("gate"));
        if (t.contains("gateFacing")) n.gateFacing = t.getString("gateFacing");
        for (Tag tag : t.getList("tags", Tag.TAG_STRING)) n.tags.add(tag.getAsString());
        return n;
    }
}
