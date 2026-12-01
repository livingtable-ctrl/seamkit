package io.github.livingtablectrl.seamkit.testmod;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Test mod shared by both loaders. Hosts the GameTests that run against the real game. */
public final class SeamTestMod {
    public static final String MOD_ID = "seamkit_testmod";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private SeamTestMod() {}

    public static void init() {
        LOGGER.info("{} loaded", MOD_ID);
    }
}
