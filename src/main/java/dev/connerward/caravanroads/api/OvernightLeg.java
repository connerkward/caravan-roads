package dev.connerward.caravanroads.api;

import java.util.List;

/**
 * The stretch between two consecutive overnight-capable nodes (VILLAGE / INN / any node flagged
 * {@code overnightCapable}), with the summed arc-length distance over the edges between them. The
 * Inns audit consumes this to find legs over the 2,000-block caravan / 3,000-block rider standard.
 */
public record OvernightLeg(String fromNodeId, String toNodeId, double distanceBlocks, List<String> edgeIds) {}
