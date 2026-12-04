package io.github.livingtablectrl.seamkit.component;

import io.github.livingtablectrl.seamkit.SeamKit;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;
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
 * <p>The vanilla types in {@link DataComponents} are routed to vanilla's own NBT instead, with vanilla's write
 * rules: no default elision, and their read-only and custom-data rules (see that class).
 *
 * <p>Empty stacks hold nothing: reads give the fallback, writes do nothing. A write that can never succeed (to a
 * read-only type, or removing custom data) throws even on an empty stack.
 */
public final class Components {
    /** The one NBT key that holds every component. */
    private static final String ROOT = "seamkit:components";

    /** The namespace of {@link DataComponents}; no mod may register a type in it. */
    private static final String VANILLA_NAMESPACE = "minecraft";

    private Components() {}

    /**
     * Registers a component type. Nothing happens until a mod calls this.
     *
     * @param id the unique id
     * @param builder configures the builder; must call {@code persistent}
     * @param <T> the value type
     * @return the registered type
     * @throws IllegalStateException if the id is already registered, or is in the {@code minecraft} namespace
     */
    public static <T> DataComponentType<T> register(
            ResourceLocation id, UnaryOperator<DataComponentType.Builder<T>> builder) {
        if (VANILLA_NAMESPACE.equals(id.getNamespace())) {
            throw new IllegalStateException("Cannot register data component " + id
                    + ": the minecraft namespace is reserved for vanilla components (see DataComponents)");
        }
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
     * @throws UnsupportedOperationException for a {@link DataComponents} type, whose defaults come from the item
     */
    public static <T> void registerDefault(ItemLike item, DataComponentType<T> type, T value) {
        Objects.requireNonNull(value, "value");
        type.id();
        if (type.vanillaAccessor() != null) {
            throw new UnsupportedOperationException(type.id() + " defaults come from the item on 1.20.1");
        }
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
        VanillaAccessor<? extends T> vanilla = type.vanillaAccessor();
        if (vanilla != null) {
            return vanilla.get(stack);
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
     * Writes a component. A null value, or one equal to the item default, removes the key. For a
     * {@link DataComponents} type the value is written at vanilla's own location, defaults included.
     *
     * @param stack the stack
     * @param type the type
     * @param value the new value, or null to remove
     * @param <T> the value type
     * @return what {@link #get} returned before the write
     * @throws IllegalArgumentException if the value cannot be encoded, or is custom data holding an owned key
     * @throws IllegalStateException if {@code seamkit:components} exists and is not a compound
     * @throws UnsupportedOperationException if the type is read-only on 1.20.1, or the value is a null custom data
     */
    @SuppressWarnings("unchecked")
    @Nullable
    public static <T> T set(ItemStack stack, DataComponentType<? super T> type, @Nullable T value) {
        String key = type.id().toString();
        VanillaAccessor<? super T> vanilla = type.vanillaAccessor();
        if (vanilla != null) {
            return setVanilla(stack, type, (VanillaAccessor<T>) vanilla, value);
        }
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
     * @throws IllegalStateException if {@code seamkit:components} exists and is not a compound
     * @throws UnsupportedOperationException if the type is read-only on 1.20.1, or is
     *     {@link DataComponents#CUSTOM_DATA}, which cannot be removed
     */
    @Nullable
    public static <T> T remove(ItemStack stack, DataComponentType<? extends T> type) {
        T previous = get(stack, type);
        Components.<T>set(stack, castForWrite(type), null);
        return previous;
    }

    /**
     * Replaces a value with a function of itself. A null result removes the value. For
     * {@link DataComponents#CUSTOM_DATA} the keys the function removed are also deleted from the stack.
     *
     * @param stack the stack
     * @param type the type
     * @param fallback used when the stack has no value
     * @param updater computes the new value
     * @param <T> the value type
     * @return what {@link #get} returned before the write
     * @throws IllegalArgumentException if the new value cannot be encoded, or is custom data holding an owned key
     * @throws IllegalStateException if {@code seamkit:components} exists and is not a compound
     * @throws UnsupportedOperationException if the type is read-only on 1.20.1, or the function returns null for
     *     custom data (which cannot be removed)
     */
    @Nullable
    public static <T> T update(ItemStack stack, DataComponentType<T> type, T fallback, UnaryOperator<T> updater) {
        VanillaAccessor<T> vanilla = type.vanillaAccessor();
        if (vanilla != null) {
            return updateVanilla(stack, type, vanilla, fallback, updater);
        }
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
     * @throws IllegalArgumentException if the new value cannot be encoded, or is custom data holding an owned key
     * @throws IllegalStateException if {@code seamkit:components} exists and is not a compound
     * @throws UnsupportedOperationException if the type is read-only on 1.20.1, or the function returns null for
     *     custom data (which cannot be removed)
     */
    @Nullable
    public static <T, U> T update(
            ItemStack stack, DataComponentType<T> type, T fallback, U change, BiFunction<T, U, T> updater) {
        return update(stack, type, fallback, value -> updater.apply(value, change));
    }

    /**
     * Copies one component value to another stack, as {@code set(to, type, get(from, type))}: an absent value
     * removes the target's. For a registered type the value is decoded and written again, so default elision applies
     * to the target. A {@link DataComponents} type is written with vanilla's rules; for
     * {@link DataComponents#CUSTOM_DATA} the source's keys are merged into the target and nothing is deleted, and a
     * source without custom data changes nothing.
     *
     * @param from the source, unchanged
     * @param to the target
     * @param type the type
     * @param <T> the value type
     * @throws IllegalArgumentException if the value cannot be encoded, or is custom data holding a key the target's
     *     item owns (for example {@code Items} copied onto a bundle); nothing is written then
     * @throws IllegalStateException if {@code seamkit:components} exists and is not a compound
     * @throws UnsupportedOperationException if the type is read-only on 1.20.1
     */
    public static <T> void copy(ItemStack from, ItemStack to, DataComponentType<T> type) {
        T value = get(from, type);
        VanillaAccessor<T> vanilla = type.vanillaAccessor();
        if (value == null && vanilla != null && !type.isReadOnly() && vanilla.removalRefusal() != null) {
            return;
        }
        set(to, type, value);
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

    // Supplier forms. NeoForge 21.1 gives ItemStack overloads that take a Supplier of the type, so 1.21 mods can pass a
    // DeferredHolder field straight in (stack.get(MyComponents.NOTE)). Each one below gets the type from the supplier
    // once, then behaves exactly like the DataComponentType form of the same name.

    /**
     * {@link #get(ItemStack, DataComponentType)} with {@code type.get()}.
     *
     * @param stack the stack
     * @param type supplies a registered type
     * @param <T> the value type
     * @return the stored value, else the item default, else null
     * @throws NullPointerException if the supplier is null or returns null
     */
    @Nullable
    public static <T> T get(ItemStack stack, Supplier<? extends DataComponentType<? extends T>> type) {
        return get(stack, resolve(type));
    }

    /**
     * {@link #getOrDefault(ItemStack, DataComponentType, Object)} with {@code type.get()}.
     *
     * @param stack the stack
     * @param type supplies a registered type
     * @param fallback returned when {@link #get} gives null
     * @param <T> the value type
     * @return the value or the fallback
     * @throws NullPointerException if the supplier is null or returns null
     */
    public static <T> T getOrDefault(
            ItemStack stack, Supplier<? extends DataComponentType<? extends T>> type, T fallback) {
        return getOrDefault(stack, resolve(type), fallback);
    }

    /**
     * {@link #has(ItemStack, DataComponentType)} with {@code type.get()}.
     *
     * @param stack the stack
     * @param type supplies a registered type
     * @return true if a value exists
     * @throws NullPointerException if the supplier is null or returns null
     */
    public static boolean has(ItemStack stack, Supplier<? extends DataComponentType<?>> type) {
        return has(stack, resolve(type));
    }

    /**
     * {@link #set(ItemStack, DataComponentType, Object)} with {@code type.get()}; the same exceptions apply.
     *
     * @param stack the stack
     * @param type supplies a registered type
     * @param value the new value, or null to remove it
     * @param <T> the value type
     * @return what {@link #get} returned before the write
     * @throws NullPointerException if the supplier is null or returns null
     */
    @Nullable
    public static <T> T set(ItemStack stack, Supplier<? extends DataComponentType<? super T>> type, @Nullable T value) {
        return set(stack, resolve(type), value);
    }

    /**
     * {@link #remove(ItemStack, DataComponentType)} with {@code type.get()}; the same exceptions apply.
     *
     * @param stack the stack
     * @param type supplies a registered type
     * @param <T> the value type
     * @return what {@link #get} returned before the removal
     * @throws NullPointerException if the supplier is null or returns null
     */
    @Nullable
    public static <T> T remove(ItemStack stack, Supplier<? extends DataComponentType<? extends T>> type) {
        return remove(stack, resolve(type));
    }

    /**
     * {@link #update(ItemStack, DataComponentType, Object, UnaryOperator)} with {@code type.get()}; the same
     * exceptions apply.
     *
     * @param stack the stack
     * @param type supplies a registered type
     * @param fallback used when the stack has no value
     * @param updater computes the new value
     * @param <T> the value type
     * @return what {@link #get} returned before the write
     * @throws NullPointerException if the supplier is null or returns null
     */
    @Nullable
    public static <T> T update(
            ItemStack stack, Supplier<? extends DataComponentType<T>> type, T fallback, UnaryOperator<T> updater) {
        return update(stack, resolve(type), fallback, updater);
    }

    /**
     * {@link #update(ItemStack, DataComponentType, Object, Object, BiFunction)} with {@code type.get()}; the same
     * exceptions apply.
     *
     * @param stack the stack
     * @param type supplies a registered type
     * @param fallback used when the stack has no value
     * @param change the extra argument
     * @param updater computes the new value
     * @param <T> the value type
     * @param <U> the extra argument type
     * @return what {@link #get} returned before the write
     * @throws NullPointerException if the supplier is null or returns null
     */
    @Nullable
    public static <T, U> T update(ItemStack stack, Supplier<? extends DataComponentType<T>> type, T fallback,
            U change, BiFunction<T, U, T> updater) {
        return update(stack, resolve(type), fallback, change, updater);
    }

    /**
     * {@link #registerDefault(ItemLike, DataComponentType, Object)} with {@code type.get()}, as NeoForge's
     * {@code Item.Properties#component(Supplier, Object)}; the same exceptions apply.
     *
     * @param item the item
     * @param type supplies a registered type
     * @param value the default, never null
     * @param <T> the value type
     * @throws NullPointerException if the supplier is null or returns null
     */
    public static <T> void registerDefault(ItemLike item, Supplier<? extends DataComponentType<T>> type, T value) {
        registerDefault(item, resolve(type), value);
    }

    private static <D extends DataComponentType<?>> D resolve(Supplier<? extends D> type) {
        Objects.requireNonNull(type, "type supplier");
        return Objects.requireNonNull(type.get(), "the type supplier returned null");
    }

    /** Throws for a write that can never succeed. Runs before the empty-stack check, so the error is deterministic. */
    private static <T> void requireWritable(DataComponentType<?> type, VanillaAccessor<T> vanilla, boolean removal) {
        if (type.isReadOnly()) {
            throw new UnsupportedOperationException(type.id() + " is read-only on 1.20.1");
        }
        String refusal = removal ? vanilla.removalRefusal() : null;
        if (refusal != null) {
            throw new UnsupportedOperationException(refusal);
        }
    }

    @Nullable
    private static <T> T setVanilla(
            ItemStack stack, DataComponentType<?> type, VanillaAccessor<T> vanilla, @Nullable T value) {
        requireWritable(type, vanilla, value == null);
        if (stack.isEmpty()) {
            return null;
        }
        T previous = vanilla.get(stack);
        if (value == null) {
            vanilla.remove(stack);
        } else {
            vanilla.set(stack, value);
        }
        return previous;
    }

    @Nullable
    private static <T> T updateVanilla(
            ItemStack stack, DataComponentType<T> type, VanillaAccessor<T> vanilla, T fallback,
            UnaryOperator<T> updater) {
        requireWritable(type, vanilla, false);
        T previous = stack.isEmpty() ? null : vanilla.get(stack);
        T before = previous != null ? previous : fallback;
        T after = updater.apply(before);
        requireWritable(type, vanilla, after == null);
        if (stack.isEmpty()) {
            return null;
        }
        if (after == null) {
            vanilla.remove(stack);
        } else {
            vanilla.replace(stack, before, after);
        }
        return previous;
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
