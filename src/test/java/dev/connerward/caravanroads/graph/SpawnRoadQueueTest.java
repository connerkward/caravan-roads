package dev.connerward.caravanroads.graph;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SpawnRoadQueueTest {
    private static long c(int x, int z) { return ((long) z << 32) | (x & 0xffffffffL); }

    @Test void takesEdgesTouchingTheRadiusWithAllTheirChunksNearestFirst() {
        SpawnRoadQueue q = new SpawnRoadQueue(0, 0, 100);
        // crosses the radius at (90,0) and runs out to 400: every chunk is queued, not just the inner ones
        var near = new SpawnRoadQueue.EdgeIn("near", new int[]{90, 400}, new int[]{0, 0}, new long[]{c(25, 0), c(5, 0), c(15, 0)});
        var far = new SpawnRoadQueue.EdgeIn("far", new int[]{500, 900}, new int[]{0, 0}, new long[]{c(40, 0)});
        assertEquals(1, q.offer(List.of(near, far)));
        List<Long> order = new ArrayList<>();
        for (Long x; (x = q.poll()) != null; ) order.add(x);
        assertEquals(List.of(c(5, 0), c(15, 0), c(25, 0)), order);
    }

    @Test void eachEdgeAndChunkOnce() {
        SpawnRoadQueue q = new SpawnRoadQueue(0, 0, 100);
        var a = new SpawnRoadQueue.EdgeIn("a", new int[]{0}, new int[]{0}, new long[]{c(0, 0), c(1, 0)});
        var b = new SpawnRoadQueue.EdgeIn("b", new int[]{10}, new int[]{10}, new long[]{c(1, 0), c(2, 0)});
        assertEquals(2, q.offer(List.of(a, b)));
        assertEquals(0, q.offer(List.of(a, b)), "already taken");
        assertEquals(3, q.totalChunks(), "shared chunk queued once");
    }

    @Test void skippedEdgesAreNotQueued() {
        SpawnRoadQueue q = new SpawnRoadQueue(0, 0, 100);
        q.skip("a");
        assertEquals(0, q.offer(List.of(new SpawnRoadQueue.EdgeIn("a", new int[]{0}, new int[]{0}, new long[]{c(0, 0)}))));
        assertNull(q.poll());
        assertTrue(q.queuedEdges().isEmpty());
    }

    @Test void slowChunkGoesToTheBackOfTheLineAndIsGivenUpAfterThreeRetries() {
        SpawnRoadQueue q = new SpawnRoadQueue(0, 0, 100);
        q.offer(List.of(new SpawnRoadQueue.EdgeIn("a", new int[]{0}, new int[]{0}, new long[]{c(0, 0), c(1, 0)})));
        long slow = q.poll();
        assertTrue(q.retry(slow));
        assertEquals(c(1, 0), q.poll(), "the others go first");
        for (int i = 1; i < SpawnRoadQueue.RETRIES; i++) { assertEquals(slow, q.poll()); assertTrue(q.retry(slow)); }
        assertEquals(slow, q.poll());
        assertFalse(q.retry(slow));
        assertNull(q.poll());
        assertEquals(2, q.totalChunks(), "a retry is not a new chunk");
    }
}
