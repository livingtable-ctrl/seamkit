package io.github.livingtablectrl.seamkit.component;

import io.github.livingtablectrl.seamkit.component.vanilla.Filterable;
import io.github.livingtablectrl.seamkit.component.vanilla.WritableBookContent;
import io.github.livingtablectrl.seamkit.component.vanilla.WrittenBookContent;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * {@code minecraft:writable_book_content} and {@code minecraft:written_book_content} on 1.20.1. Both use the item
 * tag's {@code pages} and {@code filtered_pages}, so they cannot be on one stack together: the written content is
 * present when {@code title} is a string, the writable content when {@code pages} exists and {@code title} does not,
 * and setting either while the other is present throws. A filtered page is stored in {@code filtered_pages} under
 * its index, {@code "0"}, {@code "1"} and so on, as the 1.20.1 server's book editing writes it.
 */
final class BookAccessors {
    private static final String TITLE = "title";
    private static final String FILTERED_TITLE = "filtered_title";
    private static final String AUTHOR = "author";
    private static final String GENERATION = "generation";
    private static final String PAGES = "pages";
    private static final String FILTERED_PAGES = "filtered_pages";
    private static final String RESOLVED = "resolved";
    private static final List<String> WRITTEN_KEYS =
            List.of(TITLE, FILTERED_TITLE, AUTHOR, GENERATION, RESOLVED, PAGES, FILTERED_PAGES);

    private BookAccessors() {}

    /**
     * {@code pages} as plain strings. Absent reads {@link WritableBookContent#EMPTY} on a book and quill, null
     * elsewhere; a {@code pages} that is not a list of strings reads as absent. An empty value removes the pages.
     *
     * @param id this component's id
     * @param writtenId the written book component's id, for the conflict message
     */
    static VanillaAccessor<WritableBookContent> writable(ResourceLocation id, ResourceLocation writtenId) {
        return new VanillaAccessor<>() {
            @Override
            @Nullable
            public WritableBookContent get(ItemStack stack) {
                CompoundTag tag = stack.getTag();
                WritableBookContent absent = stack.is(Items.WRITABLE_BOOK) ? WritableBookContent.EMPTY : null;
                if (!isWritable(tag)) {
                    return absent;
                }
                List<String> raw = pageStrings(id, tag);
                if (raw == null) {
                    return absent;
                }
                List<Filterable<String>> pages = new ArrayList<>(raw.size());
                CompoundTag filtered = filteredPages(id, tag);
                for (int i = 0; i < raw.size(); i++) {
                    pages.add(new Filterable<>(raw.get(i), filteredPage(filtered, i)));
                }
                return new WritableBookContent(pages);
            }

            @Override
            public void set(ItemStack stack, WritableBookContent value) {
                if (isWritten(stack.getTag())) {
                    throw conflict(id, writtenId);
                }
                if (value.pages().isEmpty()) {
                    remove(stack);
                    return;
                }
                writePages(stack, value.pages(), Function.identity());
            }

            @Override
            public void remove(ItemStack stack) {
                CompoundTag tag = stack.getTag();
                if (tag == null || isWritten(tag)) {
                    return;
                }
                tag.remove(PAGES);
                tag.remove(FILTERED_PAGES);
                VanillaAccessors.cleanUpTag(stack);
            }
        };
    }

    /**
     * {@code title}, {@code filtered_title}, {@code author}, {@code generation}, {@code pages} (JSON text),
     * {@code filtered_pages} and {@code resolved}. Absent reads null on every item. A missing author reads as "",
     * a missing generation as 0 (not clamped), and a page that is not exactly one valid JSON text value as its whole
     * raw string in plain text, with one WARN per component id. (1.20.1's book screen would show only {@code 2} for
     * {@code 2 cups flour}; the kit keeps the full text, so a write-back never cuts it.)
     * {@code generation} is written only when not 0 and {@code resolved} only when true, as vanilla signing does.
     *
     * @param id this component's id
     * @param writableId the writable book component's id, for the conflict message
     */
    static VanillaAccessor<WrittenBookContent> written(ResourceLocation id, ResourceLocation writableId) {
        return new VanillaAccessor<>() {
            @Override
            @Nullable
            public WrittenBookContent get(ItemStack stack) {
                CompoundTag tag = stack.getTag();
                if (!isWritten(tag)) {
                    return null;
                }
                Optional<String> filteredTitle = tag.get(FILTERED_TITLE) instanceof StringTag filtered
                        ? Optional.of(filtered.getAsString())
                        : Optional.empty();
                Filterable<String> title = new Filterable<>(tag.getString(TITLE), filteredTitle);
                List<String> raw = tag.contains(PAGES) ? pageStrings(id, tag) : List.of();
                List<Filterable<Component>> pages = new ArrayList<>();
                if (raw != null) {
                    CompoundTag filtered = filteredPages(id, tag);
                    for (int i = 0; i < raw.size(); i++) {
                        Optional<Component> filteredPage = filteredPage(filtered, i).map(json -> pageText(id, json));
                        pages.add(new Filterable<>(pageText(id, raw.get(i)), filteredPage));
                    }
                }
                return new WrittenBookContent(title, tag.getString(AUTHOR), tag.getInt(GENERATION), pages,
                        tag.getBoolean(RESOLVED));
            }

            @Override
            public void set(ItemStack stack, WrittenBookContent value) {
                if (isWritable(stack.getTag())) {
                    throw conflict(id, writableId);
                }
                CompoundTag tag = stack.getOrCreateTag();
                tag.putString(TITLE, value.title().raw());
                putOrRemove(tag, FILTERED_TITLE, value.title().filtered().map(StringTag::valueOf).orElse(null));
                tag.putString(AUTHOR, value.author());
                if (value.generation() != 0) {
                    tag.putInt(GENERATION, value.generation());
                } else {
                    tag.remove(GENERATION);
                }
                if (value.resolved()) {
                    tag.putBoolean(RESOLVED, true);
                } else {
                    tag.remove(RESOLVED);
                }
                // A written book always has a pages list, as vanilla signing writes one even with no pages.
                writePages(stack, value.pages(), Component.Serializer::toJson);
                if (value.pages().isEmpty()) {
                    tag.put(PAGES, new ListTag());
                }
            }

            @Override
            public void remove(ItemStack stack) {
                CompoundTag tag = stack.getTag();
                if (!isWritten(tag)) {
                    return;
                }
                WRITTEN_KEYS.forEach(tag::remove);
                VanillaAccessors.cleanUpTag(stack);
            }
        };
    }

