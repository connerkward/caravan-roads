package dev.connerward.caravanroads.crsupport;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class MemoRegionWarmTest {
    @Test
    void buildsOncePerCheckHoweverManyGets() {
        AtomicInteger builds = new AtomicInteger();
        Supplier<String> bb = new Memo<>(() -> "box" + builds.incrementAndGet());
        for (int i = 0; i < 5; i++) assertEquals("box1", bb.get());
        assertEquals(1, builds.get());
    }

    @Test
    void memoisesNull() {
        AtomicInteger builds = new AtomicInteger();
        Memo<String> m = new Memo<>(() -> { builds.incrementAndGet(); return null; });
        assertNull(m.get()); assertNull(m.get());
        assertEquals(1, builds.get());
    }

    @Test
    void neighboursNearBorders() {
        assertTrue(RegionBorder.neighbours(16, 16, 12).isEmpty());
        var w = RegionBorder.neighbours(0, 16, 12);
        assertEquals(1, w.size());
        assertArrayEquals(new int[]{-1, 0}, w.get(0));
        var c = RegionBorder.neighbours(31, 31, 12);
        assertEquals(3, c.size());
        assertArrayEquals(new int[]{1, 1}, c.get(2));
        var n = RegionBorder.neighbours(-1, -1, 12);   // region -1,-1 local 31,31
        assertArrayEquals(new int[]{0, 0}, n.get(2));
    }
}
