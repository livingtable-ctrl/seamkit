package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.SeamKit;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/**
 * GameTests registered by both loaders. All use the empty 3x3x3 structure.
 *
 * <p>The template is a bare name on purpose: Forge only accepts a namespace through a Forge-only annotation
 * attribute, so loader-neutral tests share {@code empty} and keep every test in this one class (Forge prefixes
 * the template with the lowercase class name).
 */
public class SeamGameTests {
    @GameTest(template = "empty")
    public static void kitLoads(GameTestHelper h) {
        h.assertTrue(SeamKit.MOD_ID.equals("seamkit"), "mod id should be seamkit");
        h.succeed();
    }
}
