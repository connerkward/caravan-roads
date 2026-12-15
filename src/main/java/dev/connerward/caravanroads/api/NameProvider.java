package dev.connerward.caravanroads.api;

/**
 * Names villages for Country Roads' road signs, so the sign shows the provider's name from the start instead of
 * Country Roads' built-in {@code NameGen} name (AF6 C, docs/DECISIONS.md 2026-12-07: one name generator). civ-layer
 * registers its naming tables as the provider; with no provider, Country Roads' own name is used.
 *
 * <p>Both methods are called from Country Roads' planner threads: implementations must be thread-safe, must not
 * touch the world, and should be cheap. Returning {@code null} from either falls back.
 *
 * <p>Names are never changed by this hook: a node that already has a name (from the provider, or the name already in
 * the road graph) keeps it. Only a village nobody has named yet goes to {@link #newName}.
 */
public interface NameProvider {

    /** The provider's canonical name for a node it has already named, or {@code null}. Must never change once given. */
    String existingName(String nodeId);

    /**
     * A name for a village that has no name yet. Deterministic for the same inputs is preferred, so a re-plan after a
     * restart lands on the same name.
     *
     * @param nodeId     graph node id ({@link GraphIds#village})
     * @param villageKey Country Roads' village key (the structure-start chunk, {@code ChunkPos.toLong()})
     * @param surface    Country Roads' road-surface family at the village ({@code taiga}, {@code snowy}, {@code desert},
     *                   {@code badlands}, {@code savanna}, {@code swamp}, {@code jungle}, or {@code default})
     */
    String newName(String nodeId, long villageKey, String surface);
}
