package io.github.livingtablectrl.seamkit.component;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

/** Static, thread-safe tables behind {@link Components}: registered types, per-item defaults, warn-once state. */
final class ComponentRegistry {
    private static final Map<ResourceLocation, DataComponentType<?>> TYPES = new ConcurrentHashMap<>();
    private static final Map<Item, Map<DataComponentType<?>, Object>> DEFAULTS = new ConcurrentHashMap<>();
    private static final Set<ResourceLocation> DECODE_WARNED = ConcurrentHashMap.newKeySet();
    private static final AtomicBoolean NON_COMPOUND_WARNED = new AtomicBoolean();
    /** Ids (or, for a type never registered, the type itself) whose copy failure was already warned about. */
    private static final Set<Object> COPY_WARNED = ConcurrentHashMap.newKeySet();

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

    /**
     * Looks a type up by id: a type registered with {@link Components#register}, or a {@link DataComponents} constant
     * for a {@code minecraft} id. Reads only; loading {@link DataComponents} registers nothing.
     *
     * @param id the component id
     * @return the type, or null when no type has that id
     */
    @Nullable
    static DataComponentType<?> byId(ResourceLocation id) {
        DataComponentType<?> registered = TYPES.get(id);
        return registered != null ? registered : VanillaIds.BY_ID.get(id);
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

    /**
     * Returns true the first time it is called for this type's id (or, for a type never registered, for this type).
     *
     * @param type the component type whose value could not be copied
     * @return true if the caller should log the one WARN
     */
    static boolean markCopyWarned(DataComponentType<?> type) {
        return COPY_WARNED.add(copyWarnKey(type));
    }

    /**
     * Whether {@link #markCopyWarned} was already called for this type. For tests that check a WARN was logged.
     *
     * @param type the component type
     * @return true if the type's one WARN has been used
     */
    static boolean isCopyWarned(DataComponentType<?> type) {
        return COPY_WARNED.contains(copyWarnKey(type));
    }

    /**
     * Test-only: forgets the type's copy WARN, so a test can watch for the next one. Never called by the kit itself.
     *
     * @param type the component type
     */
    static void resetCopyWarnedForTest(DataComponentType<?> type) {
        COPY_WARNED.remove(copyWarnKey(type));
    }

    private static Object copyWarnKey(DataComponentType<?> type) {
        ResourceLocation id = type.idOrNull();
        return id != null ? id : type;
    }

    /** The {@link DataComponents} constants by id, read once from that class's public static fields. */
    private static final class VanillaIds {
        static final Map<ResourceLocation, DataComponentType<?>> BY_ID = scan();

        private VanillaIds() {}

        private static Map<ResourceLocation, DataComponentType<?>> scan() {
            Map<ResourceLocation, DataComponentType<?>> byId = new HashMap<>();
            for (Field field : DataComponents.class.getFields()) {
                int mods = field.getModifiers();
                if (Modifier.isStatic(mods) && field.getType() == DataComponentType.class) {
                    try {
                        DataComponentType<?> type = (DataComponentType<?>) field.get(null);
                        byId.put(type.id(), type);
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException("Cannot read DataComponents." + field.getName(), e);
                    }
                }
            }
            return Map.copyOf(byId);
        }
    }
}
