package io.github.livingtablectrl.seamkit.component;

import com.google.common.collect.ImmutableList;
import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSyntaxException;
import io.github.livingtablectrl.seamkit.SeamKit;
import io.github.livingtablectrl.seamkit.compat.Ids;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.ResourceLocationException;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctionType;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;

/**
 * The loot function that copies a block entity's implicit components onto the dropped item: the 1.20.1 stand-in for
 * 1.21's {@code CopyComponentsFunction}, with the same {@link Source}, {@link #copyComponents} and {@link Builder}.
 *
 * <p>Its id is {@code seamkit:copy_components}, and it exists only after a mod calls
 * {@link SeamLoot#enableCopyComponents}; loading this class registers nothing. In a loot table:
 *
 * <pre>{@code
 * {"function": "seamkit:copy_components", "source": "block_entity",
 *  "include": ["mymod:note"], "exclude": ["minecraft:custom_name"]}
 * }</pre>
 *
 * <p>{@code source} is required and must be {@code "block_entity"}. {@code include} and {@code exclude} are optional
 * arrays of component ids (kit types and {@link DataComponents} {@code minecraft:} ids); a collected component is
 * copied when there is no include list or it is in it, and it is not in the exclude list. Conditions work as for
 * any conditional function. The function applies when the loot context has a block entity that implements
 * {@link SeamImplicitComponents}, and otherwise returns the stack unchanged. Values are written as
 * {@link BlockEntityComponents#collectToItem} writes them: defaults are not written, and a value that cannot be
 * written is skipped with one WARN per id, never thrown.
 *
 * <p>An unknown id in {@code include} or {@code exclude} is a parse error, so the whole loot table fails to load,
 * as in 1.21. Do not list ids from optional mods that may be missing.
 */
public final class CopyComponentsFunction extends LootItemConditionalFunction {
    /** The id the type is registered under once a mod opts in. */
    static final ResourceLocation ID = Ids.of(SeamKit.MOD_ID, "copy_components");

    /**
     * The function type. Created here, but registered (as {@code seamkit:copy_components}) only by
     * {@link SeamLoot#enableCopyComponents}.
     */
    public static final LootItemFunctionType COPY_COMPONENTS_TYPE = new LootItemFunctionType(new Serializer());

    private final Source source;
    @Nullable
    private final List<DataComponentType<?>> include;
    @Nullable
    private final List<DataComponentType<?>> exclude;

    CopyComponentsFunction(LootItemCondition[] conditions, Source source,
            @Nullable List<DataComponentType<?>> include, @Nullable List<DataComponentType<?>> exclude) {
        super(conditions);
        this.source = source;
        this.include = include == null ? null : List.copyOf(include);
        this.exclude = exclude == null ? null : List.copyOf(exclude);
    }

    /**
     * Starts a builder. 1.21: {@code CopyComponentsFunction.copyComponents(Source)}.
     *
     * @param source where the components come from
     * @return a new builder
     */
    public static Builder copyComponents(Source source) {
        return new Builder(source);
    }

    @Override
    public LootItemFunctionType getType() {
        return COPY_COMPONENTS_TYPE;
    }

    @Override
    public Set<LootContextParam<?>> getReferencedContextParams() {
        return Set.of(LootContextParams.BLOCK_ENTITY);
    }

    @Override
    protected ItemStack run(ItemStack stack, LootContext context) {
        return copyFrom(context.getParamOrNull(LootContextParams.BLOCK_ENTITY), stack);
    }

    /** The copy itself, apart from the loot context. Package-private so unit tests can drive it. */
    ItemStack copyFrom(@Nullable BlockEntity be, ItemStack stack) {
        if (be instanceof SeamImplicitComponents implicit) {
            BlockEntityComponents.copyCollected(be, implicit, stack, this::copies);
        }
        return stack;
    }

    private boolean copies(DataComponentType<?> type) {
        return (include == null || include.contains(type)) && (exclude == null || !exclude.contains(type));
    }

    /** Where the components come from. 1.21 has this one source too. */
    public enum Source implements StringRepresentable {
        /** The block entity of the broken block ({@code LootContextParams.BLOCK_ENTITY}). */
        BLOCK_ENTITY("block_entity");

        private final String name;

