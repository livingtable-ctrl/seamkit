package io.github.livingtablectrl.seamkit.component;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import io.github.livingtablectrl.seamkit.SeamKit;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.platform.Services;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;

/**
 * A typed item data component, the 1.20.1 stand-in for 1.21's {@code DataComponentType}. Values of registered
 * types live in the item NBT under {@code seamkit:components}; the vanilla types in {@link DataComponents} are views
 * onto vanilla's own NBT. Use {@link Components} to read and write them.
 *
 * @param <T> the value type
 */
public final class DataComponentType<T> {
    private final Codec<T> codec;
    private final StreamCodec<RegistryFriendlyByteBuf, T> streamCodec;
    @Nullable
    private final VanillaAccessor<T> vanillaAccessor;
    private final boolean readOnly;
    private volatile ResourceLocation id;

    private DataComponentType(Codec<T> codec, @Nullable StreamCodec<? super RegistryFriendlyByteBuf, T> streamCodec,
            @Nullable VanillaAccessor<T> vanillaAccessor, boolean readOnly) {
        this.codec = codec;
        this.streamCodec = streamCodec != null
                ? streamCodec.<RegistryFriendlyByteBuf>cast()
                : namingErrors(ByteBufCodecs.fromCodecWithRegistries(codec));
        this.vanillaAccessor = vanillaAccessor;
        this.readOnly = readOnly;
    }

    /**
     * A vanilla component type ({@link DataComponents}): bound to its id at once, never put in the registry's type
     * table, and read and written through the accessor at vanilla's own NBT location.
     */
    static <T> DataComponentType<T> vanilla(
            ResourceLocation id, Codec<T> codec, VanillaAccessor<T> accessor, boolean readOnly) {
        DataComponentType<T> type = new DataComponentType<>(codec, null, accessor, readOnly);
        type.bind(id);
        return type;
    }

    /**
     * Starts a builder.
     *
     * @param <T> the value type
     * @return a new builder
     */
    public static <T> Builder<T> builder() {
        return new Builder<>();
    }

    /**
     * The registered id.
     *
     * @return the id
     * @throws IllegalStateException if the type was never registered
     */
    public ResourceLocation id() {
        ResourceLocation current = id;
        if (current == null) {
            throw new IllegalStateException("Data component type is not registered");
        }
        return current;
    }

    /**
     * The persistent codec.
     *
     * @return the codec
     */
    public Codec<T> codec() {
        return codec;
    }

    /**
     * Mirrors 1.21 {@code codecOrThrow()}; every Seam Kit type has a persistent codec.
     *
     * @return the same codec as {@link #codec()}
     */
    public Codec<T> codecOrThrow() {
        return codec;
    }

    /**
     * The codec for sending a value over the network: the one given to
     * {@link Builder#networkSynchronized}, else the persistent codec carried as NBT. The NBT form throws
     * {@code EncoderException} or {@code DecoderException} with a message that starts with this type's id, or with
     * {@code "unregistered data component"} for a type that was never registered; the original exception is the
     * cause. Any other exception thrown by the persistent codec passes through unchanged, without the prefix. A codec
     * given to {@link Builder#networkSynchronized} is returned as is.
     *
     * @return the stream codec
     */
    public StreamCodec<RegistryFriendlyByteBuf, T> streamCodec() {
        return streamCodec;
    }

    /**
     * Mirrors 1.21 {@code isTransient()}.
     *
     * @return always false: every type is persistent
     */
    public boolean isTransient() {
        return false;
    }

    /**
     * Prefixes the id to the encode and decode errors of the default stream codec, keeping the exception type and
     * the cause. The id is read when an error happens, since it is bound after construction.
     */
    private StreamCodec<RegistryFriendlyByteBuf, T> namingErrors(StreamCodec<RegistryFriendlyByteBuf, T> base) {
        return StreamCodec.of(
                (buf, value) -> {
                    try {
                        base.encode(buf, value);
                    } catch (EncoderException e) {
                        throw new EncoderException(errorPrefix() + e.getMessage(), e);
                    }
                },
                buf -> {
                    try {
                        return base.decode(buf);
                    } catch (DecoderException e) {
                        throw new DecoderException(errorPrefix() + e.getMessage(), e);
                    }
                });
    }

    private String errorPrefix() {
        ResourceLocation current = id;
        return (current != null ? current.toString() : "unregistered data component") + ": ";
    }

    /** Sets the id once; called by the registry and {@link #vanilla} only. */
    void bind(ResourceLocation newId) {
        this.id = newId;
    }

    /** The accessor of a vanilla type, or null for a kit type stored under {@code seamkit:components}. */
    @Nullable
    VanillaAccessor<T> vanillaAccessor() {
        return vanillaAccessor;
    }

    /** Whether this vanilla type is read-only on 1.20.1 ({@code set} and {@code remove} throw). */
    boolean isReadOnly() {
        return readOnly;
    }

    /** Storage dispatch point: decodes a stored tag. Returns empty on failure, warning once per id. */
    Optional<T> decode(Tag stored) {
        DataResult<T> result = codec.parse(ops(), stored);
        Optional<T> value = result.result();
        if (value.isEmpty() && ComponentRegistry.markDecodeWarned(id())) {
            SeamKit.LOGGER.warn("Could not decode data component {}: {}; "
                            + "treating it as absent (the item default is used if it has one)",
                    id(), result.error().map(DataResult.PartialResult::message).orElse("unknown error"));
        }
        return value;
    }

    /** Storage dispatch point: encodes a value. Throws {@link IllegalArgumentException} naming the id. */
    Tag encode(T value) {
        DataResult<Tag> result = codec.encodeStart(ops(), value);
        return result.result().orElseThrow(() -> new IllegalArgumentException("Could not encode data component "
                + id() + ": " + result.error().map(DataResult.PartialResult::message).orElse("unknown error")));
    }

    private static DynamicOps<Tag> ops() {
        Optional<RegistryAccess> access = Services.PLATFORM.currentRegistryAccess();
        return access.isPresent() ? RegistryOps.create(NbtOps.INSTANCE, access.get()) : NbtOps.INSTANCE;
    }

    /**
     * Builds a {@link DataComponentType}.
     *
     * @param <T> the value type
     */
    public static final class Builder<T> {
        private Codec<T> codec;
        private StreamCodec<? super RegistryFriendlyByteBuf, T> streamCodec;

        private Builder() {}

        /**
         * Sets the codec used to save the value to NBT. Required.
         *
         * @param codec the codec
         * @return this builder
         */
        public Builder<T> persistent(Codec<T> codec) {
            this.codec = codec;
            return this;
        }

        /**
         * Accepted for 1.21 source compatibility. It has no effect: Seam Kit keeps no encode cache.
         *
         * @return this builder
         */
        public Builder<T> cacheEncoding() {
            return this;
        }

        /**
         * Accepted for 1.21 source compatibility. It has no effect on the wire: on 1.20.1 all item NBT already
         * reaches the client. It is returned by {@link DataComponentType#streamCodec()}.
         *
         * @param streamCodec the stream codec
         * @return this builder
         */
        public Builder<T> networkSynchronized(StreamCodec<? super RegistryFriendlyByteBuf, T> streamCodec) {
            this.streamCodec = streamCodec;
            return this;
        }

        /**
         * Builds the type.
         *
         * @return the unregistered type
         * @throws IllegalStateException if {@link #persistent} was never called
         */
        public DataComponentType<T> build() {
            if (codec == null) {
                throw new IllegalStateException("component type needs a persistent codec");
            }
            return new DataComponentType<>(codec, streamCodec, null, false);
        }
    }
}
