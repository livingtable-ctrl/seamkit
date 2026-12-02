package io.github.livingtablectrl.seamkit.component.vanilla;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.Encoder;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.component.DataComponentType;
import io.netty.buffer.ByteBuf;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

/**
 * Free-form NBT on an item, the 1.20.1 stand-in for 1.21's {@code CustomData}. An instance is immutable: it holds
 * its own copy of the tag.
 *
 * <p>On 1.20.1 the custom data of a stack is its item tag minus the keys vanilla and Seam Kit own (names, lore,
 * enchantments, {@code seamkit:components} and so on). Because other mods' NBT shares that tag, a plain write never
 * deletes keys: use {@link #update(DataComponentType, ItemStack, Consumer)} to delete them.
 */
public final class CustomData {
    /** No data. */
    public static final CustomData EMPTY = new CustomData(new CompoundTag());

    /**
     * The data as a compound tag, as in 1.21.
     *
     * <p>When the ops' values are NBT tags ({@code NbtOps}, or {@code RegistryOps} over it), nothing is converted:
     * encoding returns a copy of the data, or with a compound prefix a copy of the prefix with a copy of each entry
     * put into it, data keys replacing prefix keys of the same name (as vanilla's {@code mergeToMap}); decoding a
     * compound copies it. So the encoded output never shares a tag with this instance, and a list
     * of ints stays a list (converting would turn it into an int array). A prefix that is neither empty nor a compound
     * is an error. Other ops convert a copy of the data through {@code CompoundTag.CODEC}.
     */
    public static final Codec<CustomData> CODEC = Codec.of(new Encoder<>() {
        @Override
        @SuppressWarnings("unchecked")
        public <T> DataResult<T> encode(CustomData input, DynamicOps<T> ops, T prefix) {
            if (!(ops.empty() instanceof Tag)) {
                return CompoundTag.CODEC.encode(input.copyTag(), ops, prefix);
            }
            // The ops' values are NBT tags, so T is Tag and a tag is already in the target form.
            if (prefix == ops.empty()) {
                return DataResult.success((T) input.copyTag());
            }
            if (!(prefix instanceof CompoundTag prefixTag)) {
                return DataResult.error(() -> "Cannot merge custom data into a non-compound prefix: " + prefix);
            }
            CompoundTag merged = prefixTag.copy();
            CompoundTag data = input.copyTag();
            for (String key : data.getAllKeys()) {
                merged.put(key, data.get(key));
            }
            return DataResult.success((T) merged);
        }
    }, new Decoder<>() {
        @Override
        public <T> DataResult<Pair<CustomData, T>> decode(DynamicOps<T> ops, T input) {
            if (input instanceof CompoundTag compound) {
                return DataResult.success(Pair.of(of(compound), ops.empty()));
            }
            return CompoundTag.CODEC.decode(ops, input).map(pair -> pair.mapFirst(CustomData::of));
        }
    });

    /**
     * The data as a compound tag, as 1.21. Lists of ints stay lists. A string value or key over 65535 UTF-8 bytes
     * throws {@code EncoderException} (see {@code ByteBufCodecs.COMPOUND_TAG}).
     */
    public static final StreamCodec<ByteBuf, CustomData> STREAM_CODEC =
            ByteBufCodecs.COMPOUND_TAG.map(CustomData::new, data -> data.tag);

    private final CompoundTag tag;

    private CustomData(CompoundTag tag) {
        this.tag = tag;
    }

    /**
     * Wraps a copy of a tag.
     *
     * @param tag the tag; later changes to it do not affect the result
     * @return the data
     */
    public static CustomData of(CompoundTag tag) {
        return new CustomData(tag.copy());
    }

    /**
     * Changes a stack's custom data with a function of a copy of it. Keys the function removes are deleted from the
     * stack and keys it adds or changes are written; every other key, owned keys included, is kept.
     *
     * @param type the custom data type, normally {@code DataComponents.CUSTOM_DATA}
     * @param stack the stack
     * @param updater changes the copy in place
     * @throws IllegalArgumentException if the result holds a key the stack's item owns; nothing is written then
     */
    public static void update(DataComponentType<CustomData> type, ItemStack stack, Consumer<CompoundTag> updater) {
        Components.update(stack, type, EMPTY, data -> data.update(updater));
    }

    /**
     * Adds or overwrites the given keys in a stack's custom data. An empty tag writes nothing. Nothing is deleted.
     *
     * @param type the custom data type, normally {@code DataComponents.CUSTOM_DATA}
     * @param stack the stack
     * @param tag the keys to write; copied
     * @throws IllegalArgumentException if the tag holds a key the stack's item owns; nothing is written then
     */
    public static void set(DataComponentType<CustomData> type, ItemStack stack, CompoundTag tag) {
        if (!tag.isEmpty()) {
            Components.set(stack, type, of(tag));
        }
    }

    /**
     * A new instance holding a changed copy of this data.
     *
     * @param updater changes the copy in place
     * @return the new data; this one is unchanged
     */
    public CustomData update(Consumer<CompoundTag> updater) {
        CompoundTag copy = tag.copy();
        updater.accept(copy);
        return new CustomData(copy);
    }

    /**
     * Whether every key and value of the given tag is in this data (lists match as subsets), as 1.21's
     * {@code matchedBy}.
     *
     * @param pattern the tag to look for
     * @return true if this data contains the pattern
     */
    public boolean matchedBy(CompoundTag pattern) {
        return NbtUtils.compareNbt(pattern, tag, true);
    }

    /**
     * Whether there is no data.
     *
     * @return true if the tag is empty
     */
    public boolean isEmpty() {
        return tag.isEmpty();
    }

    /**
     * The number of top-level keys.
     *
     * @return the key count
     */
    public int size() {
        return tag.size();
    }

    /**
     * Whether a top-level key is present.
     *
     * @param key the key
     * @return true if present
     */
    public boolean contains(String key) {
        return tag.contains(key);
    }

    /**
     * A copy of the data.
     *
     * @return a new tag the caller may change
     */
    public CompoundTag copyTag() {
        return tag.copy();
    }

    /**
     * The data itself, without a copy. It must not be changed.
     *
     * @return the shared tag
     * @deprecated as in 1.21: use {@link #copyTag()}, or read through this class's other methods
     */
    @Deprecated
    public CompoundTag getUnsafe() {
        return tag;
    }

    @Override
    public boolean equals(Object other) {
        return other == this || other instanceof CustomData data && tag.equals(data.tag);
    }

    @Override
    public int hashCode() {
        return tag.hashCode();
    }

    @Override
    public String toString() {
        return tag.toString();
    }
}
