package io.github.livingtablectrl.seamkit.codec;

import com.mojang.datafixers.util.Function3;
import com.mojang.datafixers.util.Function4;
import com.mojang.datafixers.util.Function5;
import com.mojang.datafixers.util.Function6;
import io.netty.buffer.ByteBuf;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Reads and writes values of type {@code V} using a buffer of type {@code B}. Mirrors the 1.21
 * {@code net.minecraft.network.codec.StreamCodec}.
 *
 * @param <B> the buffer type
 * @param <V> the value type
 */
public interface StreamCodec<B, V> extends StreamDecoder<B, V>, StreamEncoder<B, V> {
    /**
     * Builds a codec from an encoder and a decoder.
     *
     * @param encoder writes a value
     * @param decoder reads a value
     * @param <B> the buffer type
     * @param <V> the value type
     * @return the codec
     */
    static <B, V> StreamCodec<B, V> of(StreamEncoder<B, V> encoder, StreamDecoder<B, V> decoder) {
        return new StreamCodec<B, V>() {
            @Override
            public V decode(B buf) {
                return decoder.decode(buf);
            }

            @Override
            public void encode(B buf, V value) {
                encoder.encode(buf, value);
            }
        };
    }

    /**
     * Builds a codec from a value-first encoder (such as an instance method reference) and a decoder.
     *
     * @param encoder writes a value, value first
     * @param decoder reads a value
     * @param <B> the buffer type
     * @param <V> the value type
     * @return the codec
     */
    static <B, V> StreamCodec<B, V> ofMember(StreamMemberEncoder<B, V> encoder, StreamDecoder<B, V> decoder) {
        return new StreamCodec<B, V>() {
            @Override
            public V decode(B buf) {
                return decoder.decode(buf);
            }

            @Override
            public void encode(B buf, V value) {
                encoder.encode(value, buf);
            }
        };
    }

    /**
     * A codec that writes nothing and always decodes to the given instance.
     *
     * <p>Caution: it encodes zero bytes, so decoding never runs out of input. Never use it as the element codec of
     * an unlimited collection; pass a maximum size, or a hostile count near 2^31 loops for a very long time.
     *
     * @param instance the value returned by every decode
     * @param <B> the buffer type
     * @param <V> the value type
     * @return the codec
     */
    static <B, V> StreamCodec<B, V> unit(V instance) {
        return new StreamCodec<B, V>() {
            @Override
            public V decode(B buf) {
                return instance;
            }

            @Override
            public void encode(B buf, V value) {
                if (!value.equals(instance)) {
                    throw new IllegalStateException("Cannot encode '" + value + "', expected '" + instance + "'");
                }
            }
        };
    }

