package dev.connerward.caravanroads.crsupport;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CanalVetoTest {
    static class Base { Object generate(int a) { return null; } }
    static class Plain extends Base {}
    static class Town extends Base { @Override Object generate(int a) { return this; } }
    static class SubTown extends Town {}

    @Test void overridersAreDetected() {
        assertFalse(CanalVeto.overridesGenerate(Plain.class, Base.class));
        assertTrue(CanalVeto.overridesGenerate(Town.class, Base.class));
        assertTrue(CanalVeto.overridesGenerate(SubTown.class, Base.class));
    }
}
