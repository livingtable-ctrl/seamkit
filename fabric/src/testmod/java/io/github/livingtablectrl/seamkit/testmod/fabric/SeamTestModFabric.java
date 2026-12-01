package io.github.livingtablectrl.seamkit.testmod.fabric;

import io.github.livingtablectrl.seamkit.testmod.SeamTestMod;
import net.fabricmc.api.ModInitializer;

public final class SeamTestModFabric implements ModInitializer {
    @Override
    public void onInitialize() {
        SeamTestMod.init();
    }
}
