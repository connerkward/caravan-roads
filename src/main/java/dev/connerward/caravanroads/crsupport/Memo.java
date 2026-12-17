package dev.connerward.caravanroads.crsupport;

import java.util.function.Supplier;

/** One-shot memoising supplier (not thread-safe; used within a single oracle check on one thread). */
public final class Memo<T> implements Supplier<T> {
    private final Supplier<? extends T> build;
    private T value;
    private boolean done;

    public Memo(Supplier<? extends T> build) { this.build = build; }

    @Override public T get() {
        if (!done) { value = build.get(); done = true; }
        return value;
    }
}
