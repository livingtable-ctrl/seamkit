package io.github.livingtablectrl.seamkit.component.vanilla;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.netty.buffer.ByteBuf;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.server.network.FilteredText;

/**
 * A value with an optional chat-filtered version, the 1.20.1 stand-in for 1.21's
 * {@code net.minecraft.server.network.Filterable}. Book pages and titles use it: players with text filtering on
 * see the filtered version.
 *
 * @param raw the value as written
 * @param filtered the filtered value, or empty when filtering changed nothing
 * @param <T> the value type
 */
public record Filterable<T>(T raw, Optional<T> filtered) {
    /**
     * Checks the parts.
     *
     * @param raw the value as written, never null
     * @param filtered the filtered value, never null
     */
    public Filterable {
        Objects.requireNonNull(raw, "raw");
        Objects.requireNonNull(filtered, "filtered");
    }

    /**
     * {@code {raw: <value>, filtered: <value>}} with {@code filtered} optional; a bare value also decodes, as
     * {@link #passThrough}. The same shapes as 1.21.
     *
     * @param codec the value codec
     * @param <T> the value type
     * @return the codec
     */
    public static <T> Codec<Filterable<T>> codec(Codec<T> codec) {
        Codec<Filterable<T>> full = RecordCodecBuilder.create(instance -> instance.group(
                        codec.fieldOf("raw").forGetter(Filterable::raw),
                        ValueCodecs.strictOptional("filtered", codec).forGetter(Filterable::filtered))
                .apply(instance, Filterable::new));
        Codec<Filterable<T>> bare = codec.xmap(Filterable::passThrough, Filterable::raw);
        Codec<Filterable<T>> either = ValueCodecs.withAlternative(full, bare);
        // A non-map input can only be the bare form, so its error is the bare codec's alone (the record form's
        // "Not a map: <whole input>" would add nothing and could be huge). Ops that compress maps write the record
        // as a list, so for them both forms are always tried.
        return Codec.of(full, new Decoder<Filterable<T>>() {
            @Override
            public <O> DataResult<Pair<Filterable<T>, O>> decode(DynamicOps<O> ops, O input) {
                boolean bareOnly = !ops.compressMaps() && ops.getMap(input).result().isEmpty();
                return bareOnly ? bare.decode(ops, input) : either.decode(ops, input);
            }
        });
    }

    /**
     * The raw value, then a presence flag and the filtered value, as 1.21.
     *
     * @param codec the value codec
     * @param <B> the buffer type
     * @param <T> the value type
     * @return the stream codec
     */
    public static <B extends ByteBuf, T> StreamCodec<B, Filterable<T>> streamCodec(StreamCodec<B, T> codec) {
        return StreamCodec.composite(
                codec, Filterable::raw,
                ByteBufCodecs.optional(codec), Filterable::filtered,
                Filterable::new);
    }

    /**
     * A value that filtering left alone.
     *
     * @param value the value
     * @param <T> the value type
     * @return the filterable, with no filtered version
     */
    public static <T> Filterable<T> passThrough(T value) {
        return new Filterable<>(value, Optional.empty());
    }

    /**
     * Converts 1.20.1's filtered chat text. A filtered text keeps its filtered form, which may be empty.
     *
     * @param text the text
     * @return the filterable
     */
    public static Filterable<String> from(FilteredText text) {
        return new Filterable<>(text.raw(), text.isFiltered() ? Optional.of(text.filteredOrEmpty()) : Optional.empty());
    }

    /**
     * Converts both versions.
     *
     * @param mapper the conversion
     * @param <U> the new value type
     * @return the converted filterable
     */
    public <U> Filterable<U> map(Function<T, U> mapper) {
        return new Filterable<>(mapper.apply(raw), filtered.map(mapper));
    }

    /**
     * The version to show.
     *
     * @param filtered whether the viewer has filtering on
     * @return the filtered value when asked for and present, else the raw value
     */
    public T get(boolean filtered) {
        return filtered ? this.filtered.orElse(raw) : raw;
    }

    /**
     * Converts both versions with a function that may fail.
     *
     * @param resolver the conversion; empty means failure
     * @param <U> the new value type
     * @return the converted filterable, or empty when either conversion failed
     */
    public <U> Optional<Filterable<U>> resolve(Function<T, Optional<U>> resolver) {
        Optional<U> resolvedRaw = resolver.apply(raw);
        if (resolvedRaw.isEmpty()) {
            return Optional.empty();
        }
        if (filtered.isEmpty()) {
            return Optional.of(passThrough(resolvedRaw.get()));
        }
        Optional<U> resolvedFiltered = resolver.apply(filtered.get());
        return resolvedFiltered.map(value -> new Filterable<>(resolvedRaw.get(), Optional.of(value)));
    }
}
