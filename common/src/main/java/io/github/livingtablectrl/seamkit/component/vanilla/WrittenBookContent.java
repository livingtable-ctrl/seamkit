package io.github.livingtablectrl.seamkit.component.vanilla;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.RegistryFriendlyByteBuf;
import io.github.livingtablectrl.seamkit.codec.SeamCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.github.livingtablectrl.seamkit.component.Components;
import io.github.livingtablectrl.seamkit.component.DataComponents;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * A signed book, the 1.20.1 stand-in for 1.21's {@code WrittenBookContent}. On 1.20.1 it is the item tag's
 * {@code title}, {@code filtered_title}, {@code author}, {@code generation}, {@code pages} (JSON text),
 * {@code filtered_pages} and {@code resolved}.
 *
 * <p>Writing through {@code Components} follows vanilla 1.20.1 and has no length limits; only the codecs enforce
 * {@link #TITLE_MAX_LENGTH}, {@link #PAGE_LENGTH} and the generation range, as 1.21's do. A value read from an item
 * keeps the item's generation as stored, even outside 0 to {@link #MAX_GENERATION}.
 *
 * @param title the title
 * @param author the author's name
 * @param generation 0 for the original, 1 for a copy, 2 for a copy of a copy, 3 for tattered
 * @param pages the pages; copied on construction and never modified
 * @param resolved whether the pages' selectors and scores have been resolved
 */
public record WrittenBookContent(Filterable<String> title, String author, int generation,
        List<Filterable<Component>> pages, boolean resolved) implements BookContent<Component, WrittenBookContent> {
    /** An untitled book with no pages, as 1.21. */
    public static final WrittenBookContent EMPTY =
            new WrittenBookContent(Filterable.passThrough(""), "", 0, List.of(), true);

    /** The most characters a page's JSON may hold, as 1.21. */
    public static final int PAGE_LENGTH = 32767;

    /** The most characters the signing screen lets a player type into the title, as 1.21. */
    public static final int TITLE_LENGTH = 16;

    /** The most characters {@link #CODEC} accepts in a title, as 1.21. */
    public static final int TITLE_MAX_LENGTH = 32;

    /** The highest generation (tattered), as 1.21. */
    public static final int MAX_GENERATION = 3;

    /** The highest generation that can still be copied, as 1.21. */
    public static final int MAX_CRAFTABLE_GENERATION = 2;

    /** A page: a text component as a JSON string of at most {@link #PAGE_LENGTH} characters, as 1.21. */
    public static final Codec<Component> CONTENT_CODEC = ValueCodecs.flatText(PAGE_LENGTH);

    /** The pages, each a {@link Filterable} of {@link #CONTENT_CODEC}, as 1.21. */
    public static final Codec<List<Filterable<Component>>> PAGES_CODEC = pagesCodec(CONTENT_CODEC);

    /**
     * {@code {title: {raw, filtered?}, author, generation = 0, pages = [], resolved = false}}, the pages as JSON text
     * strings of at most {@link #PAGE_LENGTH} characters, the title at most {@link #TITLE_MAX_LENGTH}, and the
     * generation 0 to {@link #MAX_GENERATION}; the defaults are left out. The same shape as 1.21.
     */
    public static final Codec<WrittenBookContent> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Filterable.codec(ValueCodecs.sizeLimitedString(TITLE_MAX_LENGTH)).fieldOf("title")
                            .forGetter(WrittenBookContent::title),
                    Codec.STRING.fieldOf("author").forGetter(WrittenBookContent::author),
                    ValueCodecs.strictOptional("generation", ExtraCodecs.intRange(0, MAX_GENERATION), 0)
                            .forGetter(WrittenBookContent::generation),
                    ValueCodecs.strictOptional("pages", PAGES_CODEC, List.<Filterable<Component>>of())
                            .forGetter(WrittenBookContent::pages),
                    ValueCodecs.strictOptional("resolved", Codec.BOOL, false).forGetter(WrittenBookContent::resolved))
            .apply(instance, WrittenBookContent::new));

    /** The title (at most {@link #TITLE_MAX_LENGTH} characters), author, generation, pages and flag, as 1.21. */
    public static final StreamCodec<RegistryFriendlyByteBuf, WrittenBookContent> STREAM_CODEC =
            StreamCodec.composite(
                    Filterable.streamCodec(ByteBufCodecs.stringUtf8(TITLE_MAX_LENGTH)), WrittenBookContent::title,
                    ByteBufCodecs.STRING_UTF8, WrittenBookContent::author,
                    ByteBufCodecs.VAR_INT, WrittenBookContent::generation,
                    Filterable.streamCodec(SeamCodecs.COMPONENT).apply(ByteBufCodecs.list()),
                    WrittenBookContent::pages,
                    ByteBufCodecs.BOOL, WrittenBookContent::resolved,
                    WrittenBookContent::new);

    /**
     * Checks the parts and copies the pages.
     *
     * @param title the title, never null
     * @param author the author, never null
     * @param generation the generation; not range-checked, as a 1.20.1 item may hold any number
     * @param pages the pages; no element may be null
     * @param resolved whether the pages are resolved
     */
    public WrittenBookContent {
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(author, "author");
        pages = List.copyOf(pages);
    }

    /**
     * A list codec of pages, each a {@link Filterable} of the given page codec, as 1.21.
     *
     * @param codec the page codec
     * @return the list codec
     */
    public static Codec<List<Filterable<Component>>> pagesCodec(Codec<Component> codec) {
        return Filterable.codec(codec).listOf();
    }

    /**
     * Resolves a stack's book on first opening, as 1.21: an unresolved book gets its resolved pages, or is only
     * marked resolved when resolving fails. Reads and writes through {@link Components}.
     *
     * @param stack the stack
     * @param source the command source used to resolve selectors and scores
     * @param player the reader, or null
     * @return true only if the pages were resolved; false for an absent or already resolved book, and when resolving
     *     failed and the book was only marked resolved
     */
    public static boolean resolveForItem(ItemStack stack, CommandSourceStack source, @Nullable Player player) {
        WrittenBookContent content = Components.get(stack, DataComponents.WRITTEN_BOOK_CONTENT);
        if (content == null || content.resolved()) {
            return false;
        }
        WrittenBookContent resolvedContent = content.resolve(source, player);
        if (resolvedContent == null) {
            Components.set(stack, DataComponents.WRITTEN_BOOK_CONTENT, content.markResolved());
            return false;
        }
        Components.set(stack, DataComponents.WRITTEN_BOOK_CONTENT, resolvedContent);
        return true;
    }

    /**
     * The book with its pages resolved for a reader. A page that fails to resolve is kept as it was.
     *
     * @param source the command source used to resolve selectors and scores
     * @param player the reader, or null
     * @return the resolved book, or null when already resolved or a resolved page's JSON would exceed
     *     {@link #PAGE_LENGTH}
     */
    @Nullable
    public WrittenBookContent resolve(CommandSourceStack source, @Nullable Player player) {
        if (resolved) {
            return null;
        }
        List<Filterable<Component>> resolvedPages = new ArrayList<>(pages.size());
        for (Filterable<Component> page : pages) {
            Optional<Filterable<Component>> resolvedPage = page.resolve(text -> resolvePage(source, player, text));
            if (resolvedPage.isEmpty()) {
                return null;
            }
            resolvedPages.add(resolvedPage.get());
        }
        return new WrittenBookContent(title, author, generation, resolvedPages, true);
    }

    private static Optional<Component> resolvePage(CommandSourceStack source, @Nullable Player player,
            Component text) {
        Component resolvedText;
        try {
            resolvedText = ComponentUtils.updateForEntity(source, text, player, 0);
        } catch (CommandSyntaxException | RuntimeException e) {
            resolvedText = text;
        }
        return Component.Serializer.toJson(resolvedText).length() > PAGE_LENGTH
                ? Optional.empty()
                : Optional.of(resolvedText);
    }

    /**
     * A copy one generation later, as a crafted copy.
     *
     * @return the copy, or null when this book is a copy of a copy or older
     */
    @Nullable
    public WrittenBookContent tryCraftCopy() {
        return generation >= MAX_CRAFTABLE_GENERATION
                ? null
                : new WrittenBookContent(title, author, generation + 1, pages, resolved);
    }

    /**
     * A copy marked resolved, with the same pages.
     *
     * @return the copy
     */
    public WrittenBookContent markResolved() {
        return new WrittenBookContent(title, author, generation, pages, true);
    }

    /**
     * A copy with other pages, marked unresolved so they are resolved on next opening.
     *
     * @param newPages the new pages
     * @return the copy
     */
    @Override
    public WrittenBookContent withReplacedPages(List<Filterable<Component>> newPages) {
        return new WrittenBookContent(title, author, generation, newPages, false);
    }

    /**
     * The text of each page.
     *
     * @param filtered whether the reader has filtering on
     * @return the page texts in order, unmodifiable
     */
    public List<Component> getPages(boolean filtered) {
        return pages.stream().map(page -> page.get(filtered)).toList();
    }
}
