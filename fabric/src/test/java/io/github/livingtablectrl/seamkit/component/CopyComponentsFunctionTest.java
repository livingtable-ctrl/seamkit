package io.github.livingtablectrl.seamkit.component;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonSerializationContext;
import com.mojang.serialization.Codec;
import io.github.livingtablectrl.seamkit.compat.Ids;
import java.lang.reflect.Type;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.storage.loot.Deserializers;
import net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction;
import net.minecraft.world.level.storage.loot.functions.LootItemFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.ExplosionCondition;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The copy logic is driven through the package-private {@code copyFrom(BlockEntity, ItemStack)}: a real
 * {@code LootContext} needs a {@code ServerLevel}, which cannot be built in a unit test. The GameTests cover the
 * real loot path.
 */
class CopyComponentsFunctionTest {
    private static final String ROOT = "seamkit:components";

    static final DataComponentType<String> A =
            Components.register(Ids.of("seamkit_copytest", "a"), b -> b.persistent(Codec.STRING));
    static final DataComponentType<String> B =
            Components.register(Ids.of("seamkit_copytest", "b"), b -> b.persistent(Codec.STRING));
    static final DataComponentType<String> C =
            Components.register(Ids.of("seamkit_copytest", "c"), b -> b.persistent(Codec.STRING));

