/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/swordpedestal/SwordPedestalBlockEntity.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: excerpt. Kept lines are verbatim apart from the imports and the lines marked API-DIFF (rows of
 * NOTES/api-differences.md); "// ... omitted" marks what was left out.
 */
package com.github.minecraftschurlimods.bibliocraft.content.swordpedestal;

import com.github.minecraftschurlimods.bibliocraft.util.CodecUtil;
import com.github.minecraftschurlimods.bibliocraft.util.block.BCBlockEntity;
import io.github.livingtablectrl.seamkit.component.DataComponents;
import io.github.livingtablectrl.seamkit.component.SeamImplicitComponents;
import io.github.livingtablectrl.seamkit.component.vanilla.DyedItemColor;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

// API-DIFF was: public class SwordPedestalBlockEntity extends BCBlockEntity {
public class SwordPedestalBlockEntity extends BCBlockEntity implements SeamImplicitComponents { // API-DIFF: `BlockEntity#applyImplicitComponents(DataComponentInput)`
    // ... omitted: the tick constants
    private static final String COLOR_KEY = "color";
    private DyedItemColor color = SwordPedestalBlock.DEFAULT_COLOR;

    // ... omitted: the constructor and ticking (vanilla 1.21 block entity and enchantment API)

    public DyedItemColor getColor() {
        return color;
    }

    public void setColor(DyedItemColor color) {
        this.color = color;
        setChanged();
    }

    // ... omitted: the slot rules

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(COLOR_KEY)) {
            setColor(CodecUtil.decodeNbt(DyedItemColor.CODEC, tag.get(COLOR_KEY)));
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put(COLOR_KEY, CodecUtil.encodeNbt(DyedItemColor.CODEC, getColor()));
    }

    @Override
    // API-DIFF was: protected void applyImplicitComponents(DataComponentInput componentInput) {
    public void applyImplicitComponents(ComponentReader componentInput) { // API-DIFF: `BlockEntity#applyImplicitComponents(DataComponentInput)` `BlockEntity.DataComponentInput`
        // API-DIFF was: super.applyImplicitComponents(componentInput);
        // API-DIFF: `super.applyImplicitComponents(...)`
        setColor(componentInput.getOrDefault(DataComponents.DYED_COLOR, SwordPedestalBlock.DEFAULT_COLOR));
    }

    @Override
    // API-DIFF was: protected void collectImplicitComponents(DataComponentMap.Builder components) {
    public void collectImplicitComponents(ComponentWriter components) { // API-DIFF: `BlockEntity#applyImplicitComponents(DataComponentInput)` `DataComponentMap.Builder`
        // API-DIFF was: super.collectImplicitComponents(components);
        // API-DIFF: `super.collectImplicitComponents(...)`
        if (!color.equals(SwordPedestalBlock.DEFAULT_COLOR)) {
            components.set(DataComponents.DYED_COLOR, color);
        }
    }

    // ... omitted: the update tag and repair helpers (vanilla 1.21 block entity API)
}
