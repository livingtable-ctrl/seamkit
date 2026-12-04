package io.github.livingtablectrl.seamkit.fabric.planted;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import org.slf4j.LoggerFactory;

/**
 * PLANTED FAULT for silentCheck (R238), never in a normal build: fabric/build.gradle compiles this into the kit, and
 * adds it to the built fabric.mod.json as a second {@code main} entrypoint, only with
 * {@code -Pseamkit.plantEagerRegistration}; root build.gradle then refuses every publish task. With no API call, at
 * startup, it registers the item {@code seamkit:planted} and a play receiver on the channel {@code seamkit:planted}
 * and logs {@code SEAMKIT_PLANTED eager registration}: exactly what the zero-effect rule forbids, so
 * {@code :fabric:silentCheck} must fail.
 */
public final class PlantedEagerRegistration implements ModInitializer {
    private static final ResourceLocation ID = new ResourceLocation("seamkit", "planted");

    /** Created by Fabric Loader, as the planted {@code main} entrypoint. */
    public PlantedEagerRegistration() {}

    /** Registers the planted item and play receiver, and logs the planted line, with no API call. */
    @Override
    public void onInitialize() {
        Registry.register(BuiltInRegistries.ITEM, ID, new Item(new Item.Properties()));
        ServerPlayNetworking.registerGlobalReceiver(ID, (server, player, handler, buf, responseSender) -> { });
        LoggerFactory.getLogger("seamkit").info("SEAMKIT_PLANTED eager registration");
    }
}
