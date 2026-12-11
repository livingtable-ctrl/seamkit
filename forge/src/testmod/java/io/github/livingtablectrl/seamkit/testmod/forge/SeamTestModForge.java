package io.github.livingtablectrl.seamkit.testmod.forge;

import io.github.livingtablectrl.seamkit.component.SeamLoot;
import io.github.livingtablectrl.seamkit.testmod.LoaderTestHooks;
import io.github.livingtablectrl.seamkit.testmod.NoteTestBlock;
import io.github.livingtablectrl.seamkit.testmod.NoteTestBlockEntity;
import io.github.livingtablectrl.seamkit.testmod.SeamGameTests;
import io.github.livingtablectrl.seamkit.testmod.SeamTestMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterGameTestsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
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
        // R281: the stack counter, which the style GameTest names in its hover events (Forge only).
        ITEMS.register(SeamTestMod.STACK_COUNTER_PATH, StackCountingItem::new);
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

        // CI's runtime round trip: the server's join pong (singleplayer only), and on a physical client the join ping.
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) {
                SeamTestMod.playerJoined(player);
            }
        });
        // R320: Forge's GameTest servers (runGameTestServer, runCoexistenceGameTestServer) run the normal world, where
        // the doMobSpawning game rule is on; Fabric's GameTest world has it off. ServerStartingEvent is fired at the
        // end of GameTestServer#initServer, after the world is loaded and before its first tick, which is where the
        // tests start, so mobs never spawn during the tests. Only a GameTest server is changed: the servers of CI's
        // runtime and compat jobs, which also load this mod, keep vanilla's rules.
        MinecraftForge.EVENT_BUS.addListener((ServerStartingEvent event) -> {
            if (event.getServer() instanceof GameTestServer server) {
                server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
            }
        });
        if (FMLEnvironment.dist == Dist.CLIENT) {
            SeamTestModForgeClient.init();
        }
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
