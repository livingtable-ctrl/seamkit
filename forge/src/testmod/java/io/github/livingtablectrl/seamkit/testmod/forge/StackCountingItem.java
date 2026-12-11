package io.github.livingtablectrl.seamkit.testmod.forge;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * The Forge test mod's stack counter (Task 19, R281): an item that counts the calls of its
 * {@link #isDamageable(ItemStack)} on a thread while {@link #count} runs there. On Forge 47 every {@link ItemStack}
 * constructor that builds a stack from an item or a tag makes that call (only the one behind {@code ItemStack.EMPTY}
 * does not), so each stack of the item built counts. Forge 47.1.3 gathers item capabilities lazily, so building a stack
 * fires no {@code AttachCapabilitiesEvent}; the count does not listen for it.
 *
 * <p>The item has no durability ({@link #canBeDepleted()} is false), so Seam Kit's style codecs read a legacy
 * {@code show_item} hover naming it instead of refusing it as damageable.
 */
final class StackCountingItem extends Item {
    /** The count of the thread's {@link #count} call, or null while none runs. */
    private static final ThreadLocal<int[]> COUNT = new ThreadLocal<>();

    StackCountingItem() {
        super(new Item.Properties());
    }

    @Override
    public boolean isDamageable(ItemStack stack) {
        record();
        return super.isDamageable(stack);
    }

    /** Counts one call of {@link #isDamageable(ItemStack)}, if a {@link #count} call runs on this thread. */
    private static void record() {
        int[] count = COUNT.get();
        if (count != null) {
            count[0]++;
        }
    }

    /**
     * Runs the action and returns how often {@link #isDamageable(ItemStack)} was called on this thread meanwhile.
     *
     * @param action the action
     * @return the number of calls: 0 when no stack of this item was built and nothing else asked whether one is
     *     damageable, and at least 1 for each stack of it built
     */
    static int count(Runnable action) {
        if (COUNT.get() != null) {
            throw new IllegalStateException("item stacks are already being counted on this thread");
        }
        int[] count = {0};
        COUNT.set(count);
        try {
            action.run();
        } finally {
            COUNT.remove();
        }
        return count[0];
    }
}
