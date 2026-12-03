package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.netty.buffer.ByteBuf;

/**
 * Sent by the client; the server answers with a {@link Pong}, handling it on the network thread.
 *
 * @param nonce echoed back in the pong
 */
public record PingNet(String nonce) implements CustomPacketPayload {
    /** The payload type, {@code seamkit_testmod:ping_net}. */
    public static final Type<PingNet> TYPE = new Type<>(SeamTestMod.id("ping_net"));
    /** The codec: the nonce as a UTF-8 string. */
    public static final StreamCodec<ByteBuf, PingNet> STREAM_CODEC =
            ByteBufCodecs.STRING_UTF8.map(PingNet::new, PingNet::nonce);

    @Override
    public Type<PingNet> type() {
        return TYPE;
    }
}
