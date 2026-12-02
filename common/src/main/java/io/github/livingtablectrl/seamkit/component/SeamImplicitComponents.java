package io.github.livingtablectrl.seamkit.component;

import javax.annotation.Nullable;

/**
 * A block entity whose state moves to and from its item as data components: the 1.20.1 stand-in for 1.21's
 * {@code BlockEntity#applyImplicitComponents} and {@code BlockEntity#collectImplicitComponents}. A block entity
 * implements this interface, because 1.20.1 has no way to add the methods to {@code BlockEntity} itself.
 *
 * <p>1.21 calls both methods for you. On 1.20.1:
 * <ul>
 *   <li>the block calls {@link BlockEntityComponents#applyFromItem} from {@code Block#setPlacedBy};</li>
 *   <li>block drops copy the values with the {@code seamkit:copy_components} loot function (see
 *   {@link CopyComponentsFunction} and {@link SeamLoot});</li>
 *   <li>a mod that builds a stack from the block entity itself calls {@link BlockEntityComponents#collectToItem}.</li>
 * </ul>
 *
 * <p>Do not call {@code collectToItem} from {@code Block#getCloneItemStack}: 1.21 collects on pick block only for a
 * creative player holding Ctrl, and a plain pick gives a plain item, which 1.20.1's survival pick needs to find the
 * matching slot. The exception is a block whose 1.21 {@code getCloneItemStack} itself adds block-entity data to a
 * plain pick (banners, for example): the port does the same there, with {@code collectToItem} or
 * {@link Components#set}.
 *
 * <p>1.20.1's creative Ctrl+pick goes through vanilla's {@code Minecraft#addCustomNbtData}, which stores
 * {@code BlockEntity#saveWithFullMetadata} (which always holds {@code id}) in the item's {@code BlockEntityTag};
 * {@code /give} stacks can carry one too. On placement vanilla loads that tag into the block entity before
 * {@code setPlacedBy} runs. So that this data is not overwritten by item defaults,
 * {@link BlockEntityComponents#applyFromItem} does not call {@link #applyImplicitComponents} for a stack that has no
 * {@code seamkit:components} and a {@code BlockEntityTag} holding a key other than {@code Items}; a block entity
 * that saves its values in its own NBT therefore round-trips that path. A {@code BlockEntityTag} holding only
 * {@code Items} is what {@link DataComponents#CONTAINER} writes, so it does not stop the apply. When a stack has
 * {@code seamkit:components}, the kit components win, as in 1.21. Because the item defaults of a stack carrying only
 * vanilla block-entity data are not applied, keep the block entity's initial values equal to the item defaults.
 *
 * <p>On that skip path nothing from the item is applied, a {@code display.Name} custom name included (a Ctrl+picked
 * container renamed in an anvil, or a {@code /give} stack with both). {@code applyFromItem} then returns false, and
 * when {@code stack.hasCustomHoverName()}, the block's {@code setPlacedBy} should set the block entity's name to
 * {@code stack.getHoverName()} itself, as vanilla 1.20.1 container blocks do.
 *
 * <p>For the same reason, do not mix into one loot table with {@code seamkit:copy_components} anything that writes
 * {@code BlockEntityTag}: vanilla {@code copy_nbt} or {@code set_nbt} into {@code BlockEntityTag}, vanilla
 * {@code set_contents}, or code that calls {@code BlockItem.setBlockEntityData} or {@code BlockEntity#saveToItem}
 * (the last three add {@code id} to a non-empty tag; {@code setBlockEntityData} and {@code saveToItem} remove the
 * whole {@code BlockEntityTag}, the kit's {@code Items} included, when given an empty one, so a port that calls
 * {@code saveToItem} calls {@code collectToItem} after it, never before). Carry the contents with
 * {@link DataComponents#CONTAINER} through {@code seamkit:copy_components} and the other values the block entity
 * needs back as kit components; otherwise the kit components are not applied when every kit-namespace value is at
 * its default.
 *
 * <p>Differences from 1.21 (also in {@code NOTES/api-differences.md}):
 * <ul>
 *   <li>Item components the block entity does not read in {@link #applyImplicitComponents} are not kept on the block
 *   entity, so they do not come back on the drop. 1.21 keeps them in {@code BlockEntity#components()}; 1.20.1 has no
 *   such store, as vanilla 1.20.1 also drops a block item's other NBT.</li>
 *   <li>Vanilla block entities do not implement this interface, so there is no {@code super} implementation to call:
 *   port code that calls {@code super.applyImplicitComponents} or {@code super.collectImplicitComponents} (for
 *   example for a container's custom name and lock) must handle those components itself.</li>
 * </ul>
 */
public interface SeamImplicitComponents {
    /**
     * Reads this block entity's state from the components of the item it was placed from. 1.21:
     * {@code applyImplicitComponents(BlockEntity.DataComponentInput)}.
     *
     * @param in the item's components
     */
    void applyImplicitComponents(ComponentReader in);

    /**
     * Writes this block entity's state as components, for its item. 1.21:
     * {@code collectImplicitComponents(DataComponentMap.Builder)}.
     *
     * @param out receives the components
     */
    void collectImplicitComponents(ComponentWriter out);

    /**
     * The item's components, as seen by {@link #applyImplicitComponents}. 1.21: {@code BlockEntity.DataComponentInput}.
     */
    interface ComponentReader {
        /**
         * Reads a component.
         *
         * @param type the type
         * @param <T> the value type
         * @return the stored value, else the item default, else null
         */
        @Nullable
        <T> T get(DataComponentType<T> type);

        /**
         * Reads a component with a fallback.
         *
         * @param type the type
         * @param fallback returned when {@link #get} gives null
         * @param <T> the value type
         * @return the value or the fallback
         */
        default <T> T getOrDefault(DataComponentType<? extends T> type, T fallback) {
            T value = get(type);
            return value != null ? value : fallback;
        }
    }

    /**
     * Receives the components {@link #collectImplicitComponents} produces. 1.21: {@code DataComponentMap.Builder}.
     */
    interface ComponentWriter {
        /**
         * Sets a component, replacing an earlier value for the same type; a null value removes the earlier value, as
         * 1.21's {@code DataComponentMap.Builder#set} does. A value equal to the item's default is not written to the
         * item.
         *
         * @param type the type
         * @param value the value, or null for "not collected"
         * @param <T> the value type
         * @return this writer, for chaining
         */
        <T> ComponentWriter set(DataComponentType<T> type, @Nullable T value);
    }
}