    private static boolean isWritten(@Nullable CompoundTag tag) {
        return tag != null && tag.get(TITLE) instanceof StringTag;
    }

    private static boolean isWritable(@Nullable CompoundTag tag) {
        return tag != null && tag.contains(PAGES) && !tag.contains(TITLE);
    }

    private static IllegalStateException conflict(ResourceLocation setting, ResourceLocation present) {
        return new IllegalStateException("Cannot set " + setting + " while the stack holds " + present
                + ": on 1.20.1 both live in the item tag's pages. Remove " + present + " first.");
    }

    /** The raw page strings, or null (warned once) when {@code pages} is not a list of strings. */
    @Nullable
    private static List<String> pageStrings(ResourceLocation id, CompoundTag tag) {
        if (!(tag.get(PAGES) instanceof ListTag list)
                || !list.isEmpty() && list.getElementType() != Tag.TAG_STRING) {
            VanillaAccessors.warnUnreadable(id, "pages is not a list of strings",
                    "treating the pages as absent; a write replaces them");
            return null;
        }
        List<String> pages = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            pages.add(list.getString(i));
        }
        return pages;
    }

    /** {@code filtered_pages}, or null when absent or not a compound (warned once). */
    @Nullable
    private static CompoundTag filteredPages(ResourceLocation id, CompoundTag tag) {
        Tag filtered = tag.get(FILTERED_PAGES);
        if (filtered == null) {
            return null;
        }
        if (filtered instanceof CompoundTag compound) {
            return compound;
        }
        VanillaAccessors.warnUnreadable(id, "filtered_pages is not a compound",
                "ignoring the filtered pages; a write replaces them");
        return null;
    }

    private static Optional<String> filteredPage(@Nullable CompoundTag filtered, int index) {
        return filtered != null && filtered.get(String.valueOf(index)) instanceof StringTag page
                ? Optional.of(page.getAsString())
                : Optional.empty();
    }

    /**
     * A page's JSON, which must be exactly one strict JSON value; anything else reads as the whole raw string in plain
     * text. A lenient parse would cut {@code hello world} to {@code hello}, and a first-value parse would cut
     * {@code 2 cups flour} to {@code 2}; a write-back would then save the cut.
     */
    private static Component pageText(ResourceLocation id, String json) {
        Component text = VanillaAccessors.parseText(id, json, VanillaAccessors.TEXT_AS_PLAIN);
        return text != null ? text : Component.literal(json);
    }

    /**
     * Writes {@code pages} and, for the pages that have a filtered version, {@code filtered_pages}; removes
     * {@code filtered_pages} when none do.
     */
    private static <T> void writePages(ItemStack stack, List<Filterable<T>> pages, Function<T, String> toString) {
        ListTag list = new ListTag();
        CompoundTag filtered = new CompoundTag();
        for (int i = 0; i < pages.size(); i++) {
            Filterable<T> page = pages.get(i);
            list.add(StringTag.valueOf(toString.apply(page.raw())));
            if (page.filtered().isPresent()) {
                filtered.putString(String.valueOf(i), toString.apply(page.filtered().get()));
            }
        }
        CompoundTag tag = stack.getOrCreateTag();
        if (list.isEmpty()) {
            tag.remove(PAGES);
        } else {
            tag.put(PAGES, list);
        }
        putOrRemove(tag, FILTERED_PAGES, filtered.isEmpty() ? null : filtered);
    }

    private static void putOrRemove(CompoundTag tag, String key, @Nullable Tag value) {
        if (value == null) {
            tag.remove(key);
        } else {
            tag.put(key, value);
        }
    }
}
