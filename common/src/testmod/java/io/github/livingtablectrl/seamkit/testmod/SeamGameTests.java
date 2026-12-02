package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.component.DataComponents;
import io.github.livingtablectrl.seamkit.component.vanilla.DyedItemColor;
import io.github.livingtablectrl.seamkit.component.vanilla.Filterable;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemContainerContents;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemEnchantments;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemLore;
import io.github.livingtablectrl.seamkit.component.vanilla.WrittenBookContent;
import io.github.livingtablectrl.seamkit.platform.Services;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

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

    private static ItemEnchantments enchantments(Enchantment enchantment, int level) {
        ItemEnchantments.Mutable mutable = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        mutable.set(BuiltInRegistries.ENCHANTMENT.wrapAsHolder(enchantment), level);
        return mutable.toImmutable();
    }
}
