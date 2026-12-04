/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/stockroomcatalog/StockroomCatalogContent.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: full. Changes: imports only, plus the lines marked API-DIFF (rows of NOTES/api-differences.md).
 */
package com.github.minecraftschurlimods.bibliocraft.content.stockroomcatalog;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.FriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;

import java.util.ArrayList;
import java.util.List;
import io.github.livingtablectrl.seamkit.codec.SeamCodecs;

public record StockroomCatalogContent(List<GlobalPos> positions) {
    public static final Codec<StockroomCatalogContent> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            GlobalPos.CODEC.listOf().fieldOf("positions").forGetter(StockroomCatalogContent::positions)
    ).apply(inst, StockroomCatalogContent::new));
    public static final StreamCodec<FriendlyByteBuf, StockroomCatalogContent> STREAM_CODEC = StreamCodec.composite(
            // API-DIFF was: GlobalPos.STREAM_CODEC.apply(ByteBufCodecs.list()), StockroomCatalogContent::positions,
            SeamCodecs.GLOBAL_POS.apply(ByteBufCodecs.list()), StockroomCatalogContent::positions, // API-DIFF: `GlobalPos.STREAM_CODEC`
            StockroomCatalogContent::new);
    public static final StockroomCatalogContent DEFAULT = new StockroomCatalogContent(List.of());

    public StockroomCatalogContent add(GlobalPos pos) {
        List<GlobalPos> list = new ArrayList<>(positions);
        list.add(pos);
        return new StockroomCatalogContent(list);
    }

    public StockroomCatalogContent remove(GlobalPos pos) {
        List<GlobalPos> list = new ArrayList<>(positions);
        list.remove(pos);
        return new StockroomCatalogContent(list);
    }
}
