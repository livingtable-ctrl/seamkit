package io.github.livingtablectrl.seamkit.bystander.forge;

import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The bystander mod on Forge (Task 18, R257): a mod that does not use Seam Kit, for CI's {@code vanilla} network
 * compatibility case. It logs one line and registers nothing: no blocks, items, channels, tiers or datapack registries.
 * Test helper, never shipped.
 */
@Mod("seamkit_bystander")
public final class SeamBystanderForge {
    private static final Logger LOGGER = LoggerFactory.getLogger("seamkit_bystander");

    /** Logs {@code SEAMKIT_BYSTANDER loaded}; nothing else. */
    public SeamBystanderForge() {
        LOGGER.info("SEAMKIT_BYSTANDER loaded");
    }
}
