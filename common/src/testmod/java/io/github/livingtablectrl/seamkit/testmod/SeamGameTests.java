package io.github.livingtablectrl.seamkit.testmod;

import com.mojang.authlib.GameProfile;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.component.CopyComponentsFunction;
import io.github.livingtablectrl.seamkit.component.DataComponents;
import io.github.livingtablectrl.seamkit.component.SeamLoot;
import io.github.livingtablectrl.seamkit.component.vanilla.DyedItemColor;
import io.github.livingtablectrl.seamkit.component.vanilla.Filterable;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemContainerContents;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemEnchantments;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemLore;
import io.github.livingtablectrl.seamkit.component.vanilla.WrittenBookContent;
import io.github.livingtablectrl.seamkit.network.PacketDistributor;
import io.github.livingtablectrl.seamkit.network.PayloadRecipients;
import io.github.livingtablectrl.seamkit.platform.Services;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestBatch;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * GameTests registered by both loaders. All use the empty 3x3x3 structure.
 *
 * <p>The template is a bare name on purpose: Forge only accepts a namespace through a Forge-only annotation
 * attribute, so loader-neutral tests share {@code empty} and keep every test in this one class (Forge prefixes
 * the template with the lowercase class name).
 */
public class SeamGameTests {
    // Spec G5 means "Seam Kit changes nothing compared with the same pack without it". On the Forge coexistence run the
    // Forge-side mods (NeoBackports, Forgified Fabric API) add their own ForgeCaps and Items deviations, which are not
    // Seam Kit's doing, so those two checks are skipped there. The Fabric coexistence run stays strict. Every
    // "no seamkit in the tag" check stays. The real with/without comparison is Task 15.
    private static final boolean COEXISTENCE = Boolean.getBoolean("seamkit.test.coexistence");
    private static final Logger LOGGER = LoggerFactory.getLogger("seamkit_testmod");

