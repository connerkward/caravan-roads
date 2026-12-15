package dev.connerward.caravanroads.api;

/**
 * The one place graph ids are derived (caravan-roads/docs/GRAPH_CONTRACT.md). Country Roads' village key and a
 * village's structure-start chunk are the same {@code ChunkPos.toLong()}, so any mod that knows the start chunk
 * computes the same node id Country Roads capture does.
 */
public final class GraphIds {

    private GraphIds() {}

    /** Node id of the village whose structure starts in chunk {@code startChunkLong} ({@code ChunkPos.toLong()}). */
    public static String village(long startChunkLong) {
        return "cr:" + startChunkLong;
    }

    /** ROAD edge id: the sorted node-id pair. */
    public static String roadEdge(String a, String b) {
        return a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
    }

    /** WATER edge id: prefixed so a sea lane never replaces the road between the same two villages. */
    public static String waterEdge(String a, String b) {
        return "water:" + roadEdge(a, b);
    }
}
