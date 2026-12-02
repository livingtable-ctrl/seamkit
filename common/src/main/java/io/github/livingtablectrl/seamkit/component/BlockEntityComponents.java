package io.github.livingtablectrl.seamkit.component;

import io.github.livingtablectrl.seamkit.SeamKit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Moves a {@link SeamImplicitComponents} block entity's state between the block and its item. 1.21 does this inside
 * {@code BlockItem} and {@code BlockEntity}; on 1.20.1 the mod calls these methods itself:
 *
 * <ul>
 *   <li>{@link #applyFromItem} from {@code Block#setPlacedBy}, so a placed block takes the item's components;</li>
 *   <li>{@link #collectToItem} wherever the mod builds a stack from the block entity itself. Block drops use the
 *   {@code seamkit:copy_components} loot function instead ({@link CopyComponentsFunction}).</li>
 * </ul>
 *
 * <p>Do not call {@link #collectToItem} from {@code Block#getCloneItemStack}, unless the 1.21 block's own
 * {@code getCloneItemStack} adds block-entity data to a plain pick (banners, for example): see
 * {@link SeamImplicitComponents} for why pick block is otherwise left to vanilla.
 *
 * <p>Values are written with {@link Components#set}, and a value equal to the item default is not written, so a block
 * broken untouched drops a stack that stacks with a crafted one. Kit-namespace types go under
 * {@code seamkit:components} and are never written to {@code BlockEntityTag}; {@link DataComponents} types write
 * vanilla's own locations, so {@link DataComponents#CONTAINER} goes to {@code BlockEntityTag.Items} and
 * {@link DataComponents#CUSTOM_NAME} to {@code display.Name}.
 */
public final class BlockEntityComponents {
    private static final String BLOCK_ENTITY_TAG = "BlockEntityTag";
    private static final String ITEMS = "Items";
    private static final String COMPONENTS_KEY = "seamkit:components";

    private BlockEntityComponents() {}

    /**
     * Gives a block entity the components of the stack it was placed from: calls
     * {@link SeamImplicitComponents#applyImplicitComponents} with a reader whose {@code get} is
     * {@link Components#get} (the stored value, else the item default, else null; an empty stack reads null
     * everywhere), then {@link BlockEntity#setChanged()}. Does nothing for a block entity that does not implement
     * {@link SeamImplicitComponents}.
     *
     * <p>Also does nothing (no {@code applyImplicitComponents}, no {@code setChanged}) when the stack's tag has no
     * {@code seamkit:components} compound and has a {@code BlockEntityTag} compound holding at least one key other
     * than {@code Items}: that is vanilla block-entity data (a creative Ctrl+pick, which always writes {@code id}, or
     * a {@code /give} stack), vanilla has already loaded it into the block entity, and applying would overwrite it
     * with item defaults. A {@code BlockEntityTag} holding only {@code Items} is what the kit's own
     * {@link DataComponents#CONTAINER} writes, so the components are applied then. When the stack has a
     * {@code seamkit:components} compound, they are always applied, as in 1.21.
     *
     * <p>On that skip path nothing from the item is applied, {@link DataComponents} views included: a custom name in
     * {@code display.Name} (a Ctrl+picked container renamed in an anvil, or a {@code /give} stack with both) does not
     * reach the block entity. When this method returns false and {@code stack.hasCustomHoverName()}, the block's
     * {@code setPlacedBy} should set the block entity's name to {@code stack.getHoverName()} itself, as vanilla
     * 1.20.1 container blocks do (for example {@code ChestBlock#setPlacedBy}); vanilla 1.20.1 and 1.21 both keep the
     * new name.
     *
     * <p>A {@code BlockEntityTag} holding any key besides {@code Items} is treated as vanilla block-entity data. So a
     * port must not mix into one loot table with {@code seamkit:copy_components} anything that writes
     * {@code BlockEntityTag}: vanilla {@code copy_nbt} or {@code set_nbt} into {@code BlockEntityTag}, vanilla
     * {@code set_contents} (it writes {@code Items} and {@code id}), or any code that calls
     * {@code BlockItem.setBlockEntityData} or {@code BlockEntity#saveToItem} (both add {@code id} to a non-empty tag,
     * and remove the whole {@code BlockEntityTag}, the kit's {@code Items} included, when given an empty one; so a
     * port that calls {@code saveToItem} calls {@link #collectToItem} after it, never before). Carry the contents
     * with {@link DataComponents#CONTAINER} through {@code seamkit:copy_components}, and the other values the block
     * entity needs back as kit components; otherwise the kit components are not applied when every kit-namespace
     * value is at its default (the drop then has no {@code seamkit:components}, and a
     * {@link DataComponents#CUSTOM_NAME}, for example, is lost on placement).
     *
     * @param be the placed block entity
     * @param stack the stack it was placed from; only read
     * @return true when {@code applyImplicitComponents} ran; false when {@code be} does not implement
     *     {@link SeamImplicitComponents} or the stack carries only vanilla block-entity data (nothing was applied)
     */
    public static boolean applyFromItem(BlockEntity be, ItemStack stack) {
        if (!(be instanceof SeamImplicitComponents target) || onlyVanillaBlockEntityData(stack)) {
            return false;
        }
        target.applyImplicitComponents(new SeamImplicitComponents.ComponentReader() {
            @Override
            @Nullable
            public <T> T get(DataComponentType<T> type) {
                return Components.get(stack, type);
            }
        });
        be.setChanged();
        return true;
    }

    /**
     * Whether the stack carries vanilla block-entity data (a {@code BlockEntityTag} compound with a key other than
     * {@code Items}, the only key the kit writes there) and no kit components.
     */
    private static boolean onlyVanillaBlockEntityData(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || tag.contains(COMPONENTS_KEY, Tag.TAG_COMPOUND)
                || !tag.contains(BLOCK_ENTITY_TAG, Tag.TAG_COMPOUND)) {
            return false;
        }
        for (String key : tag.getCompound(BLOCK_ENTITY_TAG).getAllKeys()) {
            if (!ITEMS.equals(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Writes a block entity's collected components onto a stack with {@link Components#set}, in collection order.
     * As in 1.21's {@code DataComponentMap.Builder}, a later {@code set} of the same type replaces the earlier value,
     * and a later {@code set(type, null)} removes it, so nothing is written for that type. A value equal to the item
     * default is not written, and removes a stored one. Kit-namespace types are never written to
     * {@code BlockEntityTag}; {@link DataComponents} types write vanilla's own locations, so
     * {@link DataComponents#CONTAINER} writes {@code BlockEntityTag.Items}. Nothing else on the stack is touched. A
     * value the kit cannot write (a read-only {@link DataComponents} type, a type that was never registered, or any
     * other failure of {@code Components.set}) is skipped with one WARN per component id, and the rest are still
     * written: this method never throws for a value. Does nothing for a block entity that does not implement
     * {@link SeamImplicitComponents}.
     *
     * @param be the block entity
     * @param stack the stack to write to
     */
    public static void collectToItem(BlockEntity be, ItemStack stack) {
        if (be instanceof SeamImplicitComponents source) {
            copyCollected(be, source, stack, type -> true);
        }
    }

    /**
     * Collects the source's components and writes those the filter accepts onto the stack, as
     * {@link #collectToItem} describes. Shared with {@link CopyComponentsFunction}.
     */
    static void copyCollected(BlockEntity be, SeamImplicitComponents source, ItemStack stack,
            Predicate<DataComponentType<?>> filter) {
        Map<DataComponentType<?>, Object> collected = new LinkedHashMap<>();
        source.collectImplicitComponents(new SeamImplicitComponents.ComponentWriter() {
            @Override
            public <T> SeamImplicitComponents.ComponentWriter set(DataComponentType<T> type, @Nullable T value) {
                if (value == null) {
                    collected.remove(type);
                } else {
                    collected.put(type, value);
                }
                return this;
            }
        });
        collected.forEach((type, value) -> {
            if (filter.test(type)) {
                write(be, stack, type, value);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> void write(BlockEntity be, ItemStack stack, DataComponentType<T> type, Object value) {
        try {
            Components.set(stack, type, (T) value);
        } catch (RuntimeException e) {
            warnSkipped(type, be, stack, e);
        }
    }

    private static void warnSkipped(DataComponentType<?> type, BlockEntity be, ItemStack stack, RuntimeException e) {
        if (ComponentRegistry.markCopyWarned(type)) {
            ResourceLocation id = type.idOrNull();
            SeamKit.LOGGER.warn("Skipped data component {} while copying from {} to {}; the other components "
                            + "were still copied (this is warned once per component)",
                    id != null ? id : "(unregistered data component)",
                    BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType()), stack.getItem(), e);
        }
    }
}
