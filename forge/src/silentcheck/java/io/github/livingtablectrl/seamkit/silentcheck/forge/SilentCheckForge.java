package io.github.livingtablectrl.seamkit.silentcheck.forge;

import io.github.livingtablectrl.seamkit.silentcheck.SilentCheckDump;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkInstance;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegistryManager;
import net.minecraftforge.registries.tags.ITagManager;

/**
 * The silentCheck helper mod on Forge: dumps the server's state once it has started ({@link SilentCheckDump}). Two
 * lists Forge 47 has no public method for are read here by reflection (owner decision 2, R233, R248), the one place
 * reflection is used, read-only: the channel list from {@code NetworkRegistry.instances}, and every Forge registry,
 * those without a vanilla wrapper included, from {@code RegistryManager.ACTIVE}'s {@code registries}. Anything
 * missing or of the wrong type throws, naming what it is, so the dump's {@code error.txt} says so; there is no
 * fallback.
 */
@Mod("seamkit_silentcheck")
public final class SilentCheckForge implements SilentCheckDump.LoaderView {
    /** Attaches the dump to the server-started event; nothing else. */
    public SilentCheckForge() {
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event) -> SilentCheckDump.run(event.getServer(),
                this));
    }

    /**
     * One line {@code channel <name> <version>} per entry of {@code NetworkRegistry.instances} (R233), copied under
     * the map's own lock, the version read from {@code NetworkInstance.getNetworkProtocolVersion()}.
     */
    @Override
    public List<String> channels() throws ReflectiveOperationException {
        Object value = field(NetworkRegistry.class, "instances").get(null);
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalStateException("NetworkRegistry.instances is not a Map but "
                    + (value == null ? "null" : value.getClass().getName()));
        }
        Map<?, ?> copy;
        // A Collections.synchronizedMap: copying it is safe only under its own lock.
        synchronized (map) {
            copy = new HashMap<>(map);
        }
        Method version;
        try {
            version = NetworkInstance.class.getDeclaredMethod("getNetworkProtocolVersion");
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("NetworkInstance has no method getNetworkProtocolVersion()", e);
        }
        version.setAccessible(true);
        List<String> lines = new ArrayList<>();
        for (Map.Entry<?, ?> entry : copy.entrySet()) {
            if (!(entry.getValue() instanceof NetworkInstance instance)) {
                throw new IllegalStateException("NetworkRegistry.instances holds a "
                        + (entry.getValue() == null ? "null" : entry.getValue().getClass().getName())
                        + " for " + entry.getKey() + ", not a NetworkInstance");
            }
            Object protocol = version.invoke(instance);
            if (!(protocol instanceof String text)) {
                throw new IllegalStateException("NetworkInstance.getNetworkProtocolVersion() returned "
                        + (protocol == null ? "null" : protocol.getClass().getName()) + " for " + entry.getKey());
            }
            lines.add("channel " + entry.getKey() + " " + text);
        }
        return lines;
    }

    /**
     * Every registry in {@code RegistryManager.ACTIVE}'s {@code registries} map (R248), with its keys and its tags
     * with their entries (R250); the dump skips the ids it already wrote from the vanilla registries.
     */
    @Override
    public List<SilentCheckDump.ExtraRegistry> extraRegistries() throws ReflectiveOperationException {
        Object value = field(RegistryManager.class, "registries").get(RegistryManager.ACTIVE);
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalStateException("RegistryManager.registries is not a Map but "
                    + (value == null ? "null" : value.getClass().getName()));
        }
        // Filled during mod loading and not changed after the server has started; copied before it is read.
        Map<?, ?> copy = new HashMap<>(map);
        List<SilentCheckDump.ExtraRegistry> out = new ArrayList<>();
        for (Map.Entry<?, ?> entry : copy.entrySet()) {
            if (!(entry.getKey() instanceof ResourceLocation id)
                    || !(entry.getValue() instanceof ForgeRegistry<?> registry)) {
                throw new IllegalStateException("RegistryManager.registries holds " + describe(entry.getKey())
                        + " -> " + describe(entry.getValue()) + ", not ResourceLocation -> ForgeRegistry");
            }
            out.add(extra(id, registry));
        }
        return out;
    }

    /**
     * One Forge registry's keys, and its tags (from its tag manager, when it has one) each with the keys of its
     * entries; an entry the registry has no key for throws, naming the tag.
     */
    private static <V> SilentCheckDump.ExtraRegistry extra(ResourceLocation id, ForgeRegistry<V> registry) {
        Map<ResourceLocation, Collection<ResourceLocation>> tags = new TreeMap<>();
        ITagManager<V> manager = registry.tags();
        if (manager != null) {
            manager.getTagNames().forEach(tag -> {
                List<ResourceLocation> members = new ArrayList<>();
                for (V value : manager.getTag(tag)) {
                    ResourceLocation key = registry.getKey(value);
                    if (key == null) {
                        throw new IllegalStateException("Tag #" + tag.location() + " of Forge registry " + id
                                + " holds an entry without a key");
                    }
                    members.add(key);
                }
                tags.put(tag.location(), members);
            });
        }
        return new SilentCheckDump.ExtraRegistry(id, List.copyOf(registry.getKeys()), tags);
    }

    /** Whether Forge's mod list has the mod {@code seamkit}. */
    @Override
    public boolean kitLoaded() {
        return ModList.get().isLoaded("seamkit");
    }

    /**
     * The declared field {@code name} of {@code owner}, made accessible; a missing field throws an
     * {@link IllegalStateException} naming the class and the field, with the lookup's exception as its cause.
     */
    private static Field field(Class<?> owner, String name) {
        Field field;
        try {
            field = owner.getDeclaredField(name);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(owner.getSimpleName() + "." + name + " is missing: " + owner.getName()
                    + " has no field " + name, e);
        }
        field.setAccessible(true);
        return field;
    }

    /** A map key or value for an error message: its class name, or {@code null}. */
    private static String describe(Object value) {
        return value == null ? "null" : value.getClass().getName();
    }
}
