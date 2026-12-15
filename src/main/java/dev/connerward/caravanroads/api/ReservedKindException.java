package dev.connerward.caravanroads.api;

/**
 * Thrown when a caller tries to create an edge of a reserved {@link EdgeKind} that v1 does not
 * support (currently {@link EdgeKind#WATER}). This is the documented reserved-kind error: the query
 * shapes exist so consumers can be written against the final contract now, but creation is rejected
 * until the corresponding layer ships.
 */
public class ReservedKindException extends RuntimeException {
    public ReservedKindException(EdgeKind kind) {
        super("Edge kind " + kind + " is reserved and cannot be created in this version.");
    }
}
