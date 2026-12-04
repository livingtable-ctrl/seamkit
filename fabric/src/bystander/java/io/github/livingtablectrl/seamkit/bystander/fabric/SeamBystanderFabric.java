package io.github.livingtablectrl.seamkit.bystander.fabric;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The bystander mod on Fabric (Task 18, R257): a mod that does not use Seam Kit, for CI's {@code vanilla} network
 * compatibility case. It logs one line and registers nothing: no blocks, items, channels or datapack registries. Test
 * helper, never shipped.
 */
public final class SeamBystanderFabric implements ModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("seamkit_bystander");

    /** Creates the entrypoint; Fabric Loader calls this. */
    public SeamBystanderFabric() {}

    /** Logs {@code SEAMKIT_BYSTANDER loaded}; nothing else. */
    @Override
    public void onInitialize() {
        LOGGER.info("SEAMKIT_BYSTANDER loaded");
    }
}
