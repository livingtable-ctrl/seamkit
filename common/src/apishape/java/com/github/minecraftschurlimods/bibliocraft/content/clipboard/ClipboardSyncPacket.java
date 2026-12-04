/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/clipboard/ClipboardSyncPacket.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: full. Changes: imports only, plus the lines marked API-DIFF (rows of NOTES/api-differences.md).
 */
package com.github.minecraftschurlimods.bibliocraft.content.clipboard;

import com.github.minecraftschurlimods.bibliocraft.init.BCDataComponents;
import com.github.minecraftschurlimods.bibliocraft.util.BCUtil;
import com.github.minecraftschurlimods.bibliocraft.util.CodecUtil;
import net.minecraft.network.FriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.network.CustomPacketPayload;
import net.minecraft.world.InteractionHand;
import io.github.livingtablectrl.seamkit.network.IPayloadContext;
import io.github.livingtablectrl.seamkit.component.Components;

public record ClipboardSyncPacket(ClipboardContent content, InteractionHand hand) implements CustomPacketPayload {
    public static final Type<ClipboardSyncPacket> TYPE = new Type<>(BCUtil.bcLoc("clipboard_sync"));
    public static final StreamCodec<FriendlyByteBuf, ClipboardSyncPacket> STREAM_CODEC = StreamCodec.composite(
            ClipboardContent.STREAM_CODEC, ClipboardSyncPacket::content,
            CodecUtil.INTERACTION_HAND_STREAM_CODEC, ClipboardSyncPacket::hand,
            ClipboardSyncPacket::new);

    public void handle(IPayloadContext context) {
        // API-DIFF was: context.player().getItemInHand(hand).set(BCDataComponents.CLIPBOARD_CONTENT, content);
        Components.set(context.player().getItemInHand(hand), BCDataComponents.CLIPBOARD_CONTENT, content); // API-DIFF: `stack.set(T, v)`
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
