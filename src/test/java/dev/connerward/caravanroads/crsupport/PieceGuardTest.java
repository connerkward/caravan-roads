package dev.connerward.caravanroads.crsupport;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class PieceGuardTest {
    private static final float NONE = Float.NEGATIVE_INFINITY;

    private static int idx(int lx, int lz) {
        return lz << 4 | lx;
    }

    private static float[] allRoad() {
        float[] in = new float[256];
        Arrays.fill(in, 1f);
        return in;
    }

    private static double[] flat(double y) {
        double[] s = new double[256];
        Arrays.fill(s, y);
        return s;
    }

    @Test
    void clearsTheBoxOnly() {
        // chunk (230,-178) = x 3680..3695, z -2848..-2833; box x 3685..3687, z -2840..-2838 (Lionrest-sized numbers)
        float[] in = allRoad();
        int n = PieceGuard.spare(230, -178, in, flat(64), List.of(new int[]{3685, 63, -2840, 3687, 73, -2838}));
        assertEquals(3 * 3, n);                                  // margin 0: the box only
        assertEquals(NONE, in[idx(3685 - 3680, -2840 + 2848)]);   // box corners
        assertEquals(NONE, in[idx(3687 - 3680, -2838 + 2848)]);
        assertEquals(1f, in[idx(3684 - 3680, -2840 + 2848)]);     // right beside the box: kept
        assertEquals(1f, in[idx(3686 - 3680, -2837 + 2848)]);
    }

    @Test
    void boxIsClippedToTheChunk() {
        float[] in = allRoad();
        // box straddles the chunk's west edge (x 3680): only x 3680..3682 are in this chunk
        int n = PieceGuard.spare(230, -178, in, flat(64), List.of(new int[]{3670, 60, -2848, 3680, 70, -2833}));
        assertEquals(1 * 16, n);
        assertEquals(1f, in[idx(1, 5)]);
    }

    @Test
    void roadFarAboveOrBelowThePieceIsKept() {
        float[] in = allRoad();
        int[] box = {3685, 63, -2840, 3687, 73, -2838};
        double[] s = flat(77);                                     // maxY + 3 = 76: a bridge deck above is kept
        assertEquals(0, PieceGuard.spare(230, -178, in, s, List.of(box)));
        s = flat(58);                                              // minY - 4 = 59: a tunnel below is kept
        assertEquals(0, PieceGuard.spare(230, -178, in, s, List.of(box)));
        s = flat(76);                                              // window is inclusive
        assertEquals(9, PieceGuard.spare(230, -178, in, s, List.of(box)));
    }

    @Test
    void noRoadColumnsAreNotCountedAndNoBoxesIsANoOp() {
        float[] in = new float[256];
        Arrays.fill(in, NONE);
        in[idx(6, 8)] = -0.5f;                                     // a verge column (in < 0) is still painted by CR: cleared
        assertEquals(1, PieceGuard.spare(230, -178, in, flat(64), List.of(new int[]{3685, 63, -2840, 3687, 73, -2838})));
        assertEquals(NONE, in[idx(6, 8)]);
        float[] keep = allRoad();
        assertEquals(0, PieceGuard.spare(230, -178, keep, flat(64), List.of()));
        assertEquals(1f, keep[0]);
    }

    @Test
    void boxOutsideTheChunkDoesNothing() {
        float[] in = allRoad();
        assertEquals(0, PieceGuard.spare(230, -178, in, flat(64), List.of(new int[]{3700, 63, -2840, 3710, 73, -2830})));
    }

    // Lionrest's outer lane (navy_outpost/lane, x 3643..3649 z -2845..-2839): gravel centre line at x 3646, open end at
    // z -2845; armoury west (x ..3642) and watchtower east (x 3650..) are buildings. Chunk (227,-178) = x 3632..3647.
    private static final int[] LANE = {3643, 64, -2845, 3649, 67, -2839};
    private static final int[] ARMOURY = {3634, 63, -2846, 3642, 72, -2838};
    private static final PieceGuard.Band CENTRE = (x, z) -> x == 3646 && z >= -2845 && z <= -2839;

    @Test
    void roadMayReachTheStreetBandButNotItsKerbs() {
        float[] in = allRoad();
        PieceGuard.spare(227, -178, in, flat(65), List.of(), List.of(LANE), CENTRE);
        assertEquals(1f, in[idx(3646 - 3632, -2845 + 2848)]);     // the band itself: kept (CR's street painter owns it)
        assertEquals(1f, in[idx(3645 - 3632, -2843 + 2848)]);     // 1 block off the band, inside the lane: kept
        assertEquals(NONE, in[idx(3644 - 3632, -2843 + 2848)]);   // 2 off the band, inside the lane (kerb): cleared
        assertEquals(1f, in[idx(3644 - 3632, -2847 + 2848)]);     // just outside the lane's open end: kept, no margin
        assertEquals(1f, in[idx(3646 - 3632, -2846 + 2848)]);     // the column touching the band from outside: kept
    }

    @Test
    void buildingWinsOverAStreet() {
        float[] in = allRoad();
        int[] overlap = {3643, 63, -2847, 3644, 72, -2846};      // a building box reaching onto the lane's open end
        PieceGuard.spare(227, -178, in, flat(65), List.of(ARMOURY, overlap), List.of(LANE), CENTRE);
        assertEquals(NONE, in[idx(3640 - 3632, -2840 + 2848)]);   // inside the armoury
        assertEquals(NONE, in[idx(3644 - 3632, -2846 + 2848)]);   // inside a building, even beside the band: cleared
        assertEquals(1f, in[idx(3645 - 3632, -2846 + 2848)]);     // beside both, by the band: kept
    }

    @Test
    void streetBoxWithoutABandIsSparedWhole() {
        float[] in = allRoad();
        int n = PieceGuard.spare(227, -178, in, flat(65), List.of(), List.of(LANE), PieceGuard.Band.NONE);
        assertEquals(5 * 7, n);                                   // x 3643..3647 in this chunk, z -2845..-2839
    }

    @Test
    void streetHeightWindowKeepsABridgeOverIt() {
        float[] in = allRoad();
        assertEquals(0, PieceGuard.spare(227, -178, in, flat(71), List.of(), List.of(LANE), PieceGuard.Band.NONE));
    }
}
