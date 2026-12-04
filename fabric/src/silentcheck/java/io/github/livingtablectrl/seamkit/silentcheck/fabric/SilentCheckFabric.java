package io.github.livingtablectrl.seamkit.silentcheck.fabric;

import io.github.livingtablectrl.seamkit.silentcheck.SilentCheckDump;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerLoginNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;

/**
 * The silentCheck helper mod on Fabric: dumps the server's state once it has started ({@link SilentCheckDump}). The
 * channels are Fabric API's global receivers: {@code channel play <id>} for play and {@code channel login <id>} for
 * login.
 */
public final class SilentCheckFabric implements DedicatedServerModInitializer, SilentCheckDump.LoaderView {
    /** Attaches the dump to Fabric API's server-started event; nothing else. */
    @Override
    public void onInitializeServer() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> SilentCheckDump.run(server, this));
    }

    /** {@code channel play <id>} per global play receiver and {@code channel login <id>} per global login one. */
    @Override
    public List<String> channels() {
        List<String> lines = new ArrayList<>();
        ServerPlayNetworking.getGlobalReceivers().forEach(id -> lines.add("channel play " + id));
        ServerLoginNetworking.getGlobalReceivers().forEach(id -> lines.add("channel login " + id));
        return lines;
    }

    /** None: Fabric has no registry store of its own; the dump reads the vanilla registries. */
    @Override
    public List<SilentCheckDump.ExtraRegistry> extraRegistries() {
        return List.of();
    }

    /** Whether Fabric Loader has the mod {@code seamkit} loaded. */
    @Override
    public boolean kitLoaded() {
        return FabricLoader.getInstance().isModLoaded("seamkit");
    }
}
