package io.github.livingtablectrl.seamkit.component.vanilla;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.livingtablectrl.seamkit.codec.ByteBufCodecs;
import io.github.livingtablectrl.seamkit.codec.StreamCodec;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.stream.Stream;

/**
 * The pages of a book and quill, the 1.20.1 stand-in for 1.21's {@code WritableBookContent}. On 1.20.1 they are the
 * item tag's {@code pages} (plain strings) and {@code filtered_pages}.
 *
 * <p>Writing through {@code Components} follows vanilla 1.20.1 and has no page or length limit; only the codecs
 * enforce {@link #MAX_PAGES} and {@link #PAGE_EDIT_LENGTH}, as 1.21's do.
 *
 * @param pages the pages; copied on construction and never modified
 */
public record WritableBookContent(List<Filterable<String>> pages)
        implements BookContent<String, WritableBookContent> {
    /** No pages. */
    public static final WritableBookContent EMPTY = new WritableBookContent(List.of());

    /** The most characters a page may hold, as 1.21. */
    public static final int PAGE_EDIT_LENGTH = 1024;

    /** The most pages a book may hold, as 1.21. */
    public static final int MAX_PAGES = 100;

    /** At most {@link #MAX_PAGES} pages, each a {@link Filterable} of at most {@link #PAGE_EDIT_LENGTH} characters. */
    public static final Codec<List<Filterable<String>>> PAGES_CODEC = ValueCodecs.sizeLimitedList(
            Filterable.codec(ValueCodecs.sizeLimitedString(PAGE_EDIT_LENGTH)), MAX_PAGES);

    /** {@code {pages: [...]}}, at most {@link #MAX_PAGES} pages of {@link #PAGE_EDIT_LENGTH} characters, as 1.21. */
    public static final Codec<WritableBookContent> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    ValueCodecs.strictOptional("pages", PAGES_CODEC, List.<Filterable<String>>of())
                            .forGetter(WritableBookContent::pages))
            .apply(instance, WritableBookContent::new));

    /** The pages as UTF-8 strings, with the same limits as {@link #CODEC}, as 1.21. */
    public static final StreamCodec<ByteBuf, WritableBookContent> STREAM_CODEC =
            Filterable.streamCodec(ByteBufCodecs.stringUtf8(PAGE_EDIT_LENGTH))
                    .apply(ByteBufCodecs.list(MAX_PAGES))
                    .map(WritableBookContent::new, WritableBookContent::pages);

    /**
     * Copies the pages.
     *
     * @param pages the pages; no element may be null
     */
    public WritableBookContent {
        pages = List.copyOf(pages);
    }

    /**
     * The text of each page.
     *
     * @param filtered whether the reader has filtering on
     * @return the page texts in order
     */
    public Stream<String> getPages(boolean filtered) {
        return pages.stream().map(page -> page.get(filtered));
    }

    @Override
    public WritableBookContent withReplacedPages(List<Filterable<String>> newPages) {
        return new WritableBookContent(newPages);
    }
}
