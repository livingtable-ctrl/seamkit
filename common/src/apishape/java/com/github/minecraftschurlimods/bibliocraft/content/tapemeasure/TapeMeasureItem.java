/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/tapemeasure/TapeMeasureItem.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: full. Changes: imports only, plus the lines marked API-DIFF (rows of NOTES/api-differences.md).
 */
package com.github.minecraftschurlimods.bibliocraft.content.tapemeasure;

import com.github.minecraftschurlimods.bibliocraft.init.BCDataComponents;
import com.github.minecraftschurlimods.bibliocraft.init.BCSoundEvents;
import com.github.minecraftschurlimods.bibliocraft.util.Translations;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import io.github.livingtablectrl.seamkit.component.Components;

public class TapeMeasureItem extends Item {
    public TapeMeasureItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) return super.useOn(context);
        ItemStack stack = context.getItemInHand();
        BlockPos pos = context.getClickedPos();
        // API-DIFF was: if (stack.has(BCDataComponents.STORED_POSITION)) {
        if (Components.has(stack, BCDataComponents.STORED_POSITION)) { // API-DIFF: `stack.has(T)`
            // API-DIFF was: BlockPos distance = context.getClickedPos().subtract(stack.getOrDefault(BCDataComponents.STORED_POSITION, StoredPosition.DEFAULT).position());
            BlockPos distance = context.getClickedPos().subtract(Components.getOrDefault(stack, BCDataComponents.STORED_POSITION, StoredPosition.DEFAULT).position()); // API-DIFF: `stack.getOrDefault(T, fallback)`
            player.displayClientMessage(Component.translatable(Translations.TAPE_MEASURE_DISTANCE_KEY, distance.distManhattan(BlockPos.ZERO), Math.abs(distance.getX()), Math.abs(distance.getY()), Math.abs(distance.getZ())), true);
            // API-DIFF was: stack.remove(BCDataComponents.STORED_POSITION);
            Components.remove(stack, BCDataComponents.STORED_POSITION); // API-DIFF: `stack.remove(T)`
            player.playSound(BCSoundEvents.TAPE_MEASURE_CLOSE.value(), 1, 1);
        } else {
            // API-DIFF was: stack.set(BCDataComponents.STORED_POSITION, new StoredPosition(pos));
            Components.set(stack, BCDataComponents.STORED_POSITION, new StoredPosition(pos)); // API-DIFF: `stack.set(T, v)`
            player.playSound(BCSoundEvents.TAPE_MEASURE_OPEN.value(), 1, 1);
        }
        return InteractionResult.SUCCESS;
    }
}
