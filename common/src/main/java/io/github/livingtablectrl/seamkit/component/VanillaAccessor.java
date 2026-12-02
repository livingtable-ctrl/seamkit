package io.github.livingtablectrl.seamkit.component;

import javax.annotation.Nullable;
import net.minecraft.world.item.ItemStack;

/**
 * Reads and writes one vanilla data component at its 1.20.1 NBT location. {@link Components} calls these only for
 * non-empty stacks, and only after its read-only check.
 *
 * @param <T> the value type
 */
interface VanillaAccessor<T> {
    /**
     * Reads the value. Never changes the stack.
     *
     * @param stack a non-empty stack
     * @return the value, or null when absent
     */
    @Nullable
    T get(ItemStack stack);

    /**
     * Writes a value.
     *
     * @param stack a non-empty stack
     * @param value the value, never null
     */
    void set(ItemStack stack, T value);

    /**
     * Removes the value and cleans up what the removal emptied.
     *
     * @param stack a non-empty stack
     */
    void remove(ItemStack stack);

    /**
     * Writes the result of a read-modify-write ({@link Components#update}).
     *
     * @param stack a non-empty stack
     * @param before the value the function was given
     * @param after the value it returned, never null
     */
    default void replace(ItemStack stack, @Nullable T before, T after) {
        set(stack, after);
    }

    /**
     * Why this component can never be removed, or null when it can. Checked before anything else, even on an
     * empty stack.
     *
     * @return the message for an {@link UnsupportedOperationException}, or null
     */
    @Nullable
    default String removalRefusal() {
        return null;
    }
}
