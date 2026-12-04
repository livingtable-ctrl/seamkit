/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/printingtable/PrintingTableCloningRecipe.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: excerpt. Kept lines are verbatim apart from the imports and the lines marked API-DIFF (rows of
 * NOTES/api-differences.md); "// ... omitted" marks what was left out.
 */
package com.github.minecraftschurlimods.bibliocraft.content.printingtable;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.SeamCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.component.DataComponentType;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.List;

public class PrintingTableCloningRecipe extends PrintingTableRecipe {
    public static final MapCodec<PrintingTableCloningRecipe> CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            // API-DIFF was: DataComponentType.CODEC.listOf(1, 256).fieldOf("data_components").forGetter(e -> e.dataComponentTypes),
            ExtraCodecs.validate(DataComponentType.CODEC.listOf(), l -> l.size() >= 1 && l.size() <= 256 ? DataResult.success(l) : DataResult.error(() -> "Expected 1 to 256 data components, got " + l.size())).fieldOf("data_components").forGetter(e -> e.dataComponentTypes), // API-DIFF: `Codec#listOf(min, max)`
            // API-DIFF was: Ingredient.CODEC_NONEMPTY.listOf().fieldOf("ingredients").forGetter(e -> e.ingredients),
            ExtraCodecs.JSON.xmap(Ingredient::fromJson, Ingredient::toJson).listOf().fieldOf("ingredients").forGetter(e -> e.ingredients), // API-DIFF: `Ingredient.CODEC_NONEMPTY`
            ItemStack.CODEC.fieldOf("result").forGetter(e -> e.result),
            Codec.INT.fieldOf("duration").forGetter(e -> e.duration)
    ).apply(inst, PrintingTableCloningRecipe::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, PrintingTableCloningRecipe> STREAM_CODEC = StreamCodec.composite(
            DataComponentType.STREAM_CODEC.apply(ByteBufCodecs.list()), e -> e.dataComponentTypes,
            // API-DIFF was: Ingredient.CONTENTS_STREAM_CODEC.apply(ByteBufCodecs.list()), e -> e.ingredients,
            StreamCodec.<RegistryFriendlyByteBuf, Ingredient>of((buf, ingredient) -> ingredient.toNetwork(buf), Ingredient::fromNetwork).apply(ByteBufCodecs.list()), e -> e.ingredients, // API-DIFF: `Ingredient.CONTENTS_STREAM_CODEC`
            // API-DIFF was: ItemStack.STREAM_CODEC, e -> e.result,
            SeamCodecs.ITEM_STACK, e -> e.result, // API-DIFF: `ItemStack.STREAM_CODEC`
            ByteBufCodecs.INT, e -> e.duration,
            PrintingTableCloningRecipe::new);
    protected final List<DataComponentType<?>> dataComponentTypes;
    protected final List<Ingredient> ingredients;

    public PrintingTableCloningRecipe(List<DataComponentType<?>> dataComponentTypes, List<Ingredient> ingredients, ItemStack result, int duration) {
        super(result, duration);
        this.dataComponentTypes = dataComponentTypes;
        this.ingredients = ingredients;
    }

    // ... omitted: matching, assembly, the remaining items and the recipe type (vanilla 1.21 recipe API, not Seam Kit API)
}
