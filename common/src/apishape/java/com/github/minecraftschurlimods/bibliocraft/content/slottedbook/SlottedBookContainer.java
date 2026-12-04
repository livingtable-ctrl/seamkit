/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/slottedbook/SlottedBookContainer.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: full. Changes: imports only, plus the lines marked API-DIFF (rows of NOTES/api-differences.md).
 */
package com.github.minecraftschurlimods.bibliocraft.content.slottedbook;

import io.github.livingtablectrl.seamkit.component.DataComponents;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemContainerContents;
import io.github.livingtablectrl.seamkit.component.Components;
import java.util.List;

public class SlottedBookContainer extends SimpleContainer {
    private final ItemStack stack;

    public SlottedBookContainer(ItemStack stack) {
        super(1);
        this.stack = stack;
        // API-DIFF was: ItemContainerContents contents = stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY);
        ItemContainerContents contents = Components.getOrDefault(stack, DataComponents.CONTAINER, ItemContainerContents.EMPTY); // API-DIFF: `stack.getOrDefault(T, fallback)`
        // API-DIFF was: contents.copyInto(getItems());
        setItem(0, contents.copyOne()); // API-DIFF: `SimpleContainer#getItems()`
    }

    @Override
    public void setChanged() {
        super.setChanged();
        // API-DIFF was: this.stack.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(getItems()));
        Components.set(this.stack, DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(getItem(0)))); // API-DIFF: `stack.set(T, v)` `SimpleContainer#getItems()`
    }
}
