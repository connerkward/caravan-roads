package dev.connerward.caravanroads.crsupport;

import java.util.ArrayList;
import java.util.List;

/** Pure region-border maths for {@link RegionWarm}. */
public final class RegionBorder {
    private RegionBorder() {}

    /** Region coordinates {rx, rz} of the neighbours of chunk (cx,cz)'s region that lie within edgeChunks of the chunk. */
    public static List<int[]> neighbours(int cx, int cz, int edgeChunks) {
        int rx = cx >> 5, rz = cz >> 5, lx = cx & 31, lz = cz & 31;
        int dx = lx < edgeChunks ? -1 : (31 - lx) < edgeChunks ? 1 : 0;
        int dz = lz < edgeChunks ? -1 : (31 - lz) < edgeChunks ? 1 : 0;
        List<int[]> out = new ArrayList<>(3);
        if (dx != 0) out.add(new int[]{rx + dx, rz});
        if (dz != 0) out.add(new int[]{rx, rz + dz});
        if (dx != 0 && dz != 0) out.add(new int[]{rx + dx, rz + dz});
        return out;
    }
}
