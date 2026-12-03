package io.github.livingtablectrl.seamkit.network;

import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.codec.StreamDecoder;
import io.github.livingtablectrl.seamkit.codec.StreamMemberEncoder;
import io.netty.buffer.ByteBuf;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/**
 * A custom network payload. Mirrors the 1.21
 * {@code net.minecraft.network.protocol.common.custom.CustomPacketPayload}; in a backport only the import changes.
 * Register payloads with {@link Payloads#registrar} and send them with {@link PacketDistributor}.
 */
public interface CustomPacketPayload {
    /**
     * The type of this payload, which carries its id.
     *
     * @return the type
     */
    Type<? extends CustomPacketPayload> type();

    /**
     * Builds a codec from a value-first writer (such as {@code MyPayload::write}) and a reader (such as
     * {@code MyPayload::new}). The same as {@link StreamCodec#ofMember}.
     *
     * @param encoder writes a payload, payload first
     * @param decoder reads a payload
     * @param <B> the buffer type
     * @param <T> the payload type
     * @return the codec
     */
    static <B extends ByteBuf, T extends CustomPacketPayload> StreamCodec<B, T> codec(
            StreamMemberEncoder<B, T> encoder, StreamDecoder<B, T> decoder) {
        return StreamCodec.ofMember(encoder, decoder);
    }

    /**
     * The type of a payload: its id. Two types are equal when their ids are.
     *
     * @param id the payload id; its namespace must be the namespace the payload is registered in
     * @param <T> the payload type
     */
    record Type<T extends CustomPacketPayload>(ResourceLocation id) {
        /**
         * Creates a type.
         *
         * @param id the payload id
         * @throws NullPointerException if {@code id} is null
         */
        public Type {
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * A payload type together with its codec.
     *
     * @param type the payload type
     * @param codec the payload codec
     * @param <B> the buffer type
     * @param <T> the payload type
     */
    record TypeAndCodec<B extends ByteBuf, T extends CustomPacketPayload>(Type<T> type, StreamCodec<B, T> codec) {
        /**
         * Creates a pair.
         *
         * @param type the payload type
         * @param codec the payload codec
         * @throws NullPointerException if either is null
         */
        public TypeAndCodec {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(codec, "codec");
        }
    }
}
