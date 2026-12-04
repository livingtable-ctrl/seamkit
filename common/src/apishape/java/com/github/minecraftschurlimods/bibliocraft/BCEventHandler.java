/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/BCEventHandler.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: excerpt. Kept lines are verbatim apart from the imports and the lines marked API-DIFF (rows of
 * NOTES/api-differences.md); "// ... omitted" marks what was left out.
 */
package com.github.minecraftschurlimods.bibliocraft;

import com.github.minecraftschurlimods.bibliocraft.api.BibliocraftApi;
import com.github.minecraftschurlimods.bibliocraft.content.clipboard.ClipboardSyncPacket;
import com.github.minecraftschurlimods.bibliocraft.content.clock.ClockSyncPacket;
import com.github.minecraftschurlimods.bibliocraft.content.stockroomcatalog.StockroomCatalogSyncPacket;
import com.github.minecraftschurlimods.bibliocraft.util.lectern.OpenBookInLecternPacket;
import io.github.livingtablectrl.seamkit.network.Payloads;

public final class BCEventHandler {
    // ... omitted: init(IEventBus), which adds the listener below, and the other listeners
    // API-DIFF was: private static void registerPayloadHandlers(RegisterPayloadHandlersEvent event) {
    private static void registerPayloadHandlers() { // API-DIFF: `RegisterPayloadHandlersEvent#registrar(version)`
        // API-DIFF was: event.registrar(BibliocraftApi.MOD_ID)
        Payloads.registrar(BibliocraftApi.MOD_ID, BibliocraftApi.MOD_ID) // API-DIFF: `RegisterPayloadHandlersEvent#registrar(version)`
                // ... omitted: the big book payloads
                .playToServer(ClipboardSyncPacket.TYPE,               ClipboardSyncPacket.STREAM_CODEC,               ClipboardSyncPacket::handle)
                .playBidirectional(ClockSyncPacket.TYPE,              ClockSyncPacket.STREAM_CODEC,                   ClockSyncPacket::handle)
                // ... omitted: the fancy sign payload
                .playToClient(OpenBookInLecternPacket.TYPE,           OpenBookInLecternPacket.STREAM_CODEC,           OpenBookInLecternPacket::handle)
                // ... omitted: the printing table and lectern page payloads
                .playToServer(StockroomCatalogSyncPacket.TYPE,        StockroomCatalogSyncPacket.STREAM_CODEC,        StockroomCatalogSyncPacket::handle)
                // ... omitted: the other stockroom catalog, lectern, slot and typewriter payloads
                ; // ... omitted: (closes the excerpted chain; the original ends on its last payload line)
    }

    // ... omitted: the other listeners
}
