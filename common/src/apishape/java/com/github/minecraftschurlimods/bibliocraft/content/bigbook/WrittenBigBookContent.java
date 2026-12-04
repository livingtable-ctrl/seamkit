/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/bigbook/WrittenBigBookContent.java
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
import io.github.livingtablectrl.seamkit.component.vanilla.WrittenBookContent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import com.mojang.serialization.DataResult;

public record WrittenBigBookContent(List<List<FormattedLine>> pages, String title, String author, int generation, int currentPage) {
    public static final Codec<WrittenBigBookContent> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            // API-DIFF was: FormattedLine.CODEC.sizeLimitedListOf(256).listOf().fieldOf("pages").forGetter(WrittenBigBookContent::pages),
            ExtraCodecs.validate(FormattedLine.CODEC.listOf(), l -> l.size() <= 256 ? DataResult.success(l) : DataResult.error(() -> "List too long: " + l.size() + " > 256")).listOf().fieldOf("pages").forGetter(WrittenBigBookContent::pages), // API-DIFF: `Codec#sizeLimitedListOf(n)`
            // API-DIFF was: Codec.string(0, WrittenBookContent.TITLE_MAX_LENGTH).fieldOf("title").forGetter(WrittenBigBookContent::title),
            ExtraCodecs.sizeLimitedString(0, WrittenBookContent.TITLE_MAX_LENGTH).fieldOf("title").forGetter(WrittenBigBookContent::title), // API-DIFF: `Codec.string(min, max)`
            Codec.STRING.fieldOf("author").forGetter(WrittenBigBookContent::author),
            ExtraCodecs.intRange(0, WrittenBookContent.MAX_GENERATION).optionalFieldOf("generation", 0).forGetter(WrittenBigBookContent::generation),
            ExtraCodecs.intRange(0, 255).optionalFieldOf("current_page", 0).forGetter(WrittenBigBookContent::currentPage)
    ).apply(inst, WrittenBigBookContent::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, WrittenBigBookContent> STREAM_CODEC = StreamCodec.composite(
            FormattedLine.STREAM_CODEC.apply(ByteBufCodecs.list()).apply(ByteBufCodecs.list()), WrittenBigBookContent::pages,
            ByteBufCodecs.stringUtf8(WrittenBookContent.TITLE_MAX_LENGTH), WrittenBigBookContent::title,
            ByteBufCodecs.STRING_UTF8, WrittenBigBookContent::author,
            ByteBufCodecs.VAR_INT, WrittenBigBookContent::generation,
            ByteBufCodecs.VAR_INT, WrittenBigBookContent::currentPage,
            WrittenBigBookContent::new);
    public static final WrittenBigBookContent DEFAULT = new WrittenBigBookContent(List.of(), "", "", 0, 0);

    @Nullable
    public WrittenBigBookContent tryCraftCopy() {
        return generation >= WrittenBookContent.MAX_CRAFTABLE_GENERATION ? null : new WrittenBigBookContent(new ArrayList<>(pages), title, author, generation + 1, currentPage);
    }
}
