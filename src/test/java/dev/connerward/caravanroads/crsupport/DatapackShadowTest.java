// Conner Ward via Opus 5.5 2026
package dev.connerward.caravanroads.crsupport;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DatapackShadowTest {
    private static final String BARN = "create_rustic_structures:worldgen/structure_set/rustic_barn.json";

    @Test void worldPackBelowModDataIsShadowed() {   // spacing-ghosts-test order: file/rustic-placement, then mod_data
        var bad = DatapackShadow.shadowed(Map.of(BARN, List.of("vanilla", "file/rustic-placement", "mod_data")));
        assertEquals(Map.of("file/rustic-placement", List.of(BARN)), bad);
    }

    @Test void worldPackAboveModDataWins() {         // gen8/gen9 order
        assertTrue(DatapackShadow.shadowed(Map.of(BARN, List.of("vanilla", "mod_data", "file/rustic-placement"))).isEmpty());
    }

    @Test void perModPackIdsCountAsModData() {
        assertFalse(DatapackShadow.shadowed(Map.of(BARN, List.of("file/x", "mod/create_rustic_structures"))).isEmpty());
    }

    @Test void laterWorldPackIsNotAModShadow() {
        assertTrue(DatapackShadow.shadowed(Map.of(BARN, List.of("file/a", "mod_data", "file/b"))).isEmpty());
        assertTrue(DatapackShadow.shadowed(Map.of(BARN, List.of("file/a", "vanilla"))).isEmpty());
    }

    @Test void countsWorkingOverrides() {
        assertEquals(1, DatapackShadow.overrides(Map.of(BARN, List.of("vanilla", "mod_data", "file/rustic-placement"))));
        assertEquals(0, DatapackShadow.overrides(Map.of(BARN, List.of("vanilla", "file/rustic-placement", "mod_data"))));
    }
}
