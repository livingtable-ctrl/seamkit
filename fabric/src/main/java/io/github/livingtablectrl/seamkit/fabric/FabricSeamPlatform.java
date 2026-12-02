package io.github.livingtablectrl.seamkit.fabric;

import io.github.livingtablectrl.seamkit.platform.RunningServer;
import io.github.livingtablectrl.seamkit.platform.SeamPlatform;
import java.util.Optional;
import javax.annotation.Nullable;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

/** Fabric implementation, loaded through {@code META-INF/services}. */
public final class FabricSeamPlatform implements SeamPlatform {
    @Override
    public String loaderName() {
        return "fabric";
    }

    @Override
    public boolean isPhysicalClient() {
        return FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;
    }

    @Override
    public Optional<RegistryAccess> currentRegistryAccess() {
        return RunningServer.registryAccess(isPhysicalClient());
    }

    @Override
    public boolean isModLoaded(String modId) {
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    @Override
    @Nullable
    public FoodProperties foodProperties(ItemStack stack) {
        return stack.getItem().getFoodProperties();
    }
}
