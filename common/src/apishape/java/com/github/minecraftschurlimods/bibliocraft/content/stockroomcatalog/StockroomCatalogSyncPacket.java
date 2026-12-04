/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/stockroomcatalog/StockroomCatalogSyncPacket.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: full. Changes: imports only, plus the lines marked API-DIFF (rows of NOTES/api-differences.md).
 */
package com.github.minecraftschurlimods.bibliocraft.content.stockroomcatalog;

import com.github.minecraftschurlimods.bibliocraft.init.BCDataComponents;
import com.github.minecraftschurlimods.bibliocraft.util.BCUtil;
import com.github.minecraftschurlimods.bibliocraft.util.CodecUtil;
import com.github.minecraftschurlimods.bibliocraft.util.lectern.LecternUtil;
import com.mojang.datafixers.util.Either;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import io.github.livingtablectrl.seamkit.network.IPayloadContext;
import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.codec.SeamCodecs;

public record StockroomCatalogSyncPacket(StockroomCatalogContent content, Either<InteractionHand, BlockPos> target) implements CustomPacketPayload {
    public static final Type<StockroomCatalogSyncPacket> TYPE = new Type<>(BCUtil.bcLoc("stockroom_catalog_sync"));
    public static final StreamCodec<FriendlyByteBuf, StockroomCatalogSyncPacket> STREAM_CODEC = StreamCodec.composite(
            StockroomCatalogContent.STREAM_CODEC, StockroomCatalogSyncPacket::content,
            // API-DIFF was: ByteBufCodecs.either(CodecUtil.INTERACTION_HAND_STREAM_CODEC, BlockPos.STREAM_CODEC), StockroomCatalogSyncPacket::target,
            ByteBufCodecs.either(CodecUtil.INTERACTION_HAND_STREAM_CODEC, SeamCodecs.BLOCK_POS), StockroomCatalogSyncPacket::target, // API-DIFF: `BlockPos.STREAM_CODEC`
            StockroomCatalogSyncPacket::new);

    public void handle(IPayloadContext context) {
        Player player = context.player();
        // API-DIFF was: target.ifLeft(left -> player.getItemInHand(left).set(BCDataComponents.STOCKROOM_CATALOG_CONTENT, content));
        target.ifLeft(left -> Components.set(player.getItemInHand(left), BCDataComponents.STOCKROOM_CATALOG_CONTENT, content)); // API-DIFF: `stack.set(T, v)`
        target.ifRight(right -> LecternUtil.tryGetLecternAndRun(player.level(), right,
                // API-DIFF was: lectern -> lectern.getBook().update(BCDataComponents.STOCKROOM_CATALOG_CONTENT, StockroomCatalogContent.DEFAULT, $ -> content)));
                lectern -> Components.update(lectern.getBook(), BCDataComponents.STOCKROOM_CATALOG_CONTENT, StockroomCatalogContent.DEFAULT, $ -> content))); // API-DIFF: `stack.update(T, fallback, fn)`
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
