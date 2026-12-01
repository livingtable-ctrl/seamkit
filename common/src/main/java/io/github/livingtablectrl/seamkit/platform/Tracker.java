package io.github.livingtablectrl.seamkit.platform;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Holds one value that can be cleared only by the party that still owns it. Generic so it can be unit-tested
 * with plain objects; {@link RunningServer} uses it for the server, which cannot be built in JUnit.
 *
 * @param <T> the tracked type
 */
final class Tracker<T> {
    private final AtomicReference<T> value = new AtomicReference<>();

    /**
     * Records a value, replacing any earlier one.
     *
     * @param started the new value
     */
    void set(T started) {
        value.set(started);
    }

    /**
     * Forgets the value, but only if it is still {@code stopped}. A newer value is kept.
     *
     * @param stopped the value that went away
     */
    void clearIf(T stopped) {
        value.compareAndSet(stopped, null);
    }

    /**
     * The current value.
     *
     * @return the value, or null when none is tracked
     */
    T get() {
        return value.get();
    }
}
