package io.github.livingtablectrl.seamkit.codec;

/**
 * Writes a value of type {@code T} to a buffer of type {@code O}, value first, which suits instance methods such as
 * {@code Foo::write}. Mirrors the 1.21 interface of the same name.
 *
 * @param <O> the buffer type
 * @param <T> the value type
 */
@FunctionalInterface
public interface StreamMemberEncoder<O, T> {
    /**
     * Writes one value to the buffer.
     *
     * @param value the value to write
     * @param buf the buffer to write to
     */
    void encode(T value, O buf);
}
