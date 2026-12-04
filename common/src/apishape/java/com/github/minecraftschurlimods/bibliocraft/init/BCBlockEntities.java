/*
 * Seam Kit API-shape support stub (Task 16), written for this test; not a copy of Bibliocraft Legacy code.
 * It declares only the names that the copied files in this source set use. Compiled by
 * :common:compileApishapeJava only; never shipped or run.
 */
package com.github.minecraftschurlimods.bibliocraft.init;

import com.github.minecraftschurlimods.bibliocraft.content.clock.ClockBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.function.Supplier;

public interface BCBlockEntities {
    Supplier<BlockEntityType<ClockBlockEntity>> CLOCK = () -> null;
}
