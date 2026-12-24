package dev.connerward.caravanroads.graph;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/** MM-434: the graph never holds an edge from a node to itself; one saved in an old world is dropped on load. */
class SelfLoopEdgeTest {
    @Test void sameNodeIsSelfLoop() {
        assertTrue(SelfLoops.is("cr:296352743521", "cr:296352743521"));
    }

    @Test void differentNodesAreNot() {
        assertFalse(SelfLoops.is("cr:1", "cr:2"));
        assertFalse(SelfLoops.is(null, null));
    }

    @Test void loadFilterDropsSavedSelfLoopKeepsRoads() {
        List<String[]> saved = List.of(new String[]{"cr:1", "cr:2"}, new String[]{"cr:296352743521", "cr:296352743521"}, new String[]{"cr:2", "cr:3"});
        List<String[]> kept = SelfLoops.withoutSelfLoops(saved, e -> e[0], e -> e[1]);
        assertEquals(2, kept.size());
        assertEquals("cr:1", kept.get(0)[0]);
        assertEquals("cr:3", kept.get(1)[1]);
    }
}
