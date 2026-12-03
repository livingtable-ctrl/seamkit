package io.github.livingtablectrl.seamkit.testmod.forge;

import io.github.livingtablectrl.seamkit.component.SeamLoot;
import io.github.livingtablectrl.seamkit.testmod.LoaderTestHooks;
import io.github.livingtablectrl.seamkit.testmod.NoteTestBlock;
import io.github.livingtablectrl.seamkit.testmod.NoteTestBlockEntity;
import io.github.livingtablectrl.seamkit.testmod.SeamGameTests;
import io.github.livingtablectrl.seamkit.testmod.SeamTestMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.event.RegisterGameTestsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

@Mod(SeamTestMod.MOD_ID)
public final class SeamTestModForge {
    private static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, SeamTestMod.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SeamTestMod.MOD_ID);
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(Registries.ITEM, SeamTestMod.MOD_ID);

    public SeamTestModForge() {
        SeamTestMod.init();
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();

        RegistryObject<Block> block = BLOCKS.register(SeamTestMod.NOTE_BLOCK_PATH, NoteTestBlock::new);
        RegistryObject<BlockEntityType<NoteTestBlockEntity>> blockEntity = BLOCK_ENTITIES.register(
                SeamTestMod.NOTE_BLOCK_PATH,
                () -> BlockEntityType.Builder.of(NoteTestBlockEntity::new, block.get()).build(null));
        RegistryObject<Item> item = ITEMS.register(SeamTestMod.NOTE_BLOCK_PATH, () -> {
            Item created = new BlockItem(block.get(), new Item.Properties());
            SeamTestMod.noteBlockItemCreated(created);
            return created;
        });
        SeamTestMod.NOTE_BLOCK.bind(block);
        SeamTestMod.NOTE_BLOCK_ENTITY.bind(blockEntity);
        SeamTestMod.NOTE_BLOCK_ITEM.bind(item);
        LoaderTestHooks hooks = new ForgeLoaderTestHooks();
        SeamTestMod.LOADER_HOOKS.bind(() -> hooks);
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ITEMS.register(modBus);

        // The test loot table uses seamkit:copy_components; Forge mods opt in during construction.
        SeamLoot.enableCopyComponents();
    }

    @Mod.EventBusSubscriber(modid = SeamTestMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Events {
        private Events() {}

        @SubscribeEvent
        public static void registerGameTests(RegisterGameTestsEvent event) {
            event.register(SeamGameTests.class);
        }
    }
}
