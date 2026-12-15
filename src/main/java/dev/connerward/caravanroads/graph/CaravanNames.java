package dev.connerward.caravanroads.graph;

import dev.connerward.caravanroads.api.NameProviders;

/** Live glue for the name hook: {@link NameProviders#resolve} with the overworld road graph's current names. */
public final class CaravanNames {

    private CaravanNames() {}

    public static String resolve(String nodeId, long villageKey, String surface, String crName) {
        int failed = NameProviders.FAILURES.get();
        String n = NameProviders.resolve(nodeId, villageKey, surface, crName, CaravanGraphState::liveNodeName, NameProviders.get());
        if (NameProviders.FAILURES.get() != failed) {
            org.slf4j.LoggerFactory.getLogger("caravanroads/names").warn("name provider failed for {}; using Country Roads' name", nodeId);
        }
        return n;
    }
}
