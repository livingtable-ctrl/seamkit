package io.github.livingtablectrl.seamkit.forge;

import io.github.livingtablectrl.seamkit.SeamKit;
import io.github.livingtablectrl.seamkit.platform.RunningServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

/**
 * Registers nothing and logs nothing. It only tracks the running server, which holds state and has no visible
 * effect, so {@code currentRegistryAccess()} works; records when the loot function registry event has passed, so
 * a late {@code SeamLoot.enableCopyComponents} gets a clear error; and freezes payload registration at the first
 * registry event, which creates channels and attaches listeners only when some mod registered payloads.
 */
@Mod(SeamKit.MOD_ID)
public final class SeamKitForge {
    /** Creates the mod and attaches the read-only server tracking, the registry-event watch and the network freeze. */
    public SeamKitForge() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ForgeSeamPlatform.watchLootFunctionEvent(modBus);
        ForgeNetworkBackend.INSTANCE.watchFreeze(modBus);
        MinecraftForge.EVENT_BUS.addListener((ServerStartingEvent e) -> RunningServer.set(e.getServer()));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> RunningServer.clearIf(e.getServer()));
    }
}
