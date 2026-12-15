package dev.connerward.caravanroads.graph;

import dev.connerward.caravanroads.api.EdgeKind;
import dev.connerward.caravanroads.api.EdgeStatus;

/**
 * Whether a write over an existing edge record keeps the existing one. A re-plan of an edge that is already PAINTED
 * keeps the painted record: the road is in the world. Country Roads re-plans its edges every session and the capture
 * mixin wrote each as a fresh PLANNED record, so every restart turned painted roads back into planned ones, and since
 * their chunks already exist they never flipped back (docs/experiments/2026-12-06-contract-loop.md: release world
 * 8 painted ROAD edges, none after one restart, so civ-layer posted no ROAD contracts). Pure, for tests.
 */
final class ReplanRule {
    private ReplanRule() {}

    static boolean keepExisting(EdgeStatus oldStatus, EdgeKind oldKind, EdgeStatus newStatus, EdgeKind newKind) {
        return oldStatus == EdgeStatus.PAINTED && newStatus != EdgeStatus.PAINTED && oldKind == newKind;
    }
}
