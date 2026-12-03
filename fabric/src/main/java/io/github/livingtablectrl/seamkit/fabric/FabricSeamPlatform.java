package io.github.livingtablectrl.seamkit.fabric;

import io.github.livingtablectrl.seamkit.platform.NetworkBackend;
import io.github.livingtablectrl.seamkit.platform.RunningServer;
import io.github.livingtablectrl.seamkit.platform.SeamPlatform;
import io.github.livingtablectrl.seamkit.platform.UnavailableNetworkBackend;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;

/** Fabric implementation, loaded through {@code META-INF/services}. */
public final class FabricSeamPlatform implements SeamPlatform {
    /** The start of vanilla's message for a write to a frozen registry ({@code MappedRegistry#validateWrite}). */
    private static final String FROZEN = "Registry is already frozen";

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

    /** Not written yet for this loader: {@link UnavailableNetworkBackend} until its real backend replaces it. */
    @Override
    public NetworkBackend network() {
        return UnavailableNetworkBackend.INSTANCE;
    }

    /** Always empty: {@link UnavailableNetworkBackend} creates no channels. */
    @Override
    public Map<String, String> debugNetworkVersions() {
        return Map.of();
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

    /**
     * Registers at once. Fabric freezes the built-in registries when the server (or client) starts, after every
     * {@code onInitialize}; a call after that gets {@code false}.
     */
    @Override
    public boolean registerLootFunctionType(ResourceLocation id, LootItemFunctionType type) {
        return registerUnlessFrozen(BuiltInRegistries.LOOT_FUNCTION_TYPE, id, type);
    }

    /**
     * Registers a value, or returns false when the registry is frozen.
     *
     * @param registry the registry
     * @param id the id
     * @param value the value
     * @param <T> the value type
     * @return true if registered; false if the registry is frozen and nothing was changed
     */
    static <T> boolean registerUnlessFrozen(Registry<T> registry, ResourceLocation id, T value) {
        try {
            Registry.register(registry, id, value);
            return true;
        } catch (IllegalStateException e) {
            // A frozen registry refuses the write before changing anything, so nothing is half-registered.
            String message = e.getMessage();
            if (message != null && message.startsWith(FROZEN)) {
                return false;
            }
            throw e;
        }
    }
}