    private static Gson lootGson;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Components.registerDefault(Items.CHEST, C, "c-default");
        lootGson = Deserializers.createFunctionSerializer().create();
    }

    /** A chest-typed block entity whose collected components are given by the test. */
    static final class Source extends BlockEntity implements SeamImplicitComponents {
        private final Consumer<ComponentWriter> collector;

        Source(Consumer<ComponentWriter> collector) {
            super(BlockEntityType.CHEST, BlockPos.ZERO, Blocks.CHEST.defaultBlockState());
            this.collector = collector;
        }

        @Override
        public void applyImplicitComponents(ComponentReader in) {}

        @Override
        public void collectImplicitComponents(ComponentWriter out) {
            collector.accept(out);
        }
    }

    private static Source abc() {
        return new Source(out -> {
            out.set(A, "a");
            out.set(B, "b");
            out.set(C, "c");
        });
    }

    private static Set<String> copiedIds(LootItemFunction function, BlockEntity be) {
        ItemStack stack = new ItemStack(Items.CHEST);
        ItemStack result = ((CopyComponentsFunction) function).copyFrom(be, stack);
        assertSame(stack, result, "the stack is changed in place and returned");
        return stack.getTag() == null ? Set.of() : stack.getTag().getCompound(ROOT).getAllKeys();
    }

    private static CopyComponentsFunction.Builder builder() {
        return CopyComponentsFunction.copyComponents(CopyComponentsFunction.Source.BLOCK_ENTITY);
    }

    private static final JsonSerializationContext SER = new JsonSerializationContext() {
        @Override
        public JsonElement serialize(Object src) {
            return lootGson.toJsonTree(src);
        }

        @Override
        public JsonElement serialize(Object src, Type typeOfSrc) {
            return lootGson.toJsonTree(src, typeOfSrc);
        }
    };

    private static final JsonDeserializationContext DE = new JsonDeserializationContext() {
        @Override
        public <T> T deserialize(JsonElement json, Type typeOfT) {
            return lootGson.fromJson(json, typeOfT);
        }
    };

    @SuppressWarnings("unchecked")
    private static net.minecraft.world.level.storage.loot.Serializer<LootItemFunction> serializer() {
        return (net.minecraft.world.level.storage.loot.Serializer<LootItemFunction>)
                CopyComponentsFunction.COPY_COMPONENTS_TYPE.getSerializer();
    }

    private static LootItemFunction read(String json) {
        return serializer().deserialize(JsonParser.parseString(json).getAsJsonObject(), DE);
    }

    private static JsonObject write(LootItemFunction function) {
        JsonObject json = new JsonObject();
        serializer().serialize(json, function, SER);
        return json;
    }

    private static String rejectMessage(String json) {
        return assertThrows(JsonParseException.class, () -> read(json)).getMessage();
    }

    @Test
    void copyIncludeAndExclude() {
        Source be = abc();
        String a = "seamkit_copytest:a";
        String b = "seamkit_copytest:b";
        String c = "seamkit_copytest:c";
        assertEquals(Set.of(a, b, c), copiedIds(builder().build(), be), "neither list: everything");
        assertEquals(Set.of(a, b), copiedIds(builder().include(A).include(B).build(), be), "include only");
        assertEquals(Set.of(a, c), copiedIds(builder().exclude(B).build(), be), "exclude only");
        assertEquals(Set.of(a), copiedIds(builder().include(A).include(B).exclude(B).build(), be),
                "both: in the include list and not in the exclude list");
        assertEquals(Set.of(), copiedIds(builder().include(C).exclude(C).build(), be), "exclude wins");
    }

    @Test
    void copyWithoutBlockEntityIsNoop() {
        ItemStack stack = new ItemStack(Items.CHEST);
        CompoundTag tag = new CompoundTag();
        tag.put("other_mod:x", IntTag.valueOf(1));
        stack.setTag(tag);
        CompoundTag before = stack.getTag().copy();
        CopyComponentsFunction function = (CopyComponentsFunction) builder().build();

        assertSame(stack, function.copyFrom(null, stack));
        assertEquals(before, stack.getTag(), "no block entity: unchanged");

        BlockEntity plain = new BlockEntity(BlockEntityType.CHEST, BlockPos.ZERO, Blocks.CHEST.defaultBlockState()) {};
        assertSame(stack, function.copyFrom(plain, stack));
        assertEquals(before, stack.getTag(), "a block entity without implicit components: unchanged");
    }

    @Test
    void copyElidesDefaults() {
        CopyComponentsFunction function = (CopyComponentsFunction) builder().build();
        Source defaults = new Source(out -> out.set(C, "c-default"));

        ItemStack fresh = new ItemStack(Items.CHEST);
        function.copyFrom(defaults, fresh);
        assertNull(fresh.getTag(), "the item default is never written");
        assertTrue(ItemStack.isSameItemSameTags(fresh, new ItemStack(Items.CHEST)));

        ItemStack stored = new ItemStack(Items.CHEST);
        Components.set(stored, C, "x");
        function.copyFrom(defaults, stored);
        assertNull(stored.getTag(), "a default over a stored value removes it");
    }

    @Test
    void copyJsonRoundTrip() {
        String[] forms = {
            "{\"source\":\"block_entity\"}",
            "{\"source\":\"block_entity\",\"include\":[\"seamkit_copytest:a\",\"minecraft:custom_name\"]}",
            "{\"source\":\"block_entity\",\"exclude\":[\"seamkit_copytest:b\"]}",
            "{\"source\":\"block_entity\",\"include\":[\"seamkit_copytest:b\",\"seamkit_copytest:a\"],"
                    + "\"exclude\":[\"seamkit_copytest:b\"],"
                    + "\"conditions\":[{\"condition\":\"minecraft:survives_explosion\"}]}",
        };
        for (String form : forms) {
            LootItemFunction function = read(form);
            assertInstanceOf(CopyComponentsFunction.class, function);
            JsonObject written = write(function);
            assertEquals(JsonParser.parseString(form), written, "written back as read: " + form);
            assertEquals(written.toString(), write(read(written.toString())).toString(), "stable, lists in order");
            assertEquals(copiedIds(function, abc()), copiedIds(read(written.toString()), abc()),
                    "reads back equal in behaviour: " + form);
        }
        // The vanilla id in a list resolves to the DataComponents type and copies at vanilla's location.
        Source named = new Source(out -> out.set(DataComponents.CUSTOM_NAME, Component.literal("Named")));
        ItemStack stack = new ItemStack(Items.CHEST);
        ((CopyComponentsFunction) read(forms[1])).copyFrom(named, stack);
        assertEquals(Component.literal("Named"), Components.get(stack, DataComponents.CUSTOM_NAME));
        assertFalse(stack.getTag().contains(ROOT));
        // A function with no lists writes neither key.
        JsonObject bare = write(builder().build());
        assertFalse(bare.has("include") || bare.has("exclude"));
    }

    @Test
    void copyJsonRejectsBadInput() {
        assertTrue(rejectMessage("{}").contains("source"), "missing source");
        assertTrue(rejectMessage("{\"source\":\"block_state\"}").contains("block_state"), "unknown source");
        assertTrue(rejectMessage("{\"source\":5}").contains("5"), "non-string source");
        assertTrue(rejectMessage("{\"source\":\"block_entity\",\"include\":[\"seamkit_copytest:nope\"]}")
                .contains("seamkit_copytest:nope"), "unknown kit id");
        assertTrue(rejectMessage("{\"source\":\"block_entity\",\"exclude\":[\"minecraft:nope\"]}")
                .contains("minecraft:nope"), "unknown minecraft id");
        assertTrue(rejectMessage("{\"source\":\"block_entity\",\"include\":[\"Bad Id!\"]}")
                .contains("Bad Id!"), "malformed id");
        String nonArray = rejectMessage("{\"source\":\"block_entity\",\"include\":\"seamkit_copytest:a\"}");
        assertTrue(nonArray.contains("include") && nonArray.contains("seamkit_copytest:a"), nonArray);
        String nonString = rejectMessage("{\"source\":\"block_entity\",\"exclude\":[\"seamkit_copytest:a\",7]}");
        assertTrue(nonString.contains("exclude") && nonString.contains("7"), nonString);
    }

    @Test
    void copyBuilderMirrorsMinecraft() {
        LootItemConditionalFunction.Builder<?> asVanilla = builder().include(A).include(B).exclude(B);
        LootItemFunction built = asVanilla.build();
        assertInstanceOf(CopyComponentsFunction.class, built);
        assertSame(CopyComponentsFunction.COPY_COMPONENTS_TYPE, built.getType());
        assertEquals(Set.of("seamkit_copytest:a"), copiedIds(built, abc()));
        JsonObject expected = JsonParser.parseString("{\"source\":\"block_entity\","
                + "\"include\":[\"seamkit_copytest:a\",\"seamkit_copytest:b\"],"
                + "\"exclude\":[\"seamkit_copytest:b\"]}").getAsJsonObject();
        assertEquals(expected, write(built), "the builder serializes as the JSON form");
        assertEquals(copiedIds(built, abc()), copiedIds(read(expected.toString()), abc()));

        DataComponentType<String> unregistered = DataComponentType.<String>builder().persistent(Codec.STRING).build();
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> write(builder().exclude(unregistered).build()));
        assertTrue(e.getMessage().contains("exclude") && e.getMessage().contains("never registered"), e.getMessage());

        LootItemFunction withCondition = builder().when(ExplosionCondition.survivesExplosion()).build();
        assertTrue(write(withCondition).has("conditions"), "conditions work as for any conditional function");
    }

    @Test
    void copyTypeIdAndNotRegisteredByDefault() {
        assertEquals("seamkit:copy_components", CopyComponentsFunction.ID.toString());
        assertEquals(1, CopyComponentsFunction.Source.values().length);
        assertEquals("block_entity", CopyComponentsFunction.Source.BLOCK_ENTITY.getSerializedName());
        LootItemFunction function = builder().build();
        assertSame(CopyComponentsFunction.COPY_COMPONENTS_TYPE, function.getType());
        assertTrue(function.getReferencedContextParams().contains(LootContextParams.BLOCK_ENTITY));
        // Nobody opted in within the unit-test JVM, so the type is in no registry.
        assertFalse(BuiltInRegistries.LOOT_FUNCTION_TYPE.containsKey(CopyComponentsFunction.ID));
        assertNull(BuiltInRegistries.LOOT_FUNCTION_TYPE.getKey(CopyComponentsFunction.COPY_COMPONENTS_TYPE));
        assertFalse(SeamLoot.isCopyComponentsEnabled());
    }
}
