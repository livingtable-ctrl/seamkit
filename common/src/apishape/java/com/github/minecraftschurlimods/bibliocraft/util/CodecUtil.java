/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/util/CodecUtil.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: excerpt. Kept lines are verbatim apart from the imports and the lines marked API-DIFF (rows of
 * NOTES/api-differences.md); "// ... omitted" marks what was left out.
 */
package com.github.minecraftschurlimods.bibliocraft.util;

import com.mojang.serialization.Codec;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Utility class holding various codec-related helper methods.
 */
public final class CodecUtil {
    /**
     * A {@link StreamCodec} for {@link InteractionHand}s.
     */
    public static final StreamCodec<ByteBuf, InteractionHand> INTERACTION_HAND_STREAM_CODEC = ByteBufCodecs.BOOL.map(
            bool -> bool ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND,
            hand -> hand == InteractionHand.MAIN_HAND
    );

    /**
     * @param valuesSupplier The enum's {@code values()} method.
     * @param <E>            The enum type.
     * @return An enum {@link Codec}.
     */
    public static <E extends Enum<E> & StringRepresentable> Codec<E> enumCodec(Supplier<E[]> valuesSupplier) {
        return StringRepresentable.fromEnum(valuesSupplier);
    }

    /**
     * @param valuesSupplier  The enum's {@code values()} method.
     * @param ordinalSupplier The enum's {@code ordinal()} method.
     * @param <E>             The enum type.
     * @return An enum {@link StreamCodec}.
     */
    public static <E extends Enum<E>> StreamCodec<ByteBuf, E> enumStreamCodec(Supplier<E[]> valuesSupplier, Function<E, Integer> ordinalSupplier) {
        return ByteBufCodecs.VAR_INT.map(e -> valuesSupplier.get()[e], ordinalSupplier);
    }

    // ... omitted: other codec helpers

    public static <T> Tag encodeNbt(Codec<T> codec, T value) {
        // API-DIFF was: return codec.encodeStart(NbtOps.INSTANCE, value).getOrThrow();
        return codec.encodeStart(NbtOps.INSTANCE, value).getOrThrow(false, message -> {}); // API-DIFF: `DataResult#getOrThrow()`
    }

    // ... omitted: Javadoc

    public static <T> T decodeNbt(Codec<T> codec, Tag tag) {
        // API-DIFF was: return codec.decode(NbtOps.INSTANCE, tag).getOrThrow().getFirst();
        return codec.decode(NbtOps.INSTANCE, tag).getOrThrow(false, message -> {}).getFirst(); // API-DIFF: `DataResult#getOrThrow()`
    }

    // ... omitted: the other codec helpers
}
