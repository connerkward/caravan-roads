package dev.connerward.caravanroads.graph;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import org.junit.jupiter.api.Test;

class PaintIndexTest {
    @Test
    void edgeCompletesOnlyWhenEveryChunkConfirmed() {
        PaintIndex p = new PaintIndex();
        p.add("e1", Set.of(1L, 2L, 3L));
        assertEquals(Set.of("e1"), p.edgesAt(2L));
        assertFalse(p.confirm("e1", 1L));
        assertFalse(p.confirm("e1", 2L));
        assertTrue(p.edgesAt(1L).isEmpty());
        assertTrue(p.confirm("e1", 3L));
    }

    @Test
    void confirmIsIdempotentAndUnknownEdgeIsNotDone() {
        PaintIndex p = new PaintIndex();
        p.add("e1", Set.of(1L, 2L));
        assertFalse(p.confirm("e1", 1L));
        assertFalse(p.confirm("e1", 1L));
        assertFalse(p.confirm("nope", 1L));
        assertEquals(Set.of(2L), p.remaining("e1"));
    }

    @Test
    void sharedChunkConfirmsIndependentlyPerEdge() {
        PaintIndex p = new PaintIndex();
        p.add("a", Set.of(1L, 2L));
        p.add("b", Set.of(2L, 3L));
        assertEquals(Set.of("a", "b"), p.edgesAt(2L));
        p.confirm("a", 2L);
        assertEquals(Set.of("b"), p.edgesAt(2L));
    }

    @Test
    void removeAndReAddResetsProgress() {
        PaintIndex p = new PaintIndex();
        p.add("a", Set.of(1L, 2L));
        p.confirm("a", 1L);
        p.add("a", Set.of(1L, 2L));
        assertEquals(Set.of(1L, 2L), p.remaining("a"));
        p.remove("a");
        assertNull(p.remaining("a"));
        assertTrue(p.edgesAt(1L).isEmpty());
    }
}
