package dev.connerward.caravanroads.api;

/**
 * What a gallows sign says for an edge as signed from one end: the destination node's name (the
 * {@code NameGen} output exactly as painted) and the painted distance figure. The fork's obligation
 * is only to expose what its signs say, faithfully; the Inns mod decides name authority.
 */
public record SignData(String destinationName, int signDistance) {}
