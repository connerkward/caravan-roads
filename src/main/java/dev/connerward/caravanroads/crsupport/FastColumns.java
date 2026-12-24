package dev.connerward.caravanroads.crsupport;

import io.github.profetgit.countryroads.mixin.NoiseBasedChunkGeneratorAccessor;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;

import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * Ground and water height of the terrain columns in one noise cell, with the same answers as Country Roads'
 * {@code BatchColumns.column} (same noise chunk, same top-down scan) but cheaper:
 * <ul>
 *   <li>all {@code cellWidth}^2 columns of the cell share the 2x2 corner columns the noise chunk evaluates, so a cell costs about
 *       what one column costs;</li>
 *   <li>the noise chunk may start at {@code yHint} (a level well under the neighbouring ground) instead of the world floor:
 *       the scan finds the highest solid block from the top, so the levels under it never mattered. A column whose first solid
 *       block is not inside the window is redone over the full height.</li>
 * </ul>
 * The values come from the same density functions at the same positions, so they are equal; {@code fastColumnsVerify} proves
 * it on the running world.
 */
public final class FastColumns {
    private FastColumns() {}

    public static final ThreadLocal<Boolean> NONSPARSE = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static final Method BUILD, STATE;
    private static final boolean OK;

    static {
        Method b = null, s = null;
        boolean ok = false;
        try {
            Class<?> bc = Class.forName("io.github.profetgit.countryroads.world.BatchColumns");
            b = bc.getDeclaredMethod("build", int.class, RandomState.class, int.class, int.class, NoiseSettings.class,
                    NoiseGeneratorSettings.class, Aquifer.FluidPicker.class);
            b.setAccessible(true);
            s = Class.forName("io.github.profetgit.countryroads.world.BatchColumns$ChunkNoise").getDeclaredMethod("state");
            s.setAccessible(true);
            ok = true;
        } catch (Throwable t) {
            org.slf4j.LoggerFactory.getLogger("caravanroads/fastcolumns").warn("fast columns off: {}", t.toString());
        }
        BUILD = b;
        STATE = s;
        OK = ok;
    }

    public static boolean available(ChunkGenerator g) {
        return OK && g instanceof NoiseBasedChunkGenerator;
    }

    /** Width of a noise cell in blocks (4 in the overworld). */
    public static int cellWidth(ChunkGenerator g, LevelHeightAccessor level) {
        NoiseGeneratorSettings st = ((NoiseBasedChunkGenerator) g).generatorSettings().value();
        return st.noiseSettings().clampToHeightAccessor(level).getCellWidth();
    }

    /**
     * Fills {@code ground}/{@code water} (index {@code zInCell * cw + xInCell}) for the cell holding (x, z): all its columns,
     * or only (x, z)'s when {@code whole} is false. {@code yHint} is a block height at least a cell under the true ground, or
     * {@link Integer#MIN_VALUE} for none. Returns false when the generator is not a plain noise generator.
     */
    public static boolean cell(ChunkGenerator generator, LevelHeightAccessor level, RandomState rs, int x, int z, boolean whole,
                               int yHint, int[] ground, int[] water) {
        if (!available(generator)) return false;
        NoiseBasedChunkGenerator ng = (NoiseBasedChunkGenerator) generator;
        NoiseGeneratorSettings settings = ng.generatorSettings().value();
        NoiseSettings full = settings.noiseSettings().clampToHeightAccessor(level);
        int cw = full.getCellWidth(), ch = full.getCellHeight();
        if (cw <= 0 || ch <= 0 || full.height() <= 0) return false;
        Aquifer.FluidPicker fluid = ((NoiseBasedChunkGeneratorAccessor) ng).countryroads$globalFluidPicker().get();
        BlockState defaultState = settings.defaultBlock();
        int x0 = Math.floorDiv(x, cw) * cw, z0 = Math.floorDiv(z, cw) * cw;
        boolean[] want = new boolean[cw * cw];
        if (whole) Arrays.fill(want, true); else want[Math.floorMod(z, cw) * cw + Math.floorMod(x, cw)] = true;
        int floor = level.getMinBuildHeight();
        try {
            if (yHint != Integer.MIN_VALUE) {
                int yb = Math.max(full.minY(), Math.floorDiv(yHint, ch) * ch);
                if (yb > full.minY() + ch) {
                    NoiseSettings win = new NoiseSettings(yb, full.minY() + full.height() - yb, full.noiseSizeHorizontal(), full.noiseSizeVertical());
                    if (scan(rs, settings, fluid, defaultState, win, cw, ch, x0, z0, want, ground, water, floor)) return true;
                }
            }
            if (!scan(rs, settings, fluid, defaultState, full, cw, ch, x0, z0, want, ground, water, floor)) {
                throw new IllegalStateException("full-height scan left a column unfinished");
            }
            return true;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** One pass over the noise window; false if some wanted column had no solid block inside it. */
    private static boolean scan(RandomState rs, NoiseGeneratorSettings settings, Aquifer.FluidPicker fluid, BlockState defaultState,
                                NoiseSettings ns, int cw, int ch, int x0, int z0, boolean[] want, int[] ground, int[] water, int floor)
            throws ReflectiveOperationException {
        int cellMinY = Math.floorDiv(ns.minY(), ch), cellCountY = Math.floorDiv(ns.height(), ch);
        NoiseChunk nc = (NoiseChunk) BUILD.invoke(null, 1, rs, x0, z0, ns, settings, fluid);
        nc.initializeForFirstCellX();
        nc.advanceCellX(0);
        int left = 0;
        boolean[] done = new boolean[cw * cw];
        for (int i = 0; i < want.length; i++) {
            if (want[i]) { left++; ground[i] = floor; water[i] = Integer.MIN_VALUE; }
        }
        for (int cellY = cellCountY - 1; cellY >= 0 && left > 0; cellY--) {
            nc.selectCellYZ(cellY, 0);
            for (int yInCell = ch - 1; yInCell >= 0 && left > 0; yInCell--) {
                int posY = (cellMinY + cellY) * ch + yInCell;
                nc.updateForY(posY, (double) yInCell / ch);
                for (int zi = 0; zi < cw; zi++) {
                    for (int xi = 0; xi < cw; xi++) {
                        int c = zi * cw + xi;
                        if (!want[c] || done[c]) continue;
                        nc.updateForX(x0 + xi, (double) xi / cw);
                        nc.updateForZ(z0 + zi, (double) zi / cw);
                        BlockState st = (BlockState) STATE.invoke(nc);
                        if (st == null) st = defaultState;
                        if (st.isAir()) continue;
                        if (!st.getFluidState().isEmpty()) {
                            if (water[c] == Integer.MIN_VALUE) water[c] = posY;
                            continue;
                        }
                        ground[c] = posY;
                        done[c] = true;
                        left--;
                    }
                }
            }
        }
        nc.stopInterpolation();
        if (left > 0) return false;
        for (int i = 0; i < want.length; i++) if (want[i] && water[i] == Integer.MIN_VALUE) water[i] = ground[i];
        return true;
    }
}
