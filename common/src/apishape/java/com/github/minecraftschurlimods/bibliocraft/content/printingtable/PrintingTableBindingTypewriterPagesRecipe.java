/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/printingtable/PrintingTableBindingTypewriterPagesRecipe.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: excerpt. Kept lines are verbatim apart from the imports and the lines marked API-DIFF (rows of
 * NOTES/api-differences.md); "// ... omitted" marks what was left out.
 */
package com.github.minecraftschurlimods.bibliocraft.content.printingtable;

import com.github.minecraftschurlimods.bibliocraft.content.typewriter.TypewriterPage;
import com.github.minecraftschurlimods.bibliocraft.init.BCDataComponents;
import com.github.minecraftschurlimods.bibliocraft.util.BCUtil;
import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.component.DataComponents;
import io.github.livingtablectrl.seamkit.component.vanilla.Filterable;
import io.github.livingtablectrl.seamkit.component.vanilla.WrittenBookContent;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;

import java.util.List;

public class PrintingTableBindingTypewriterPagesRecipe extends PrintingTableBindingRecipe {
    // ... omitted: the codecs (vanilla 1.21 ingredient codecs; PrintingTableCloningRecipe covers their 1.20.1 form)
    private final Ingredient ingredient;

    public PrintingTableBindingTypewriterPagesRecipe(Ingredient ingredient, int duration) {
        super(new ItemStack(Items.WRITTEN_BOOK), duration);
        this.ingredient = ingredient;
    }

    @Override
    public boolean matches(PrintingTableRecipeInput input, Level level) {
        if (input.left().isEmpty()) return false;
        if (input.right().isEmpty()) return false;
        if (!ingredient.test(input.right())) return false;
        for (ItemStack stack : input.left()) {
            // API-DIFF was: if (!stack.isEmpty() && !stack.has(BCDataComponents.TYPEWRITER_PAGE)) return false;
            if (!stack.isEmpty() && !Components.has(stack, BCDataComponents.TYPEWRITER_PAGE)) return false; // API-DIFF: `stack.has(T)`
        }
        return true;
    }

    @Override
    public ItemStack assemble(PrintingTableRecipeInput input, HolderLookup.Provider registries) {
        ItemStack result = getResultItem(registries).copy();
        List<Filterable<Component>> list = input
                .left()
                .stream()
                // API-DIFF was: .filter(e -> e.has(BCDataComponents.TYPEWRITER_PAGE))
                .filter(e -> Components.has(e, BCDataComponents.TYPEWRITER_PAGE)) // API-DIFF: `stack.has(T)`
                // API-DIFF was: .map(e -> concatTypewriterPageText(BCUtil.nonNull(e.get(BCDataComponents.TYPEWRITER_PAGE))))
                .map(e -> concatTypewriterPageText(BCUtil.nonNull(Components.get(e, BCDataComponents.TYPEWRITER_PAGE)))) // API-DIFF: `stack.get(T)`
                .toList();
        // API-DIFF was: result.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough(""), "", 0, list, false));
        Components.set(result, DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough(""), "", 0, list, false)); // API-DIFF: `stack.set(T, v)`
        return result;
    }

    // ... omitted: the serializer (vanilla 1.21 recipe API, not Seam Kit API)

    @Override
    public ItemStack postProcess(ItemStack result, PrintingTableBlockEntity blockEntity) {
        Component name = blockEntity.getPlayerName();
        // API-DIFF was: if (name != null && result.has(DataComponents.WRITTEN_BOOK_CONTENT)) {
        if (name != null && Components.has(result, DataComponents.WRITTEN_BOOK_CONTENT)) { // API-DIFF: `stack.has(T)`
            // API-DIFF was: WrittenBookContent content = BCUtil.nonNull(result.get(DataComponents.WRITTEN_BOOK_CONTENT));
            WrittenBookContent content = BCUtil.nonNull(Components.get(result, DataComponents.WRITTEN_BOOK_CONTENT)); // API-DIFF: `stack.get(T)`
            // API-DIFF was: result.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(content.title(), name.getString(), content.generation(), content.pages(), content.resolved()));
            Components.set(result, DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(content.title(), name.getString(), content.generation(), content.pages(), content.resolved())); // API-DIFF: `stack.set(T, v)`
        }
        return result;
    }

    // ... omitted: the display ingredients (vanilla 1.21 recipe API)

    private Filterable<Component> concatTypewriterPageText(TypewriterPage page) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < page.lines().size(); i++) {
            String line = page.lines().get(i);
            if (!line.isEmpty()) {
                builder.append(line);
                if (line.length() < TypewriterPage.MAX_LINES) {
                    builder.append('\n');
                }
            } else {
                builder.append('\n');
            }
        }
        return Filterable.passThrough(Component.literal(builder.toString()));
    }

    // ... omitted: the data generation builder
}
