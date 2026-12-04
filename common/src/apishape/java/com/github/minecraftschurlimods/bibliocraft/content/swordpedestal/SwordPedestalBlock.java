/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/swordpedestal/SwordPedestalBlock.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: excerpt. Kept lines are verbatim apart from the imports and the lines marked API-DIFF (rows of
 * NOTES/api-differences.md); "// ... omitted" marks what was left out.
 */
package com.github.minecraftschurlimods.bibliocraft.content.swordpedestal;

import com.github.minecraftschurlimods.bibliocraft.util.block.BCFacingInteractibleBlock;
import io.github.livingtablectrl.seamkit.component.vanilla.DyedItemColor;
import net.minecraft.util.Mth;
import net.minecraft.world.item.DyeColor;

@SuppressWarnings("deprecation")
public class SwordPedestalBlock extends BCFacingInteractibleBlock {
    // API-DIFF was: public static final DyedItemColor DEFAULT_COLOR = new DyedItemColor(DyeColor.GREEN.getTextureDiffuseColor(), true);
    public static final DyedItemColor DEFAULT_COLOR = new DyedItemColor(Mth.color(DyeColor.GREEN.getTextureDiffuseColors()[0], DyeColor.GREEN.getTextureDiffuseColors()[1], DyeColor.GREEN.getTextureDiffuseColors()[2]), true); // API-DIFF: `DyeColor#getTextureDiffuseColor()`
    // ... omitted: the shapes and block behaviour (vanilla 1.21 block API, not Seam Kit API)
}
