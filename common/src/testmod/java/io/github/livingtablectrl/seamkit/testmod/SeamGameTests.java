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
import io.github.livingtablectrl.seamkit.network.PayloadRecipients;
import io.github.livingtablectrl.seamkit.platform.Services;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.animal.Pig;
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
    // covered here: it asks the loader's network backend, which Tasks 10 and 11 add, together with its test.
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

    /** A mock player and the in-memory channel its connection is attached to. */
    private record MockPlayer(ServerPlayer player, EmbeddedChannel channel) {}

    /**
     * Joins a mock player to the server and the overworld (where GameTests run). It is added to {@code mocks} before
     * it joins, so a failure part-way through still gets it cleaned up by {@link #removeMockPlayers}.
     *
     * <p>This does what {@code GameTestHelper#makeMockServerPlayerInLevel} does on 1.20.1, which cannot be used here:
     * it hands {@code PlayerList#placeNewPlayer} a connection with no netty channel, and Forge 47's patched
     * {@code placeNewPlayer} reads that channel ({@code NetworkHooks.sendMCRegistryPackets}) and throws a
     * {@code NullPointerException}. Here the connection is the handler of an {@link EmbeddedChannel}, which gives it a
     * channel on both loaders; packets sent to the mock stay in that in-memory channel, unread.
     */
    private static ServerPlayer joinMockPlayer(ServerLevel level, String name, List<MockPlayer> mocks) {
        MinecraftServer server = level.getServer();
        ServerPlayer player = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), name));
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        // Registering the handler activates the channel, which hands the connection its channel.
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        mocks.add(new MockPlayer(player, channel));
        server.getPlayerList().placeNewPlayer(connection, player);
        return player;
    }

    /**
     * Disconnects every mock still on the player list the way a real disconnect does
     * ({@code ServerGamePacketListenerImpl#onDisconnect}: the loaders' logged-out events, then removal from the player
     * list and the level), then closes each mock's channel. A failure on one mock does not stop the others.
     *
     * @return the first failure, with any later ones suppressed in it, or null
     */
    @Nullable
    private static RuntimeException removeMockPlayers(List<MockPlayer> mocks) {
        RuntimeException failure = null;
        for (MockPlayer mock : mocks) {
            ServerPlayer player = mock.player();
            try {
                if (player.server.getPlayerList().getPlayer(player.getUUID()) != null) {
                    player.connection.onDisconnect(Component.literal("Seam Kit test mock removed"));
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
