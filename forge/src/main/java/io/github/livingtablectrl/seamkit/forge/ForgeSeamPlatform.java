package io.github.livingtablectrl.seamkit.forge;

import io.github.livingtablectrl.seamkit.platform.RunningServer;
import io.github.livingtablectrl.seamkit.platform.SeamPlatform;
import java.util.Optional;
import net.minecraft.core.RegistryAccess;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.LoadingModList;

/** Forge implementation, loaded through {@code META-INF/services}. */
public final class ForgeSeamPlatform implements SeamPlatform {
    @Override
    public String loaderName() {
        return "forge";
    }

    @Override
    public boolean isPhysicalClient() {
        return FMLEnvironment.dist == Dist.CLIENT;
    }

    @Override
    public Optional<RegistryAccess> currentRegistryAccess() {
        return RunningServer.registryAccess(isPhysicalClient());
    }

    @Override
    public boolean isModLoaded(String modId) {
        ModList mods = ModList.get();
        if (mods != null) {
            return mods.isLoaded(modId);
        }
        // Before Forge has built its mod list, ask the list of discovered mod files instead.
        LoadingModList discovered = FMLLoader.getLoadingModList();
        return discovered != null && discovered.getModFileById(modId) != null;
    }
}
