/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/bigbook/BigBookContent.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: full. Changes: imports only, plus the lines marked API-DIFF (rows of NOTES/api-differences.md).
 */
package com.github.minecraftschurlimods.bibliocraft.content.bigbook;

import com.github.minecraftschurlimods.bibliocraft.util.FormattedLine;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import net.minecraft.util.ExtraCodecs;

import java.util.List;
import com.mojang.serialization.DataResult;

public record BigBookContent(List<List<FormattedLine>> pages, int currentPage) {
    public static final Codec<BigBookContent> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            // API-DIFF was: FormattedLine.CODEC.sizeLimitedListOf(256).listOf().fieldOf("pages").forGetter(BigBookContent::pages),
            ExtraCodecs.validate(FormattedLine.CODEC.listOf(), l -> l.size() <= 256 ? DataResult.success(l) : DataResult.error(() -> "List too long: " + l.size() + " > 256")).listOf().fieldOf("pages").forGetter(BigBookContent::pages), // API-DIFF: `Codec#sizeLimitedListOf(n)`
            ExtraCodecs.intRange(0, 255).optionalFieldOf("current_page", 0).forGetter(BigBookContent::currentPage)
    ).apply(inst, BigBookContent::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, BigBookContent> STREAM_CODEC = StreamCodec.composite(
            FormattedLine.STREAM_CODEC.apply(ByteBufCodecs.list()).apply(ByteBufCodecs.list()), BigBookContent::pages,
            ByteBufCodecs.VAR_INT, BigBookContent::currentPage,
            BigBookContent::new);
    public static final BigBookContent DEFAULT = new BigBookContent(List.of(), 0);
}
