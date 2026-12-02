package io.github.livingtablectrl.seamkit.component;

import io.github.livingtablectrl.seamkit.platform.Services;

/**
 * Opt-in switches for the kit's loot functions. The kit registers nothing in the loot function registry until a mod
 * asks here, so a pack where no mod uses it has exactly vanilla's loot function types.
 */
public final class SeamLoot {
    private static final LootFunctionOptIn COPY_COMPONENTS =
            new LootFunctionOptIn("SeamLoot.enableCopyComponents()", CopyComponentsFunction.ID,
                    CopyComponentsFunction.COPY_COMPONENTS_TYPE);

    private SeamLoot() {}

    /**
     * Registers the {@code seamkit:copy_components} loot function type ({@link CopyComponentsFunction}), so loot
     * tables can use it. Logs nothing.
     *
     * <p>When to call it:
     * <ul>
     *   <li><b>Forge:</b> in your mod's constructor, before the registry events. The type is registered in the
     *   kit's own {@code RegisterEvent} for the loot function registry.</li>
     *   <li><b>Fabric:</b> in your {@code ModInitializer#onInitialize}. The type is registered at once.</li>
     * </ul>
     *
     * <p>An unknown component id in a {@code seamkit:copy_components} {@code include} or {@code exclude} list makes
     * the whole loot table fail to load, as in 1.21, so do not list ids from optional mods.
     *
     * <p>Safe to call from several mods and threads: the first call registers, and every later call does nothing,
     * at any time, even after the window has closed.
     *
     * @throws IllegalStateException if the type is not registered yet and it is too late to register it (after the
     *     loot function registry event on Forge, or after the registries were frozen on Fabric); nothing is
     *     registered then, and the message says when to call it
     */
    public static void enableCopyComponents() {
        COPY_COMPONENTS.enable(Services.PLATFORM::registerLootFunctionType);
    }

    /**
     * Whether {@link #enableCopyComponents()} has succeeded in this process. For tests.
     *
     * @return true once enabled
     */
    static boolean isCopyComponentsEnabled() {
        return COPY_COMPONENTS.isEnabled();
    }
}
