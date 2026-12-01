package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.SeamKit;

/** Test mod shared by both loaders. Hosts the GameTests that run against the real game. */
public final class SeamTestMod {
    public static final String MOD_ID = "seamkit_testmod";

    private SeamTestMod() {}

    public static void init() {
        SeamKit.LOGGER.info("{} loaded", MOD_ID);
    }
}
