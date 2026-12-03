package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.netty.buffer.ByteBuf;

/**
 * Raw bytes sent to the client, for the size-limit test. Its handler does nothing.
 *
 * @param data the bytes
 */
public record Blob(byte[] data) implements CustomPacketPayload {
    /** The payload type, {@code seamkit_testmod:blob}. */
    public static final Type<Blob> TYPE = new Type<>(SeamTestMod.id("blob"));
    /** The codec: a var-int length, then the bytes. */
    public static final StreamCodec<ByteBuf, Blob> STREAM_CODEC =
            ByteBufCodecs.BYTE_ARRAY.map(Blob::new, Blob::data);

    @Override
    public Type<Blob> type() {
        return TYPE;
    }
}
