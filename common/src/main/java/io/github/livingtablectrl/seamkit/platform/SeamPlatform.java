package io.github.livingtablectrl.seamkit.platform;

import java.util.Map;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;

/** The few things the kit needs from the loader it runs on. One implementation per loader module. */
public interface SeamPlatform {
    /**
     * The loader name.
     *
     * @return {@code "forge"} or {@code "fabric"}
     */
    String loaderName();

    /**
     * Whether this is the physical client (including its integrated server).
     *
     * @return false on a dedicated server
     */
    boolean isPhysicalClient();

    /**
     * The registry access of the running server if there is one, otherwise the client connection's. Empty when
     * neither exists.
     *
     * @return the registry access, or empty when neither exists
     */
    Optional<RegistryAccess> currentRegistryAccess();

    /**
     * Whether a mod with this id is loaded. Internal: for the kit's own use (its tests and diagnostics), not a
     * stable API for other mods. It only reads loader state.
     *
     * <p>When the answer is valid: on Forge, from the moment mod discovery has finished (before Forge has built
     * its mod list the answer comes from the discovered mod files; a mod that is discovered but fails to load still
     * counts there). On Fabric, at any time after the loader has started, since Fabric knows every mod up front.
     *
     * @param modId the mod id to look up
     * @return true if the loader has that mod loaded
     */
    boolean isModLoaded(String modId);

    /**
     * The food properties of a stack, as the loader computes them. Internal: it backs
     * {@code DataComponents.FOOD} and is not a stable API for other mods.
     *
     * <p>On Forge this is the stack-aware {@code IForgeItemStack#getFoodProperties(null)}, so items that override it
     * per stack are honoured. On Fabric it is the item's {@code getFoodProperties()}.
     *
     * @param stack a non-empty stack
     * @return the properties, or null when the stack is not food
     */
    @Nullable
    FoodProperties foodProperties(ItemStack stack);

    /**
     * Registers a loot function type in the game's loot function registry. Internal: it backs
     * {@code SeamLoot.enableCopyComponents}, which calls it at most once and guards it; not a stable API for other
     * mods. Logs nothing.
     *
     * <p>On Fabric the type is registered at once. On Forge it is registered in the kit's own {@code RegisterEvent}
     * for the loot function registry, which this attaches to the kit's mod event bus.
     *
     * @param id the id
     * @param type the type
     * @return true if the type is registered, or will be in the coming registry event; false if it is too late
     *     (the registry is frozen, or its registry event has passed), in which case nothing was done
     */
    boolean registerLootFunctionType(ResourceLocation id, LootItemFunctionType type);

    /**
     * The loader's network backend. Internal: it backs {@code Payloads} and {@code PacketDistributor}; not a stable
     * API for other mods. Getting it creates nothing: no channel, listener or log line.
     *
     * @return the backend
     */
    NetworkBackend network();

    /**
     * The namespaces the network backend registered at its freeze point. Internal: for the kit's own tests; not a
     * stable API for other mods.
     *
     * @return namespace to hashed version, for every namespace registered; empty when there are none (no mod
     *     registered payloads, or the backend has not frozen yet)
     */
    Map<String, String> debugNetworkVersions();
}
