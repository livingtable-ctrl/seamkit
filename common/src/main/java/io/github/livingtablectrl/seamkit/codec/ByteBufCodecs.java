package io.github.livingtablectrl.seamkit.codec;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufInputStream;
import io.netty.buffer.ByteBufOutputStream;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagTypes;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;

/**
 * Ready-made {@link StreamCodec}s for plain {@link ByteBuf}s. Mirrors the subset of the 1.21
 * {@code net.minecraft.network.codec.ByteBufCodecs}, including the registry-aware codecs ({@link #registry},
 * {@link #holderRegistry}, {@link #fromCodecWithRegistries}).
 *
 * <p>Wire formats follow vanilla 1.20.1: var-ints and var-longs use the standard 7-bit encoding, strings are a
 * var-int byte length plus UTF-8, byte arrays are a var-int length plus the bytes, and NBT is written the way
 * {@code FriendlyByteBuf.writeNbt} does.
 *
 * <p>Decoding malformed input (truncated data, a var-int that is too long, over-quota or unknown NBT, a string or
 * count over its limit, an unknown id) throws {@link DecoderException}, for every codec here except the fixed-width
 * primitives {@link #BOOL}, {@link #BYTE}, {@link #SHORT}, {@link #INT}, {@link #FLOAT} and {@link #DOUBLE}, which
 * throw the buffer's {@link IndexOutOfBoundsException} when truncated. Exceptions thrown by caller-supplied codecs and
 * functions are not converted. The registry codecs also throw {@link IllegalStateException}, unwrapped, when the
 * buffer's registry access has no such registry: that is a local setup error, not malformed input.
 */
public final class ByteBufCodecs {
    /** Vanilla's default NBT read quota in bytes. */
    private static final long NBT_QUOTA = 2097152L;
    /** Largest initial capacity requested from a collection factory, so a hostile count cannot force a big one. */
    private static final int MAX_INITIAL_CAPACITY = 65536;
    private static final int MAX_STRING = 32767;
    /** The most bytes {@code DataOutput.writeUTF}, and so an NBT string, can hold. */
    private static final int MAX_NBT_STRING_BYTES = 65535;

    /** A boolean as one byte. */
    public static final StreamCodec<ByteBuf, Boolean> BOOL =
            StreamCodec.of(ByteBuf::writeBoolean, ByteBuf::readBoolean);

    /** A byte. */
    public static final StreamCodec<ByteBuf, Byte> BYTE = StreamCodec.of(
            (buf, value) -> buf.writeByte(value), ByteBuf::readByte);

    /** A short as two bytes. */
    public static final StreamCodec<ByteBuf, Short> SHORT = StreamCodec.of(
            (buf, value) -> buf.writeShort(value), ByteBuf::readShort);

    /** An int as four bytes. */
    public static final StreamCodec<ByteBuf, Integer> INT = StreamCodec.of(
            (buf, value) -> buf.writeInt(value), ByteBuf::readInt);

    /** An int as a var-int (1 to 5 bytes; negative numbers take 5). */
    public static final StreamCodec<ByteBuf, Integer> VAR_INT = StreamCodec.of(
            (buf, value) -> friendly(buf).writeVarInt(value),
            ByteBufCodecs::readVarInt);

    /** A long as a var-long (1 to 10 bytes). */
    public static final StreamCodec<ByteBuf, Long> VAR_LONG = StreamCodec.of(
            (buf, value) -> friendly(buf).writeVarLong(value),
            ByteBufCodecs::readVarLong);

    /** A float as four bytes. */
    public static final StreamCodec<ByteBuf, Float> FLOAT = StreamCodec.of(
            (buf, value) -> buf.writeFloat(value), ByteBuf::readFloat);

    /** A double as eight bytes. */
    public static final StreamCodec<ByteBuf, Double> DOUBLE = StreamCodec.of(
            (buf, value) -> buf.writeDouble(value), ByteBuf::readDouble);

    /** A byte array with a var-int length prefix. */
    public static final StreamCodec<ByteBuf, byte[]> BYTE_ARRAY = StreamCodec.of(
            (buf, value) -> friendly(buf).writeByteArray(value),
            buf -> decoding("byte array", () -> friendly(buf).readByteArray()));

    /** A UTF-8 string of at most 32767 characters. */
    public static final StreamCodec<ByteBuf, String> STRING_UTF8 = stringUtf8(MAX_STRING);

