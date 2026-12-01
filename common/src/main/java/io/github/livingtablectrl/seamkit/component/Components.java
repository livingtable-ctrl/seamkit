package io.github.livingtablectrl.seamkit.component;

import io.github.livingtablectrl.seamkit.SeamKit;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;

/**
 * Reads and writes data components on item stacks. Values are stored in NBT at
 * {@code tag["seamkit:components"]["<component id>"]}; defaults are never written, unknown ids and other tags are
 * never touched, and an emptied compound (and then an emptied tag) is removed so stacks keep stacking.
 *
 * <p>Empty stacks hold nothing: reads give the fallback, writes do nothing.
 */
public final class Components {
    /** The one NBT key that holds every component. */
    private static final String ROOT = "seamkit:components";

    private Components() {}

    /**
     * Registers a component type. Nothing happens until a mod calls this.
     *
     * @param id the unique id
     * @param builder configures the builder; must call {@code persistent}
     * @param <T> the value type
     * @return the registered type
     * @throws IllegalStateException if the id is already registered
     */
    public static <T> DataComponentType<T> register(
            ResourceLocation id, UnaryOperator<DataComponentType.Builder<T>> builder) {
        DataComponentType<T> type = builder.apply(DataComponentType.builder()).build();
        ComponentRegistry.register(id, type);
        return type;
    }

    /**
     * Sets the value an item reports when the stack holds none. Replaces an earlier default for the same pair.
     *
     * @param item the item
     * @param type a registered type
     * @param value the default, never null
     * @param <T> the value type
     */
    public static <T> void registerDefault(ItemLike item, DataComponentType<T> type, T value) {
        Objects.requireNonNull(value, "value");
        type.id();
        ComponentRegistry.setDefault(item.asItem(), type, value);
    }

    /**
     * Reads a component.
     *
     * @param stack the stack
     * @param type the type
     * @param <T> the value type
     * @return the stored value, else the item default, else null
     */
    @SuppressWarnings("unchecked")
    @Nullable
    public static <T> T get(ItemStack stack, DataComponentType<? extends T> type) {
        ResourceLocation id = type.id();
        if (stack.isEmpty()) {
            return null;
        }
        CompoundTag comps = readRoot(stack);
        if (comps != null) {
            Tag stored = comps.get(id.toString());
            if (stored != null) {
                Optional<? extends T> value = type.decode(stored);
                if (value.isPresent()) {
                    return value.get();
                }
            }
        }
        return (T) ComponentRegistry.defaultFor(stack.getItem(), type);
    }

    /**
     * Reads a component with a fallback.
     *
     * @param stack the stack
     * @param type the type
     * @param fallback returned when {@link #get} gives null
     * @param <T> the value type
     * @return the value or the fallback
     */
    public static <T> T getOrDefault(ItemStack stack, DataComponentType<? extends T> type, T fallback) {
        T value = get(stack, type);
        return value != null ? value : fallback;
    }

    /**
     * Whether {@link #get} would return a value (defaults count).
     *
     * @param stack the stack
     * @param type the type
     * @return true if a value exists
     */
    public static boolean has(ItemStack stack, DataComponentType<?> type) {
        return get(stack, type) != null;
    }

    /**
     * Writes a component. A null value, or one equal to the item default, removes the key.
     *
     * @param stack the stack
     * @param type the type
     * @param value the new value, or null to remove
     * @param <T> the value type
     * @return what {@link #get} returned before the write
     * @throws IllegalArgumentException if the value cannot be encoded
     * @throws IllegalStateException if {@code seamkit:components} exists and is not a compound
     */
    @SuppressWarnings("unchecked")
    @Nullable
    public static <T> T set(ItemStack stack, DataComponentType<? super T> type, @Nullable T value) {
        String key = type.id().toString();
        if (stack.isEmpty()) {
            return null;
        }
        T previous = (T) Components.<Object>get(stack, type);
        Object dflt = ComponentRegistry.defaultFor(stack.getItem(), type);
        if (value == null || value.equals(dflt)) {
            removeKey(stack, key);
        } else {
            writeKey(stack, type, key, value);
        }
        return previous;
    }

    /**
     * Removes a component.
     *
     * @param stack the stack
     * @param type the type
     * @param <T> the value type
     * @return what {@link #get} returned before the removal
     */
    @Nullable
    public static <T> T remove(ItemStack stack, DataComponentType<? extends T> type) {
        T previous = get(stack, type);
        Components.<T>set(stack, castForWrite(type), null);
        return previous;
    }

