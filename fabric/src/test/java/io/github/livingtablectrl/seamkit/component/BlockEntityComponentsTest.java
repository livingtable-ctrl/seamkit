package io.github.livingtablectrl.seamkit.component;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import io.github.livingtablectrl.seamkit.compat.Ids;
import io.github.livingtablectrl.seamkit.component.vanilla.ItemContainerContents;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class BlockEntityComponentsTest {
    private static final String ROOT = "seamkit:components";
    private static final Function<String, DataResult<String>> NON_EMPTY =
            s -> s.isEmpty() ? DataResult.error(() -> "empty is not allowed") : DataResult.success(s);

    static final DataComponentType<String> LABEL =
            Components.register(Ids.of("seamkit_betest", "label"), b -> b.persistent(Codec.STRING));
    static final DataComponentType<Integer> LEVEL =
            Components.register(Ids.of("seamkit_betest", "level"), b -> b.persistent(Codec.INT));
    static final DataComponentType<String> NON_EMPTY_TEXT = Components.register(
            Ids.of("seamkit_betest", "non_empty"), b -> b.persistent(Codec.STRING.flatXmap(NON_EMPTY, NON_EMPTY)));
    /** Built but never registered: it has no id, so it can never be written. */
    static final DataComponentType<String> UNREGISTERED =
            DataComponentType.<String>builder().persistent(Codec.STRING).build();

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        Components.registerDefault(Items.BARREL, LEVEL, 5);
    }

    /** A block entity on the vanilla chest type whose implicit components are given by the test. */
    static final class TestBlockEntity extends BlockEntity implements SeamImplicitComponents {
        final List<String> events = new ArrayList<>();
        private final Consumer<ComponentReader> applier;
        private final Consumer<ComponentWriter> collector;

        TestBlockEntity(Consumer<ComponentReader> applier, Consumer<ComponentWriter> collector) {
            super(BlockEntityType.CHEST, BlockPos.ZERO, Blocks.CHEST.defaultBlockState());
            this.applier = applier;
            this.collector = collector;
        }

        @Override
        public void applyImplicitComponents(ComponentReader in) {
            events.add("apply");
            applier.accept(in);
        }

        @Override
        public void collectImplicitComponents(ComponentWriter out) {
            collector.accept(out);
        }

        @Override
        public void setChanged() {
            events.add("setChanged");
        }
    }

    /** A block entity that does not implement {@link SeamImplicitComponents}. */
    static final class PlainBlockEntity extends BlockEntity {
        int changed;

        PlainBlockEntity() {
            super(BlockEntityType.CHEST, BlockPos.ZERO, Blocks.CHEST.defaultBlockState());
        }

        @Override
        public void setChanged() {
            changed++;
        }
    }

    /** Runs the action and returns the WARN-or-worse messages the kit's logger wrote meanwhile. */
    private static List<String> capturedWarnings(Runnable action) {
        List<String> messages = new ArrayList<>();
        AbstractAppender appender = new AbstractAppender("seamkit-betest-capture", null, null, true,
                Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                    messages.add(event.getMessage().getFormattedMessage());
                }
            }
        };
        appender.start();
        Logger logger = (Logger) LogManager.getLogger("seamkit");
        logger.addAppender(appender);
        try {
            action.run();
        } finally {
            logger.removeAppender(appender);
            appender.stop();
        }
        return messages;
    }

    private static long count(List<String> messages, String needle) {
        return messages.stream().filter(m -> m.contains(needle)).count();
    }

    private static TestBlockEntity collecting(Consumer<SeamImplicitComponents.ComponentWriter> collector) {
        return new TestBlockEntity(in -> {}, collector);
    }

    @Test
    void applyFromItemGivesStackValues() {
        ItemStack stack = new ItemStack(Items.BARREL);
        Components.set(stack, LABEL, "hello");
        Components.set(stack, LEVEL, 9);
        CompoundTag before = Components.snapshot(stack);
        Map<String, Object> seen = new HashMap<>();
        TestBlockEntity be = new TestBlockEntity(in -> {
            seen.put("label", in.get(LABEL));
            seen.put("level", in.get(LEVEL));
        }, out -> {});

        assertTrue(BlockEntityComponents.applyFromItem(be, stack), "returns true: applied");

        assertEquals("hello", seen.get("label"));
        assertEquals(9, seen.get("level"));
        assertEquals(List.of("apply", "setChanged"), be.events, "apply runs once, then setChanged");
        assertEquals(before, Components.snapshot(stack), "the stack is only read");
    }

    @Test
    void applyFromItemUsesItemDefaults() {
        Map<String, Object> seen = new HashMap<>();
        Consumer<SeamImplicitComponents.ComponentReader> reader = in -> {
            seen.put("label", in.get(LABEL));
            seen.put("level", in.get(LEVEL));
        };

        TestBlockEntity barrel = new TestBlockEntity(reader, out -> {});
        assertTrue(BlockEntityComponents.applyFromItem(barrel, new ItemStack(Items.BARREL)), "returns true: applied");
        assertNull(seen.get("label"), "no value and no default reads null");
        assertEquals(5, seen.get("level"), "an absent value reads the item default");
        assertEquals(List.of("apply", "setChanged"), barrel.events);

        seen.clear();
        TestBlockEntity stone = new TestBlockEntity(reader, out -> {});
        assertTrue(BlockEntityComponents.applyFromItem(stone, new ItemStack(Items.STONE)), "returns true: applied");
        assertTrue(seen.containsKey("level") && seen.get("level") == null, "no default on this item: null");

        seen.clear();
        TestBlockEntity empty = new TestBlockEntity(reader, out -> {});
        assertTrue(BlockEntityComponents.applyFromItem(empty, ItemStack.EMPTY), "returns true: applied");
        assertTrue(seen.containsKey("label") && seen.get("label") == null, "an empty stack reads null");
        assertNull(seen.get("level"), "an empty stack has no item default");
        assertEquals(List.of("apply", "setChanged"), empty.events, "apply still runs for an empty stack");
    }

    @Test
    void applyFromItemKeepsBlockEntityTagData() {
        Map<String, Object> seen = new HashMap<>();
        Consumer<SeamImplicitComponents.ComponentReader> reader = in -> {
            seen.put("label", in.get(LABEL));
            seen.put("level", in.get(LEVEL));
        };
        CompoundTag blockEntityTag = new CompoundTag();
        blockEntityTag.putString("own_key", "restored by load");

        // BlockEntityTag and no kit components (creative Ctrl+pick, /give): vanilla's load already restored the
        // block entity, so nothing is applied over it with item defaults.
        ItemStack picked = new ItemStack(Items.BARREL);
        picked.getOrCreateTag().put("BlockEntityTag", blockEntityTag.copy());
        CompoundTag before = Components.snapshot(picked);
        TestBlockEntity keeps = new TestBlockEntity(reader, out -> {});
        assertFalse(BlockEntityComponents.applyFromItem(keeps, picked), "returns false on the vanilla-data skip");
        assertEquals(List.of(), keeps.events, "neither applyImplicitComponents nor setChanged runs");
        assertTrue(seen.isEmpty());
        assertEquals(before, Components.snapshot(picked));

        // Both: the kit components win, as in 1.21, and absent ones read the item default.
        ItemStack both = new ItemStack(Items.BARREL);
        both.getOrCreateTag().put("BlockEntityTag", blockEntityTag.copy());
        Components.set(both, LABEL, "kit");
        TestBlockEntity applied = new TestBlockEntity(reader, out -> {});
        assertTrue(BlockEntityComponents.applyFromItem(applied, both), "returns true: applied");
        assertEquals(List.of("apply", "setChanged"), applied.events);
        assertEquals("kit", seen.get("label"));
        assertEquals(5, seen.get("level"));

        // A BlockEntityTag that is not a compound is not block-entity data: the components are applied.
        seen.clear();
        ItemStack odd = new ItemStack(Items.BARREL);
        odd.getOrCreateTag().putString("BlockEntityTag", "not a compound");
        TestBlockEntity oddBe = new TestBlockEntity(reader, out -> {});
        assertTrue(BlockEntityComponents.applyFromItem(oddBe, odd), "returns true: applied");
        assertEquals(List.of("apply", "setChanged"), oddBe.events);
        assertEquals(5, seen.get("level"));
    }

    @Test
    void applyFromItemRestoresContainerAndName() {
        ItemContainerContents contents = ItemContainerContents.fromItems(
                List.of(new ItemStack(Items.DIAMOND, 2), ItemStack.EMPTY, new ItemStack(Items.STONE, 16)));
        Component name = Component.literal("Seam barrel");
        Map<String, Object> seen = new HashMap<>();
        Consumer<SeamImplicitComponents.ComponentReader> reader = in -> {
            seen.put("container", in.get(DataComponents.CONTAINER));
            seen.put("name", in.get(DataComponents.CUSTOM_NAME));
            seen.put("level", in.get(LEVEL));
        };

        // A block entity collecting CONTAINER and CUSTOM_NAME, its kit value at the default: the stack gets
        // BlockEntityTag.Items and display.Name, and no seamkit:components.
        ItemStack dropped = new ItemStack(Items.BARREL);
        BlockEntityComponents.collectToItem(collecting(out -> out.set(DataComponents.CONTAINER, contents)
                .set(DataComponents.CUSTOM_NAME, name).set(LEVEL, 5)), dropped);
        CompoundTag tag = dropped.getTag();
        assertEquals(Set.of("Items"), tag.getCompound("BlockEntityTag").getAllKeys());
        assertFalse(tag.contains(ROOT), "the default kit value is not written");

        // That BlockEntityTag is the kit's own CONTAINER view, not vanilla block-entity data: apply runs.
        TestBlockEntity placed = new TestBlockEntity(reader, out -> {});
        assertTrue(BlockEntityComponents.applyFromItem(placed, dropped), "returns true: applied");
        assertEquals(List.of("apply", "setChanged"), placed.events);
        assertEquals(contents, seen.get("container"), "the items are restored");
        assertEquals(name, seen.get("name"), "the custom name is restored");
        assertEquals(5, seen.get("level"), "the kit value reads its item default");

        // An empty BlockEntityTag compound holds no vanilla data either: apply runs.
        ItemStack emptyTag = new ItemStack(Items.BARREL);
        emptyTag.getOrCreateTag().put("BlockEntityTag", new CompoundTag());
        TestBlockEntity emptyBe = new TestBlockEntity(reader, out -> {});
        assertTrue(BlockEntityComponents.applyFromItem(emptyBe, emptyTag), "returns true: applied");
        assertEquals(List.of("apply", "setChanged"), emptyBe.events);

        // Items plus vanilla's id (creative Ctrl+pick of a container): vanilla block-entity data, so it is skipped.
        ItemStack picked = dropped.copy();
        picked.getTag().getCompound("BlockEntityTag").putString("id", "minecraft:barrel");
        TestBlockEntity pickedBe = new TestBlockEntity(reader, out -> {});
        assertFalse(BlockEntityComponents.applyFromItem(pickedBe, picked), "returns false on the vanilla-data skip");
        assertEquals(List.of(), pickedBe.events, "a key other than Items marks vanilla block-entity data");
    }

    @Test
    void applyFromItemIgnoresPlainBlockEntity() {
        ItemStack stack = new ItemStack(Items.BARREL);
        Components.set(stack, LABEL, "x");
        CompoundTag before = Components.snapshot(stack);
        PlainBlockEntity plain = new PlainBlockEntity();

        assertFalse(assertDoesNotThrow(() -> BlockEntityComponents.applyFromItem(plain, stack)),
                "returns false for a block entity that does not implement the interface");
        assertEquals(0, plain.changed, "a plain block entity is left alone");
        assertEquals(before, Components.snapshot(stack));

        ItemStack target = new ItemStack(Items.BARREL);
        assertDoesNotThrow(() -> BlockEntityComponents.collectToItem(plain, target));
        assertNull(target.getTag(), "nothing is collected from a plain block entity");
    }

    @Test
    void collectToItemElidesDefaults() {
        ItemStack fresh = new ItemStack(Items.BARREL);
        BlockEntityComponents.collectToItem(collecting(out -> out.set(LEVEL, 5)), fresh);
        assertNull(fresh.getTag(), "a value equal to the item default is not written");
        assertTrue(ItemStack.isSameItemSameTags(fresh, new ItemStack(Items.BARREL)));

        ItemStack stored = new ItemStack(Items.BARREL);
        Components.set(stored, LEVEL, 9);
        BlockEntityComponents.collectToItem(collecting(out -> out.set(LEVEL, 5)), stored);
        assertNull(stored.getTag(), "a default over a stored value removes it");
        assertEquals(5, Components.get(stored, LEVEL));
    }

    @Test
    void collectToItemWritesUnderComponentsKey() {
        ItemStack stack = new ItemStack(Items.BARREL);
        BlockEntityComponents.collectToItem(collecting(out -> {
            out.set(LABEL, "x");
            out.set(LEVEL, 7);
        }), stack);

        CompoundTag tag = stack.getTag();
        assertEquals(Set.of(ROOT), tag.getAllKeys(), "only the components key is written");
        assertFalse(tag.contains("BlockEntityTag"), "never BlockEntityTag");
        CompoundTag comps = tag.getCompound(ROOT);
        assertEquals(StringTag.valueOf("x"), comps.get("seamkit_betest:label"));
        assertEquals(IntTag.valueOf(7), comps.get("seamkit_betest:level"));
        assertEquals("x", Components.get(stack, LABEL));
        assertEquals(7, Components.get(stack, LEVEL));
    }

    @Test
    void collectToItemKeepsOtherNbt() {
        ItemStack stack = new ItemStack(Items.BARREL);
        CompoundTag tag = new CompoundTag();
        tag.put("other_mod:x", IntTag.valueOf(1));
        CompoundTag blockEntityTag = new CompoundTag();
        blockEntityTag.putString("Lock", "key");
        tag.put("BlockEntityTag", blockEntityTag);
        CompoundTag comps = new CompoundTag();
        comps.put("gone_mod:y", StringTag.valueOf("kept"));
        tag.put(ROOT, comps);
        stack.setTag(tag);

        BlockEntityComponents.collectToItem(collecting(out -> out.set(LABEL, "new")), stack);

        CompoundTag expected = new CompoundTag();
        expected.put("other_mod:x", IntTag.valueOf(1));
        expected.put("BlockEntityTag", blockEntityTag.copy());
        CompoundTag expectedComps = new CompoundTag();
        expectedComps.put("gone_mod:y", StringTag.valueOf("kept"));
        expectedComps.put("seamkit_betest:label", StringTag.valueOf("new"));
        expected.put(ROOT, expectedComps);
        assertEquals(expected, stack.getTag());
    }

    @Test
    void collectSkipsUnwritableValue() {
        ComponentRegistry.resetCopyWarnedForTest(DataComponents.MAX_DAMAGE);
        ComponentRegistry.resetCopyWarnedForTest(UNREGISTERED);
        ComponentRegistry.resetCopyWarnedForTest(NON_EMPTY_TEXT);
        ComponentRegistry.resetCopyWarnedForTest(LEVEL);
        TestBlockEntity be = collecting(out -> {
            out.set(DataComponents.MAX_DAMAGE, 10);
            out.set(UNREGISTERED, "lost");
            out.set(NON_EMPTY_TEXT, "");
            out.set(LEVEL, null);
            out.set(LABEL, "kept");
        });
        ItemStack stack = new ItemStack(Items.BARREL);
        ItemStack again = new ItemStack(Items.BARREL);

        // Two copies: each skipped id warns exactly once in all, nothing throws, the rest is written both times.
        List<String> warnings = capturedWarnings(() -> {
            assertDoesNotThrow(() -> BlockEntityComponents.collectToItem(be, stack));
            assertDoesNotThrow(() -> BlockEntityComponents.collectToItem(be, again));
        });

        assertEquals("kept", Components.get(stack, LABEL), "the writable value after the failures is written");
        assertEquals(Set.of("seamkit_betest:label"), stack.getTag().getCompound(ROOT).getAllKeys());
        assertEquals("kept", Components.get(again, LABEL));
        assertEquals(3, warnings.size(), "one WARN per skipped id across both copies: " + warnings);
        assertEquals(1, count(warnings, "minecraft:max_damage"), "read-only type: " + warnings);
        assertEquals(1, count(warnings, "(unregistered data component)"), "unregistered type: " + warnings);
        assertEquals(1, count(warnings, "seamkit_betest:non_empty"), "a throwing set: " + warnings);
        assertEquals(0, count(warnings, "seamkit_betest:level"), "a null value is skipped silently: " + warnings);
        assertTrue(ComponentRegistry.isCopyWarned(DataComponents.MAX_DAMAGE));
        assertFalse(ComponentRegistry.isCopyWarned(LEVEL));
    }

    @Test
    void collectWriterChainsAndLaterNullRemoves() {
        // 1.21's DataComponentMap.Builder#set chains, and a later set wins, a later null removing the value.
        ItemStack chained = new ItemStack(Items.BARREL);
        BlockEntityComponents.collectToItem(
                collecting(out -> out.set(LABEL, "first").set(LEVEL, 7).set(LABEL, "last")), chained);
        assertEquals("last", Components.get(chained, LABEL));
        assertEquals(7, Components.get(chained, LEVEL));

        ItemStack removed = new ItemStack(Items.BARREL);
        BlockEntityComponents.collectToItem(collecting(out -> out.set(LABEL, "x").set(LABEL, null)), removed);
        assertNull(removed.getTag(), "set then set(null) copies nothing for that type");

        // Nothing is written for the removed type, so a value already stored on the stack is left as it was.
        ItemStack stored = new ItemStack(Items.BARREL);
        Components.set(stored, LABEL, "stored");
        BlockEntityComponents.collectToItem(collecting(out -> out.set(LABEL, "x").set(LABEL, null)), stored);
        assertEquals("stored", Components.get(stored, LABEL));
    }

    @Test
    void readerGetOrDefaultMirrorsMinecraft() {
        ItemStack stack = new ItemStack(Items.BARREL);
        Components.set(stack, LABEL, "stored");
        Map<String, Object> seen = new HashMap<>();
        TestBlockEntity be = new TestBlockEntity(in -> {
            seen.put("stored", in.getOrDefault(LABEL, "fallback"));
            seen.put("itemDefault", in.getOrDefault(LEVEL, 42));
            seen.put("absent", in.getOrDefault(NON_EMPTY_TEXT, "fallback"));
        }, out -> {});
        assertTrue(BlockEntityComponents.applyFromItem(be, stack), "returns true: applied");
        assertEquals("stored", seen.get("stored"), "a stored value wins over the fallback");
        assertEquals(5, seen.get("itemDefault"), "the item default wins over the fallback, as get() returns it");
        assertEquals("fallback", seen.get("absent"), "the fallback is used when get() is null");

        // The default method works for any reader, as 1.21's DataComponentInput.getOrDefault does.
        Map<DataComponentType<?>, Object> values = Map.of(LABEL, "mapped");
        SeamImplicitComponents.ComponentReader custom = new SeamImplicitComponents.ComponentReader() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> T get(DataComponentType<T> type) {
                return (T) values.get(type);
            }
        };
        assertEquals("mapped", custom.getOrDefault(LABEL, "fallback"));
        assertEquals(3, custom.getOrDefault(LEVEL, 3));
    }
}
