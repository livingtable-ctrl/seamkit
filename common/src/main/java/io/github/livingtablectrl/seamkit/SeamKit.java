package io.github.livingtablectrl.seamkit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Constants shared by every Seam Kit module. */
public final class SeamKit {
    /** The mod id of the kit. */
    public static final String MOD_ID = "seamkit";

    /** Logger for kit internals. Nothing is logged at startup. */
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private SeamKit() {}
}
