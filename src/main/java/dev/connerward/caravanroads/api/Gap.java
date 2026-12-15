package dev.connerward.caravanroads.api;

/**
 * A gap along an edge between two consecutive capable stops (or edge ends), expressed in arc-length.
 * Consumed by the ≤600-block rest and ≤320-block waymark spacing checks.
 */
public record Gap(double fromDist, double toDist, double length) {}
