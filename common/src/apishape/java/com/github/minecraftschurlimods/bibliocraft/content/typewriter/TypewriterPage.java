/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/typewriter/TypewriterPage.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: full. Changes: imports only, plus the lines marked API-DIFF (rows of NOTES/api-differences.md).
 */
package com.github.minecraftschurlimods.bibliocraft.content.typewriter;

import com.github.minecraftschurlimods.bibliocraft.util.BCUtil;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import net.minecraft.util.ExtraCodecs;

import java.util.ArrayList;
import java.util.List;
import com.mojang.serialization.DataResult;

public record TypewriterPage(List<String> lines, int line) {
    public static final int MAX_LINE_LENGTH = 16;
    public static final int MAX_LINES = 14;
    public static final Codec<TypewriterPage> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            // API-DIFF was: Codec.string(0, MAX_LINE_LENGTH).listOf(MAX_LINES, MAX_LINES).fieldOf("lines").forGetter(TypewriterPage::lines),
            ExtraCodecs.validate(ExtraCodecs.sizeLimitedString(0, MAX_LINE_LENGTH).listOf(), l -> l.size() == MAX_LINES ? DataResult.success(l) : DataResult.error(() -> "Expected " + MAX_LINES + " lines, got " + l.size())).fieldOf("lines").forGetter(TypewriterPage::lines), // API-DIFF: `Codec.string(min, max)` `Codec#listOf(min, max)`
            ExtraCodecs.intRange(0, MAX_LINES).optionalFieldOf("line", 0).forGetter(TypewriterPage::line)
    ).apply(inst, TypewriterPage::new));
    public static final StreamCodec<ByteBuf, TypewriterPage> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), TypewriterPage::lines,
            ByteBufCodecs.VAR_INT, TypewriterPage::line,
            TypewriterPage::new);
    public static final TypewriterPage DEFAULT = new TypewriterPage();

    public TypewriterPage() {
        this(BCUtil.extend(new ArrayList<>(MAX_LINES), MAX_LINES, ""), 0);
    }

    public TypewriterPage copy() {
        return new TypewriterPage(new ArrayList<>(lines), line);
    }

    public TypewriterPage withLine(int line) {
        return new TypewriterPage(lines, line);
    }
}
