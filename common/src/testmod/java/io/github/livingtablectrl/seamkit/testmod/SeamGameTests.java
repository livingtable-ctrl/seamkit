package io.github.livingtablectrl.seamkit.testmod;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.SeamCodecs;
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
import io.github.livingtablectrl.seamkit.network.PayloadLimits;
import io.github.livingtablectrl.seamkit.network.PayloadRecipients;
import io.github.livingtablectrl.seamkit.platform.Services;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestBatch;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.network.protocol.login.ClientboundGameProfilePacket;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import net.minecraft.network.protocol.login.ServerboundCustomQueryPacket;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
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
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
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
    /**
     * R317, R318: where every player the GameTests create joins, high in the air. Without it a player joins at the
     * world spawn plus vanilla's random spawn radius ({@code ServerPlayer}'s constructor), which can be inside
     * another test's area and block a block placement there.
     *
     * <p>The GameTest grid starts at (0, -60, 0) and grows towards +x and +z ({@code GameTestServer#startTests},
     * {@code GameTestBatchRunner}), on both loaders, and the framework clears at most 3 blocks around each test's
     * structure. The worlds differ: on Forge the GameTest server uses the normal dedicated-server world (noise
     * terrain from a random seed), so the tests run in cleared rooms underground near y -60 to -38; on Fabric the
     * world is flat, with the floor at y -60. Mob spawning is off on both (Fabric's GameTest world has it off; the
     * Forge test mod turns it off when a GameTest server starts, R320). At y 200 this point is above Fabric's flat
     * floor and more than 128 blocks from every test room, the farthest a monster spawns from a player. On Forge the
     * terrain can reach y 200 on some seeds; a player parked inside a block there does no harm, because mock players
     * are never ticked.
     *
     * <p>Chunk (-2, -2) holds it. Both worlds have their spawn at chunk (0, 0) (level.dat: Forge (0, 60, 0), Fabric
     * (0, 0, 0)), and vanilla keeps the chunks within 11 of the spawn chunk loaded ({@code TicketType.START}), so it
     * is always loaded. Mock players are not ticked (their connections are not on the server's connection list), so
     * they do not fall. Tests that need a player somewhere move it there themselves ({@link #placeMockPlayer},
     * {@code teleportTo}).
     */
    private static final Vec3 PARKING = new Vec3(-16.5D, 200.0D, -16.5D);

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
    // covered here: it asks the loader's network backend; trackingEntityFollowsTracking covers it.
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
            // Fabric has no channels per namespace; fabricReceiversRegistered is its equivalent.
            h.succeed();
            return;
        }
        Map<String, String> expected = Map.of(SeamTestMod.MOD_ID, TESTMOD_VERSION,
                SeamTestMod.OPTIONAL_NAMESPACE, TESTOPT_VERSION);
        h.assertTrue(Services.PLATFORM.debugNetworkVersions().equals(expected), "expected channels " + expected
                + ", found " + Services.PLATFORM.debugNetworkVersions());
        h.succeed();
    }

    // R190: on Fabric the backend registered both namespaces with the versions R121 gives, and a server play receiver
    // for each payload that can travel to the server, and none for those that only travel to the client.
    @GameTest(template = "empty")
    public static void fabricReceiversRegistered(GameTestHelper h) {
        if (Services.PLATFORM.loaderName().equals("forge")) {
            // Forge registers one channel per namespace instead; forgeChannelRegistered covers it.
            h.succeed();
            return;
        }
        Map<String, String> expected = Map.of(SeamTestMod.MOD_ID, TESTMOD_VERSION,
                SeamTestMod.OPTIONAL_NAMESPACE, TESTOPT_VERSION);
        h.assertTrue(Services.PLATFORM.debugNetworkVersions().equals(expected), "expected namespaces " + expected
                + ", found " + Services.PLATFORM.debugNetworkVersions());
        Set<ResourceLocation> receivers = SeamTestMod.LOADER_HOOKS.get().serverPlayReceivers();
        for (String path : List.of("ping", "ping_net")) {
            h.assertTrue(receivers.contains(Ids.of(SeamTestMod.MOD_ID, path)),
                    "a server receiver for seamkit_testmod:" + path + " should exist, found " + receivers);
        }
        for (ResourceLocation clientOnly : List.of(Ids.of(SeamTestMod.MOD_ID, "pong"), Ids.of(SeamTestMod.MOD_ID,
                "blob"), Ids.of(SeamTestMod.OPTIONAL_NAMESPACE, "hint"))) {
            h.assertTrue(!receivers.contains(clientOnly), "no server receiver for " + clientOnly + " should exist");
        }
        h.succeed();
    }

    // R154: a ping arriving on a network thread is answered with a pong; the MAIN handler runs on the server thread,
    // the NETWORK one on the thread that received it. R167: a MAIN ping whose connection closes before the server
    // thread runs its task runs no handler. R166: a MAIN handler gets the listener's player as it is when the handler
    // runs, here the new player of a respawn that happened after the ping arrived.
    @GameTest(template = "empty")
    public static void pingRoundTripsOnBothThreads(GameTestHelper h) {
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
        closing.connection.handleCustomPayload(serverbound(Ping.TYPE.id(), PING_INDEX, "closed-1", false));
        mocks.stream().filter(mock -> mock.player() == closing).findFirst().orElseThrow().channel().close();
        ServerGamePacketListenerImpl listener = respawning.connection;
        listener.handleCustomPayload(serverbound(Ping.TYPE.id(), PING_INDEX, "respawn-1", false));
        listener.player = h.getLevel().getServer().getPlayerList().respawn(respawning, false);
        // The respawn put the new player at the world spawn plus the random spawn radius; it goes back to the parking
        // position at once, in this same server-thread call, so no other test can meet it there (R317).
        placeMockPlayer(listener.player, PARKING);
        // The gate's join-line check cannot see a respawn, so the position is checked here.
        h.assertTrue(listener.player.position().equals(PARKING),
                "the respawned mock should be parked at " + PARKING + ", is at " + listener.player.position());
        // ping_net first: its pong is written on the sending thread before the ping is even received, so the two
        // threads never write to the in-memory channel at the same time. The thread is created on the server
        // thread and so joins its thread group, which Forge takes as the server side, as for netty's own threads.
        Thread network = new Thread(() -> {
            player.connection.handleCustomPayload(serverbound(PingNet.TYPE.id(), PING_NET_INDEX, "net-1", false));
            player.connection.handleCustomPayload(serverbound(Ping.TYPE.id(), PING_INDEX, "main-1", false));
        }, "seamkit-test-network");
        network.start();
        List<String> expected = List.of(hex(pong("net-1", false)), hex(pong("main-1", true)));
        List<Object> received = new ArrayList<>();
        h.succeedWhen(() -> {
            h.assertTrue(!network.isAlive(), "the sending thread should finish");
            received.addAll(drain(channel));
            List<String> pongs = payloads(received, channelOf(Pong.TYPE.id())).stream().map(SeamGameTests::hex)
                    .toList();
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

    // R145 / R154 / R183: a payload goes only to peers that have its namespace at the server's version.
    @GameTest(template = "empty")
    public static void sendSkipsPeersWithoutMatchingChannel(GameTestHelper h) {
        List<MockPlayer> mocks = new ArrayList<>();
        try {
            Map<String, String> wrong =
                    Map.of(SeamTestMod.MOD_ID, OTHER_VERSION, SeamTestMod.OPTIONAL_NAMESPACE, TESTOPT_VERSION);
            Map<String, String> withoutOptional = Map.of(SeamTestMod.MOD_ID, TESTMOD_VERSION);
            // Forge checks versions at join and would disconnect the wrong version there, so its mock joins with the
            // server's versions and the kit is given the wrong one after. Fabric checks versions at login, which
            // mocks skip, so its mock joins with the wrong version and registers only the channels that leaves it.
            boolean forge = Services.PLATFORM.loaderName().equals("forge");
            ServerPlayer matching = joinMockPlayer(h.getLevel(), "seam-mock-match", mocks);
            ServerPlayer wrongVersion = joinMockPlayer(h.getLevel(), "seam-mock-wrong", mocks,
                    forge ? Services.PLATFORM.debugNetworkVersions() : wrong);
            ServerPlayer noOptional = joinMockPlayer(h.getLevel(), "seam-mock-noopt", mocks, withoutOptional);
            LoaderTestHooks hooks = SeamTestMod.LOADER_HOOKS.get();
            hooks.setRemoteVersions(mocks.get(1).connection(), wrong);
            mocks.forEach(mock -> drain(mock.channel()));
            for (ServerPlayer player : List.of(matching, wrongVersion, noOptional)) {
                PacketDistributor.sendToPlayer(player, new Pong("skip", true));
                PacketDistributor.sendToPlayer(player, new Hint(7));
            }
            String pong = hex(pong("skip", true));
            String hint = hex(framed(HINT_INDEX, new byte[] {7}));
            assertPayloads(h, mocks.get(0), List.of(pong), List.of(hint));
            assertPayloads(h, mocks.get(1), List.of(), List.of(hint));
            // The third mock has the test mod's channel at the right version, so only the optional hint is skipped.
            assertPayloads(h, mocks.get(2), List.of(pong), List.of());
        } finally {
            finishMocks(mocks);
        }
        h.succeed();
    }

    // R144 / R154 / R180: the version check disconnects with the kit's text; a missing all-optional namespace is
    // allowed. Forge checks when the player joins; Fabric checks in the login phase, driven here through the real
    // login listener. R273: each refusal is also logged by the server, once, with the same text.
    @GameTest(template = "empty")
    public static void joinCheckDisconnectsWithClearMessage(GameTestHelper h) {
        if (Services.PLATFORM.loaderName().equals("fabric")) {
            // Succeeds once login C, which waits for room on the player list, has passed.
            loginCheckOnFabric(h);
            return;
        }
        List<MockPlayer> mocks = new ArrayList<>();
        CapturingAppender appender = null;
        try {
            // The kit logs a refusal on the server thread, right before it disconnects, and Log4j's loggers here are
            // synchronous: the line is captured before joinMockPlayer returns.
            appender = CapturingAppender.attachToRoot(org.apache.logging.log4j.Level.INFO);
            ServerPlayer wrong = joinMockPlayer(h.getLevel(), "seam-mock-joinwrong", mocks,
                    Map.of(SeamTestMod.MOD_ID, OTHER_VERSION, SeamTestMod.OPTIONAL_NAMESPACE, TESTOPT_VERSION));
            ServerPlayer missing = joinMockPlayer(h.getLevel(), "seam-mock-joinmissing", mocks,
                    Map.of(SeamTestMod.OPTIONAL_NAMESPACE, TESTOPT_VERSION));
            ServerPlayer optionalMissing = joinMockPlayer(h.getLevel(), "seam-mock-joinopt", mocks,
                    Map.of(SeamTestMod.MOD_ID, TESTMOD_VERSION));
            h.assertTrue(disconnects(drain(mocks.get(0).channel())).equals(List.of(WRONG_VERSION_TEXT)),
                    "a wrong version should be disconnected with: " + WRONG_VERSION_TEXT);
            h.assertTrue(disconnects(drain(mocks.get(1).channel())).equals(List.of(MISSING_TEXT)),
                    "a missing channel should be disconnected with: " + MISSING_TEXT);
            h.assertTrue(disconnects(drain(mocks.get(2).channel())).isEmpty(),
                    "a missing all-optional channel should not be disconnected");
            List<LogEvent> events = appender.events();
            assertRefusalLogged(h, events, "seam-mock-joinwrong", WRONG_VERSION_TEXT);
            assertRefusalLogged(h, events, "seam-mock-joinmissing", MISSING_TEXT);
            assertNoRefusalLogged(h, events, "seam-mock-joinopt");
            PlayerList players = h.getLevel().getServer().getPlayerList();
            h.assertTrue(players.getPlayer(wrong.getUUID()) == null && players.getPlayer(missing.getUUID()) == null,
                    "the disconnected mocks should have left");
            h.assertTrue(players.getPlayer(optionalMissing.getUUID()) == optionalMissing,
                    "the mock without the optional channel should stay");
        } finally {
            try {
                if (appender != null) {
                    appender.detach();
                }
            } finally {
                finishMocks(mocks);
            }
        }
        h.succeed();
    }

    /**
     * R273: the server logged its refusal of a login once, as the kit's INFO line on the {@code seamkit} logger,
     * {@code Seam Kit refused <name>: <text>}. Only events whose message is exactly that line are looked at, so the
     * events of other tests running at the same time do not count.
     */
    private static void assertRefusalLogged(GameTestHelper h, List<LogEvent> events, String name, String text) {
        String line = "Seam Kit refused " + name + ": " + text;
        List<LogEvent> matching = events.stream().filter(event -> event.getMessage() != null
                && line.equals(event.getMessage().getFormattedMessage())).toList();
        boolean kitLine = matching.size() == 1 && "seamkit".equals(matching.get(0).getLoggerName())
                && matching.get(0).getLevel() == org.apache.logging.log4j.Level.INFO;
        h.assertTrue(kitLine, "the refusal should be logged once at INFO on the seamkit logger as \"" + line
                + "\"; got " + matching.stream().map(SeamGameTests::describe).toList());
    }

    /** R273: the server logged no refusal of the login with this name. */
    private static void assertNoRefusalLogged(GameTestHelper h, List<LogEvent> events, String name) {
        String start = "Seam Kit refused " + name + ": ";
        List<LogEvent> matching = events.stream().filter(event -> event.getMessage() != null
                && event.getMessage().getFormattedMessage().startsWith(start)).toList();
        h.assertTrue(matching.isEmpty(), "no refusal of " + name + " should be logged; got "
                + matching.stream().map(SeamGameTests::describe).toList());
    }

    // R146 / R154 / R184: the clientbound limit counts every byte of the packet's data (on Forge the index byte too);
    // one byte over fails before anything is sent.
    @GameTest(template = "empty")
    public static void oversizedPayloadFailsBeforeSending(GameTestHelper h) {
        List<MockPlayer> mocks = new ArrayList<>();
        try {
            ServerPlayer player = joinMockPlayer(h.getLevel(), "seam-mock-blob", mocks);
            EmbeddedChannel channel = mocks.get(0).channel();
            drain(channel);
            // The framing (Forge: the index byte; Fabric: nothing) + var-int length (3 bytes for this length) + the
            // bytes = 1048576.
            int framing = framed(BLOB_INDEX, new byte[0]).length;
            int fitting = 1048576 - framing - 3;
            h.assertTrue(FriendlyByteBuf.getVarIntSize(fitting) == 3, "the length should take 3 bytes");
            PacketDistributor.sendToPlayer(player, new Blob(new byte[fitting]));
            List<byte[]> sent = payloads(drain(channel), channelOf(Blob.TYPE.id()));
            FriendlyByteBuf length = new FriendlyByteBuf(Unpooled.buffer());
            length.writeVarInt(fitting);
            byte[] start = framed(BLOB_INDEX, bytesOf(length));
            h.assertTrue(sent.size() == 1 && sent.get(0).length == 1048576
                            && Arrays.equals(Arrays.copyOf(sent.get(0), start.length), start),
                    "a blob of exactly 1048576 bytes, framed and with its length first, should be sent");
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
            h.assertTrue(payloads(drain(channel), channelOf(Blob.TYPE.id())).isEmpty(),
                    "nothing should be sent for it");
        } finally {
            finishMocks(mocks);
        }
        h.succeed();
    }

    // R254 / R255: a handler whose reply is one byte over the clientbound limit. The kit's size error is thrown inside
    // the handler, the backend logs it at ERROR on the kit's logger and nowhere else, nothing is sent for it, and the
    // player stays connected: the next ping is answered as usual.
    @GameTest(template = "empty")
    public static void oversizedReplyIsLoggedAndPlayerStaysConnected(GameTestHelper h) {
        removeLeftoverMocks("seam-mock-oversize");
        List<String> nonces = List.of(SeamTestMod.OVERSIZE_NONCE, SeamTestMod.AFTER_NONCE);
        nonces.forEach(SeamTestMod.PING_PLAYERS::remove);
        String expectedMessage = "Payload seamkit_testmod:blob is " + (PayloadLimits.CLIENTBOUND_MAX + 1)
                + " bytes; the 1.20.1 clientbound limit is " + PayloadLimits.CLIENTBOUND_MAX;
        List<MockPlayer> mocks = new ArrayList<>();
        // The root logger sees every logger's events (all are additive), so a backend that logged the error and then
        // rethrew it would also show the server's own "Error executing task" event carrying the same exception.
        CapturingAppender appender = null;
        boolean scheduled = false;
        try {
            appender = CapturingAppender.attachToRoot();
            ServerPlayer player = joinMockPlayer(h.getLevel(), "seam-mock-oversize", mocks);
            drain(mocks.get(0).channel());
            // Both handlers run on the server thread, a tick or so later, in this order.
            player.connection.handleCustomPayload(serverbound(Ping.TYPE.id(), PING_INDEX, SeamTestMod.OVERSIZE_NONCE,
                    false));
            player.connection.handleCustomPayload(serverbound(Ping.TYPE.id(), PING_INDEX, SeamTestMod.AFTER_NONCE,
                    false));
            MockPlayer mock = mocks.get(0);
            CapturingAppender capture = appender;
            h.runAfterDelay(5, () -> {
                try {
                    checkOversizedReply(h, capture.events(), expectedMessage, mock);
                } finally {
                    capture.detach();
                    nonces.forEach(SeamTestMod.PING_PLAYERS::remove);
                    finishMocks(mocks);
                }
                h.succeed();
            });
            scheduled = true;
        } finally {
            if (!scheduled) {
                if (appender != null) {
                    appender.detach();
                }
                finishMocks(mocks);
            }
        }
    }

    /**
     * The checks of {@link #oversizedReplyIsLoggedAndPlayerStaysConnected}, a few ticks after the two pings: exactly
     * one ERROR or FATAL event carries the size error (by its exception or its message), and it is the kit's ERROR
     * event on the {@code seamkit} logger with that {@link IllegalArgumentException}; the mock is not disconnected;
     * the test mod's namespace carried only the framed {@code after} pong, so no blob; the oversize ping recorded
     * nothing; the mock's connection is still connected. Events of other tests do not carry the size error, so they
     * are not looked at.
     */
    private static void checkOversizedReply(GameTestHelper h, List<LogEvent> severe, String expectedMessage,
            MockPlayer mock) {
        List<LogEvent> carrying = severe.stream().filter(event -> carries(event, expectedMessage)).toList();
        boolean kitEvent = carrying.size() == 1 && "seamkit".equals(carrying.get(0).getLoggerName())
                && carrying.get(0).getLevel() == org.apache.logging.log4j.Level.ERROR
                && carrying.get(0).getThrown() instanceof IllegalArgumentException thrown
                && expectedMessage.equals(thrown.getMessage());
        h.assertTrue(kitEvent, "exactly one ERROR or FATAL event should carry \"" + expectedMessage
                + "\": the kit's ERROR on the seamkit logger with that IllegalArgumentException; got "
                + carrying.stream().map(SeamGameTests::describe).toList());
        List<Object> received = drain(mock.channel());
        h.assertTrue(disconnects(received).isEmpty(), "the mock should not be disconnected, got "
                + disconnects(received));
        List<Map.Entry<ResourceLocation, byte[]>> sent = namespacePayloads(received, SeamTestMod.MOD_ID);
        List<Map.Entry<ResourceLocation, byte[]>> blobs = sent.stream().filter(SeamGameTests::isBlob).toList();
        h.assertTrue(blobs.isEmpty(), "no blob should be sent, got " + blobs.size() + ": "
                + blobs.stream().map(SeamGameTests::describePayload).toList());
        ResourceLocation pongChannel = channelOf(Pong.TYPE.id());
        byte[] expectedPong = pong(SeamTestMod.AFTER_NONCE, true);
        h.assertTrue(sent.size() == 1 && sent.get(0).getKey().equals(pongChannel)
                        && Arrays.equals(sent.get(0).getValue(), expectedPong),
                "the test mod's namespace should carry only the pong " + pongChannel + " " + hex(expectedPong)
                        + ", got " + sent.stream().map(SeamGameTests::describePayload).toList());
        h.assertTrue(!SeamTestMod.PING_PLAYERS.containsKey(SeamTestMod.OVERSIZE_NONCE),
                "the oversize ping should record nothing");
        h.assertTrue(mock.connection().isConnected(), "the mock's connection should still be connected");
    }

    /**
     * Whether a log event carries a text: in its formatted message, or in the message of its exception, of one of
     * that exception's causes or of one of their suppressed exceptions.
     */
    private static boolean carries(LogEvent event, String text) {
        if (event.getMessage() != null && event.getMessage().getFormattedMessage().contains(text)) {
            return true;
        }
        Set<Throwable> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        List<Throwable> pending = new ArrayList<>();
        if (event.getThrown() != null) {
            pending.add(event.getThrown());
        }
        while (!pending.isEmpty()) {
            Throwable next = pending.remove(pending.size() - 1);
            if (!seen.add(next)) {
                continue;
            }
            if (String.valueOf(next.getMessage()).contains(text)) {
                return true;
            }
            if (next.getCause() != null) {
                pending.add(next.getCause());
            }
            pending.addAll(Arrays.asList(next.getSuppressed()));
        }
        return false;
    }

    /**
     * Whether a payload packet of the test mod's namespace is a blob: on Forge a packet on the namespace's channel
     * whose first byte is the blob's index; on Fabric a packet on the blob's own id.
     */
    private static boolean isBlob(Map.Entry<ResourceLocation, byte[]> payload) {
        if (!payload.getKey().equals(channelOf(Blob.TYPE.id()))) {
            return false;
        }
        if (Services.PLATFORM.loaderName().equals("forge")) {
            return payload.getValue().length > 0 && payload.getValue()[0] == BLOB_INDEX;
        }
        return true;
    }

    /** A payload packet as one short line: its channel, and its data in hex (only its start when it is long). */
    private static String describePayload(Map.Entry<ResourceLocation, byte[]> payload) {
        byte[] data = payload.getValue();
        if (data.length <= 64) {
            return payload.getKey() + " " + hex(data);
        }
        return payload.getKey() + " " + data.length + " bytes, starting " + hex(Arrays.copyOf(data, 16));
    }

    /** A log event as one line: logger, level, message and thrown exception. */
    private static String describe(LogEvent event) {
        Throwable thrown = event.getThrown();
        return event.getLoggerName() + " " + event.getLevel() + " " + event.getMessage().getFormattedMessage()
                + (thrown == null ? "" : " / " + thrown);
    }

    /**
     * Captures every event at or above a level that reaches the root logger's configuration (every logger's, as all
     * are additive), through Log4j core's public API, until it is detached. Events are copied, as Log4j may reuse the
     * event it hands an appender.
     */
    private static final class CapturingAppender extends AbstractAppender {
        private final List<LogEvent> events = new CopyOnWriteArrayList<>();
        private final org.apache.logging.log4j.Level minimum;
        @Nullable
        private volatile org.apache.logging.log4j.core.Logger logger;

        // The four-argument constructor: Forge's compile classpath has an older Log4j core without the one that takes
        // properties. The game runs Log4j 2.19, which still has this one (deprecated there).
        @SuppressWarnings("deprecation")
        private CapturingAppender(org.apache.logging.log4j.Level minimum) {
            super("seamkit-gametest-capture-" + UUID.randomUUID(), null, null, true);
            this.minimum = minimum;
        }

        /** Captures ERROR and FATAL events: {@link #attachToRoot(org.apache.logging.log4j.Level)} with ERROR. */
        static CapturingAppender attachToRoot() {
            return attachToRoot(org.apache.logging.log4j.Level.ERROR);
        }

        /**
         * Starts an appender that captures the events at or above a level and adds it to the root logger; on a
         * failure it is stopped again.
         */
        static CapturingAppender attachToRoot(org.apache.logging.log4j.Level minimum) {
            if (!(LogManager.getRootLogger() instanceof org.apache.logging.log4j.core.Logger core)) {
                throw new GameTestAssertException("the root logger is not a Log4j core logger");
            }
            CapturingAppender appender = new CapturingAppender(minimum);
            appender.start();
            try {
                core.addAppender(appender);
            } catch (RuntimeException | Error e) {
                appender.stop();
                throw e;
            }
            appender.logger = core;
            return appender;
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel().isMoreSpecificThan(minimum)) {
                events.add(event.toImmutable());
            }
        }

        List<LogEvent> events() {
            return List.copyOf(events);
        }

        /** Removes this appender from its logger and stops it; nothing the second time. */
        void detach() {
            org.apache.logging.log4j.core.Logger current = logger;
            logger = null;
            if (current != null) {
                current.removeAppender(this);
                stop();
            }
        }
    }

    /**
     * The data of every custom payload packet whose channel is in a namespace, with its channel, in order. Each
     * packet's data is read once.
     */
    private static List<Map.Entry<ResourceLocation, byte[]>> namespacePayloads(List<Object> packets,
            String namespace) {
        List<Map.Entry<ResourceLocation, byte[]>> found = new ArrayList<>();
        for (Object packet : packets) {
            if (packet instanceof ClientboundCustomPayloadPacket custom
                    && custom.getIdentifier().getNamespace().equals(namespace)) {
                FriendlyByteBuf data = custom.getData();
                byte[] bytes = new byte[data.readableBytes()];
                data.readBytes(bytes);
                found.add(Map.entry(custom.getIdentifier(), bytes));
            }
        }
        return found;
    }

    // R147 / R154 / R185: a packet that cannot be read (on Forge an unknown index, on Fabric a ping body the decoder
    // cannot read), or bytes left over after a ping, disconnect with the kit's text; no pong.
    @GameTest(template = "empty")
    public static void unreadablePayloadDisconnects(GameTestHelper h) {
        removeLeftoverMocks("seam-mock-unknown", "seam-mock-trailing");
        List<MockPlayer> mocks = new ArrayList<>();
        ServerPlayer unknown = joinMockPlayer(h.getLevel(), "seam-mock-unknown", mocks);
        ServerPlayer trailing = joinMockPlayer(h.getLevel(), "seam-mock-trailing", mocks);
        mocks.forEach(mock -> drain(mock.channel()));
        List<String> expectedStart;
        if (Services.PLATFORM.loaderName().equals("forge")) {
            FriendlyByteBuf unknownIndex = new FriendlyByteBuf(Unpooled.buffer());
            unknownIndex.writeByte(200);
            unknown.connection.handleCustomPayload(new ServerboundCustomPayloadPacket(TESTMOD_CHANNEL, unknownIndex));
            expectedStart = List.of("Seam Kit could not read payload #200",
                    "Seam Kit could not read payload seamkit_testmod:ping");
        } else {
            // An empty ping body: the decoder finds no string length.
            unknown.connection.handleCustomPayload(new ServerboundCustomPayloadPacket(Ping.TYPE.id(),
                    new FriendlyByteBuf(Unpooled.buffer())));
            expectedStart = List.of("Seam Kit could not read payload seamkit_testmod:ping: the decoder failed",
                    "Seam Kit could not read payload seamkit_testmod:ping: 1 byte left over");
        }
        trailing.connection.handleCustomPayload(serverbound(Ping.TYPE.id(), PING_INDEX, "late", true));
        List<List<Object>> received = List.of(new ArrayList<>(), new ArrayList<>());
        // Waits a few ticks, so a pong queued for the main thread would have been sent.
        h.runAfterDelay(5, () -> {
            try {
                for (int i = 0; i < 2; i++) {
                    received.get(i).addAll(drain(mocks.get(i).channel()));
                    List<String> reasons = disconnects(received.get(i));
                    h.assertTrue(reasons.size() == 1 && reasons.get(0).startsWith(expectedStart.get(i)),
                            "mock " + i + " should be disconnected with a text starting " + expectedStart.get(i)
                                    + ", got " + reasons);
                    h.assertTrue(payloads(received.get(i), channelOf(Pong.TYPE.id())).isEmpty(),
                            "mock " + i + " got a pong");
                }
            } finally {
                finishMocks(mocks);
            }
            h.succeed();
        });
    }

    // R150 / R154 / R164 / R187: the backend's tracking set follows the game's tracking (Forge: its start and stop
    // tracking events; Fabric: PlayerLookup.tracking), both when the entity is removed and when the player logs out.
    // R197: read off the server thread, it throws.
    @GameTest(template = "empty")
    public static void trackingEntityFollowsTracking(GameTestHelper h) {
        removeLeftoverMocks("seam-mock-tracker");
        List<MockPlayer> mocks = new ArrayList<>();
        ServerPlayer player = joinMockPlayer(h.getLevel(), "seam-mock-tracker", mocks);
        placeMockPlayer(player, h.absoluteVec(new Vec3(0.5D, 1.0D, 0.5D)));
        Pig pig = h.spawn(EntityType.PIG, new Vec3(1.5D, 1.0D, 1.5D));
        Pig kept = h.spawn(EntityType.PIG, new Vec3(2.5D, 1.0D, 1.5D));
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(trackers(pig).contains(player) && trackers(kept).contains(player),
                        "the mock should track both pigs"))
                .thenExecute(() -> assertTrackingRefusedOffThread(h, kept))
                .thenExecute(pig::discard)
                .thenWaitUntil(() -> h.assertTrue(trackers(pig).isEmpty(), "nobody should track the discarded pig"))
                // The mock logs out, the way a real disconnect does.
                .thenExecute(() -> finishMocks(mocks))
                .thenWaitUntil(() -> h.assertTrue(!trackers(kept).contains(player),
                        "the logged-out mock should no longer track the other pig"))
                .thenExecute(kept::discard)
                .thenSucceed();
    }

    // Task 17: a component and an unknown id on a stack in a chest survive the chest's save and a load elsewhere.
    @GameTest(template = "empty")
    public static void componentSurvivesSaveReload(GameTestHelper h) {
        BlockPos first = new BlockPos(0, 1, 0);
        BlockPos second = new BlockPos(2, 1, 2);
        Note note = new Note("saved", 4);
        ItemStack stack = new ItemStack(SeamTestMod.NOTE_BLOCK_ITEM.get());
        Components.set(stack, SeamTestMod.NOTE, note);
        stack.getTag().getCompound("seamkit:components").put("gone_mod:x", IntTag.valueOf(5));
        h.setBlock(first, Blocks.CHEST);
        ChestBlockEntity chest = (ChestBlockEntity) h.getBlockEntity(first);
        chest.setItem(0, stack);
        CompoundTag saved = chest.saveWithoutMetadata();
        CompoundTag savedComps = saved.getList("Items", Tag.TAG_COMPOUND).getCompound(0)
                .getCompound("tag").getCompound("seamkit:components");
        h.assertTrue(savedComps.contains(SeamTestMod.NOTE.id().toString()),
                "the chest save should hold the note under seamkit:components: " + saved);
        h.setBlock(second, Blocks.CHEST);
        ChestBlockEntity fresh = (ChestBlockEntity) h.getBlockEntity(second);
        fresh.load(saved);
        ItemStack back = fresh.getItem(0);
        h.assertTrue(note.equals(Components.get(back, SeamTestMod.NOTE)),
                "the note did not survive the chest save and reload: " + back.getTag());
        CompoundTag tag = back.getTag();
        h.assertTrue(tag != null && IntTag.valueOf(5).equals(tag.getCompound("seamkit:components").get("gone_mod:x")),
                "the unknown id gone_mod:x did not survive the chest save and reload: " + tag);
        h.succeed();
    }

    /** The start of the message the style GameTest fails with when decoding built an item stack. */
    private static final String STACKS_BUILT_TEXT = "item stacks of the stack counter built while decoding a style: ";

    // Task 19 (R281): decoding a style never builds an item stack from client data, so no mod item's code runs on
    // it. Each input carries a legacy show_item, which vanilla 1.20.1 reads by building the stack; the kit rewrites
    // it to the contents form at four sites (the read in refusedHover, the final read in readStyle, legacySnbt, and
    // the name in contentsEvent), and dropping any one of them builds a stack for one of these inputs. On Forge the
    // test mod's stack counter item counts the stacks of it built; Fabric has no such hook, so there the test checks
    // the decodes only.
    @GameTest(template = "empty")
    public static void styleHoverBuildsNoItemStack(GameTestHelper h) {
        boolean forge = Services.PLATFORM.loaderName().equals("forge");
        ResourceLocation item = forge ? SeamTestMod.id(SeamTestMod.STACK_COUNTER_PATH)
                : new ResourceLocation("minecraft", "stone");
        h.assertTrue(BuiltInRegistries.ITEM.containsKey(item), "the item " + item + " is not registered");
        LoaderTestHooks hooks = SeamTestMod.LOADER_HOOKS.get();
        JsonObject legacy = legacyShowItem(item);
        if (forge) {
            // Positive control: vanilla's own legacy reader builds the stack, and the counter sees it.
            int built = hooks.countItemStacksBuilt(() -> HoverEvent.deserialize(legacy));
            h.assertTrue(built >= 1, "control: vanilla's legacy show_item reader built " + built
                    + " counted stacks of " + item + "; the counter cannot see a stack being built");
        }
        RegistryAccess access = h.getLevel().registryAccess();
        for (Map.Entry<String, String> input : styleHoverInputs(legacy).entrySet()) {
            Runnable decode = () -> assertStyleHoverDecodes(input.getKey(), input.getValue(), item, access);
            if (forge) {
                int built = hooks.countItemStacksBuilt(decode);
                h.assertTrue(built == 0, STACKS_BUILT_TEXT + built + " (expected 0) for the " + input.getKey());
            } else {
                decode.run();
            }
        }
        h.succeed();
    }

    /** A show_item hover event for one of the item, in the legacy form (a value holding SNBT). */
    private static JsonObject legacyShowItem(ResourceLocation item) {
        JsonObject hover = new JsonObject();
        hover.addProperty("action", "show_item");
        hover.addProperty("value", "{id:\"" + item + "\",Count:1b}");
        return hover;
    }

    /**
     * Style JSON whose hover names the item through a legacy show_item, by name: at the top, which reaches the read in
     * refusedHover and the final read in readStyle; inside the value of a legacy show_item, which reaches legacySnbt;
     * inside the name of a legacy show_entity, which reaches the name's rewrite in contentsEvent; and inside the value
     * of a legacy show_text, which has no site of its own (legacySnbt never runs for show_text): it reaches the same
     * two sites as the first input, one level down.
     */
    private static Map<String, String> styleHoverInputs(JsonObject legacy) {
        JsonObject itemValue = new JsonObject();
        itemValue.addProperty("text", legacy.get("value").getAsString());
        itemValue.add("hoverEvent", legacy);
        JsonObject inItem = new JsonObject();
        inItem.addProperty("action", "show_item");
        inItem.add("value", itemValue);
        JsonObject textValue = new JsonObject();
        textValue.addProperty("text", "tip");
        textValue.add("hoverEvent", legacy);
        JsonObject inText = new JsonObject();
        inText.addProperty("action", "show_text");
        inText.add("value", textValue);
        // The name is JSON text inside the SNBT: no walk over the style's JSON sees the legacy show_item in it.
        JsonObject entityName = new JsonObject();
        entityName.addProperty("text", "n");
        entityName.add("hoverEvent", legacy);
        JsonObject inName = new JsonObject();
        inName.addProperty("action", "show_entity");
        inName.addProperty("value", "{type:\"minecraft:pig\",id:\"" + STYLE_ENTITY_ID + "\",name:"
                + StringTag.quoteAndEscape(entityName.toString()) + "}");
        Map<String, JsonObject> hovers = new LinkedHashMap<>();
        hovers.put("legacy show_item", legacy);
        hovers.put("legacy show_item in a legacy show_item's value", inItem);
        hovers.put("legacy show_item in a legacy show_entity's name", inName);
        hovers.put("legacy show_item in a legacy show_text's value (no site of its own)", inText);
        Map<String, String> inputs = new LinkedHashMap<>();
        hovers.forEach((name, hover) -> {
            JsonObject style = new JsonObject();
            style.addProperty("text", "");
            style.add("hoverEvent", hover);
            inputs.put(name, style.toString());
        });
        return inputs;
    }

    /**
     * Decodes the style JSON with {@code SeamCodecs.STYLE_CODEC} (JSON ops) and {@code SeamCodecs.STYLE} (from a
     * buffer holding the JSON as NBT); each must succeed, and the hover must name the item.
     */
    private static void assertStyleHoverDecodes(String name, String json, ResourceLocation item,
            RegistryAccess access) {
        DataResult<Style> read = SeamCodecs.STYLE_CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json));
        Style viaCodec = read.result().orElseThrow(() -> new GameTestAssertException("STYLE_CODEC refused the "
                + name + ": " + read.error().map(DataResult.PartialResult::message).orElse("")));
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        Style viaStream;
        try {
            // STYLE carries the NBT the style codec writes; this is the JSON converted to NBT, as DFU converts it.
            buf.writeNbt((CompoundTag) JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, JsonParser.parseString(json)));
            viaStream = SeamCodecs.STYLE.decode(buf);
        } catch (RuntimeException e) {
            throw new GameTestAssertException("STYLE refused the " + name + ": " + e);
        } finally {
            buf.release();
        }
        for (Style style : List.of(viaCodec, viaStream)) {
            String named = itemNamedBy(style.getHoverEvent());
            if (!item.toString().equals(named)) {
                throw new GameTestAssertException("the " + name + " decoded to a hover naming " + named + ", not "
                        + item + ": " + style.getHoverEvent());
            }
        }
    }

    /**
     * The id of the item a show_item hover names, read from its JSON so no stack is built; for a show_text hover, the
     * item its text's own hover names, and for a show_entity hover, the item its name's hover names. Null otherwise.
     */
    @Nullable
    private static String itemNamedBy(@Nullable HoverEvent hover) {
        if (hover == null) {
            return null;
        }
        if (hover.getAction() == HoverEvent.Action.SHOW_ITEM) {
            return hover.serialize().getAsJsonObject("contents").get("id").getAsString();
        }
        HoverEvent.EntityTooltipInfo entity = hover.getValue(HoverEvent.Action.SHOW_ENTITY);
        Component text = entity != null ? entity.name : hover.getValue(HoverEvent.Action.SHOW_TEXT);
        return text == null ? null : itemNamedBy(text.getStyle().getHoverEvent());
    }

    /** The entity id the style GameTest's legacy show_entity input names. */
    private static final String STYLE_ENTITY_ID = "01234567-89ab-cdef-0123-456789abcdef";

    /**
     * The players tracking an entity, read on the server thread. A backend that throws here fails the test with a
     * message instead of crashing the server: a sequence step catches only assertion failures; any other exception
     * escapes and stops the GameTest server.
     */
    private static Collection<ServerPlayer> trackers(Entity entity) {
        try {
            return Services.PLATFORM.network().playersTracking(entity);
        } catch (RuntimeException e) {
            throw new GameTestAssertException("reading the players tracking an entity on the server thread threw "
                    + e);
        }
    }

    /** The text the backends throw with when the tracking players are read off the server thread, written here. */
    private static final String TRACKING_OFF_THREAD_TEXT = "Seam Kit reads the players tracking an entity from the "
            + "server's chunk tracking, which only the server thread may use: call it on the server thread, for "
            + "example from a MAIN handler or enqueueWork";

    /** Reads the players tracking an entity from another thread, which must throw with the kit's text. */
    private static void assertTrackingRefusedOffThread(GameTestHelper h, Entity entity) {
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        Thread other = new Thread(() -> {
            try {
                Services.PLATFORM.network().playersTracking(entity);
            } catch (Throwable t) {
                thrown.set(t);
            }
        }, "seamkit-test-tracking");
        other.start();
        try {
            other.join(10_000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while waiting for the tracking thread", e);
        }
        Throwable result = thrown.get();
        h.assertTrue(!other.isAlive() && result instanceof IllegalStateException
                        && TRACKING_OFF_THREAD_TEXT.equals(result.getMessage()),
                "reading the tracking players off the server thread should throw IllegalStateException with: "
                        + TRACKING_OFF_THREAD_TEXT + ", got " + result);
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

    /** The test mod's channel on Forge, and its login query channel on Fabric. */
    private static final ResourceLocation TESTMOD_CHANNEL = Ids.of(SeamTestMod.MOD_ID, "seamkit");
    /** The optional namespace's channel on Forge, and its login query channel on Fabric. */
    private static final ResourceLocation TESTOPT_CHANNEL = Ids.of(SeamTestMod.OPTIONAL_NAMESPACE, "seamkit");
    /** The payloads' indexes on the Forge channel: their positions sorted by id (blob, ping, ping_net, pong). */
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
    /** The disconnect text for a client with {@link #OTHER_VERSION} of the test mod's namespace. */
    private static final String WRONG_VERSION_TEXT = "Seam Kit channel 'seamkit_testmod' version mismatch: server "
            + TESTMOD_VERSION + ", client " + OTHER_VERSION + ". Install matching mod versions.";
    /** The disconnect text for a client with {@link #OTHER_VERSION} of the optional namespace. */
    private static final String WRONG_OPTIONAL_TEXT = "Seam Kit channel 'seamkit_testopt' version mismatch: server "
            + TESTOPT_VERSION + ", client " + OTHER_VERSION + ". Install matching mod versions.";
    /** The disconnect text for a client without the test mod's namespace. */
    private static final String MISSING_TEXT = "Seam Kit channel 'seamkit_testmod' version mismatch: server "
            + TESTMOD_VERSION + ", client missing. Install matching mod versions.";
    /** Per test namespace, the ids of its payloads that travel to the client: what a client with it receives on. */
    private static final Map<String, List<ResourceLocation>> CLIENTBOUND_IDS = Map.of(
            SeamTestMod.MOD_ID, List.of(Ids.of(SeamTestMod.MOD_ID, "pong"), Ids.of(SeamTestMod.MOD_ID, "blob")),
            SeamTestMod.OPTIONAL_NAMESPACE, List.of(Ids.of(SeamTestMod.OPTIONAL_NAMESPACE, "hint")));

    /** The first 8 lowercase hex digits of the SHA-256 of a UTF-8 text. */
    private static String sha256Start(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The channel a payload travels on, written here: on Forge its namespace's channel, {@code <namespace>:seamkit};
     * on Fabric the payload's own id.
     */
    private static ResourceLocation channelOf(ResourceLocation payloadId) {
        if (Services.PLATFORM.loaderName().equals("forge")) {
            return Ids.of(payloadId.getNamespace(), "seamkit");
        }
        return payloadId;
    }

    /**
     * The packet data carrying a payload's body, written here: on Forge the payload's index byte, then the body; on
     * Fabric the body alone.
     */
    private static byte[] framed(byte index, byte[] body) {
        if (!Services.PLATFORM.loaderName().equals("forge")) {
            return body;
        }
        byte[] data = new byte[body.length + 1];
        data[0] = index;
        System.arraycopy(body, 0, data, 1, body.length);
        return data;
    }

    /** The readable bytes of a buffer, read out of it. */
    private static byte[] bytesOf(FriendlyByteBuf buf) {
        byte[] bytes = new byte[buf.readableBytes()];
        buf.readBytes(bytes);
        return bytes;
    }

    /** A serverbound packet of a ping-shaped payload: its framed body, the nonce and optionally one extra byte. */
    private static ServerboundCustomPayloadPacket serverbound(ResourceLocation id, byte index, String nonce,
            boolean extraByte) {
        FriendlyByteBuf body = new FriendlyByteBuf(Unpooled.buffer());
        body.writeUtf(nonce);
        if (extraByte) {
            body.writeByte(0);
        }
        return new ServerboundCustomPayloadPacket(channelOf(id),
                new FriendlyByteBuf(Unpooled.wrappedBuffer(framed(index, bytesOf(body)))));
    }

    /** The packet data of a pong. */
    private static byte[] pong(String nonce, boolean handledOnMainThread) {
        FriendlyByteBuf body = new FriendlyByteBuf(Unpooled.buffer());
        body.writeUtf(nonce);
        body.writeBoolean(handledOnMainThread);
        return framed(PONG_INDEX, bytesOf(body));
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

    /** Checks the pongs and hints a mock received since it was last drained, as hex. */
    private static void assertPayloads(GameTestHelper h, MockPlayer mock, List<String> pongs, List<String> hints) {
        List<Object> packets = drain(mock.channel());
        List<String> onPong = payloads(packets, channelOf(Pong.TYPE.id())).stream().map(SeamGameTests::hex).toList();
        List<String> onHint = payloads(packets, channelOf(Hint.TYPE.id())).stream().map(SeamGameTests::hex).toList();
        String name = mock.player().getScoreboardName();
        h.assertTrue(onPong.equals(pongs), name + " expected pongs " + pongs + ", got " + onPong);
        h.assertTrue(onHint.equals(hints), name + " expected hints " + hints + ", got " + onHint);
    }

    /**
     * R180 / R194 to R196 / R200 / R202 / R205 on Fabric, through the real login listener. First the kit's wait is
     * checked on a login whose queries are started by hand (R200). Then logins A, B and D answer the kit's queries
     * their own way and are disconnected, and login E closes before its queries start (R202). Every query the kit did
     * not send is answered "not understood", as a vanilla client answers.
     *
     * <p>Login C passes and is ticked until vanilla accepts it, which proves the kit's wait releases it. Vanilla
     * refuses a login while the player list is full, and the GameTest server's list holds at most one player; the
     * other tests of the batch hold mock players for a few ticks. So C waits, tick by tick, until the list has room,
     * and then runs in one server-thread step, in which no other test can add a player; its player is removed in that
     * same step.
     */
    private static void loginCheckOnFabric(GameTestHelper h) {
        removeLeftoverMocks("seam-login-c", "seam-login-e");
        MinecraftServer server = h.getLevel().getServer();
        LoaderTestHooks hooks = SeamTestMod.LOADER_HOOKS.get();
        int pendingBefore = hooks.pendingLogins();
        loginWaitIsHandedOver(h, server, hooks, pendingBefore);
        Map<ResourceLocation, String> serverVersions = Map.of(TESTMOD_CHANNEL, TESTMOD_VERSION,
                TESTOPT_CHANNEL, TESTOPT_VERSION);
        LoginResult wrong;
        LoginResult missing;
        LoginResult wrongOptional;
        List<LogEvent> events;
        // R273: the kit logs a refusal right before it disconnects the login, here on the server thread that hands
        // the login its replies; Log4j's loggers here are synchronous, so the line is captured before login returns.
        CapturingAppender appender = CapturingAppender.attachToRoot(org.apache.logging.log4j.Level.INFO);
        try {
            wrong = login(server, "seam-login-a", Map.of(TESTMOD_CHANNEL, OTHER_VERSION,
                    TESTOPT_CHANNEL, TESTOPT_VERSION), false);
            missing = login(server, "seam-login-b", Map.of(TESTOPT_CHANNEL, TESTOPT_VERSION), false);
            wrongOptional = login(server, "seam-login-d", Map.of(TESTMOD_CHANNEL, TESTMOD_VERSION,
                    TESTOPT_CHANNEL, OTHER_VERSION), false);
            events = appender.events();
        } finally {
            appender.detach();
        }
        for (LoginResult result : List.of(wrong, missing, wrongOptional)) {
            h.assertTrue(result.queried().equals(serverVersions), "the server should query each namespace with "
                    + "its version, " + serverVersions + ", but sent " + result.queried());
        }
        h.assertTrue(wrong.disconnects().equals(List.of(WRONG_VERSION_TEXT)) && !wrong.open(),
                "a wrong version should be disconnected and closed with: " + WRONG_VERSION_TEXT + ", got "
                        + wrong.disconnects() + ", open " + wrong.open());
        h.assertTrue(missing.disconnects().equals(List.of(MISSING_TEXT)) && !missing.open(),
                "a missing namespace should be disconnected and closed with: " + MISSING_TEXT + ", got "
                        + missing.disconnects() + ", open " + missing.open());
        // The optional namespace answers last here, so this also proves the decision waits for every reply.
        h.assertTrue(wrongOptional.disconnects().equals(List.of(WRONG_OPTIONAL_TEXT)) && !wrongOptional.open(),
                "a wrong version of the all-optional namespace should be disconnected and closed with: "
                        + WRONG_OPTIONAL_TEXT + ", got " + wrongOptional.disconnects() + ", open "
                        + wrongOptional.open());
        // R274: on Fabric's login phase the refused login is named by the login listener's user name, verbatim: the
        // game profile (which holds the name) and the address, as vanilla's own login lines name it.
        for (Map.Entry<String, LoginResult> named : List.of(Map.entry("seam-login-a", wrong),
                Map.entry("seam-login-b", missing), Map.entry("seam-login-d", wrongOptional))) {
            h.assertTrue(named.getValue().userName().contains(",name=" + named.getKey() + ","), "the login's user "
                    + "name should hold its profile name " + named.getKey() + ": " + named.getValue().userName());
        }
        assertRefusalLogged(h, events, wrong.userName(), WRONG_VERSION_TEXT);
        assertRefusalLogged(h, events, missing.userName(), MISSING_TEXT);
        assertRefusalLogged(h, events, wrongOptional.userName(), WRONG_OPTIONAL_TEXT);
        closedBeforeQueriesLeavesNoRecord(h, server, hooks, pendingBefore);
        h.assertTrue(hooks.pendingLogins() == pendingBefore, "the kit should hold no record of the closed logins: "
                + pendingBefore + " before, " + hooks.pendingLogins() + " after");
        AtomicReference<LoginResult> passed = new AtomicReference<>();
        h.succeedWhen(() -> {
            if (passed.get() == null) {
                PlayerList players = server.getPlayerList();
                h.assertTrue(players.getPlayerCount() < players.getMaxPlayers(), "login C waits for room on the "
                        + "player list (at most " + players.getMaxPlayers() + " players), which holds "
                        + players.getPlayers().stream().map(ServerPlayer::getScoreboardName).toList());
                // A sequence step catches only assertion failures, so any other exception from the login is turned
                // into one: this test then fails on its own instead of stopping the GameTest server.
                try {
                    passed.set(login(server, "seam-login-c", Map.of(TESTMOD_CHANNEL, TESTMOD_VERSION), true));
                } catch (RuntimeException e) {
                    throw new GameTestAssertException("login C threw " + e.getClass().getName() + ": "
                            + e.getMessage());
                }
            }
            LoginResult optionalMissing = passed.get();
            h.assertTrue(optionalMissing.queried().equals(serverVersions), "the server should query each namespace "
                    + "with its version, " + serverVersions + ", but sent " + optionalMissing.queried());
            h.assertTrue(optionalMissing.disconnects().isEmpty() && optionalMissing.open(),
                    "a missing all-optional namespace should not be disconnected, got "
                            + optionalMissing.disconnects());
            h.assertTrue(optionalMissing.accepted(),
                    "the login that passed should be accepted within 20 ticks once every reply is in");
            h.assertTrue(hooks.pendingLogins() == pendingBefore, "the kit should hold no record of the finished "
                    + "logins: " + pendingBefore + " before, " + hooks.pendingLogins() + " after");
        });
    }

    /**
     * R200: when a login's queries start, the kit hands the login's synchronizer one wait (Fabric's own
     * {@code QUERY_START} listeners hand over none), keeps a record of the login, and sends its queries; when the login
     * closes, the wait is done and the record is gone. The queries are started by hand on a login that said hello and
     * was never ticked, so nothing but the kit's own wait can hold it.
     */
    private static void loginWaitIsHandedOver(GameTestHelper h, MinecraftServer server, LoaderTestHooks hooks,
            int pendingBefore) {
        LoginConnection login = hello(server, "seam-login-wait");
        boolean closed = false;
        try {
            List<ResourceLocation> queried = new ArrayList<>();
            List<Future<?>> waits = hooks.startLoginQueries(server, login.listener(), queried);
            h.assertTrue(waits.size() == 1, "exactly one wait, the kit's, should be handed over, got " + waits.size());
            Future<?> wait = waits.get(0);
            h.assertTrue(!wait.isDone(), "the kit's wait should hold the login until it is decided");
            h.assertTrue(queried.containsAll(List.of(TESTMOD_CHANNEL, TESTOPT_CHANNEL)),
                    "the kit should send its queries, sent " + queried);
            h.assertTrue(hooks.pendingLogins() == pendingBefore + 1, "the kit should hold a record of the login: "
                    + pendingBefore + " before, " + hooks.pendingLogins() + " now");
            closed = true;
            login.close();
            h.assertTrue(wait.isDone(), "the kit's wait should be released once the login closes");
            h.assertTrue(hooks.pendingLogins() == pendingBefore, "the kit should drop the closed login's record: "
                    + pendingBefore + " before, " + hooks.pendingLogins() + " after");
        } finally {
            if (!closed) {
                login.close();
            }
        }
    }

    /**
     * R202 (login E): a login whose channel closed, and whose disconnect event already ran, before its queries start.
     * The kit's query listener must then drop the record it puts, or nothing ever would. With the kit's wait
     * released, Fabric may accept even this login, and vanilla then places its player; that player is listed in
     * {@link #JOINED_MOCKS} and removed like a mock.
     */
    private static void closedBeforeQueriesLeavesNoRecord(GameTestHelper h, MinecraftServer server,
            LoaderTestHooks hooks, int pendingBefore) {
        LoginConnection login = hello(server, "seam-login-e");
        List<MockPlayer> accepted = new ArrayList<>();
        try {
            login.channel().close();
            login.listener().onDisconnect(Component.literal("Seam Kit test login closed"));
            login.listener().tick();
            if (login.connection().getPacketListener() instanceof ServerGamePacketListenerImpl game) {
                MockPlayer mock = new MockPlayer(game.player, login.connection(), login.channel());
                accepted.add(mock);
                JOINED_MOCKS.put("seam-login-e", mock);
            }
            h.assertTrue(hooks.pendingLogins() == pendingBefore, "the kit should hold no record of a login that "
                    + "closed before its queries started: " + pendingBefore + " before, " + hooks.pendingLogins()
                    + " after");
        } finally {
            RuntimeException cleanup = removeMockPlayers(accepted);
            login.channel().finishAndReleaseAll();
            if (cleanup != null) {
                throw cleanup;
            }
        }
    }

    /**
     * What one login saw.
     *
     * @param queried per kit query channel, the version the server's query carried
     * @param disconnects the text of every login disconnect packet sent
     * @param open whether the connection was still open after the last answer (and after acceptance, if asked for)
     * @param accepted whether the login was accepted (only tried when asked for)
     * @param userName the login listener's {@code getUserName()} at the end, which names the login in its log lines
     */
    private record LoginResult(Map<ResourceLocation, String> queried, List<String> disconnects, boolean open,
            boolean accepted, String userName) {}

    /**
     * A login listener on an in-memory channel.
     *
     * @param connection the server's side of the connection
     * @param channel the in-memory channel; packets sent to the client stay in it
     * @param listener the login listener
     */
    private record LoginConnection(Connection connection, EmbeddedChannel channel,
            ServerLoginPacketListenerImpl listener) {
        /** Closes the login through its listener, as a real disconnect does, and releases the channel. */
        void close() {
            try {
                listener.onDisconnect(Component.literal("Seam Kit test login closed"));
            } finally {
                channel.finishAndReleaseAll();
            }
        }
    }

    /**
     * Starts a login through vanilla's login listener on an in-memory channel and says hello, with authentication
     * off (set just before, on the server thread, and restored at once). The login is not ticked.
     */
    private static LoginConnection hello(MinecraftServer server, String name) {
        // Before anything that needs closing is built, so a failure here leaves nothing open.
        parkLoginPlayer(server, name);
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        // Fabric's first login tick sends the compression packet; once it is written, vanilla puts its compression
        // handlers in front of the "decoder" and "encoder" handlers a real pipeline has. These stand in for them.
        channel.pipeline().addLast("decoder", new ChannelInboundHandlerAdapter());
        channel.pipeline().addLast("encoder", new ChannelOutboundHandlerAdapter());
        ServerLoginPacketListenerImpl listener = new ServerLoginPacketListenerImpl(server, connection);
        connection.setListener(listener);
        LoginConnection login = new LoginConnection(connection, channel, listener);
        try {
            boolean authentication = server.usesAuthentication();
            server.setUsesAuthentication(false);
            try {
                listener.handleHello(new ServerboundHelloPacket(name, Optional.empty()));
            } finally {
                server.setUsesAuthentication(authentication);
            }
        } catch (RuntimeException | Error e) {
            login.close();
            throw e;
        }
        return login;
    }

    /**
     * R317: makes a login's player join at {@link #PARKING} if vanilla accepts the login. Vanilla creates that player
     * itself ({@code PlayerList#getPlayerForLogin}) and places it at once, so the position goes in where vanilla
     * reads it: the player's data file in the world, {@code playerdata/<uuid>.dat}, which
     * {@code PlayerList#placeNewPlayer} loads before its join line. The uuid is the one vanilla gives a login without
     * authentication ({@code UUIDUtil#createOfflinePlayerUUID} of the name). The file holds the position, zero motion
     * and rotation, the overworld and the current data version; every other field is absent. Fields vanilla reads
     * only when present keep a new player's value; the few it reads unconditionally become 0, so fire ticks are 0
     * where a new player has -20 (the enchantment seed also reads as 0, and vanilla then draws a random one, as for a
     * new player). The player is never ticked, so this does not matter.
     */
    private static void parkLoginPlayer(MinecraftServer server, String name) {
        CompoundTag data = new CompoundTag();
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(PARKING.x));
        pos.add(DoubleTag.valueOf(PARKING.y));
        pos.add(DoubleTag.valueOf(PARKING.z));
        data.put("Pos", pos);
        ListTag motion = new ListTag();
        motion.add(DoubleTag.valueOf(0.0D));
        motion.add(DoubleTag.valueOf(0.0D));
        motion.add(DoubleTag.valueOf(0.0D));
        data.put("Motion", motion);
        ListTag rotation = new ListTag();
        rotation.add(FloatTag.valueOf(0.0F));
        rotation.add(FloatTag.valueOf(0.0F));
        data.put("Rotation", rotation);
        data.putString("Dimension", Level.OVERWORLD.location().toString());
        NbtUtils.addCurrentDataVersion(data);
        Path dir = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        Path file = dir.resolve(UUIDUtil.createOfflinePlayerUUID(name) + ".dat");
        try {
            Files.createDirectories(dir);
            NbtIo.writeCompressed(data, file.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException("could not write the parking position for login " + name, e);
        }
    }

    /**
     * Logs a client in (see {@link #hello}), ticks until the kit's queries have been sent, then sends the answers.
     * A kit query channel in {@code answers} is answered with that version; every other query is answered "not
     * understood".
     *
     * <p>Without {@code accept} the login is never ticked to acceptance. With it, the login is ticked until vanilla
     * sends its game profile packet (at most 20 ticks); the player it joined is listed in {@link #JOINED_MOCKS} and
     * removed like a joined mock before this returns. Either way the connection is closed before this returns.
     */
    private static LoginResult login(MinecraftServer server, String name, Map<ResourceLocation, String> answers,
            boolean accept) {
        LoginConnection login = hello(server, name);
        Connection connection = login.connection();
        EmbeddedChannel channel = login.channel();
        ServerLoginPacketListenerImpl listener = login.listener();
        MockPlayer accepted = null;
        try {
            List<Object> sent = new ArrayList<>();
            List<ClientboundCustomQueryPacket> queries = new ArrayList<>();
            Map<ResourceLocation, String> queried = new LinkedHashMap<>();
            Set<ResourceLocation> kitChannels = Set.of(TESTMOD_CHANNEL, TESTOPT_CHANNEL);
            for (int tick = 0; tick < 5 && queried.size() < kitChannels.size(); tick++) {
                listener.tick();
                for (Object packet : drain(channel)) {
                    sent.add(packet);
                    if (packet instanceof ClientboundCustomQueryPacket query) {
                        queries.add(query);
                        if (kitChannels.contains(query.getIdentifier())) {
                            queried.put(query.getIdentifier(), query.getData().readUtf());
                        }
                    }
                }
            }
            for (ClientboundCustomQueryPacket query : queries) {
                String version = answers.get(query.getIdentifier());
                FriendlyByteBuf reply = null;
                if (version != null) {
                    reply = new FriendlyByteBuf(Unpooled.buffer());
                    reply.writeUtf(version);
                }
                listener.handleCustomQueryPacket(new ServerboundCustomQueryPacket(query.getTransactionId(), reply));
            }
            sent.addAll(drain(channel));
            if (accept) {
                for (int tick = 0; tick < 20 && accepted == null; tick++) {
                    listener.tick();
                    List<Object> packets = drain(channel);
                    sent.addAll(packets);
                    if (packets.stream().anyMatch(ClientboundGameProfilePacket.class::isInstance)
                            && connection.getPacketListener() instanceof ServerGamePacketListenerImpl game) {
                        accepted = new MockPlayer(game.player, connection, channel);
                        JOINED_MOCKS.put(name, accepted);
                    }
                }
            }
            List<String> reasons = sent.stream().filter(ClientboundLoginDisconnectPacket.class::isInstance)
                    .map(packet -> ((ClientboundLoginDisconnectPacket) packet).getReason().getString()).toList();
            return new LoginResult(queried, reasons, connection.isConnected(), accepted != null,
                    listener.getUserName());
        } finally {
            if (accepted != null) {
                finishMocks(List.of(accepted));
            } else {
                login.close();
            }
        }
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
     * <p>The mock has the server's own versions of every namespace (R153, R189): on Forge the kit checks them when a
     * player joins; on Fabric the mock registers the channels a client with those versions receives on.
     */
    private static ServerPlayer joinMockPlayer(ServerLevel level, String name, List<MockPlayer> mocks) {
        return joinMockPlayer(level, name, mocks, Services.PLATFORM.debugNetworkVersions());
    }

    /**
     * Joins a mock player with the given remote versions. They are set through the loader's hook before the join
     * (Forge checks them there); after the join the mock registers, for each namespace whose given version equals
     * the server's, that namespace's clientbound payload ids (Fabric records them as the mock's channels).
     */
    private static ServerPlayer joinMockPlayer(ServerLevel level, String name, List<MockPlayer> mocks,
            Map<String, String> remoteVersions) {
        MinecraftServer server = level.getServer();
        ServerPlayer player = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), name));
        // Parked before it joins, so vanilla's join line already shows the parking position (R317).
        player.moveTo(PARKING.x, PARKING.y, PARKING.z, 0.0F, 0.0F);
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        // Registering the handler activates the channel, which hands the connection its channel.
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        MockPlayer mock = new MockPlayer(player, connection, channel);
        mocks.add(mock);
        JOINED_MOCKS.put(name, mock);
        LoaderTestHooks hooks = SeamTestMod.LOADER_HOOKS.get();
        hooks.setRemoteVersions(connection, remoteVersions);
        server.getPlayerList().placeNewPlayer(connection, player);
        Map<String, String> serverVersions = Services.PLATFORM.debugNetworkVersions();
        Set<ResourceLocation> channels = new LinkedHashSet<>();
        CLIENTBOUND_IDS.forEach((namespace, ids) -> {
            if (serverVersions.containsKey(namespace) && serverVersions.get(namespace).equals(
                    remoteVersions.get(namespace))) {
                channels.addAll(ids);
            }
        });
        hooks.registerClientChannels(player, channels);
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
