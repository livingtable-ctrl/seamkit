/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/printingtable/EnchantmentLevelsNumberProvider.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: excerpt. Kept lines are verbatim apart from the imports and the lines marked API-DIFF (rows of
 * NOTES/api-differences.md); "// ... omitted" marks what was left out.
 */
package com.github.minecraftschurlimods.bibliocraft.content.printingtable;

import com.github.minecraftschurlimods.bibliocraft.init.BCRecipes;
import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.component.DataComponentType;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemEnchantments;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.providers.number.LootNumberProviderType;
import net.minecraft.world.level.storage.loot.providers.number.NumberProvider;

import java.util.Map;
import java.util.Optional;

// API-DIFF was: public record EnchantmentLevelsNumberProvider(DataComponentType<?> dataComponent, NumberProvider normalCost, Optional<NumberProvider> treasureCost, Map<Holder<Enchantment>, Either<NumberProvider, LevelBasedValue>> overrides) implements NumberProvider {
public record EnchantmentLevelsNumberProvider(DataComponentType<?> dataComponent, NumberProvider normalCost, Optional<NumberProvider> treasureCost, Map<Holder<Enchantment>, NumberProvider> overrides) implements NumberProvider { // API-DIFF: `LevelBasedValue`
    // ... omitted: the codec (1.21 loot and enchantment codecs, not Seam Kit API)

    public EnchantmentLevelsNumberProvider(DataComponentType<?> dataComponent, NumberProvider normalCost, NumberProvider treasureCost) {
        this(dataComponent, normalCost, Optional.of(treasureCost), Map.of());
    }

    @Override
    public float getFloat(LootContext context) {
        ItemStack stack = context.getParam(LootContextParams.TOOL);
        // API-DIFF was: if (stack.isEmpty() || !stack.has(dataComponent)) return 0;
        if (stack.isEmpty() || !Components.has(stack, dataComponent)) return 0; // API-DIFF: `stack.has(T)`
        // API-DIFF was: if (!(stack.get(dataComponent) instanceof ItemEnchantments enchantments)) return 0;
        if (!(Components.get(stack, dataComponent) instanceof ItemEnchantments enchantments)) return 0; // API-DIFF: `stack.get(T)`
        float cost = 0;
        for (Holder<Enchantment> enchantment : enchantments.keySet()) {
            int level = enchantments.getLevel(enchantment);
            if (overrides.containsKey(enchantment)) {
                // API-DIFF was: cost += Either.unwrap(overrides.get(enchantment).mapBoth(e -> e.getFloat(context) * level, e -> e.calculate(level)));
                cost += overrides.get(enchantment).getFloat(context) * level; // API-DIFF: `LevelBasedValue`
                // API-DIFF was: } else if (treasureCost.isPresent() && enchantment.is(EnchantmentTags.TREASURE)) {
            } else if (treasureCost.isPresent() && enchantment.value().isTreasureOnly()) { // API-DIFF: `EnchantmentTags.TREASURE`
                cost += treasureCost.get().getFloat(context) * level;
            } else {
                cost += normalCost.getFloat(context) * level;
            }
        }
        return cost;
    }

    @Override
    public int getInt(LootContext lootContext) {
        float value = getFloat(lootContext);
        return value <= 0 ? 0 : value <= 1 ? 1 : (int) value;
    }

    @Override
    public LootNumberProviderType getType() {
        return BCRecipes.ENCHANTMENT_LEVELS_NUMBER_PROVIDER.get();
    }
}
