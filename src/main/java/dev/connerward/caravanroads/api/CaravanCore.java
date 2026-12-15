package dev.connerward.caravanroads.api;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Static facade for reading and injecting into the road graph, mirroring an earlier road-graph API's
 * {@code RoadCore}. The implementing mod installs a {@link CoreProvider} at init via
 * {@link #setProvider(CoreProvider)}.
 *
 * <p><b>Inert-when-absent:</b> when no provider is installed (the implementing mod is not loaded),
 * {@link #isAvailable()} returns false and the accessors return {@code null}. Consumers must gate on
 * {@link #isAvailable()} (or a mod-presence check) before calling — this keeps a consumer loading
 * cleanly when the graph mod is absent.
 */
public final class CaravanCore {

    private CaravanCore() {}

    private static volatile CoreProvider provider;

    /** Called once by the implementing mod during init. */
    public static void setProvider(CoreProvider p) {
        provider = p;
    }

    public static boolean isAvailable() {
        return provider != null;
    }

    public static RoadGraphView graph(ServerLevel level) {
        CoreProvider p = provider;
        return p == null ? null : p.graph(level);
    }

    public static PathView paths(ServerLevel level) {
        CoreProvider p = provider;
        return p == null ? null : p.paths(level);
    }

    public static DecorView decor(ServerLevel level) {
        CoreProvider p = provider;
        return p == null ? null : p.decor(level);
    }

    public static EndpointApi endpoints(ServerLevel level) {
        CoreProvider p = provider;
        return p == null ? null : p.endpoints(level);
    }

    /**
     * Re-stamp the destination name on a Country Roads gallows sign. Rewrites the FRONT text so the
     * destination-name line (line index 1) becomes {@code destName}, while preserving line index 2
     * (the "&lt;n&gt; blocks" distance line), the other front lines, the entire back text, and the
     * waxed state exactly. No blocks or items are created and stock CR behaviour is unchanged — only
     * the sign's front text is rewritten.
     *
     * <p>Caller must ensure this runs on the server thread. Returns {@code true} iff a sign block
     * entity was found at {@code signPos} and its front text was rewritten.
     *
     * <p>Never forces a chunk load: returns {@code false} without touching the world when the sign's
     * chunk is not currently loaded. Callers that need to tell "not loaded" from "no sign there" can
     * check {@link #isSignChunkLoaded(ServerLevel, BlockPos)} first.
     */
    public static boolean restampSign(ServerLevel level, BlockPos signPos, String destName) {
        if (level == null || signPos == null || destName == null) return false;
        if (!isSignChunkLoaded(level, signPos)) return false;
        BlockEntity be = level.getBlockEntity(signPos);
        if (!(be instanceof SignBlockEntity sign)) return false;
        // setMessage returns a new SignText keeping every other line (incl. line 2 distance) and
        // the glowing/colour state; setText(front=true) leaves back text and waxed state untouched.
        SignText front = sign.getFrontText();
        SignText updated = front.setMessage(1, Component.literal(destName));
        sign.setText(updated, true);
        sign.setChanged();
        BlockState state = level.getBlockState(signPos);
        level.sendBlockUpdated(signPos, state, state, Block.UPDATE_ALL);
        return true;
    }

    /** True iff the chunk holding {@code pos} is already loaded (full). Never loads it. Server thread only. */
    public static boolean isSignChunkLoaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }
}
