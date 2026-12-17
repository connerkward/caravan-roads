package dev.connerward.caravanroads.crsupport;

import io.github.profetgit.countryroads.paint.Canvas;
import io.github.profetgit.countryroads.paint.TreeClear;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Country Roads' paint canvas with the spared boxes of {@link Spared} write-protected: a set (road, bank, fill, headroom or tree clear,
 * all go through the canvas) at a column inside a spared box is dropped. Reads, biome, surface and everything else pass through.
 */
public final class GuardedCanvas implements Canvas {
    private final Canvas in;
    private final Spared.Boxes spared;

    public GuardedCanvas(Canvas in, Spared.Boxes spared) { this.in = in; this.spared = spared; }

    private boolean blocked(BlockPos p) { return spared.blocks(p.getX(), p.getY(), p.getZ()); }

    @Override public BlockState get(BlockPos p) { return in.get(p); }
    @Override public void set(BlockPos p, BlockState s) { if (!blocked(p)) in.set(p, s); }
    @Override public void setExact(BlockPos p, BlockState s) { if (!blocked(p)) in.setExact(p, s); }
    @Override public void blockEntity(BlockEntity e) { if (!blocked(e.getBlockPos())) in.blockEntity(e); }
    @Override public Holder<Biome> biome(int x, int y, int z) { return in.biome(x, y, z); }
    @Override public int minY() { return in.minY(); }
    @Override public int surface(int x, int z) { return in.surface(x, z); }
    @Override public int maxY() { return in.maxY(); }
    @Override public ServerLevel level() { return in.level(); }
    @Override public void addEntity(Entity e) { if (!spared.blocks(e.getBlockX(), e.getBlockY(), e.getBlockZ())) in.addEntity(e); }
    @Override public void beforeRemovingLog(BlockPos p) { if (!blocked(p)) in.beforeRemovingLog(p); }
    @Override public TreeClear.Cuts cuts() { return in.cuts(); }
}
