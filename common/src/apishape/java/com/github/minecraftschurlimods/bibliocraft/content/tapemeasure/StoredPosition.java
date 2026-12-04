/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/content/tapemeasure/StoredPosition.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: full. Changes: imports only, plus the lines marked API-DIFF (rows of NOTES/api-differences.md).
 */
package com.github.minecraftschurlimods.bibliocraft.content.tapemeasure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.codec.SeamCodecs;

public record StoredPosition(BlockPos position) {
    public static final Codec<StoredPosition> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            BlockPos.CODEC.fieldOf("position").forGetter(StoredPosition::position)
    ).apply(inst, StoredPosition::new));
    public static final StreamCodec<ByteBuf, StoredPosition> STREAM_CODEC = StreamCodec.composite(
            // API-DIFF was: BlockPos.STREAM_CODEC, StoredPosition::position,
            SeamCodecs.BLOCK_POS, StoredPosition::position, // API-DIFF: `BlockPos.STREAM_CODEC`
            StoredPosition::new);
    public static final StoredPosition DEFAULT = new StoredPosition(BlockPos.ZERO);
}
