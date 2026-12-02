package io.github.livingtablectrl.seamkit.platform;

import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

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
}