    @GameTest(template = "empty")
    public static void kitLoads(GameTestHelper h) {
        h.assertTrue(Services.PLATFORM.isModLoaded("seamkit"), "seamkit should be loaded");
        h.assertTrue(Services.PLATFORM.isModLoaded("seamkit_testmod"), "seamkit_testmod should be loaded");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void platformLoaded(GameTestHelper h) {
        String loader = Services.PLATFORM.loaderName();
        h.assertTrue(loader.equals("forge") || loader.equals("fabric"), "unexpected loader name: " + loader);
        h.assertTrue(Services.PLATFORM.currentRegistryAccess().isPresent(), "registry access should be present");
        h.succeed();
    }

    // Guards spec G5: with nothing using the kit, vanilla data saves exactly as vanilla writes it.
    @GameTest(template = "empty")
    public static void vanillaChestSaveUnchanged(GameTestHelper h) {
        BlockPos pos = new BlockPos(1, 1, 1);
        h.setBlock(pos, Blocks.CHEST);
        ChestBlockEntity chest = (ChestBlockEntity) h.getBlockEntity(pos);
        chest.setItem(0, new ItemStack(Items.STONE));
        CompoundTag tag = chest.saveWithoutMetadata();
        if (!COEXISTENCE) {
            h.assertTrue(tag.getAllKeys().equals(Set.of("Items")),
                    "chest tag keys should be exactly [Items], was " + tag);
            h.assertTrue(!tag.toString().contains("ForgeCaps"), "chest tag has ForgeCaps: " + tag);
        }
        h.assertTrue(!tag.toString().contains("seamkit"), "chest tag mentions seamkit: " + tag);
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void vanillaEntitySaveClean(GameTestHelper h) {
        Pig pig = h.spawn(EntityType.PIG, new BlockPos(1, 1, 1));
        CompoundTag tag = pig.saveWithoutId(new CompoundTag());
        h.assertTrue(COEXISTENCE || !tag.contains("ForgeCaps"), "pig tag has ForgeCaps: " + tag);
        h.assertTrue(!tag.toString().contains("seamkit"), "pig tag mentions seamkit: " + tag);
        h.succeed();
    }

    // R74: vanilla components are views onto vanilla NBT, so they survive a save and reload on both loaders.
    @GameTest(template = "empty")
    public static void vanillaComponentsSaveAndReload(GameTestHelper h) {
        Component name = Component.literal("Seam helmet");
        ItemLore lore = new ItemLore(List.of(Component.literal("line one"), Component.literal("line two")));
        DyedItemColor dye = new DyedItemColor(0x3366FF, false);
        ItemStack helmet = new ItemStack(Items.LEATHER_HELMET);
        Components.set(helmet, DataComponents.CUSTOM_NAME, name);
        Components.set(helmet, DataComponents.LORE, lore);
        Components.set(helmet, DataComponents.DYED_COLOR, dye);

        ItemStack reloaded = ItemStack.of(helmet.save(new CompoundTag()));
        h.assertTrue(name.equals(Components.get(reloaded, DataComponents.CUSTOM_NAME)),
                "custom name lost on reload: " + reloaded.getTag());
        h.assertTrue(lore.equals(Components.get(reloaded, DataComponents.LORE)),
                "lore lost on reload: " + reloaded.getTag());
        h.assertTrue(dye.equals(Components.get(reloaded, DataComponents.DYED_COLOR)),
                "hidden dye lost on reload: " + reloaded.getTag());

        FoodProperties food = Components.get(new ItemStack(Items.APPLE), DataComponents.FOOD);
        h.assertTrue(food != null && food.getNutrition() == 4, "apple food should have nutrition 4");
        Integer maxDamage = Components.get(new ItemStack(Items.DIAMOND_SWORD), DataComponents.MAX_DAMAGE);
        h.assertTrue(Integer.valueOf(1561).equals(maxDamage), "diamond sword max damage was " + maxDamage);
        h.succeed();
    }

    // R89: the enchantment, book and container components survive a save and reload on both loaders.
    @GameTest(template = "empty")
    public static void contentComponentsSaveAndReload(GameTestHelper h) {
        List<ItemStack> slots = new ArrayList<>();
        ItemStack named = new ItemStack(Items.DIAMOND, 3);
        named.setHoverName(Component.literal("Seam gem"));
        slots.add(named);
        for (int i = 1; i < 5; i++) {
            slots.add(ItemStack.EMPTY);
        }
        slots.add(new ItemStack(Items.STONE, 16));
        ItemContainerContents contents = ItemContainerContents.fromItems(slots);
        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        Components.set(shulker, DataComponents.CONTAINER, contents);

        ItemEnchantments sharpness = enchantments(Enchantments.SHARPNESS, 3).withTooltip(false);
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        Components.set(sword, DataComponents.ENCHANTMENTS, sharpness);

        ItemEnchantments mending = enchantments(Enchantments.MENDING, 1);
        ItemStack enchantedBook = new ItemStack(Items.ENCHANTED_BOOK);
        Components.set(enchantedBook, DataComponents.STORED_ENCHANTMENTS, mending);

        WrittenBookContent content = new WrittenBookContent(Filterable.passThrough("Seam notes"), "Seam Kit", 0,
                List.of(Filterable.passThrough(Component.literal("page one")),
                        Filterable.passThrough(Component.literal("page two"))), false);
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        Components.set(book, DataComponents.WRITTEN_BOOK_CONTENT, content);

        ItemStack shulkerBack = ItemStack.of(shulker.save(new CompoundTag()));
        h.assertTrue(contents.equals(Components.get(shulkerBack, DataComponents.CONTAINER)),
                "container lost on reload: " + shulkerBack.getTag());
        ItemStack swordBack = ItemStack.of(sword.save(new CompoundTag()));
        h.assertTrue(sharpness.equals(Components.get(swordBack, DataComponents.ENCHANTMENTS)),
                "hidden enchantments lost on reload: " + swordBack.getTag());
        ItemStack enchantedBookBack = ItemStack.of(enchantedBook.save(new CompoundTag()));
        h.assertTrue(mending.equals(Components.get(enchantedBookBack, DataComponents.STORED_ENCHANTMENTS)),
                "stored enchantments lost on reload: " + enchantedBookBack.getTag());
        ItemStack bookBack = ItemStack.of(book.save(new CompoundTag()));
        h.assertTrue(content.equals(Components.get(bookBack, DataComponents.WRITTEN_BOOK_CONTENT)),
                "written book lost on reload: " + bookBack.getTag());

        CommandSourceStack source = h.getLevel().getServer().createCommandSourceStack();
        h.assertTrue(WrittenBookContent.resolveForItem(bookBack, source, null), "the book should resolve once");
        WrittenBookContent resolved = Components.get(bookBack, DataComponents.WRITTEN_BOOK_CONTENT);
        h.assertTrue(resolved != null && resolved.resolved(), "the book should be resolved: " + bookBack.getTag());
        h.succeed();
    }

    // R105: a crafted, a creative (default instance) and an explicitly defaulted note block item are the same stack.
    @GameTest(template = "empty")
    public static void craftedCreativeDefaultStack(GameTestHelper h) {
        Item item = SeamTestMod.NOTE_BLOCK_ITEM.get();
        ItemStack crafted = new ItemStack(item);
        ItemStack creative = item.getDefaultInstance();
        ItemStack defaulted = new ItemStack(item);
        Components.set(defaulted, SeamTestMod.NOTE, Note.EMPTY);
        h.assertTrue(ItemStack.isSameItemSameTags(crafted, creative), "crafted vs creative: " + creative.getTag());
        h.assertTrue(ItemStack.isSameItemSameTags(crafted, defaulted), "crafted vs defaulted: " + defaulted.getTag());
        h.assertTrue(ItemStack.isSameItemSameTags(creative, defaulted), "creative vs defaulted");
        h.succeed();
    }

    // R105: a note block placed from a plain item and broken untouched drops a stack that stacks with a crafted one.
    @GameTest(template = "empty")
    public static void dropOfUntouchedBlockStacksWithCrafted(GameTestHelper h) {
        BlockPos pos = new BlockPos(1, 1, 1);
        placeNoteBlock(h, pos, new ItemStack(SeamTestMod.NOTE_BLOCK_ITEM.get()));
        ItemStack drop = breakAndTakeDrop(h, pos);
        h.assertTrue(ItemStack.isSameItemSameTags(drop, new ItemStack(SeamTestMod.NOTE_BLOCK_ITEM.get())),
                "the untouched drop should stack with a crafted item, tag was " + drop.getTag());
        h.succeed();
    }

    // R105: a note set on the item reaches the block entity on placement and comes back on the drop.
    @GameTest(template = "empty")
    public static void dropCarriesNonDefaultNote(GameTestHelper h) {
        BlockPos pos = new BlockPos(1, 1, 1);
        Note note = new Note("hi", 3);
        ItemStack placed = new ItemStack(SeamTestMod.NOTE_BLOCK_ITEM.get());
        Components.set(placed, SeamTestMod.NOTE, note);
        placeNoteBlock(h, pos, placed);
        h.assertTrue(h.getBlockEntity(pos) instanceof NoteTestBlockEntity be && note.equals(be.note()),
                "the block entity should hold the item's note");
        ItemStack drop = breakAndTakeDrop(h, pos);
        h.assertTrue(note.equals(Components.get(drop, SeamTestMod.NOTE)), "the drop lost the note: " + drop.getTag());
        CompoundTag tag = drop.getTag();
        h.assertTrue(tag != null && tag.getCompound("seamkit:components").contains(SeamTestMod.NOTE.id().toString()),
                "the note should be under seamkit:components: " + tag);
        h.assertTrue(!tag.contains("BlockEntityTag"), "the drop must not carry BlockEntityTag: " + tag);
        h.succeed();
    }

    // R110: a stack carrying the block entity's own NBT in BlockEntityTag (creative Ctrl+pick, /give) and no kit
    // components keeps what vanilla's load restored: applyFromItem must not overwrite it with the item default.
    // The tag is built as 1.20.1's Ctrl+pick builds it: saveWithFullMetadata, then BlockItem.setBlockEntityData.
    @GameTest(template = "empty")
    public static void placedFromBlockEntityTagKeepsNote(GameTestHelper h) {
        BlockPos pos = new BlockPos(1, 1, 1);
        Note note = new Note("hi", 3);
        Component name = Component.literal("Picked note");
        NoteTestBlockEntity source =
                new NoteTestBlockEntity(BlockPos.ZERO, SeamTestMod.NOTE_BLOCK.get().defaultBlockState());
        source.setNote(note);
        source.setCustomName(name);
        ItemStack placed = new ItemStack(SeamTestMod.NOTE_BLOCK_ITEM.get());
        BlockItem.setBlockEntityData(placed, source.getType(), source.saveWithFullMetadata());
        CompoundTag blockEntityTag = placed.getTag() == null ? null : placed.getTag().getCompound("BlockEntityTag");
        h.assertTrue(blockEntityTag != null && blockEntityTag.contains("id") && blockEntityTag.contains("note"),
                "the picked stack should carry the block entity's NBT with its id: " + placed.getTag());
        ItemStack renamed = placed.copy();
        placeNoteBlock(h, pos, placed);
        h.assertTrue(h.getBlockEntity(pos) instanceof NoteTestBlockEntity be && note.equals(be.note())
                        && name.equals(be.customName()),
                "the block entity should keep the note and name loaded from BlockEntityTag");

        // R115: the same stack renamed in an anvil (display.Name): nothing is applied from the item, so the block's
        // setPlacedBy applies the hover name itself and the new name wins, as in vanilla 1.20.1 and 1.21.
        BlockPos other = new BlockPos(0, 1, 0);
        Component newName = Component.literal("Renamed note");
        renamed.setHoverName(newName);
        placeNoteBlock(h, other, renamed);
        h.assertTrue(h.getBlockEntity(other) instanceof NoteTestBlockEntity be && note.equals(be.note())
                        && newName.equals(be.customName()),
                "the renamed stack's new name should win over the name in BlockEntityTag");
        h.succeed();
    }

    // R112: a block entity collecting CONTAINER and CUSTOM_NAME next to a kit component at its default drops a stack
    // with BlockEntityTag.Items (the kit's own CONTAINER view), display.Name and no seamkit:components; placing that
    // stack must still apply the components, so both survive drop -> place.
    @GameTest(template = "empty")
    public static void dropKeepsContainerAndCustomName(GameTestHelper h) {
        BlockPos pos = new BlockPos(1, 1, 1);
        ItemContainerContents contents = ItemContainerContents.fromItems(
                List.of(new ItemStack(Items.DIAMOND, 2), ItemStack.EMPTY, new ItemStack(Items.STONE, 16)));
        Component name = Component.literal("Seam note box");
        ItemStack placed = new ItemStack(SeamTestMod.NOTE_BLOCK_ITEM.get());
        Components.set(placed, DataComponents.CONTAINER, contents);
        Components.set(placed, DataComponents.CUSTOM_NAME, name);
        placeNoteBlock(h, pos, placed);
        h.assertTrue(h.getBlockEntity(pos) instanceof NoteTestBlockEntity be && contents.equals(be.contents())
                        && name.equals(be.customName()),
                "the block entity should take the item's contents and name: " + placed.getTag());

        ItemStack drop = breakAndTakeDrop(h, pos);
        CompoundTag tag = drop.getTag();
        h.assertTrue(tag != null && tag.getCompound("BlockEntityTag").getAllKeys().equals(Set.of("Items"))
                        && !tag.contains("seamkit:components"),
                "the drop should carry only BlockEntityTag.Items and no seamkit:components: " + tag);
        h.assertTrue(contents.equals(Components.get(drop, DataComponents.CONTAINER))
                        && name.equals(Components.get(drop, DataComponents.CUSTOM_NAME)),
                "the drop lost the contents or the name: " + tag);

        placeNoteBlock(h, pos, drop);
        h.assertTrue(h.getBlockEntity(pos) instanceof NoteTestBlockEntity be && contents.equals(be.contents())
                        && name.equals(be.customName()) && Note.EMPTY.equals(be.note()),
                "placing the drop should restore the contents and the name: " + tag);
        h.succeed();
    }

    // R101 / M1: with the game running, the loader's real registration path reports "too late" and changes nothing;
    // the test mod's own opt-in (made in time) registered the type, so a further opt-in is a silent no-op.
    @GameTest(template = "empty")
    public static void lateLootOptInIsRefused(GameTestHelper h) {
        ResourceLocation probe = SeamTestMod.id("late_loot_probe");
        LootItemFunctionType probeType =
                new LootItemFunctionType(CopyComponentsFunction.COPY_COMPONENTS_TYPE.getSerializer());
        h.assertTrue(!Services.PLATFORM.registerLootFunctionType(probe, probeType),
                "a late registration should report too late");
        h.assertTrue(!BuiltInRegistries.LOOT_FUNCTION_TYPE.containsKey(probe), "the late probe must not be registered");
        SeamLoot.enableCopyComponents();
        h.assertTrue(BuiltInRegistries.LOOT_FUNCTION_TYPE.containsKey(Ids.of("seamkit", "copy_components")),
                "seamkit:copy_components should be registered by the test mod's opt-in");
        h.succeed();
    }

    // R128: PayloadRecipients picks players by vanilla's rules. Mock players stand at known points (results are
    // filtered to them, because other tests share the level), and one is moved to the nether. trackingEntity is not
    // covered here: it asks the loader's network backend; trackingEntityFollowsForgeEvents covers it on Forge.
    @GameTest(template = "empty")
    public static void distributorResolvesRecipients(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        MinecraftServer server = level.getServer();
        ServerLevel nether = server.getLevel(Level.NETHER);
        h.assertTrue(nether != null, "the GameTest server should have a nether");
        Vec3 point = h.absoluteVec(new Vec3(0.5D, 1.0D, 0.5D));
        double x = point.x;
        double y = point.y;
        double z = point.z;
        List<MockPlayer> mocks = new ArrayList<>();
        try {
            ServerPlayer close = joinMockPlayer(level, "seam-mock-near", mocks);
            ServerPlayer far = joinMockPlayer(level, "seam-mock-far", mocks);
            ServerPlayer away = joinMockPlayer(level, "seam-mock-away", mocks);
            List<ServerPlayer> joined = List.of(close, far, away);
            h.assertTrue(close.serverLevel() == level && far.serverLevel() == level && away.serverLevel() == level,
                    "the mock players should join the test's level");
            placeMockPlayer(close, point.add(1.0D, 0.0D, 0.0D));
            placeMockPlayer(far, point.add(2.0D, 0.0D, 0.0D));
            // At the point's own coordinates, so any radius would include it if the level were ignored.
            // Entering the nether earns the mock a vanilla advancement (one INFO line), and on Forge it generates
            // nether region files around the origin of the throwaway GameTest world; both are harmless there.
            away.teleportTo(nether, x, y, z, 0.0F, 0.0F);
            h.assertTrue(away.serverLevel() == nether, "the third mock should be in the nether");

            h.assertTrue(mocksIn(PayloadRecipients.near(level, null, x, y, z, 1.5D), joined).equals(Set.of(close)),
                    "within 1.5 blocks: only the closer mock");
            h.assertTrue(mocksIn(PayloadRecipients.near(level, null, x, y, z, 2.0D), joined).equals(Set.of(close)),
                    "a mock exactly at the radius is left out");
            h.assertTrue(mocksIn(PayloadRecipients.near(level, null, x, y, z, 2.5D), joined)
                    .equals(Set.of(close, far)), "within 2.5 blocks: both overworld mocks, not the nether one");
            h.assertTrue(mocksIn(PayloadRecipients.near(level, close, x, y, z, 2.5D), joined).equals(Set.of(far)),
                    "the excluded mock is left out");
            // Offsets on z and y: the closer mock is 1.5 blocks along z from (x + 1, y, z + 1.5), and the farther one
            // is 2 blocks along y from (x + 2, y + 2, z).
            h.assertTrue(mocksIn(PayloadRecipients.near(level, null, x + 1.0D, y, z + 1.5D, 1.5D), joined).isEmpty(),
                    "a mock exactly at the radius along z is left out");
            h.assertTrue(mocksIn(PayloadRecipients.near(level, null, x + 1.0D, y, z + 1.5D, 1.6D), joined)
                    .equals(Set.of(close)), "within 1.6 blocks of a point offset on z: only the closer mock");
            h.assertTrue(mocksIn(PayloadRecipients.near(level, null, x + 2.0D, y + 2.0D, z, 2.0D), joined).isEmpty(),
                    "a mock exactly at the radius along y is left out");
            h.assertTrue(mocksIn(PayloadRecipients.near(level, null, x + 2.0D, y + 2.0D, z, 2.1D), joined)
                    .equals(Set.of(far)), "within 2.1 blocks of a point offset on y: only the farther mock");

            h.assertTrue(mocksIn(PayloadRecipients.inDimension(level), joined).equals(Set.of(close, far)),
                    "the overworld holds the two overworld mocks");
            h.assertTrue(mocksIn(PayloadRecipients.inDimension(nether), joined).equals(Set.of(away)),
                    "the nether holds the nether mock");
            // joinMockPlayer, like makeMockServerPlayerInLevel, goes through PlayerList#placeNewPlayer, so every mock
            // is on the player list, whatever its level.
            h.assertTrue(mocksIn(PayloadRecipients.all(server), joined).equals(Set.of(close, far, away)),
                    "the player list holds all three mocks");

            ChunkPos closeChunk = new ChunkPos(close.blockPosition());
            ChunkPos farChunk = new ChunkPos(far.blockPosition());
            h.assertTrue(mocksIn(PayloadRecipients.trackingChunk(level, closeChunk), joined).equals(Set.of(close, far)),
                    "both overworld mocks track the closer mock's chunk");
            // The chunk map clamps the view distance to 2..32; a chunk that many plus 2 chunks east of both mocks is
            // out of range for both.
            int reach = Mth.clamp(server.getPlayerList().getViewDistance(), 2, 32) + 2;
            ChunkPos outOfRange = new ChunkPos(Math.max(closeChunk.x, farChunk.x) + reach, closeChunk.z);
            h.assertTrue(mocksIn(PayloadRecipients.trackingChunk(level, outOfRange), joined).isEmpty(),
                    "no mock tracks a chunk " + reach + " chunks away (view distance "
                            + server.getPlayerList().getViewDistance() + ")");
        } catch (RuntimeException | Error e) {
            RuntimeException cleanup = removeMockPlayers(mocks);
            if (cleanup != null) {
                e.addSuppressed(cleanup);
            }
            throw e;
        }
        RuntimeException cleanup = removeMockPlayers(mocks);
        if (cleanup != null) {
            throw cleanup;
        }
        List<ServerPlayer> removed = mocks.stream().map(MockPlayer::player).toList();
        h.assertTrue(mocksIn(PayloadRecipients.all(server), removed).isEmpty()
                        && mocksIn(level.players(), removed).isEmpty() && mocksIn(nether.players(), removed).isEmpty(),
                "the mock players should be gone");
        h.succeed();
    }

    // R154: the test mod's two channels exist with the versions R121 gives. The hashed texts are written out here.
    @GameTest(template = "empty")
    public static void forgeChannelRegistered(GameTestHelper h) {
        if (Services.PLATFORM.loaderName().equals("fabric")) {
            // Task 11 enables this on Fabric.
            h.succeed();
            return;
        }
        Map<String, String> expected = Map.of(SeamTestMod.MOD_ID, TESTMOD_VERSION,
                SeamTestMod.OPTIONAL_NAMESPACE, TESTOPT_VERSION);
        h.assertTrue(Services.PLATFORM.debugNetworkVersions().equals(expected), "expected channels " + expected
                + ", found " + Services.PLATFORM.debugNetworkVersions());
        h.succeed();
    }

    // R154: a ping arriving on a network thread is answered with a pong; the MAIN handler runs on the server thread,
    // the NETWORK one on the thread that received it. R167: a MAIN ping whose connection closes before the server
    // thread runs its task runs no handler. R166: a MAIN handler gets the listener's player as it is when the handler
    // runs, here the new player of a respawn that happened after the ping arrived.
    @GameTest(template = "empty")
    public static void pingRoundTripsOnBothThreads(GameTestHelper h) {
        if (Services.PLATFORM.loaderName().equals("fabric")) {
            // Task 11 enables this on Fabric.
            h.succeed();
            return;
        }
        removeLeftoverMocks("seam-mock-ping", "seam-mock-closed", "seam-mock-respawn");
        List<String> nonces = List.of("net-1", "main-1", "closed-1", "respawn-1");
        nonces.forEach(SeamTestMod.PING_PLAYERS::remove);
        List<MockPlayer> mocks = new ArrayList<>();
        ServerPlayer player = joinMockPlayer(h.getLevel(), "seam-mock-ping", mocks);
        ServerPlayer closing = joinMockPlayer(h.getLevel(), "seam-mock-closed", mocks);
        ServerPlayer respawning = joinMockPlayer(h.getLevel(), "seam-mock-respawn", mocks);
        EmbeddedChannel channel = mocks.get(0).channel();
        mocks.forEach(mock -> drain(mock.channel()));
        // Both run on the server thread, in this tick, so each MAIN ping is decoded here and its handler queued
        // behind the tasks already there. The closed mock's channel closes before its task can run. The respawned
        // mock respawns the way a death respawn does: the listener gets the new player that PlayerList#respawn returns.
        closing.connection.handleCustomPayload(serverbound(PING_INDEX, "closed-1", false));
        mocks.stream().filter(mock -> mock.player() == closing).findFirst().orElseThrow().channel().close();
        ServerGamePacketListenerImpl listener = respawning.connection;
        listener.handleCustomPayload(serverbound(PING_INDEX, "respawn-1", false));
        listener.player = h.getLevel().getServer().getPlayerList().respawn(respawning, false);
        // ping_net first: its pong is written on the sending thread before the ping is even received, so the two
        // threads never write to the in-memory channel at the same time. The thread is created on the server
        // thread and so joins its thread group, which Forge takes as the server side, as for netty's own threads.
        Thread network = new Thread(() -> {
            player.connection.handleCustomPayload(serverbound(PING_NET_INDEX, "net-1", false));
            player.connection.handleCustomPayload(serverbound(PING_INDEX, "main-1", false));
        }, "seamkit-test-network");
        network.start();
        List<String> expected = List.of(hex(pong("net-1", false)), hex(pong("main-1", true)));
        List<Object> received = new ArrayList<>();
        h.succeedWhen(() -> {
            h.assertTrue(!network.isAlive(), "the sending thread should finish");
            received.addAll(drain(channel));
            List<String> pongs = payloads(received, TESTMOD_CHANNEL).stream().map(SeamGameTests::hex).toList();
            h.assertTrue(pongs.equals(expected), "expected pongs " + expected + ", received " + pongs);
            Player seen = SeamTestMod.PING_PLAYERS.get("respawn-1");
            h.assertTrue(seen != null, "the respawned mock's ping should be handled");
            h.assertTrue(seen == listener.player && seen != respawning,
                    "the respawned mock's handler should get the listener's new player, not the one it replaced");
            // The server thread runs its tasks in the order they were queued, so the closed mock's task, queued
            // before the respawned mock's, has run by now.
            h.assertTrue(!SeamTestMod.PING_PLAYERS.containsKey("closed-1"),
                    "no handler should run for a ping whose connection closed before its task ran");
            nonces.forEach(SeamTestMod.PING_PLAYERS::remove);
            finishMocks(mocks);
        });
    }

    // R145 / R154: a payload goes only to peers whose channel version equals the server's.
    @GameTest(template = "empty")
    public static void sendSkipsPeersWithoutMatchingChannel(GameTestHelper h) {
        if (Services.PLATFORM.loaderName().equals("fabric")) {
            // Task 11 enables this on Fabric.
            h.succeed();
            return;
        }
        List<MockPlayer> mocks = new ArrayList<>();
        try {
            ServerPlayer matching = joinMockPlayer(h.getLevel(), "seam-mock-match", mocks);
            ServerPlayer wrongVersion = joinMockPlayer(h.getLevel(), "seam-mock-wrong", mocks);
            ServerPlayer noOptional = joinMockPlayer(h.getLevel(), "seam-mock-noopt", mocks);
            LoaderTestHooks hooks = SeamTestMod.LOADER_HOOKS.get();
            hooks.setRemoteVersions(mocks.get(1).connection(),
                    Map.of(SeamTestMod.MOD_ID, OTHER_VERSION, SeamTestMod.OPTIONAL_NAMESPACE, TESTOPT_VERSION));
            hooks.setRemoteVersions(mocks.get(2).connection(), Map.of(SeamTestMod.MOD_ID, TESTMOD_VERSION));
            mocks.forEach(mock -> drain(mock.channel()));
            for (ServerPlayer player : List.of(matching, wrongVersion, noOptional)) {
                PacketDistributor.sendToPlayer(player, new Pong("skip", true));
                PacketDistributor.sendToPlayer(player, new Hint(7));
            }
            String pong = hex(pong("skip", true));
            String hint = hex(new byte[] {HINT_INDEX, 7});
            assertPayloads(h, mocks.get(0), List.of(pong), List.of(hint));
            assertPayloads(h, mocks.get(1), List.of(), List.of(hint));
            // The third mock has the test mod's channel at the right version, so only the optional hint is skipped.
            assertPayloads(h, mocks.get(2), List.of(pong), List.of());
        } finally {
            finishMocks(mocks);
        }
        h.succeed();
    }

    // R144 / R154: the join check disconnects with the kit's text; a missing all-optional namespace is allowed.
    @GameTest(template = "empty")
    public static void joinCheckDisconnectsWithClearMessage(GameTestHelper h) {
        if (Services.PLATFORM.loaderName().equals("fabric")) {
            // Task 11 enables this on Fabric.
            h.succeed();
            return;
        }
        List<MockPlayer> mocks = new ArrayList<>();
        try {
            ServerPlayer wrong = joinMockPlayer(h.getLevel(), "seam-mock-joinwrong", mocks,
                    Map.of(SeamTestMod.MOD_ID, OTHER_VERSION, SeamTestMod.OPTIONAL_NAMESPACE, TESTOPT_VERSION));
            ServerPlayer missing = joinMockPlayer(h.getLevel(), "seam-mock-joinmissing", mocks,
                    Map.of(SeamTestMod.OPTIONAL_NAMESPACE, TESTOPT_VERSION));
            ServerPlayer optionalMissing = joinMockPlayer(h.getLevel(), "seam-mock-joinopt", mocks,
                    Map.of(SeamTestMod.MOD_ID, TESTMOD_VERSION));
            String wrongText = "Seam Kit channel 'seamkit_testmod' version mismatch: server " + TESTMOD_VERSION
                    + ", client " + OTHER_VERSION + ". Install matching mod versions.";
            String missingText = "Seam Kit channel 'seamkit_testmod' version mismatch: server " + TESTMOD_VERSION
                    + ", client missing. Install matching mod versions.";
            h.assertTrue(disconnects(drain(mocks.get(0).channel())).equals(List.of(wrongText)),
                    "a wrong version should be disconnected with: " + wrongText);
            h.assertTrue(disconnects(drain(mocks.get(1).channel())).equals(List.of(missingText)),
                    "a missing channel should be disconnected with: " + missingText);
            h.assertTrue(disconnects(drain(mocks.get(2).channel())).isEmpty(),
                    "a missing all-optional channel should not be disconnected");
            PlayerList players = h.getLevel().getServer().getPlayerList();
            h.assertTrue(players.getPlayer(wrong.getUUID()) == null && players.getPlayer(missing.getUUID()) == null,
                    "the disconnected mocks should have left");
            h.assertTrue(players.getPlayer(optionalMissing.getUUID()) == optionalMissing,
                    "the mock without the optional channel should stay");
        } finally {
            finishMocks(mocks);
        }
        h.succeed();
    }

    // R146 / R154: the clientbound limit counts the index byte; one byte over fails before anything is sent.
    @GameTest(template = "empty")
    public static void oversizedPayloadFailsBeforeSending(GameTestHelper h) {
        if (Services.PLATFORM.loaderName().equals("fabric")) {
            // Task 11 enables this on Fabric.
            h.succeed();
            return;
        }
        List<MockPlayer> mocks = new ArrayList<>();
        try {
            ServerPlayer player = joinMockPlayer(h.getLevel(), "seam-mock-blob", mocks);
            EmbeddedChannel channel = mocks.get(0).channel();
            drain(channel);
            // Index byte + var-int length (3 bytes for this length) + the bytes = 1048576.
            int fitting = 1048576 - 1 - 3;
            h.assertTrue(FriendlyByteBuf.getVarIntSize(fitting) == 3, "the length should take 3 bytes");
            PacketDistributor.sendToPlayer(player, new Blob(new byte[fitting]));
            List<byte[]> sent = payloads(drain(channel), TESTMOD_CHANNEL);
            h.assertTrue(sent.size() == 1 && sent.get(0).length == 1048576 && sent.get(0)[0] == BLOB_INDEX,
                    "a blob of exactly 1048576 bytes with its index should be sent");
            IllegalArgumentException thrown = null;
            try {
                PacketDistributor.sendToPlayer(player, new Blob(new byte[fitting + 1]));
            } catch (IllegalArgumentException e) {
                thrown = e;
            }
            h.assertTrue(thrown != null, "one byte more should throw IllegalArgumentException");
            String message = String.valueOf(thrown.getMessage());
            h.assertTrue(message.contains("seamkit_testmod:blob") && message.contains("1048576"),
                    "the error should name the payload and the limit: " + message);
            h.assertTrue(payloads(drain(channel), TESTMOD_CHANNEL).isEmpty(), "nothing should be sent for it");
        } finally {
            finishMocks(mocks);
        }
        h.succeed();
    }

    // R147 / R154: an unknown index, or bytes left over after a ping, disconnect with the kit's text; no pong.
    @GameTest(template = "empty")
    public static void unreadablePayloadDisconnects(GameTestHelper h) {
        if (Services.PLATFORM.loaderName().equals("fabric")) {
            // Task 11 enables this on Fabric.
            h.succeed();
            return;
        }
        removeLeftoverMocks("seam-mock-unknown", "seam-mock-trailing");
        List<MockPlayer> mocks = new ArrayList<>();
        ServerPlayer unknown = joinMockPlayer(h.getLevel(), "seam-mock-unknown", mocks);
        ServerPlayer trailing = joinMockPlayer(h.getLevel(), "seam-mock-trailing", mocks);
        mocks.forEach(mock -> drain(mock.channel()));
        FriendlyByteBuf unknownIndex = new FriendlyByteBuf(Unpooled.buffer());
        unknownIndex.writeByte(200);
        unknown.connection.handleCustomPayload(new ServerboundCustomPayloadPacket(TESTMOD_CHANNEL, unknownIndex));
        trailing.connection.handleCustomPayload(serverbound(PING_INDEX, "late", true));
        List<List<Object>> received = List.of(new ArrayList<>(), new ArrayList<>());
        // Waits a few ticks, so a pong queued for the main thread would have been sent.
        h.runAfterDelay(5, () -> {
            try {
                for (int i = 0; i < 2; i++) {
                    received.get(i).addAll(drain(mocks.get(i).channel()));
                    List<String> reasons = disconnects(received.get(i));
                    h.assertTrue(reasons.size() == 1 && reasons.get(0).startsWith("Seam Kit could not read payload"),
                            "mock " + i + " should be disconnected as unreadable, got " + reasons);
                    h.assertTrue(payloads(received.get(i), TESTMOD_CHANNEL).isEmpty(), "mock " + i + " got a pong");
                }
            } finally {
                finishMocks(mocks);
            }
            h.succeed();
        });
    }

    // R150 / R154 / R164: the backend's tracking set follows Forge's start and stop tracking events, both when the
    // entity is removed and when the player logs out.
    @GameTest(template = "empty")
    public static void trackingEntityFollowsForgeEvents(GameTestHelper h) {
        if (Services.PLATFORM.loaderName().equals("fabric")) {
            // Task 11 enables this on Fabric.
            h.succeed();
            return;
        }
        removeLeftoverMocks("seam-mock-tracker");
        List<MockPlayer> mocks = new ArrayList<>();
        ServerPlayer player = joinMockPlayer(h.getLevel(), "seam-mock-tracker", mocks);
        placeMockPlayer(player, h.absoluteVec(new Vec3(0.5D, 1.0D, 0.5D)));
        Pig pig = h.spawn(EntityType.PIG, new Vec3(1.5D, 1.0D, 1.5D));
        Pig kept = h.spawn(EntityType.PIG, new Vec3(2.5D, 1.0D, 1.5D));
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(Services.PLATFORM.network().playersTracking(pig).contains(player)
                        && Services.PLATFORM.network().playersTracking(kept).contains(player),
                        "the mock should track both pigs"))
                .thenExecute(pig::discard)
                .thenWaitUntil(() -> h.assertTrue(Services.PLATFORM.network().playersTracking(pig).isEmpty(),
                        "nobody should track the discarded pig"))
                // The mock logs out, the way a real disconnect does.
                .thenExecute(() -> finishMocks(mocks))
                .thenWaitUntil(() -> h.assertTrue(!Services.PLATFORM.network().playersTracking(kept).contains(player),
                        "the logged-out mock should no longer track the other pig"))
                .thenExecute(kept::discard)
                .thenSucceed();
    }

    /** Places the note block the way a player does, so {@code setPlacedBy} runs with the stack. */
    private static void placeNoteBlock(GameTestHelper h, BlockPos pos, ItemStack stack) {
        BlockPos abs = h.absolutePos(pos);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(abs), Direction.UP, abs, false);
        BlockPlaceContext context = new BlockPlaceContext(h.makeMockPlayer(), InteractionHand.MAIN_HAND, stack, hit);
        ((BlockItem) stack.getItem()).place(context);
        h.assertBlockPresent(SeamTestMod.NOTE_BLOCK.get(), pos);
    }