    /**
     * Replaces a value with a function of itself.
     *
     * @param stack the stack
     * @param type the type
     * @param fallback used when the stack has no value
     * @param updater computes the new value
     * @param <T> the value type
     * @return what {@link #get} returned before the write
     */
    @Nullable
    public static <T> T update(ItemStack stack, DataComponentType<T> type, T fallback, UnaryOperator<T> updater) {
        return set(stack, type, updater.apply(getOrDefault(stack, type, fallback)));
    }

    /**
     * Replaces a value with a function of itself and an extra argument.
     *
     * @param stack the stack
     * @param type the type
     * @param fallback used when the stack has no value
     * @param change the extra argument
     * @param updater computes the new value
     * @param <T> the value type
     * @param <U> the extra argument type
     * @return what {@link #get} returned before the write
     */
    @Nullable
    public static <T, U> T update(
            ItemStack stack, DataComponentType<T> type, T fallback, U change, BiFunction<T, U, T> updater) {
        return set(stack, type, updater.apply(getOrDefault(stack, type, fallback), change));
    }

    /**
     * Copies one component value to another stack. The value is decoded and written again, so default elision
     * applies to the target.
     *
     * @param from the source, unchanged
     * @param to the target
     * @param type the type
     * @param <T> the value type
     */
    public static <T> void copy(ItemStack from, ItemStack to, DataComponentType<T> type) {
        set(to, type, get(from, type));
    }

    /**
     * Whether two stacks carry the same tag, treating no tag and an empty tag (and an empty
     * {@code seamkit:components}) as equal.
     *
     * @param a the first stack
     * @param b the second stack
     * @return true if the normalised tags are equal
     */
    public static boolean sameComponents(ItemStack a, ItemStack b) {
        return normalised(a).equals(normalised(b));
    }

    /**
     * A deep copy of the stack tag.
     *
     * @param stack the stack
     * @return the copy, or a new empty compound
     */
    public static CompoundTag snapshot(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag == null ? new CompoundTag() : tag.copy();
    }

    private static CompoundTag normalised(ItemStack stack) {
        CompoundTag copy = snapshot(stack);
        Tag root = copy.get(ROOT);
        if (root instanceof CompoundTag c && c.isEmpty()) {
            copy.remove(ROOT);
        }
        return copy;
    }

    @SuppressWarnings("unchecked")
    private static <T> DataComponentType<? super T> castForWrite(DataComponentType<? extends T> type) {
        return (DataComponentType<? super T>) type;
    }

    /** The components compound, or null if absent or not a compound (warned once). Never modifies the stack. */
    private static CompoundTag readRoot(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return null;
        }
        Tag root = tag.get(ROOT);
        if (root == null) {
            return null;
        }
        if (root instanceof CompoundTag c) {
            return c;
        }
        if (ComponentRegistry.markNonCompoundWarned()) {
            SeamKit.LOGGER.warn("Ignoring {} on {}: it is not a compound", ROOT, stack.getItem());
        }
        return null;
    }

    private static IllegalStateException notCompound(ItemStack stack) {
        return new IllegalStateException(
                ROOT + " on " + stack.getItem() + " is not a compound; refusing to overwrite it");
    }

    @SuppressWarnings("unchecked")
    private static <T> void writeKey(ItemStack stack, DataComponentType<? super T> type, String key, T value) {
        Tag encoded = ((DataComponentType<T>) type).encode(value);
        CompoundTag tag = stack.getTag();
        Tag root = tag == null ? null : tag.get(ROOT);
        if (root != null && !(root instanceof CompoundTag)) {
            throw notCompound(stack);
        }
        CompoundTag comps;
        if (root == null) {
            comps = new CompoundTag();
            stack.getOrCreateTag().put(ROOT, comps);
        } else {
            comps = (CompoundTag) root;
        }
        comps.put(key, encoded);
    }

    private static void removeKey(ItemStack stack, String key) {
        CompoundTag tag = stack.getTag();
        if (tag == null) {
            return;
        }
        Tag root = tag.get(ROOT);
        if (root == null) {
            return;
        }
        if (!(root instanceof CompoundTag comps)) {
            throw notCompound(stack);
        }
        comps.remove(key);
        if (comps.isEmpty()) {
            tag.remove(ROOT);
            if (tag.isEmpty()) {
                stack.setTag(null);
            }
        }
    }
}
