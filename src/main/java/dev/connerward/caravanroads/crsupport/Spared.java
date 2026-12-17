package dev.connerward.caravanroads.crsupport;

import com.google.common.collect.MapMaker;

import java.util.List;
import java.util.Map;

/**
 * The boxes {@code spareAllStructures} keeps free of road for one Country Roads chunk mask, remembered (by mask identity, weak) from the
 * mask hand-out to the painter, which wraps its canvas in {@link GuardedCanvas} so no clear, fill, bank or tree cut lands inside them.
 */
public final class Spared {
    /** Boxes {minX, minY, minZ, maxX, maxY, maxZ} and the door / gate columns (packed x,z) that stay paintable. */
    public record Boxes(List<int[]> boxes, java.util.function.LongPredicate exempt, List<int[]> real) {
        public Boxes(List<int[]> boxes, java.util.function.LongPredicate exempt) { this(boxes, exempt, List.of()); }

        public boolean blocks(int x, int z) {
            return PieceGuard.inAny(boxes, exempt, x, z, PieceGuard.ALL_MARGIN);
        }

        /** Oracle boxes at every height; real structure-start boxes only inside their height window. */
        public boolean blocks(int x, int y, int z) {
            return blocks(x, z) || (!real.isEmpty() && PieceGuard.inWindow(real, x, y, z));
        }
    }

    private static final Map<Object, Boxes> BY_MASK = new MapMaker().weakKeys().concurrencyLevel(4).makeMap();

    private Spared() {}

    public static void put(Object mask, Boxes b) { BY_MASK.put(mask, b); }

    public static Boxes of(Object mask) { return mask == null ? null : BY_MASK.get(mask); }
}
