package dev.connerward.caravanroads.atlas;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class OverlayGraphTest {
    @Test
    void simplifyKeepsEndsAndDropsCollinear() {
        int[] out = OverlayGraph.simplify(new int[] {0, 0, 10, 0, 20, 0, 30, 0, 30, 40}, 1.0, 32);
        assertArrayEquals(new int[] {0, 0, 30, 0, 30, 40}, out);
    }

    @Test
    void simplifyThinsToMax() {
        int[] zig = new int[200];
        for (int i = 0; i < 100; i++) { zig[2 * i] = i * 10; zig[2 * i + 1] = (i % 2) * 50; }
        int[] out = OverlayGraph.simplify(zig, 1.0, 8);
        assertTrue(out.length / 2 <= 8);
        assertEquals(0, out[0]);
        assertEquals(990, out[out.length - 2]);
    }

    @Test
    void projectCentresOnWidgetAndScales() {
        double[] c = OverlayGraph.project(100, 200, 100, 200, 1, 128, 10, 20, 128, 128);
        assertEquals(74, c[0], 1e-9); assertEquals(84, c[1], 1e-9);
        double[] e = OverlayGraph.project(164, 200, 100, 200, 1, 128, 10, 20, 128, 128);
        assertEquals(138, e[0], 1e-9);
    }
}
