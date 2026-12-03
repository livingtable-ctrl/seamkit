package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.netty.buffer.ByteBuf;

/**
 * The server's answer to a {@link Ping} or {@link PingNet}.
 *
 * @param nonce the ping's nonce
 * @param handledOnMainThread whether the server handled the ping on its main thread
 */
public record Pong(String nonce, boolean handledOnMainThread) implements CustomPacketPayload {
    /** The payload type, {@code seamkit_testmod:pong}. */
    public static final Type<Pong> TYPE = new Type<>(SeamTestMod.id("pong"));
    /** The codec: the nonce as a UTF-8 string, then the flag as one byte. */
    public static final StreamCodec<ByteBuf, Pong> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Pong::nonce,
            ByteBufCodecs.BOOL, Pong::handledOnMainThread,
            Pong::new);

    @Override
    public Type<Pong> type() {
        return TYPE;
    }
}
