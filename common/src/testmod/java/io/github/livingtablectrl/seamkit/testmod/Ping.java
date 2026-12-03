package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.netty.buffer.ByteBuf;

/**
 * Sent by the client; the server answers with a {@link Pong}, handling it on the main thread.
 *
 * @param nonce echoed back in the pong
 */
public record Ping(String nonce) implements CustomPacketPayload {
    /** The payload type, {@code seamkit_testmod:ping}. */
    public static final Type<Ping> TYPE = new Type<>(SeamTestMod.id("ping"));
    /** The codec: the nonce as a UTF-8 string. */
    public static final StreamCodec<ByteBuf, Ping> STREAM_CODEC =
            ByteBufCodecs.STRING_UTF8.map(Ping::new, Ping::nonce);

    @Override
    public Type<Ping> type() {
        return TYPE;
    }
}
