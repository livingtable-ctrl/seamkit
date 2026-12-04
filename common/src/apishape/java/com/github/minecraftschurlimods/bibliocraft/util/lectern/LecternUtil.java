/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/util/lectern/LecternUtil.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: excerpt. Kept lines are verbatim apart from the imports and the lines marked API-DIFF (rows of
 * NOTES/api-differences.md); "// ... omitted" marks what was left out.
 */
package com.github.minecraftschurlimods.bibliocraft.util.lectern;

import com.github.minecraftschurlimods.bibliocraft.init.BCDataComponents;
import com.github.minecraftschurlimods.bibliocraft.util.ClientUtil;
import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.network.PacketDistributor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Consumer;

/**
 * Contains helper methods related to lecterns.
 */
public final class LecternUtil {
    // ... omitted: the Javadoc of the kept methods
    @SuppressWarnings("DataFlowIssue")
    public static boolean handleLecternUse(Level level, BlockPos pos, BlockState state, LecternBlockEntity lectern, Player player, InteractionHand hand) {
        ItemStack book = lectern.getBook();
        if (book.isEmpty()) {
            // this workaround is needed to set the page count correctly
            // if it can be added to vanilla/neo somehow, this can be scrapped
            ItemStack stack = player.getItemInHand(hand);
            if (!stack.is(ItemTags.LECTERN_BOOKS)) return false;
            // API-DIFF was: if (!stack.has(BCDataComponents.BIG_BOOK_CONTENT) && !stack.has(BCDataComponents.WRITTEN_BIG_BOOK_CONTENT) && !stack.has(BCDataComponents.STOCKROOM_CATALOG_CONTENT))
            if (!Components.has(stack, BCDataComponents.BIG_BOOK_CONTENT) && !Components.has(stack, BCDataComponents.WRITTEN_BIG_BOOK_CONTENT) && !Components.has(stack, BCDataComponents.STOCKROOM_CATALOG_CONTENT)) // API-DIFF: `stack.has(T)`
                return false;
            // ... omitted: putting the book in, which uses vanilla 1.21 ItemStack#consumeAndReturn and NeoForge's public LecternBlockEntity#pageCount (not Seam Kit API)
            return true;
        // API-DIFF was: } else if (book.has(BCDataComponents.BIG_BOOK_CONTENT) || book.has(BCDataComponents.WRITTEN_BIG_BOOK_CONTENT) || book.has(BCDataComponents.STOCKROOM_CATALOG_CONTENT)) {
        } else if (Components.has(book, BCDataComponents.BIG_BOOK_CONTENT) || Components.has(book, BCDataComponents.WRITTEN_BIG_BOOK_CONTENT) || Components.has(book, BCDataComponents.STOCKROOM_CATALOG_CONTENT)) { // API-DIFF: `stack.has(T)`
            if (player.isSecondaryUseActive()) {
                takeLecternBook(player, level, pos);
            } else if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                PacketDistributor.sendToPlayer(sp, new OpenBookInLecternPacket(pos, book));
            }
            return true;
        }
        return false;
    }

    public static void takeLecternBook(Player player, Level level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof LecternBlockEntity lectern)) return;
        ItemStack stack = lectern.getBook();
        lectern.setBook(ItemStack.EMPTY);
        LecternBlock.resetBookState(player, level, pos, level.getBlockState(pos), false);
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    public static void tryGetLecternAndRun(Level level, BlockPos pos, Consumer<LecternBlockEntity> consumer) {
        if (!level.getBlockState(pos).hasProperty(LecternBlock.HAS_BOOK) || !level.getBlockState(pos).getValue(LecternBlock.HAS_BOOK))
            return;
        if (!(level.getBlockEntity(pos) instanceof LecternBlockEntity lectern)) return;
        consumer.accept(lectern);
    }

    // ... omitted: the other lectern helpers
    public static void openScreenForLectern(ItemStack stack, Player player, BlockPos pos) {
        // API-DIFF was: if (stack.has(BCDataComponents.BIG_BOOK_CONTENT) || stack.has(BCDataComponents.WRITTEN_BIG_BOOK_CONTENT)) {
        if (Components.has(stack, BCDataComponents.BIG_BOOK_CONTENT) || Components.has(stack, BCDataComponents.WRITTEN_BIG_BOOK_CONTENT)) { // API-DIFF: `stack.has(T)`
            ClientUtil.openBigBookScreen(stack, player, pos);
        // API-DIFF was: } else if (stack.has(BCDataComponents.STOCKROOM_CATALOG_CONTENT)) {
        } else if (Components.has(stack, BCDataComponents.STOCKROOM_CATALOG_CONTENT)) { // API-DIFF: `stack.has(T)`
            ClientUtil.openStockroomCatalogScreen(stack, player, pos);
        }
    }
}
