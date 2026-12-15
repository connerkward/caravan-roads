package dev.connerward.caravanroads.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The sign-name hook order (AF6 C): provider's existing name, then the graph's name, then a new provider name, then CR's. */
class NameProvidersTest {

    /** Registry holds "Oldtown" for node a; new names are "New-<nodeId>-<surface>". */
    private static final NameProvider P = new NameProvider() {
        @Override public String existingName(String nodeId) { return "a".equals(nodeId) ? "Oldtown" : null; }
        @Override public String newName(String nodeId, long key, String surface) { return "New-" + nodeId + "-" + surface; }
    };

    private static final Map<String, String> GRAPH = Map.of("b", "Crname B");

    @AfterEach
    void reset() { NameProviders.clearProvided(); }

    @Test
    void noProviderKeepsCountryRoadsName() {
        assertEquals("Cr", NameProviders.resolve("z", 1L, "taiga", "Cr", GRAPH::get, null));
    }

    @Test
    void registeredTownKeepsItsRegistryName() {
        assertEquals("Oldtown", NameProviders.resolve("a", 1L, "taiga", "Cr", GRAPH::get, P));
        assertFalse(NameProviders.provided("a", "Oldtown"));
    }

    @Test
    void nodeAlreadyNamedInGraphIsNeverRenamed() {
        assertEquals("Crname B", NameProviders.resolve("b", 2L, "taiga", "Cr", GRAPH::get, P));
        assertFalse(NameProviders.provided("b", "Crname B"));
    }

    @Test
    void newVillageGetsProviderNameAndIsTagged() {
        String n = NameProviders.resolve("c", 3L, "desert", "Cr", GRAPH::get, P);
        assertEquals("New-c-desert", n);
        assertTrue(NameProviders.provided("c", n));
    }

    @Test
    void providerDecliningOrThrowingFallsBack() {
        NameProvider declines = new NameProvider() {
            @Override public String existingName(String id) { return null; }
            @Override public String newName(String id, long k, String s) { return null; }
        };
        NameProvider throwing = new NameProvider() {
            @Override public String existingName(String id) { throw new IllegalStateException("boom"); }
            @Override public String newName(String id, long k, String s) { return "x"; }
        };
        assertEquals("Cr", NameProviders.resolve("d", 4L, "default", "Cr", GRAPH::get, declines));
        int before = NameProviders.FAILURES.get();
        assertEquals("Cr", NameProviders.resolve("d", 4L, "default", "Cr", GRAPH::get, throwing));
        assertEquals(before + 1, NameProviders.FAILURES.get());
    }
}
