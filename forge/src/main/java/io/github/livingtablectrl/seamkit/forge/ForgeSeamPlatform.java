package io.github.livingtablectrl.seamkit.forge;

import io.github.livingtablectrl.seamkit.SeamKit;
import io.github.livingtablectrl.seamkit.platform.NetworkBackend;
import io.github.livingtablectrl.seamkit.platform.RunningServer;
import io.github.livingtablectrl.seamkit.platform.SeamPlatform;
import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModContainer;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.javafmlmod.FMLModContainer;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.fml.loading.LoadingModList;
import net.minecraftforge.registries.RegisterEvent;

/** Forge implementation, loaded through {@code META-INF/services}. */
public final class ForgeSeamPlatform implements SeamPlatform {
    /** Guards the loot function fields below. */
    private static final Object LOOT_LOCK = new Object();
    /** Set when the kit's bus has seen the loot function {@code RegisterEvent}: from then on it is too late. */
    private static boolean lootEventPassed;
    /** The type a mod opted in to, or null. Set at most once (the common opt-in state calls this once). */
    @Nullable
    private static Pending lootPending;
    /** Whether {@link #lootPending} has been registered. */
    private static boolean lootRegistered;

    private record Pending(ResourceLocation id, LootItemFunctionType type) {}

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

    /** The one {@link ForgeNetworkBackend}. */
    @Override
    public NetworkBackend network() {
        return ForgeNetworkBackend.INSTANCE;
    }

    /** The namespace and hashed version of every channel {@link ForgeNetworkBackend} created. */
    @Override
    public Map<String, String> debugNetworkVersions() {
        return ForgeNetworkBackend.INSTANCE.versions();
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

    @Override
    @Nullable
    public FoodProperties foodProperties(ItemStack stack) {
        // Forge's stack-aware lookup from IForgeItemStack; null because no entity is eating.
        return stack.getFoodProperties(null);
    }

    /**
     * Attaches the registration listener to the kit's own mod event bus (looked up through {@link ModList}, so this
     * works even if the kit's constructor has not run yet under parallel mod construction), unless the loot function
     * registry event has already passed.
     */
    @Override
    public boolean registerLootFunctionType(ResourceLocation id, LootItemFunctionType type) {
        synchronized (LOOT_LOCK) {
            if (lootEventPassed) {
                return false;
            }
            IEventBus kitBus = kitEventBus();
            lootPending = new Pending(id, type);
            kitBus.addListener(EventPriority.NORMAL, false, RegisterEvent.class,
                    ForgeSeamPlatform::registerPendingLootFunction);
            return true;
        }
    }

    /**
     * Read-only startup hook, attached by {@link SeamKitForge}'s constructor: it records that the loot function
     * registry event has passed, so a later opt-in gets the clear "too late" error. It logs nothing and, when no mod
     * opted in, registers nothing (CLAUDE.md's exception for hooks that only read state).
     *
     * <p>It runs last on the kit's bus for that event. If a mod opted in on another thread while this very event was
     * being posted, the listener attached for it may have been added too late to see the event; the pending type is
     * then registered here, so a successful opt-in is never silently lost.
     *
     * @param kitBus the kit's mod event bus
     */
    static void watchLootFunctionEvent(IEventBus kitBus) {
        kitBus.addListener(EventPriority.LOWEST, false, RegisterEvent.class, ForgeSeamPlatform::onRegisterEvent);
    }

    private static void onRegisterEvent(RegisterEvent event) {
        if (!event.getRegistryKey().equals(Registries.LOOT_FUNCTION_TYPE)) {
            return;
        }
        synchronized (LOOT_LOCK) {
            lootEventPassed = true;
            registerPendingLootFunction(event);
        }
    }

    private static void registerPendingLootFunction(RegisterEvent event) {
        if (!event.getRegistryKey().equals(Registries.LOOT_FUNCTION_TYPE)) {
            return;
        }
        synchronized (LOOT_LOCK) {
            Pending pending = lootPending;
            if (pending == null || lootRegistered) {
                return;
            }
            event.register(Registries.LOOT_FUNCTION_TYPE, pending.id(), pending::type);
            lootRegistered = true;
        }
    }

    private static IEventBus kitEventBus() {
        Optional<? extends ModContainer> container = ModList.get().getModContainerById(SeamKit.MOD_ID);
        if (container.isPresent() && container.get() instanceof FMLModContainer fml) {
            return fml.getEventBus();
        }
        throw new IllegalStateException("Seam Kit's own mod container (" + SeamKit.MOD_ID
                + ") is missing or not a Java mod; cannot register its loot function type");
    }
}
