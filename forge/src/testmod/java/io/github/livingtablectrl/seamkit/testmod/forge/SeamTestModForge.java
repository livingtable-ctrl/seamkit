package io.github.livingtablectrl.seamkit.testmod.forge;

import io.github.livingtablectrl.seamkit.testmod.SeamGameTests;
import io.github.livingtablectrl.seamkit.testmod.SeamTestMod;
import net.minecraftforge.event.RegisterGameTestsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod(SeamTestMod.MOD_ID)
public final class SeamTestModForge {
    public SeamTestModForge() {
        SeamTestMod.init();
    }

    @Mod.EventBusSubscriber(modid = SeamTestMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Events {
        private Events() {}

        @SubscribeEvent
        public static void registerGameTests(RegisterGameTestsEvent event) {
            event.register(SeamGameTests.class);
        }
    }
}
