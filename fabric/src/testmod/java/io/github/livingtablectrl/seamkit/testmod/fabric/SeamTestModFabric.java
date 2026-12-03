package io.github.livingtablectrl.seamkit.testmod.fabric;

import io.github.livingtablectrl.seamkit.component.SeamLoot;
import io.github.livingtablectrl.seamkit.testmod.LoaderTestHooks;
import io.github.livingtablectrl.seamkit.testmod.NoteTestBlock;
import io.github.livingtablectrl.seamkit.testmod.NoteTestBlockEntity;
import io.github.livingtablectrl.seamkit.testmod.SeamTestMod;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;

public final class SeamTestModFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        SeamTestMod.init();
        ResourceLocation id = SeamTestMod.id(SeamTestMod.NOTE_BLOCK_PATH);

        Block block = Registry.register(BuiltInRegistries.BLOCK, id, new NoteTestBlock());
        BlockEntityType<NoteTestBlockEntity> blockEntity = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id,
                BlockEntityType.Builder.of(NoteTestBlockEntity::new, block).build(null));
        Item item = Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(block, new Item.Properties()));
        SeamTestMod.noteBlockItemCreated(item);
        SeamTestMod.NOTE_BLOCK.bind(() -> block);
        SeamTestMod.NOTE_BLOCK_ENTITY.bind(() -> blockEntity);
        SeamTestMod.NOTE_BLOCK_ITEM.bind(() -> item);
        LoaderTestHooks hooks = new FabricLoaderTestHooks();
        SeamTestMod.LOADER_HOOKS.bind(() -> hooks);

        // The test loot table uses seamkit:copy_components; Fabric mods opt in during onInitialize.
        SeamLoot.enableCopyComponents();

        // CI's runtime round trip: the server's join pong (singleplayer only). The client entrypoint sends the ping.
        ServerPlayConnectionEvents.JOIN.register(
                (handler, sender, server) -> SeamTestMod.playerJoined(handler.getPlayer()));
    }
}
