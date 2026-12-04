/*
 * Seam Kit API-shape support stub (Task 16), written for this test; not a copy of Bibliocraft Legacy code.
 * It declares only the names that the copied files in this source set use. Compiled by
 * :common:compileApishapeJava only; never shipped or run.
 */
package com.github.minecraftschurlimods.bibliocraft.content.printingtable;

import net.minecraft.world.item.ItemStack;

import java.util.List;

public record PrintingTableRecipeInput(List<ItemStack> left, ItemStack right) {
}
