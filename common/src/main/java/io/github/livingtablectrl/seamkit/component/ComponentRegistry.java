package io.github.livingtablectrl.seamkit.component;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/** Static, thread-safe tables behind {@link Components}: registered types, per-item defaults, warn-once state. */
final class ComponentRegistry {
    private static final Map<ResourceLocation, DataComponentType<?>> TYPES = new ConcurrentHashMap<>();
    private static final Map<Item, Map<DataComponentType<?>, Object>> DEFAULTS = new ConcurrentHashMap<>();
    private static final Set<ResourceLocation> DECODE_WARNED = ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean NON_COMPOUND_WARNED = new AtomicBoolean();

    private ComponentRegistry() {}

    static void register(ResourceLocation id, DataComponentType<?> type) {
        if (TYPES.putIfAbsent(id, type) != null) {
            throw new IllegalStateException("Duplicate data component id: " + id);
        }
        type.bind(id);
    }

    static void setDefault(Item item, DataComponentType<?> type, Object value) {
        DEFAULTS.computeIfAbsent(item, i -> new ConcurrentHashMap<>()).put(type, value);
    }

    static Object defaultFor(Item item, DataComponentType<?> type) {
        Map<DataComponentType<?>, Object> perItem = DEFAULTS.get(item);
        return perItem == null ? null : perItem.get(type);
    }

    /** Returns true the first time it is called for this id. */
    static boolean markDecodeWarned(ResourceLocation id) {
        return DECODE_WARNED.add(id);
    }

    /**
     * Whether {@link #markDecodeWarned} was already called for this id. For tests that check a WARN was logged.
     *
     * @param id the component id
     * @return true if the id's one WARN has been used
     */
    static boolean isDecodeWarned(ResourceLocation id) {
        return DECODE_WARNED.contains(id);
    }

    /**
     * Test-only: forgets the id's WARN, so a test can watch for the next one. Never called by the kit itself.
     *
     * @param id the component id
     */
    static void resetDecodeWarnedForTest(ResourceLocation id) {
        DECODE_WARNED.remove(id);
    }

    /** Returns true the first time it is called in this process. */
    static boolean markNonCompoundWarned() {
        return NON_COMPOUND_WARNED.compareAndSet(false, true);
    }
}
