package io.github.livingtablectrl.seamkit.forge;

import io.github.livingtablectrl.seamkit.SeamKit;
import io.github.livingtablectrl.seamkit.platform.RunningServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Registers nothing and logs nothing. It only tracks the running server, which holds state and has no visible
 * effect, so {@code currentRegistryAccess()} works.
 */
@Mod(SeamKit.MOD_ID)
public final class SeamKitForge {
    /** Creates the mod and attaches the server tracking. */
    public SeamKitForge() {
        MinecraftForge.EVENT_BUS.addListener((ServerStartingEvent e) -> RunningServer.set(e.getServer()));
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> RunningServer.clearIf(e.getServer()));
    }
}
