/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/util/FormattedLine.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: full. Changes: imports only, plus the lines marked API-DIFF (rows of NOTES/api-differences.md).
 */
package com.github.minecraftschurlimods.bibliocraft.util;

import com.github.minecraftschurlimods.bibliocraft.api.BibliocraftApi;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Style;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import net.minecraft.util.ExtraCodecs;
import io.github.livingtablectrl.seamkit.codec.SeamCodecs;

public record FormattedLine(String text, Style style, int size, Mode mode, Alignment alignment) {
    public static final int MIN_SIZE = 5;
    public static final int MAX_SIZE = 35;
    public static final Codec<FormattedLine> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.STRING.fieldOf("text").forGetter(FormattedLine::text),
            // API-DIFF was: Style.Serializer.CODEC.fieldOf("style").forGetter(FormattedLine::style),
            SeamCodecs.STYLE_CODEC.fieldOf("style").forGetter(FormattedLine::style), // API-DIFF: `Style.Serializer.CODEC`
            ExtraCodecs.intRange(MIN_SIZE, MAX_SIZE).fieldOf("size").forGetter(FormattedLine::size),
            Mode.CODEC.fieldOf("mode").forGetter(FormattedLine::mode),
            Alignment.CODEC.fieldOf("alignment").forGetter(FormattedLine::alignment)
    ).apply(inst, FormattedLine::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, FormattedLine> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, FormattedLine::text,
            // API-DIFF was: Style.Serializer.TRUSTED_STREAM_CODEC, FormattedLine::style,
            SeamCodecs.STYLE, FormattedLine::style, // API-DIFF: `Style.Serializer.TRUSTED_STREAM_CODEC`
            ByteBufCodecs.INT, FormattedLine::size,
            Mode.STREAM_CODEC, FormattedLine::mode,
            Alignment.STREAM_CODEC, FormattedLine::alignment,
            FormattedLine::new);

    public static final FormattedLine DEFAULT = new FormattedLine("", Style.EMPTY, 10, Mode.NORMAL, Alignment.LEFT);

    public FormattedLine withText(String text) {
        return new FormattedLine(text, style, size, mode, alignment);
    }

    public FormattedLine withStyle(Style style) {
        return new FormattedLine(text, style, size, mode, alignment);
    }

    public FormattedLine withSize(int size) {
        return new FormattedLine(text, style, size, mode, alignment);
    }

    public FormattedLine withMode(Mode mode) {
        return new FormattedLine(text, style, size, mode, alignment);
    }

    public FormattedLine withAlignment(Alignment alignment) {
        return new FormattedLine(text, style, size, mode, alignment);
    }

    public enum Mode implements StringRepresentableEnum {
        NORMAL, SHADOW, GLOWING;
        public static final Codec<Mode> CODEC = CodecUtil.enumCodec(Mode::values);
        public static final StreamCodec<ByteBuf, Mode> STREAM_CODEC = CodecUtil.enumStreamCodec(Mode::values, Mode::ordinal);

        public String getTranslationKey() {
            return "gui." + BibliocraftApi.MOD_ID + ".formatted_line.mode." + getSerializedName();
        }
    }

    public enum Alignment implements StringRepresentableEnum {
        LEFT, CENTER, RIGHT;
        public static final Codec<Alignment> CODEC = CodecUtil.enumCodec(Alignment::values);
        public static final StreamCodec<ByteBuf, Alignment> STREAM_CODEC = CodecUtil.enumStreamCodec(Alignment::values, Alignment::ordinal);

        public String getTranslationKey() {
            return "gui." + BibliocraftApi.MOD_ID + ".formatted_line.alignment." + getSerializedName();
        }
    }
}
