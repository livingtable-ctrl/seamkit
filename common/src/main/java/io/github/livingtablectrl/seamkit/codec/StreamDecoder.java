package io.github.livingtablectrl.seamkit.codec;

/**
 * Reads a value of type {@code T} from a buffer of type {@code I}. Mirrors the 1.21 interface of the same name.
 *
 * @param <I> the buffer type
 * @param <T> the decoded value type
 */
@FunctionalInterface
public interface StreamDecoder<I, T> {
    /**
     * Reads one value from the buffer.
     *
     * @param buf the buffer to read from
     * @return the decoded value
     */
    T decode(I buf);
}
