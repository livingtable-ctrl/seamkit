/*
 * Seam Kit API-shape copy (Task 16). Compiled by :common:compileApishapeJava only; never shipped.
 * Source: Bibliocraft Legacy, https://github.com/MinecraftschurliMods/Bibliocraft-Legacy
 *   branch version/1.21.1, commit 52b2346a13ca9406a0ff3c24c07dfd6e4414d159, file src/main/java/
 *   com/github/minecraftschurlimods/bibliocraft/util/BCUtil.java
 * Copyright (c) 2023 MinecraftschurliMods. MIT licence: see LICENSE-Bibliocraft-Legacy.txt in common/src/apishape.
 * Copy: excerpt. Kept lines are verbatim apart from the imports and the lines marked API-DIFF (rows of
 * NOTES/api-differences.md); "// ... omitted" marks what was left out.
 */
package com.github.minecraftschurlimods.bibliocraft.util;

import com.github.minecraftschurlimods.bibliocraft.api.BibliocraftApi;
import io.github.livingtablectrl.seamkit.compat.Ids;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Objects;

// ... omitted: the class Javadoc
public final class BCUtil {
    // ... omitted: the other helpers and the Javadoc of the kept ones
    public static ResourceLocation bcLoc(String path) {
        // API-DIFF was: return ResourceLocation.fromNamespaceAndPath(BibliocraftApi.MOD_ID, path);
        return Ids.of(BibliocraftApi.MOD_ID, path); // API-DIFF: `ResourceLocation.fromNamespaceAndPath(ns, p)`
    }

    public static <T> List<T> extend(List<T> list, int size, T fill) {
        for (int i = list.size(); i < size; i++) {
            list.add(fill);
        }
        return list;
    }

    public static int getDayDuration(Level level) {
        // API-DIFF was: float factor = level.getDayTimePerTick();
        float factor = -1; // API-DIFF: `Level#getDayTimePerTick()`
        return factor < 0 ? Level.TICKS_PER_DAY : (int) (Level.TICKS_PER_DAY * factor);
    }

    public static <T> T nonNull(T t) {
        return Objects.requireNonNull(t);
    }
}
