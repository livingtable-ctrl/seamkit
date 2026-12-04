/*
 * Seam Kit API-shape support stub (Task 16), written for this test; not a copy of Bibliocraft Legacy code.
 * It declares only the names that the copied files in this source set use. Compiled by
 * :common:compileApishapeJava only; never shipped or run.
 */
package com.github.minecraftschurlimods.bibliocraft.util.block;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

public abstract class BCBlockEntity {
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
    }

    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
    }

    public void setChanged() {
    }
}