    /**
     * Breaks the block with drops (its loot table runs with the block entity) and returns the one dropped stack,
     * removing its item entity. {@code GameTestHelper#destroyBlock} cannot be used: on 1.20.1 it drops nothing.
     */
    private static ItemStack breakAndTakeDrop(GameTestHelper h, BlockPos pos) {
        h.getLevel().destroyBlock(h.absolutePos(pos), true);
        List<ItemEntity> drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(pos))
                .inflate(1.0D));
        h.assertTrue(drops.size() == 1, "expected one dropped item, found " + drops.size());
        ItemStack drop = drops.get(0).getItem().copy();
        drops.forEach(ItemEntity::discard);
        h.assertTrue(drop.is(SeamTestMod.NOTE_BLOCK_ITEM.get()), "unexpected drop " + drop);
        return drop;
    }

    /** The test mod's channel. */
    private static final ResourceLocation TESTMOD_CHANNEL = Ids.of(SeamTestMod.MOD_ID, "seamkit");
    /** The payloads' indexes on it: their positions sorted by id (blob, ping, ping_net, pong). */
    private static final byte BLOB_INDEX = 0;
    private static final byte PING_INDEX = 1;
    private static final byte PING_NET_INDEX = 2;
    private static final byte PONG_INDEX = 3;
    /** {@code hint}'s index on the optional namespace's channel, where it is alone. */
    private static final byte HINT_INDEX = 0;
    /** The test mod's channel version: its protocol version, then the R121 hash written out here. */
    private static final String TESTMOD_VERSION = "1-" + sha256Start("seamkit-net:1\n"
            + "seamkit_testmod:blob|C|false\n"
            + "seamkit_testmod:ping|S|false\n"
            + "seamkit_testmod:ping_net|S|false\n"
            + "seamkit_testmod:pong|C|false");
    /** The optional namespace's channel version. */
    private static final String TESTOPT_VERSION = "1-" + sha256Start("seamkit-net:1\n"
            + "seamkit_testopt:hint|C|true");
    /** A version no channel has. */
    private static final String OTHER_VERSION = "1-00000000";

    /** The first 8 lowercase hex digits of the SHA-256 of a UTF-8 text. */
    private static String sha256Start(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A serverbound packet on the test mod's channel: the index, the nonce, and optionally one extra byte. */
    private static ServerboundCustomPayloadPacket serverbound(byte index, String nonce, boolean extraByte) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeByte(index);
        buf.writeUtf(nonce);
        if (extraByte) {
            buf.writeByte(0);
        }
        return new ServerboundCustomPayloadPacket(TESTMOD_CHANNEL, buf);
    }

    /** The bytes of a pong on the test mod's channel. */
    private static byte[] pong(String nonce, boolean handledOnMainThread) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeByte(PONG_INDEX);
        buf.writeUtf(nonce);
        buf.writeBoolean(handledOnMainThread);
        byte[] bytes = new byte[buf.readableBytes()];
        buf.readBytes(bytes);
        return bytes;
    }

    private static String hex(byte[] bytes) {
        return HexFormat.of().formatHex(bytes);
    }

    /** Takes every packet the server has sent to a mock so far. */
    private static List<Object> drain(EmbeddedChannel channel) {
        List<Object> packets = new ArrayList<>();
        for (Object packet = channel.readOutbound(); packet != null; packet = channel.readOutbound()) {
            packets.add(packet);
        }
        return packets;
    }

    /** The data of every custom payload packet on a channel, in order. */
    private static List<byte[]> payloads(List<Object> packets, ResourceLocation channel) {
        List<byte[]> found = new ArrayList<>();
        for (Object packet : packets) {
            if (packet instanceof ClientboundCustomPayloadPacket custom && custom.getIdentifier().equals(channel)) {
                FriendlyByteBuf data = custom.getData();
                byte[] bytes = new byte[data.readableBytes()];
                data.readBytes(bytes);
                found.add(bytes);
            }
        }
        return found;
    }

    /** The text of every disconnect packet, in order. */
    private static List<String> disconnects(List<Object> packets) {
        return packets.stream().filter(ClientboundDisconnectPacket.class::isInstance)
                .map(packet -> ((ClientboundDisconnectPacket) packet).getReason().getString()).toList();
    }

    /** Checks what a mock received on the two test channels since it was last drained, as hex. */
    private static void assertPayloads(GameTestHelper h, MockPlayer mock, List<String> testmod, List<String> testopt) {
        List<Object> packets = drain(mock.channel());
        List<String> onTestmod = payloads(packets, TESTMOD_CHANNEL).stream().map(SeamGameTests::hex).toList();
        List<String> onTestopt = payloads(packets, Ids.of(SeamTestMod.OPTIONAL_NAMESPACE, "seamkit")).stream()
                .map(SeamGameTests::hex).toList();
        String name = mock.player().getScoreboardName();
        h.assertTrue(onTestmod.equals(testmod), name + " expected " + testmod + " on the test mod channel, got "
                + onTestmod);
        h.assertTrue(onTestopt.equals(testopt), name + " expected " + testopt + " on the optional channel, got "
                + onTestopt);
    }

    /** Removes the mocks, throwing the first failure. */
    private static void finishMocks(List<MockPlayer> mocks) {
        RuntimeException cleanup = removeMockPlayers(mocks);
        if (cleanup != null) {
            throw cleanup;
        }
    }

    /** A mock player, its connection, and the in-memory channel the connection is attached to. */
    private record MockPlayer(ServerPlayer player, Connection connection, EmbeddedChannel channel) {}

    /**
     * Every mock not yet removed, by name. A test that timed out never reached its own cleanup and leaves its here,
     * until {@link #removeMocksAfterBatch} removes them.
     */
    private static final Map<String, MockPlayer> JOINED_MOCKS = new ConcurrentHashMap<>();

    /**
     * Removes the mocks with these names that an earlier run of the calling test left behind: it timed out before
     * its own cleanup, and {@link #removeMocksAfterBatch} has not run since (a test started on its own with
     * {@code /test run} runs outside any batch). Only the calling test's own names are given: the tests of a batch
     * run at the same time, so another test's mocks may still be in use.
     */
    private static void removeLeftoverMocks(String... names) {
        List<MockPlayer> leftover = new ArrayList<>();
        for (String name : names) {
            MockPlayer mock = JOINED_MOCKS.remove(name);
            if (mock != null) {
                leftover.add(mock);
            }
        }
        finishMocks(leftover);
    }

    /**
     * Removes every mock still in {@link #JOINED_MOCKS} once all tests of the batch have finished, so a test that
     * timed out leaves no player behind. Every test here is in the default batch. Forge's and Fabric API's GameTest
     * registration both hand every declared method of this class to vanilla's {@code GameTestRegistry}, which keys
     * {@code @AfterBatch} methods by the bare batch name. That key is shared by every GameTest holder, so another
     * holder with an {@code @AfterBatch} method for the default batch makes test registration throw, which only test
     * runs do. A test started with {@code /test run} runs outside any batch, so this method does not run after it and
     * {@link #removeLeftoverMocks} is still needed. A cleanup failure is logged at ERROR, not thrown, so the run still
     * reports the test results.
     *
     * @param level the level the batch ran in
     */
    @AfterBatch(batch = GameTestBatch.DEFAULT_BATCH_NAME)
    public static void removeMocksAfterBatch(ServerLevel level) {
        RuntimeException failure = removeMockPlayers(List.copyOf(JOINED_MOCKS.values()));
        if (failure != null) {
            LOGGER.error("Removing the leftover mock players after the batch failed", failure);
        }
    }

    /**
     * Joins a mock player to the server and the overworld (where GameTests run). It is added to {@code mocks} before
     * it joins, so a failure part-way through still gets it cleaned up by {@link #removeMockPlayers}.
     *
     * <p>This does what {@code GameTestHelper#makeMockServerPlayerInLevel} does on 1.20.1, which cannot be used here:
     * it hands {@code PlayerList#placeNewPlayer} a connection with no netty channel, and Forge 47's patched
     * {@code placeNewPlayer} reads that channel ({@code NetworkHooks.sendMCRegistryPackets}) and throws a
     * {@code NullPointerException}. Here the connection is the handler of an {@link EmbeddedChannel}, which gives it a
     * channel on both loaders; packets sent to the mock stay in that in-memory channel until a test reads them.
     *
     * <p>On Forge the kit checks channel versions when a player joins, so the mock's connection first gets the
     * server's own versions (R153).
     */
    private static ServerPlayer joinMockPlayer(ServerLevel level, String name, List<MockPlayer> mocks) {
        return joinMockPlayer(level, name, mocks,
                Services.PLATFORM.loaderName().equals("fabric") ? null : Services.PLATFORM.debugNetworkVersions());
    }

    /**
     * Joins a mock player whose connection reports the given remote channel versions (Forge only; null sets none).
     */
    private static ServerPlayer joinMockPlayer(ServerLevel level, String name, List<MockPlayer> mocks,
            @Nullable Map<String, String> remoteVersions) {
        MinecraftServer server = level.getServer();
        ServerPlayer player = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), name));
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        // Registering the handler activates the channel, which hands the connection its channel.
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        MockPlayer mock = new MockPlayer(player, connection, channel);
        mocks.add(mock);
        JOINED_MOCKS.put(name, mock);
        if (remoteVersions != null) {
            SeamTestMod.LOADER_HOOKS.get().setRemoteVersions(connection, remoteVersions);
        }
        server.getPlayerList().placeNewPlayer(connection, player);
        return player;
    }

    /**
     * Disconnects every mock still on the player list the way a real disconnect does
     * ({@code ServerGamePacketListenerImpl#onDisconnect}: the loaders' logged-out events, then removal from the player
     * list and the level), then closes each mock's channel. The disconnect goes through the connection's listener, so
     * it acts on the listener's current player: after a respawn that is the new player, not the one the mock joined
     * with. A failure on one mock does not stop the others.
     *
     * @return the first failure, with any later ones suppressed in it, or null
     */
    @Nullable
    private static RuntimeException removeMockPlayers(List<MockPlayer> mocks) {
        RuntimeException failure = null;
        for (MockPlayer mock : mocks) {
            JOINED_MOCKS.remove(mock.player().getScoreboardName(), mock);
            try {
                // No listener means the mock never got as far as joining.
                if (mock.connection().getPacketListener() instanceof ServerGamePacketListenerImpl listener
                        && listener.player.server.getPlayerList().getPlayer(listener.player.getUUID()) != null) {
                    listener.onDisconnect(Component.literal("Seam Kit test mock removed"));
                }
            } catch (RuntimeException e) {
                failure = addFailure(failure, e);
            }
            try {
                mock.channel().finishAndReleaseAll();
            } catch (RuntimeException e) {
                failure = addFailure(failure, e);
            }
        }
        return failure;
    }

    private static RuntimeException addFailure(@Nullable RuntimeException first, RuntimeException next) {
        if (first == null) {
            return next;
        }
        first.addSuppressed(next);
        return first;
    }

    /** Moves a mock player and updates its chunk tracking at once, as a real player's move packet would. */
    private static void placeMockPlayer(ServerPlayer player, Vec3 pos) {
        player.moveTo(pos.x, pos.y, pos.z);
        player.serverLevel().getChunkSource().move(player);
    }

    /** The mock players among a list of recipients, failing on duplicates. */
    private static Set<ServerPlayer> mocksIn(List<ServerPlayer> players, List<ServerPlayer> mocks) {
        List<ServerPlayer> found = players.stream().filter(mocks::contains).toList();
        Set<ServerPlayer> unique = Set.copyOf(found);
        if (unique.size() != found.size()) {
            throw new IllegalStateException("a player appears twice in " + players);
        }
        return unique;
    }

    private static ItemEnchantments enchantments(Enchantment enchantment, int level) {
        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        mutable.set(BuiltInRegistries.ENCHANTMENT.wrapAsHolder(enchantment), level);
        return mutable.toImmutable();
    }
}
