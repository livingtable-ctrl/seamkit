package io.github.livingtablectrl.seamkit.forge.planted;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.registries.RegisterEvent;
import org.slf4j.LoggerFactory;

/**
 * PLANTED FAULT for silentCheck (R238), never in a normal build: forge/build.gradle compiles this into the kit only
 * with {@code -Pseamkit.plantEagerRegistration}, and root build.gradle then refuses every publish task. With no API
 * call, at the item registry event, it registers the item {@code seamkit:planted} and the channel
 * {@code seamkit:planted} and logs {@code SEAMKIT_PLANTED eager registration}: exactly what the zero-effect rule
 * forbids, so {@code :forge:silentCheck} must fail.
 */
@Mod.EventBusSubscriber(modid = "seamkit", bus = Mod.EventBusSubscriber.Bus.MOD)
public final class PlantedEagerRegistration {
    private static final ResourceLocation ID = new ResourceLocation("seamkit", "planted");

    private PlantedEagerRegistration() {}

    /** Registers the planted item and channel, and logs the planted line, during the item registry event. */
    @SubscribeEvent
    public static void onRegister(RegisterEvent event) {
        if (!event.getRegistryKey().equals(Registries.ITEM)) {
            return;
        }
        event.register(Registries.ITEM, ID, () -> new Item(new Item.Properties()));
        NetworkRegistry.newSimpleChannel(ID, () -> "1", "1"::equals, "1"::equals);
        LoggerFactory.getLogger("seamkit").info("SEAMKIT_PLANTED eager registration");
    }
}
