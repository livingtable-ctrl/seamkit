package io.github.livingtablectrl.seamkit.codec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.function.BiConsumer;
import net.minecraft.core.RegistryAccess;

/** Shared round-trip assertion for codec tests. */
public final class CodecAssertions {
    private CodecAssertions() {}

    /**
     * Encodes the value, decodes it again, and asserts the result equals the input and no bytes are left over.
     */
    public static <V> void assertRoundTrip(StreamCodec<? super ByteBuf, V> codec, V value) {
        assertRoundTrip(codec, value, (expected, actual) -> assertEquals(expected, actual));
    }

    /** Same as {@link #assertRoundTrip(StreamCodec, Object)} with a custom equality assertion (for arrays). */
    public static <V> void assertRoundTrip(
            StreamCodec<? super ByteBuf, V> codec, V value, BiConsumer<V, V> assertSame) {
        ByteBuf buf = Unpooled.buffer();
        try {
            codec.encode(buf, value);
            V decoded = codec.decode(buf);
            assertSame.accept(value, decoded);
            assertEquals(0, buf.readableBytes(), "bytes left unread after decode");
        } finally {
            buf.release();
        }
    }

    /**
     * Same as {@link #assertRoundTrip(StreamCodec, Object)} for codecs that need registries: the buffer is a
     * {@link RegistryFriendlyByteBuf} over the given access.
     */
    public static <V> void assertRoundTrip(
            StreamCodec<? super RegistryFriendlyByteBuf, V> codec, V value, RegistryAccess access) {
        assertRoundTrip(codec, value, access, (expected, actual) -> assertEquals(expected, actual));
    }

    /** Same as the registry round-trip above with a custom equality assertion (for types without equals). */
    public static <V> void assertRoundTrip(
            StreamCodec<? super RegistryFriendlyByteBuf, V> codec,
            V value,
            RegistryAccess access,
            BiConsumer<V, V> assertSame) {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        try {
            codec.encode(buf, value);
            V decoded = codec.decode(buf);
            assertSame.accept(value, decoded);
            assertEquals(0, buf.readableBytes(), "bytes left unread after decode");
        } finally {
            buf.release();
        }
    }

    /**
     * Asserts the action fails with an {@code AssertionFailedError}. Matched by class name because the JUnit
     * launcher and the Fabric test class loader each hold their own copy of the opentest4j classes, so
     * {@code assertThrows(AssertionFailedError.class, ...)} cannot see the other copy's instances.
     */
    public static void assertFailsAssertion(Runnable action) {
        assertFailsAssertion(action, "");
    }

    /**
     * Like {@link #assertFailsAssertion(Runnable)}, and also requires the failure message to contain the given
     * text, so a failure from a different assertion does not satisfy the expectation.
     */
    public static void assertFailsAssertion(Runnable action, String messageContains) {
        try {
            action.run();
        } catch (AssertionError e) {
            assertEquals("org.opentest4j.AssertionFailedError", e.getClass().getName());
            String message = String.valueOf(e.getMessage());
            assertTrue(message.contains(messageContains),
                    "failure message should contain \"" + messageContains + "\" but was: " + message);
            return;
        }
        throw new IllegalStateException("expected the round-trip assertion to fail, but it passed");
    }
}
