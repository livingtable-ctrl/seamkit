package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.platform.Services;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
}
