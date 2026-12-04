/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/util/lectern/OpenBookInLecternPacket.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: full. Changes: imports only, plus the lines marked API-DIFF (rows of NOTES/api-differences.md).
 */
package com.github.minecraftschurlimods.bibliocraft.util.lectern;

import com.github.minecraftschurlimods.bibliocraft.util.BCUtil;
import net.minecraft.core.BlockPos;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import io.github.livingtablectrl.seamkit.network.IPayloadContext;
import io.github.livingtablectrl.seamkit.codec.SeamCodecs;

public record OpenBookInLecternPacket(BlockPos pos, ItemStack stack) implements CustomPacketPayload {
    public static final Type<OpenBookInLecternPacket> TYPE = new Type<>(BCUtil.bcLoc("open_book_in_lectern"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OpenBookInLecternPacket> STREAM_CODEC = StreamCodec.composite(
            // API-DIFF was: BlockPos.STREAM_CODEC, OpenBookInLecternPacket::pos,
            SeamCodecs.BLOCK_POS, OpenBookInLecternPacket::pos, // API-DIFF: `BlockPos.STREAM_CODEC`
            // API-DIFF was: ItemStack.STREAM_CODEC, OpenBookInLecternPacket::stack,
            SeamCodecs.ITEM_STACK, OpenBookInLecternPacket::stack, // API-DIFF: `ItemStack.STREAM_CODEC`
            OpenBookInLecternPacket::new);

    public void handle(IPayloadContext context) {
        Player player = context.player();
        Level level = player.level();
        if (!(level.getBlockEntity(pos) instanceof LecternBlockEntity lectern)) return;
        if (lectern.getBook().isEmpty()) {
            lectern.setBook(stack);
        }
        LecternUtil.openScreenForLectern(stack, player, pos);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
