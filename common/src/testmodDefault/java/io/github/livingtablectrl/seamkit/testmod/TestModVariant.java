package io.github.livingtablectrl.seamkit.testmod;

import io.github.livingtablectrl.seamkit.network.PayloadRegistrar;

/**
 * The test mod's build-time variant (R253), here the {@code default} one. The build compiles exactly one of
 * {@code common/src/testmodDefault/java} and {@code common/src/testmodAlt/java} into the test mod, chosen by
 * {@code -Ptestmod.variant=<default|alt>} (absent means {@code default}).
 *
 * <p>The default variant adds no payload, so the test mod's payload set and channel version are the ones the
 * GameTests and CI's checks write out.
 */
public final class TestModVariant {
    /** The variant's name. */
    public static final String NAME = "default";

    private TestModVariant() {}

    /**
     * Registers the variant's extra payloads in the test mod's namespace: none.
     *
     * @param registrar the test mod's {@code seamkit_testmod} registrar
     */
    static void registerExtraPayloads(PayloadRegistrar registrar) {
        // The default variant has no extra payload.
    }
}
