package dev.connerward.caravanroads.api;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * The one {@link NameProvider} slot, and the rule that picks a village's sign name (AF6 C: one name generator). A
 * consumer registers at mod construction; the last registration wins.
 */
public final class NameProviders {

    private NameProviders() {}

    private static volatile NameProvider provider;

    /** Graph tag on a village node whose name came from the registered provider's {@link NameProvider#newName}. */
    public static final String PROVIDED_TAG = "tradewind_caravan_roads:name_provided";

    /** nodeId -> name handed out by {@code newName}, so graph capture can tag the node. */
    private static final Map<String, String> PROVIDED = new ConcurrentHashMap<>();

    public static void register(NameProvider p) {
        provider = p;
    }

    /** The registered provider, or {@code null} (Country Roads' own names are used). */
    public static NameProvider get() {
        return provider;
    }

    /**
     * The name Country Roads writes on a village's signs. Order:
     * <ol>
     *   <li>the provider's existing name for the node (covers every town it already named);</li>
     *   <li>the name the node already has in the road graph: never renamed;</li>
     *   <li>a new name from the provider;</li>
     *   <li>Country Roads' own name (no provider, the provider declined, or it threw).</li>
     * </ol>
     * Runs on planner threads.
     *
     * @param graphName the node's current road-graph name, or null
     */
    public static String resolve(String nodeId, long villageKey, String surface, String crName,
                                 Function<String, String> graphName, NameProvider p) {
        if (p == null) return crName;
        try {
            String known = p.existingName(nodeId);
            if (known != null && !known.isBlank()) return known;
            String inGraph = graphName == null ? null : graphName.apply(nodeId);
            if (inGraph != null && !inGraph.isBlank()) return inGraph;
            String fresh = p.newName(nodeId, villageKey, surface);
            if (fresh != null && !fresh.isBlank()) {
                PROVIDED.put(nodeId, fresh);
                return fresh;
            }
        } catch (RuntimeException e) {
            FAILURES.incrementAndGet();
        }
        return crName;
    }

    /** Provider exceptions swallowed by {@link #resolve} (each one fell back to Country Roads' name). */
    public static final java.util.concurrent.atomic.AtomicInteger FAILURES = new java.util.concurrent.atomic.AtomicInteger();

    /** True when {@code name} is the provider's new name for {@code nodeId}. */
    public static boolean provided(String nodeId, String name) {
        return name != null && name.equals(PROVIDED.get(nodeId));
    }

    /** Test hook. */
    public static void clearProvided() {
        PROVIDED.clear();
    }
}