    /**
     * Any NBT tag except the end tag: the tag type id, then the payload. Reading is limited to vanilla's 2 MiB NBT
     * quota. Null and the end tag are rejected when encoding, and the end tag when decoding. A string value or a
     * compound key anywhere in the tag longer than NBT's 65535 (modified) UTF-8 bytes throws {@link EncoderException}
     * before anything is written; vanilla (and so 1.21's codec) would silently write an empty string for a value,
     * and fail partway through the write for a key.
     */
    public static final StreamCodec<ByteBuf, Tag> TAG = StreamCodec.of(ByteBufCodecs::writeTag, ByteBufCodecs::readTag);

    /**
     * A compound tag. Unlike vanilla's nullable {@code writeNbt}, null is rejected on both sides, as in 1.21: encoding
     * null throws {@link EncoderException} and decoding the end-tag marker throws {@link DecoderException}. Like
     * {@link #TAG}, a string value or compound key over 65535 UTF-8 bytes throws {@link EncoderException} before
     * anything is written, where 1.21 would silently write an empty string for a value, and fail partway through the
     * write for a key. Reading is limited to vanilla's 2 MiB NBT quota.
     */
    public static final StreamCodec<ByteBuf, CompoundTag> COMPOUND_TAG = StreamCodec.of(
            ByteBufCodecs::writeCompound, ByteBufCodecs::readCompound);

    /**
     * An optional compound tag; {@link Optional#empty()} is the single end-tag byte on the wire. A present tag
     * follows {@link #COMPOUND_TAG}'s rules, including the 65535-byte check of string values and keys, which throws
     * {@link EncoderException} before anything is written.
     */
    public static final StreamCodec<ByteBuf, Optional<CompoundTag>> OPTIONAL_COMPOUND_TAG = StreamCodec.of(
            ByteBufCodecs::writeOptionalCompound, buf -> Optional.ofNullable(readNbtOrNull(buf)));

    private ByteBufCodecs() {}

    /**
     * A UTF-8 string codec with a custom character limit. Encoding a longer string throws {@link EncoderException},
     * and decoding one throws {@link DecoderException}.
     *
     * @param maxLength the maximum number of characters
     * @return the codec
     */
    public static StreamCodec<ByteBuf, String> stringUtf8(int maxLength) {
        return StreamCodec.of(
                (buf, value) -> friendly(buf).writeUtf(value, maxLength),
                buf -> decoding("string", () -> friendly(buf).readUtf(maxLength)));
    }

    /**
     * A codec that stores a value through a {@link Codec} as an NBT tag (see {@link #TAG}). A codec error becomes an
     * {@link EncoderException} or {@link DecoderException} whose message includes the codec's error text.
     *
     * @param codec the codec used to turn the value into and out of NBT
     * @param <T> the value type
     * @return the codec
     */
    public static <T> StreamCodec<ByteBuf, T> fromCodec(Codec<T> codec) {
        return StreamCodec.of(
                (buf, value) -> {
                    DataResult<Tag> result = codec.encodeStart(NbtOps.INSTANCE, value);
                    Optional<Tag> tag = result.result();
                    if (tag.isEmpty()) {
                        throw new EncoderException("Failed to encode: " + errorText(result));
                    }
                    TAG.encode(buf, tag.get());
                },
                buf -> {
                    Tag tag = TAG.decode(buf);
                    DataResult<T> result = codec.parse(NbtOps.INSTANCE, tag);
                    Optional<T> value = result.result();
                    if (value.isEmpty()) {
                        throw new DecoderException("Failed to decode: " + errorText(result));
                    }
                    return value.get();
                });
    }