        Source(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /** Builds a {@link CopyComponentsFunction}. 1.21: {@code CopyComponentsFunction.Builder}. */
    public static class Builder extends LootItemConditionalFunction.Builder<Builder> {
        private final Source source;
        @Nullable
        private ImmutableList.Builder<DataComponentType<?>> include;
        @Nullable
        private ImmutableList.Builder<DataComponentType<?>> exclude;

        Builder(Source source) {
            this.source = source;
        }

        /**
         * Adds a type to the include list. Once a type is included, only included types are copied.
         *
         * @param type the type
         * @return this builder
         */
        public Builder include(DataComponentType<?> type) {
            if (include == null) {
                include = ImmutableList.builder();
            }
            include.add(type);
            return this;
        }

        /**
         * Adds a type to the exclude list. Excluded types are never copied.
         *
         * @param type the type
         * @return this builder
         */
        public Builder exclude(DataComponentType<?> type) {
            if (exclude == null) {
                exclude = ImmutableList.builder();
            }
            exclude.add(type);
            return this;
        }

        @Override
        protected Builder getThis() {
            return this;
        }

        @Override
        public LootItemFunction build() {
            return new CopyComponentsFunction(getConditions(), source,
                    include == null ? null : include.build(), exclude == null ? null : exclude.build());
        }
    }

    /** The Gson serializer: 1.20.1 loot functions are read with Gson, not a codec. */
    static final class Serializer extends LootItemConditionalFunction.Serializer<CopyComponentsFunction> {
        @Override
        public void serialize(JsonObject json, CopyComponentsFunction function, JsonSerializationContext context) {
            super.serialize(json, function, context);
            json.addProperty("source", function.source.getSerializedName());
            if (function.include != null) {
                json.add("include", writeIds("include", function.include));
            }
            if (function.exclude != null) {
                json.add("exclude", writeIds("exclude", function.exclude));
            }
        }

        @Override
        public CopyComponentsFunction deserialize(JsonObject json, JsonDeserializationContext context,
                LootItemCondition[] conditions) {
            return new CopyComponentsFunction(conditions, readSource(json), readIds(json, "include"),
                    readIds(json, "exclude"));
        }

        private static JsonArray writeIds(String key, List<DataComponentType<?>> types) {
            JsonArray array = new JsonArray();
            for (DataComponentType<?> type : types) {
                ResourceLocation id = type.idOrNull();
                if (id == null) {
                    throw new IllegalStateException(ID + ": cannot write \"" + key + "\": it holds a data component "
                            + "type that was never registered (" + type + "); register it with Components.register");
                }
                array.add(id.toString());
            }
            return array;
        }

        private static Source readSource(JsonObject json) {
            JsonElement element = json.get("source");
            if (element == null) {
                throw new JsonSyntaxException(ID + ": missing \"source\"; expected \"block_entity\"");
            }
            if (element instanceof JsonPrimitive primitive && primitive.isString()) {
                String name = primitive.getAsString();
                for (Source source : Source.values()) {
                    if (source.getSerializedName().equals(name)) {
                        return source;
                    }
                }
            }
            throw new JsonSyntaxException(ID + ": unknown \"source\" " + element + "; expected \"block_entity\"");
        }

        @Nullable
        private static List<DataComponentType<?>> readIds(JsonObject json, String key) {
            JsonElement element = json.get(key);
            if (element == null) {
                return null;
            }
            if (!(element instanceof JsonArray array)) {
                throw new JsonSyntaxException(ID + ": \"" + key + "\" must be an array of component ids, was "
                        + element);
            }
            List<DataComponentType<?>> types = new ArrayList<>(array.size());
            for (JsonElement entry : array) {
                if (!(entry instanceof JsonPrimitive primitive) || !primitive.isString()) {
                    throw new JsonSyntaxException(ID + ": \"" + key + "\" entries must be component id strings, was "
                            + entry);
                }
                types.add(resolve(key, primitive.getAsString()));
            }
            return types;
        }

        private static DataComponentType<?> resolve(String key, String text) {
            ResourceLocation id;
            try {
                id = Ids.parse(text);
            } catch (ResourceLocationException e) {
                throw new JsonSyntaxException(ID + ": \"" + key + "\" holds an invalid component id \"" + text
                        + "\"", e);
            }
            DataComponentType<?> type = ComponentRegistry.byId(id);
            if (type == null) {
                throw new JsonSyntaxException(ID + ": \"" + key + "\" holds an unknown component id \"" + text
                        + "\"; is the mod that registers it installed?");
            }
            return type;
        }
    }
}
