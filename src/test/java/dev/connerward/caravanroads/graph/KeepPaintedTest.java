package dev.connerward.caravanroads.graph;

import static org.junit.jupiter.api.Assertions.*;

import dev.connerward.caravanroads.api.EdgeKind;
import dev.connerward.caravanroads.api.EdgeStatus;
import org.junit.jupiter.api.Test;

/** A session re-plan must not turn a painted road back into a planned one (contract-loop playtest, 2026-12-06). */
class KeepPaintedTest {
    @Test void replanOfPaintedEdgeKeepsThePaintedRecord() {
        assertTrue(ReplanRule.keepExisting(EdgeStatus.PAINTED, EdgeKind.ROAD, EdgeStatus.PLANNED, EdgeKind.ROAD));
    }

    @Test void plannedEdgeIsReplacedByItsReplan() {
        assertFalse(ReplanRule.keepExisting(EdgeStatus.PLANNED, EdgeKind.ROAD, EdgeStatus.PLANNED, EdgeKind.ROAD));
    }

    @Test void paintedWriteAndKindChangeAreTakenAsIs() {
        assertFalse(ReplanRule.keepExisting(EdgeStatus.PAINTED, EdgeKind.ROAD, EdgeStatus.PAINTED, EdgeKind.ROAD));
        assertFalse(ReplanRule.keepExisting(EdgeStatus.PAINTED, EdgeKind.WATER, EdgeStatus.PLANNED, EdgeKind.ROAD));
    }
}
