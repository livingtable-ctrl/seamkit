/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/client/screen/ClipboardScreen.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: excerpt. Kept lines are verbatim apart from the imports and the lines marked API-DIFF (rows of
 * NOTES/api-differences.md); "// ... omitted" marks what was left out.
 */
package com.github.minecraftschurlimods.bibliocraft.client.screen;

import com.github.minecraftschurlimods.bibliocraft.content.clipboard.ClipboardContent;
import com.github.minecraftschurlimods.bibliocraft.content.clipboard.ClipboardSyncPacket;
import com.github.minecraftschurlimods.bibliocraft.init.BCDataComponents;
import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.network.PacketDistributor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

public class ClipboardScreen extends Screen {
    // ... omitted: the background texture and the widgets
    private final ItemStack stack;
    private final InteractionHand hand;
    private ClipboardContent data;

    public ClipboardScreen(ItemStack stack, InteractionHand hand) {
        super(stack.getHoverName());
        this.stack = stack;
        this.hand = hand;
        // API-DIFF was: this.data = stack.get(BCDataComponents.CLIPBOARD_CONTENT);
        this.data = Components.get(stack, BCDataComponents.CLIPBOARD_CONTENT); // API-DIFF: `stack.get(T)`
    }

    @Override
    public void onClose() {
        super.onClose();
        // API-DIFF was: stack.set(BCDataComponents.CLIPBOARD_CONTENT, data);
        Components.set(stack, BCDataComponents.CLIPBOARD_CONTENT, data); // API-DIFF: `stack.set(T, v)`
        PacketDistributor.sendToServer(new ClipboardSyncPacket(data, hand));
    }

    // ... omitted: init, rendering and input handling
}
