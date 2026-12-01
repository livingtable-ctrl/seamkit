package io.github.livingtablectrl.seamkit.codec;

/**
 * Writes a value of type {@code T} to a buffer of type {@code O}, buffer first. Mirrors the 1.21 interface of the
 * same name.
 *
 * @param <O> the buffer type
 * @param <T> the value type
 */
@FunctionalInterface
public interface StreamEncoder<O, T> {
    /**
     * Writes one value to the buffer.
     *
     * @param buf the buffer to write to
     * @param value the value to write
     */
    void encode(O buf, T value);
}
