/*
 * Seam Kit API-shape support stub (Task 16), written for this test; not a copy of Bibliocraft Legacy code.
 * It declares only the names that the copied files in this source set use. Compiled by
 * :common:compileApishapeJava only; never shipped or run.
 */
package com.github.minecraftschurlimods.bibliocraft.content.printingtable;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public abstract class PrintingTableRecipe {
    protected final ItemStack result;
    protected final int duration;

    protected PrintingTableRecipe(ItemStack result, int duration) {
        this.result = result;
        this.duration = duration;
    }

    public boolean matches(PrintingTableRecipeInput input, Level level) {
        return false;
    }

    public ItemStack assemble(PrintingTableRecipeInput input, HolderLookup.Provider registries) {
        return ItemStack.EMPTY;
    }

    public ItemStack getResultItem(HolderLookup.Provider registries) {
        return result;
    }

    public ItemStack postProcess(ItemStack result, PrintingTableBlockEntity blockEntity) {
        return result;
    }
}