    /**
     * Like {@link #fromCodec(Codec)}, but encodes through {@link RegistryOps} built from the buffer's
     * {@link RegistryFriendlyByteBuf#registryAccess()}, so codecs that look up registry entries work.
     *
     * @param codec the codec used to turn the value into and out of NBT
     * @param <T> the value type
     * @return the codec
     */
    public static <T> StreamCodec<RegistryFriendlyByteBuf, T> fromCodecWithRegistries(Codec<T> codec) {
        return StreamCodec.of(
                (buf, value) -> {
                    RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, buf.registryAccess());
                    DataResult<Tag> result = codec.encodeStart(ops, value);
                    Optional<Tag> tag = result.result();
                    if (tag.isEmpty()) {
                        throw new EncoderException("Failed to encode: " + errorText(result));
                    }
                    TAG.encode(buf, tag.get());
                },
                buf -> {
                    Tag tag = TAG.decode(buf);
                    RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, buf.registryAccess());
                    DataResult<T> result = codec.parse(ops, tag);
                    Optional<T> value = result.result();
                    if (value.isEmpty()) {
                        throw new DecoderException("Failed to decode: " + errorText(result));
                    }
                    return value.get();
                });
    }

    /**
     * A codec that stores a registry entry as its var-int registry id, looked up in the registry the buffer's
     * {@link RegistryFriendlyByteBuf#registryAccess()} provides. Encoding a value that is not in the registry throws
     * {@link EncoderException}; decoding an unknown id throws {@link DecoderException}.
     *
     * @param registryKey the registry to use
     * @param <T> the value type
     * @return the codec
     * @throws IllegalStateException when encoding or decoding, if the buffer's registry access has no such registry;
     *     a local setup error rather than malformed input, so it is not wrapped in a decoder exception
     */
    public static <T> StreamCodec<RegistryFriendlyByteBuf, T> registry(ResourceKey<? extends Registry<T>> registryKey) {
        return StreamCodec.of(
                (buf, value) -> buf.writeVarInt(idOf(buf.registryAccess().registryOrThrow(registryKey), value)),
                buf -> {
                    Registry<T> registry = buf.registryAccess().registryOrThrow(registryKey);
                    return holderById(registry, readVarInt(buf)).value();
                });
    }

    /**
     * Like {@link #registry(ResourceKey)}, but for {@link Holder}s. Encoding needs a bound registry reference
     * holder (not {@link Holder#direct}) whose value is in the registry, else {@link EncoderException}.
     *
     * @param registryKey the registry to use
     * @param <T> the value type
     * @return the codec
     * @throws IllegalStateException when encoding or decoding, if the buffer's registry access has no such registry;
     *     a local setup error rather than malformed input, so it is not wrapped in a decoder exception
     */
    public static <T> StreamCodec<RegistryFriendlyByteBuf, Holder<T>> holderRegistry(
            ResourceKey<? extends Registry<T>> registryKey) {
        return StreamCodec.of(
                (buf, holder) -> {
                    if (!(holder instanceof Holder.Reference<T> reference) || !reference.isBound()) {
                        throw new EncoderException("Not a bound registry holder: " + holder);
                    }
                    buf.writeVarInt(idOf(buf.registryAccess().registryOrThrow(registryKey), reference.value()));
                },
                buf -> {
                    Registry<T> registry = buf.registryAccess().registryOrThrow(registryKey);
                    return holderById(registry, readVarInt(buf));
                });
    }

    /** Views the buffer as a friendly one, reusing it when it already is, so the usual case allocates nothing. */
    private static FriendlyByteBuf friendly(ByteBuf buf) {
        return buf instanceof FriendlyByteBuf friendly ? friendly : new FriendlyByteBuf(buf);
    }

    private static <T> int idOf(Registry<T> registry, T value) {
        int id = registry.getId(value);
        // Defaulted registries answer the default's id for an unknown value, so check the id maps back to it.
        if (id < 0 || registry.byId(id) != value) {
            throw new EncoderException("Value is not in registry " + registry.key().location() + ": " + value);
        }
        return id;
    }

    private static <T> Holder.Reference<T> holderById(Registry<T> registry, int id) {
        return registry.getHolder(id).orElseThrow(
                () -> new DecoderException("Unknown id " + id + " for registry " + registry.key().location()));
    }

    /**
     * Wraps a codec so a value may be absent: a boolean, then the value if present.
     *
     * @param codec the codec for the present value
     * @param <B> the buffer type
     * @param <V> the value type
     * @return the optional codec
     */
    public static <B extends ByteBuf, V> StreamCodec<B, Optional<V>> optional(StreamCodec<B, V> codec) {
        return new StreamCodec<B, Optional<V>>() {
            @Override
            public Optional<V> decode(B buf) {
                return readFlag(buf) ? Optional.of(codec.decode(buf)) : Optional.empty();
            }

            @Override
            public void encode(B buf, Optional<V> value) {
                if (value.isPresent()) {
                    buf.writeBoolean(true);
                    codec.encode(buf, value.get());
                } else {
                    buf.writeBoolean(false);
                }
            }
        };
    }

    /**
     * A codec for an {@link Either}, as 1.21's {@code ByteBufCodecs.either}: a boolean ({@code true} for a left
     * value), then the value with the codec for its side. A null {@code Either}, or one holding null, throws
     * {@link EncoderException} before anything is written.
     *
     * @param left the codec for a left value
     * @param right the codec for a right value
     * @param <B> the buffer type
     * @param <L> the left type
     * @param <R> the right type
     * @return the codec
     */
    public static <B extends ByteBuf, L, R> StreamCodec<B, Either<L, R>> either(
            StreamCodec<? super B, L> left, StreamCodec<? super B, R> right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        return new StreamCodec<B, Either<L, R>>() {
            @Override
            public Either<L, R> decode(B buf) {
                return readFlag(buf) ? Either.left(left.decode(buf)) : Either.right(right.decode(buf));
            }

            @Override
            public void encode(B buf, Either<L, R> value) {
                // Checked before anything is written; DFU allows Either.left(null), which no codec can write.
                if (value == null) {
                    throw new EncoderException("Cannot encode a null Either");
                }
                value.map(l -> {
                    if (l == null) {
                        throw new EncoderException("Cannot encode an Either whose left value is null");
                    }
                    buf.writeBoolean(true);
                    left.encode(buf, l);
                    return null;
                }, r -> {
                    if (r == null) {
                        throw new EncoderException("Cannot encode an Either whose right value is null");
                    }
                    buf.writeBoolean(false);
                    right.encode(buf, r);
                    return null;
                });
            }
        };
    }

    /**
     * A codec for a collection with no size limit beyond the int range: a var-int count, then each element.
     *
     * <p>Caution: with no size limit, a hostile count is only stopped by running out of bytes, so never use a
     * zero-byte element codec such as {@link StreamCodec#unit(Object)} here; pass a maximum size instead.
     *
     * <p>Elements are written in the collection's iteration order, so callers must pass ordered collections
     * ({@code List}, {@code LinkedHashMap} views, {@code TreeSet}) whenever the encoded bytes must be stable.
     *
     * @param factory creates the collection to decode into; the argument is a capacity hint
     * @param elementCodec the codec for each element
     * @param <B> the buffer type
     * @param <V> the element type
     * @param <C> the collection type
     * @return the codec
     */
    public static <B extends ByteBuf, V, C extends Collection<V>> StreamCodec<B, C> collection(
            IntFunction<C> factory, StreamCodec<? super B, V> elementCodec) {
        return collection(factory, elementCodec, Integer.MAX_VALUE);
    }

    /**
     * A codec for a collection with a maximum size: a var-int count, then each element. Encoding more than
     * {@code maxSize} elements throws {@link EncoderException}; decoding a count above it, or a negative count,
     * throws {@link DecoderException}.
     *
     * <p>Elements are written in the collection's iteration order, so callers must pass ordered collections
     * ({@code List}, {@code LinkedHashSet}, {@code TreeSet}) whenever the encoded bytes must be stable.
     *
     * @param factory creates the collection to decode into; the argument is a capacity hint
     * @param elementCodec the codec for each element
     * @param maxSize the largest allowed element count
     * @param <B> the buffer type
     * @param <V> the element type
     * @param <C> the collection type
     * @return the codec
     */
    public static <B extends ByteBuf, V, C extends Collection<V>> StreamCodec<B, C> collection(
            IntFunction<C> factory, StreamCodec<? super B, V> elementCodec, int maxSize) {
        return new StreamCodec<B, C>() {
            @Override
            public C decode(B buf) {
                int count = readCount(buf, maxSize);
                C result = factory.apply(Math.min(count, MAX_INITIAL_CAPACITY));
                for (int i = 0; i < count; i++) {
                    result.add(elementCodec.decode(buf));
                }
                return result;
            }

            @Override
            public void encode(B buf, C value) {
                writeCount(buf, value.size(), maxSize);
                for (V element : value) {
                    elementCodec.encode(buf, element);
                }
            }
        };
    }

    /**
     * An operation that turns an element codec into a list codec with no size limit beyond the int range.
     * Elements are written in list order.
     *
     * <p>Caution: with no size limit, a hostile count is only stopped by running out of bytes, so never use a
     * zero-byte element codec such as {@link StreamCodec#unit(Object)} here; pass a maximum size instead.
     *
     * @param <B> the buffer type
     * @param <V> the element type
     * @return the operation, for use with {@link StreamCodec#apply}
     */
    public static <B extends ByteBuf, V> StreamCodec.CodecOperation<B, V, List<V>> list() {
        return codec -> collection(ArrayList::new, codec);
    }

    /**
     * An operation that turns an element codec into a list codec with a maximum size; see
     * {@link #collection(IntFunction, StreamCodec, int)} for the limit behaviour. Elements are written in list order.
     *
     * @param maxSize the largest allowed element count
     * @param <B> the buffer type
     * @param <V> the element type
     * @return the operation, for use with {@link StreamCodec#apply}
     */
    public static <B extends ByteBuf, V> StreamCodec.CodecOperation<B, V, List<V>> list(int maxSize) {
        return codec -> collection(ArrayList::new, codec, maxSize);
    }

    /**
     * A codec for a map with no size limit beyond the int range: a var-int entry count, then each key and value.
     *
     * <p>Caution: with no size limit, a hostile count is only stopped by running out of bytes, so never use a
     * zero-byte codec such as {@link StreamCodec#unit(Object)} for keys and values here; pass a maximum size instead.
     *
     * <p>Entries are written in the map's iteration order, so callers must pass ordered maps
     * ({@code LinkedHashMap}, {@code TreeMap}) whenever the encoded bytes must be stable.
     *
     * @param factory creates the map to decode into; the argument is a capacity hint
     * @param keyCodec the codec for keys
     * @param valueCodec the codec for values
     * @param <B> the buffer type
     * @param <K> the key type
     * @param <V> the value type
     * @param <M> the map type
     * @return the codec
     */
    public static <B extends ByteBuf, K, V, M extends Map<K, V>> StreamCodec<B, M> map(
            IntFunction<? extends M> factory,
            StreamCodec<? super B, K> keyCodec,
            StreamCodec<? super B, V> valueCodec) {
        return map(factory, keyCodec, valueCodec, Integer.MAX_VALUE);
    }

    /**
     * A codec for a map with a maximum size: a var-int entry count, then each key and value. Encoding more than
     * {@code maxSize} entries throws {@link EncoderException}; decoding a count above it, or a negative count, throws
     * {@link DecoderException}.
     *
     * <p>Entries are written in the map's iteration order, so callers must pass ordered maps
     * ({@code LinkedHashMap}, {@code TreeMap}) whenever the encoded bytes must be stable.
     *
     * @param factory creates the map to decode into; the argument is a capacity hint
     * @param keyCodec the codec for keys
     * @param valueCodec the codec for values
     * @param maxSize the largest allowed entry count
     * @param <B> the buffer type
     * @param <K> the key type
     * @param <V> the value type
     * @param <M> the map type
     * @return the codec
     */
    public static <B extends ByteBuf, K, V, M extends Map<K, V>> StreamCodec<B, M> map(
            IntFunction<? extends M> factory,
            StreamCodec<? super B, K> keyCodec,
            StreamCodec<? super B, V> valueCodec,
            int maxSize) {
        return new StreamCodec<B, M>() {
            @Override
            public M decode(B buf) {
                int count = readCount(buf, maxSize);
                M result = factory.apply(Math.min(count, MAX_INITIAL_CAPACITY));
                for (int i = 0; i < count; i++) {
                    K key = keyCodec.decode(buf);
                    V value = valueCodec.decode(buf);
                    result.put(key, value);
                }
                return result;
            }

            @Override
            public void encode(B buf, M value) {
                writeCount(buf, value.size(), maxSize);
                for (Map.Entry<K, V> entry : value.entrySet()) {
                    keyCodec.encode(buf, entry.getKey());
                    valueCodec.encode(buf, entry.getValue());
                }
            }
        };
    }

    /**
     * A codec that stores a value as a var-int id. On decode, an id for which {@code fromId} returns null or throws
     * {@link IndexOutOfBoundsException} is an unknown id and throws {@link DecoderException}; other exceptions from
     * {@code fromId} are passed through.
     *
     * @param fromId finds the value for an id
     * @param toId gets the id of a value
     * @param <T> the value type
     * @return the codec
     */
    public static <T> StreamCodec<ByteBuf, T> idMapper(IntFunction<T> fromId, ToIntFunction<T> toId) {
        return StreamCodec.of(
                (buf, value) -> friendly(buf).writeVarInt(toId.applyAsInt(value)),
                buf -> {
                    int id = readVarInt(buf);
                    T value;
                    try {
                        value = fromId.apply(id);
                    } catch (IndexOutOfBoundsException e) {
                        throw new DecoderException("Unknown id " + id, e);
                    }
                    if (value == null) {
                        throw new DecoderException("Unknown id " + id);
                    }
                    return value;
                });
    }

    /** Runs a vanilla read, turning any failure caused by the input bytes into a {@link DecoderException}. */
    static <T> T decoding(String what, Supplier<T> read) {
        try {
            return read.get();
        } catch (DecoderException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new DecoderException("Failed to read " + what + ": " + e.getMessage(), e);
        }
    }

    static int readVarInt(ByteBuf buf) {
        return decoding("var-int", () -> friendly(buf).readVarInt());
    }

    private static long readVarLong(ByteBuf buf) {
        return decoding("var-long", () -> friendly(buf).readVarLong());
    }

    private static boolean readFlag(ByteBuf buf) {
        return decoding("flag", buf::readBoolean);
    }

    private static int readCount(ByteBuf buf, int maxSize) {
        int count = readVarInt(buf);
        if (count < 0 || count > maxSize) {
            throw new DecoderException("Count " + count + " is outside the allowed range 0.." + maxSize);
        }
        return count;
    }

    private static void writeCount(ByteBuf buf, int size, int maxSize) {
        if (size > maxSize) {
            throw new EncoderException("Size " + size + " is larger than the allowed maximum " + maxSize);
        }
        friendly(buf).writeVarInt(size);
    }

    private static void writeTag(ByteBuf buf, Tag tag) {
        if (tag == null || tag.getId() == 0) {
            throw new EncoderException("Cannot encode a null or end tag");
        }
        requireWritableStrings(tag);
        try {
            ByteBufOutputStream out = new ByteBufOutputStream(buf);
            out.writeByte(tag.getId());
            tag.write(out);
        } catch (IOException e) {
            // Over-long strings and keys are caught above; say why anything else failed, not just that it did.
            throw new EncoderException("Failed to write tag: " + e.getMessage(), e);
        }
    }

    /**
     * Rejects any string value that vanilla's {@code StringTag.write} would silently replace with "", and any compound
     * key that {@code writeUTF} would refuse partway through the write.
     */
    private static void requireWritableStrings(Tag tag) {
        if (tag instanceof StringTag string) {
            requireWritableUtf("string", string.getAsString());
        } else if (tag instanceof CompoundTag compound) {
            for (String key : compound.getAllKeys()) {
                requireWritableUtf("key", key);
                requireWritableStrings(compound.get(key));
            }
        } else if (tag instanceof ListTag list) {
            for (Tag element : list) {
                requireWritableStrings(element);
            }
        }
    }

    private static void requireWritableUtf(String what, String value) {
        long bytes = modifiedUtf8Length(value);
        if (bytes > MAX_NBT_STRING_BYTES) {
            throw new EncoderException("NBT " + what + " too long: " + bytes + " UTF-8 bytes, the limit is "
                    + MAX_NBT_STRING_BYTES);
        }
    }

    /** The length {@code DataOutput.writeUTF} would write for the string, without its 2-byte length prefix. */
    private static long modifiedUtf8Length(String value) {
        long bytes = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            bytes += c >= 0x0001 && c <= 0x007F ? 1 : c <= 0x07FF ? 2 : 3;
        }
        return bytes;
    }

    private static Tag readTag(ByteBuf buf) {
        try {
            ByteBufInputStream in = new ByteBufInputStream(buf);
            int id = in.readByte();
            if (id == 0) {
                throw new DecoderException("Expected a tag but found the end tag");
            }
            return TagTypes.getType(id).load(in, 0, new NbtAccounter(NBT_QUOTA));
        } catch (DecoderException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // Truncation, unknown ids, over-quota and too-deep NBT all come from the input bytes.
            throw new DecoderException("Failed to read tag: " + e.getMessage(), e);
        }
    }

    private static void writeCompound(ByteBuf buf, CompoundTag tag) {
        if (tag == null) {
            throw new EncoderException("Cannot encode a null compound tag");
        }
        requireWritableStrings(tag);
        friendly(buf).writeNbt(tag);
    }

    private static void writeOptionalCompound(ByteBuf buf, Optional<CompoundTag> value) {
        value.ifPresent(ByteBufCodecs::requireWritableStrings);
        friendly(buf).writeNbt(value.orElse(null));
    }

    private static CompoundTag readCompound(ByteBuf buf) {
        CompoundTag tag = readNbtOrNull(buf);
        if (tag == null) {
            throw new DecoderException("Expected a compound tag but found the end tag");
        }
        return tag;
    }

    private static CompoundTag readNbtOrNull(ByteBuf buf) {
        return decoding("compound tag", () -> friendly(buf).readNbt());
    }

    private static String errorText(DataResult<?> result) {
        return result.error().map(DataResult.PartialResult::message).orElse("unknown error");
    }
}
