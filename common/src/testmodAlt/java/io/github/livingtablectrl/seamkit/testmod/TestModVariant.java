package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.github.livingtablectrl.seamkit.network.PayloadRegistrar;
import io.netty.buffer.ByteBuf;

/**
 * The test mod's build-time variant (R253), here the {@code alt} one, built with {@code -Ptestmod.variant=alt}. It
 * registers one more payload, {@code seamkit_testmod:extra}, so its channel version differs from the default test
 * mod's: CI's {@code mismatch} case runs a server with this build and a client with the default one.
 *
 * <p>GameTests never run on this variant (the build refuses): the extra payload shifts the Forge channel indexes they
 * write out.
 */
public final class TestModVariant {
    /** The variant's name. */
    public static final String NAME = "alt";

    private TestModVariant() {}

    /**
     * Registers the variant's extra payload in the test mod's namespace: {@link Extra}, serverbound, with a handler
     * that does nothing.
     *
     * @param registrar the test mod's {@code seamkit_testmod} registrar
     */
    static void registerExtraPayloads(PayloadRegistrar registrar) {
        registrar.playToServer(Extra.TYPE, Extra.STREAM_CODEC, (extra, context) -> {});
    }

    /**
     * The alt variant's extra payload; nothing sends it.
     *
     * @param text any text
     */
    public record Extra(String text) implements CustomPacketPayload {
        /** The payload type, {@code seamkit_testmod:extra}. */
        public static final Type<Extra> TYPE = new Type<>(SeamTestMod.id("extra"));
        /** The codec: the text as a UTF-8 string. */
        public static final StreamCodec<ByteBuf, Extra> STREAM_CODEC =
                ByteBufCodecs.STRING_UTF8.map(Extra::new, Extra::text);

        @Override
        public Type<Extra> type() {
            return TYPE;
        }
    }
}
