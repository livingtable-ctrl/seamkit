package io.github.livingtablectrl.seamkit.component;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import io.github.livingtablectrl.seamkit.SeamKit;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.platform.Services;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;

/**
 * A typed item data component, the 1.20.1 stand-in for 1.21's {@code DataComponentType}. Values live in the
 * item NBT under {@code seamkit:components}; use {@link Components} to read and write them.
 *
 * @param <T> the value type
 */
public final class DataComponentType<T> {
    private final Codec<T> codec;
    private final StreamCodec<RegistryFriendlyByteBuf, T> streamCodec;
    private volatile ResourceLocation id;

    private DataComponentType(Codec<T> codec, @Nullable StreamCodec<? super RegistryFriendlyByteBuf, T> streamCodec) {
        this.codec = codec;
        this.streamCodec = streamCodec != null
                ? streamCodec.<RegistryFriendlyByteBuf>cast()
                : ByteBufCodecs.fromCodecWithRegistries(codec);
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
     * {@link Builder#networkSynchronized}, else the persistent codec carried as NBT.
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

    /** Sets the id once; called by the registry only. */
    void bind(ResourceLocation newId) {
        this.id = newId;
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
            return new DataComponentType<>(codec, streamCodec);
        }
    }
}
