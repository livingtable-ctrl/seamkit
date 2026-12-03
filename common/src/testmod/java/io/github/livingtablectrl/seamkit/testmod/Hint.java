package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import io.netty.buffer.ByteBuf;

/**
 * An optional payload sent to the client, in the all-optional namespace {@code seamkit_testopt}. Its handler does
 * nothing.
 *
 * @param value any number
 */
public record Hint(int value) implements CustomPacketPayload {
    /** The payload type, {@code seamkit_testopt:hint}. */
    public static final Type<Hint> TYPE = new Type<>(Ids.of(SeamTestMod.OPTIONAL_NAMESPACE, "hint"));
    /** The codec: the value as a var-int. */
    public static final StreamCodec<ByteBuf, Hint> STREAM_CODEC = ByteBufCodecs.VAR_INT.map(Hint::new, Hint::value);

    @Override
    public Type<Hint> type() {
        return TYPE;
    }
}
