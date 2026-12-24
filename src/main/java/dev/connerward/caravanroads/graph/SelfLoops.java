package dev.connerward.caravanroads.graph;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** MM-434: a road edge from a node to itself is not a road. Pure (no Minecraft types) so a unit test can run it. */
public final class SelfLoops {
    private SelfLoops() {}

    public static boolean is(String nodeA, String nodeB) {
        return nodeA != null && nodeA.equals(nodeB);
    }

    /** The edges of {@code in} that are not self-loops, in order. */
    public static <E> List<E> withoutSelfLoops(List<E> in, Function<E, String> nodeA, Function<E, String> nodeB) {
        List<E> out = new ArrayList<>(in.size());
        for (E e : in) if (!is(nodeA.apply(e), nodeB.apply(e))) out.add(e);
        return out;
    }
}