    /**
     * Combines one component codec into a codec for a type built from that component.
     *
     * @param codec1 codec for component 1
     * @param getter1 reads component 1 from a value
     * @param constructor builds a value from the decoded component
     * @param <B> the buffer type
     * @param <C> the composite value type
     * @param <T1> the type of component 1
     * @return the codec
     */
    static <B, C, T1> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> codec1,
            Function<C, T1> getter1,
            Function<T1, C> constructor) {
        return new StreamCodec<B, C>() {
            @Override
            public C decode(B buf) {
                T1 t1 = codec1.decode(buf);
                return constructor.apply(t1);
            }

            @Override
            public void encode(B buf, C value) {
                codec1.encode(buf, getter1.apply(value));
            }
        };
    }

    /**
     * Combines two component codecs into a codec for a type built from those components, written in the order given.
     *
     * @param codec1 codec for component 1
     * @param getter1 reads component 1 from a value
     * @param codec2 codec for component 2
     * @param getter2 reads component 2 from a value
     * @param constructor builds a value from the decoded components
     * @param <B> the buffer type
     * @param <C> the composite value type
     * @param <T1> the type of component 1
     * @param <T2> the type of component 2
     * @return the codec
     */
    static <B, C, T1, T2> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> codec1,
            Function<C, T1> getter1,
            StreamCodec<? super B, T2> codec2,
            Function<C, T2> getter2,
            BiFunction<T1, T2, C> constructor) {
        return new StreamCodec<B, C>() {
            @Override
            public C decode(B buf) {
                T1 t1 = codec1.decode(buf);
                T2 t2 = codec2.decode(buf);
                return constructor.apply(t1, t2);
            }

            @Override
            public void encode(B buf, C value) {
                codec1.encode(buf, getter1.apply(value));
                codec2.encode(buf, getter2.apply(value));
            }
        };
    }

    /**
     * Combines three component codecs into a codec for a type built from those components, written in the order
     * given.
     *
     * @param codec1 codec for component 1
     * @param getter1 reads component 1 from a value
     * @param codec2 codec for component 2
     * @param getter2 reads component 2 from a value
     * @param codec3 codec for component 3
     * @param getter3 reads component 3 from a value
     * @param constructor builds a value from the decoded components
     * @param <B> the buffer type
     * @param <C> the composite value type
     * @param <T1> the type of component 1
     * @param <T2> the type of component 2
     * @param <T3> the type of component 3
     * @return the codec
     */
    static <B, C, T1, T2, T3> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> codec1,
            Function<C, T1> getter1,
            StreamCodec<? super B, T2> codec2,
            Function<C, T2> getter2,
            StreamCodec<? super B, T3> codec3,
            Function<C, T3> getter3,
            Function3<T1, T2, T3, C> constructor) {
        return new StreamCodec<B, C>() {
            @Override
            public C decode(B buf) {
                T1 t1 = codec1.decode(buf);
                T2 t2 = codec2.decode(buf);
                T3 t3 = codec3.decode(buf);
                return constructor.apply(t1, t2, t3);
            }

            @Override
            public void encode(B buf, C value) {
                codec1.encode(buf, getter1.apply(value));
                codec2.encode(buf, getter2.apply(value));
                codec3.encode(buf, getter3.apply(value));
            }
        };
    }

    /**
     * Combines four component codecs into a codec for a type built from those components, written in the order
     * given.
     *
     * @param codec1 codec for component 1
     * @param getter1 reads component 1 from a value
     * @param codec2 codec for component 2
     * @param getter2 reads component 2 from a value
     * @param codec3 codec for component 3
     * @param getter3 reads component 3 from a value
     * @param codec4 codec for component 4
     * @param getter4 reads component 4 from a value
     * @param constructor builds a value from the decoded components
     * @param <B> the buffer type
     * @param <C> the composite value type
     * @param <T1> the type of component 1
     * @param <T2> the type of component 2
     * @param <T3> the type of component 3
     * @param <T4> the type of component 4
     * @return the codec
     */
    static <B, C, T1, T2, T3, T4> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> codec1,
            Function<C, T1> getter1,
            StreamCodec<? super B, T2> codec2,
            Function<C, T2> getter2,
            StreamCodec<? super B, T3> codec3,
            Function<C, T3> getter3,
            StreamCodec<? super B, T4> codec4,
            Function<C, T4> getter4,
            Function4<T1, T2, T3, T4, C> constructor) {
        return new StreamCodec<B, C>() {
            @Override
            public C decode(B buf) {
                T1 t1 = codec1.decode(buf);
                T2 t2 = codec2.decode(buf);
                T3 t3 = codec3.decode(buf);
                T4 t4 = codec4.decode(buf);
                return constructor.apply(t1, t2, t3, t4);
            }

            @Override
            public void encode(B buf, C value) {
                codec1.encode(buf, getter1.apply(value));
                codec2.encode(buf, getter2.apply(value));
                codec3.encode(buf, getter3.apply(value));
                codec4.encode(buf, getter4.apply(value));
            }
        };
    }

    /**
     * Combines five component codecs into a codec for a type built from those components, written in the order
     * given.
     *
     * @param codec1 codec for component 1
     * @param getter1 reads component 1 from a value
     * @param codec2 codec for component 2
     * @param getter2 reads component 2 from a value
     * @param codec3 codec for component 3
     * @param getter3 reads component 3 from a value
     * @param codec4 codec for component 4
     * @param getter4 reads component 4 from a value
     * @param codec5 codec for component 5
     * @param getter5 reads component 5 from a value
     * @param constructor builds a value from the decoded components
     * @param <B> the buffer type
     * @param <C> the composite value type
     * @param <T1> the type of component 1
     * @param <T2> the type of component 2
     * @param <T3> the type of component 3
     * @param <T4> the type of component 4
     * @param <T5> the type of component 5
     * @return the codec
     */
    static <B, C, T1, T2, T3, T4, T5> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> codec1,
            Function<C, T1> getter1,
            StreamCodec<? super B, T2> codec2,
            Function<C, T2> getter2,
            StreamCodec<? super B, T3> codec3,
            Function<C, T3> getter3,
            StreamCodec<? super B, T4> codec4,
            Function<C, T4> getter4,
            StreamCodec<? super B, T5> codec5,
            Function<C, T5> getter5,
            Function5<T1, T2, T3, T4, T5, C> constructor) {
        return new StreamCodec<B, C>() {
            @Override
            public C decode(B buf) {
                T1 t1 = codec1.decode(buf);
                T2 t2 = codec2.decode(buf);
                T3 t3 = codec3.decode(buf);
                T4 t4 = codec4.decode(buf);
                T5 t5 = codec5.decode(buf);
                return constructor.apply(t1, t2, t3, t4, t5);
            }

            @Override
            public void encode(B buf, C value) {
                codec1.encode(buf, getter1.apply(value));
                codec2.encode(buf, getter2.apply(value));
                codec3.encode(buf, getter3.apply(value));
                codec4.encode(buf, getter4.apply(value));
                codec5.encode(buf, getter5.apply(value));
            }
        };
    }

    /**
     * Combines six component codecs into a codec for a type built from those components, written in the order given.
     *
     * @param codec1 codec for component 1
     * @param getter1 reads component 1 from a value
     * @param codec2 codec for component 2
     * @param getter2 reads component 2 from a value
     * @param codec3 codec for component 3
     * @param getter3 reads component 3 from a value
     * @param codec4 codec for component 4
     * @param getter4 reads component 4 from a value
     * @param codec5 codec for component 5
     * @param getter5 reads component 5 from a value
     * @param codec6 codec for component 6
     * @param getter6 reads component 6 from a value
     * @param constructor builds a value from the decoded components
     * @param <B> the buffer type
     * @param <C> the composite value type
     * @param <T1> the type of component 1
     * @param <T2> the type of component 2
     * @param <T3> the type of component 3
     * @param <T4> the type of component 4
     * @param <T5> the type of component 5
     * @param <T6> the type of component 6
     * @return the codec
     */
    static <B, C, T1, T2, T3, T4, T5, T6> StreamCodec<B, C> composite(
            StreamCodec<? super B, T1> codec1,
            Function<C, T1> getter1,
            StreamCodec<? super B, T2> codec2,
            Function<C, T2> getter2,
            StreamCodec<? super B, T3> codec3,
            Function<C, T3> getter3,
            StreamCodec<? super B, T4> codec4,
            Function<C, T4> getter4,
            StreamCodec<? super B, T5> codec5,
            Function<C, T5> getter5,
            StreamCodec<? super B, T6> codec6,
            Function<C, T6> getter6,
            Function6<T1, T2, T3, T4, T5, T6, C> constructor) {
        return new StreamCodec<B, C>() {
            @Override
            public C decode(B buf) {
                T1 t1 = codec1.decode(buf);
                T2 t2 = codec2.decode(buf);
                T3 t3 = codec3.decode(buf);
                T4 t4 = codec4.decode(buf);
                T5 t5 = codec5.decode(buf);
                T6 t6 = codec6.decode(buf);
                return constructor.apply(t1, t2, t3, t4, t5, t6);
            }

            @Override
            public void encode(B buf, C value) {
                codec1.encode(buf, getter1.apply(value));
                codec2.encode(buf, getter2.apply(value));
                codec3.encode(buf, getter3.apply(value));
                codec4.encode(buf, getter4.apply(value));
                codec5.encode(buf, getter5.apply(value));
                codec6.encode(buf, getter6.apply(value));
            }
        };
    }

    /**
     * Maps this codec's value type to another and back.
     *
     * @param to converts a decoded value to the new type
     * @param from converts a new-type value back before encoding
     * @param <O> the new value type
     * @return the mapped codec
     */
    default <O> StreamCodec<B, O> map(Function<? super V, ? extends O> to, Function<? super O, ? extends V> from) {
        StreamCodec<B, V> self = this;
        return new StreamCodec<B, O>() {
            @Override
            public O decode(B buf) {
                return to.apply(self.decode(buf));
            }

            @Override
            public void encode(B buf, O value) {
                self.encode(buf, from.apply(value));
            }
        };
    }

    /**
     * Adapts this codec to a different buffer type that can be converted to this codec's buffer type.
     *
     * @param conversion converts the outer buffer to this codec's buffer type
     * @param <O> the outer buffer type
     * @return the adapted codec
     */
    default <O extends ByteBuf> StreamCodec<O, V> mapStream(Function<O, ? extends B> conversion) {
        StreamCodec<B, V> self = this;
        return new StreamCodec<O, V>() {
            @Override
            public V decode(O buf) {
                return self.decode(conversion.apply(buf));
            }

            @Override
            public void encode(O buf, V value) {
                self.encode(conversion.apply(buf), value);
            }
        };
    }

    /**
     * Writes a key with this codec, then lets the codec chosen by that key read or write the rest.
     *
     * @param typeOf gets the key for a value
     * @param codecFor gets the codec for a key
     * @param <U> the dispatched value type
     * @return the dispatching codec
     */
    default <U> StreamCodec<B, U> dispatch(
            Function<? super U, ? extends V> typeOf,
            Function<? super V, ? extends StreamCodec<? super B, ? extends U>> codecFor) {
        StreamCodec<B, V> self = this;
        return new StreamCodec<B, U>() {
            @Override
            public U decode(B buf) {
                V key = self.decode(buf);
                return codecFor.apply(key).decode(buf);
            }

            @Override
            @SuppressWarnings("unchecked")
            public void encode(B buf, U value) {
                V key = typeOf.apply(value);
                StreamCodec<? super B, U> codec = (StreamCodec<? super B, U>) codecFor.apply(key);
                self.encode(buf, key);
                codec.encode(buf, value);
            }
        };
    }

    /**
     * Views this codec as one for a narrower buffer type. This is a type-level change only.
     *
     * @param <S> the narrower buffer type
     * @return this codec, typed for the narrower buffer
     */
    @SuppressWarnings("unchecked")
    default <S extends B> StreamCodec<S, V> cast() {
        return (StreamCodec<S, V>) this;
    }

    /**
     * Applies a codec operation such as {@code ByteBufCodecs.list()}.
     *
     * @param operation the operation
     * @param <O> the resulting value type
     * @return the resulting codec
     */
    default <O> StreamCodec<B, O> apply(CodecOperation<B, V, O> operation) {
        return operation.apply(this);
    }

    /**
     * Turns a codec for one value type into a codec for another.
     *
     * @param <B> the buffer type
     * @param <S> the source value type
     * @param <T> the target value type
     */
    @FunctionalInterface
    interface CodecOperation<B, S, T> {
        /**
         * Wraps the given codec.
         *
         * @param codec the source codec
         * @return the resulting codec
         */
        StreamCodec<B, T> apply(StreamCodec<B, S> codec);
    }
}
