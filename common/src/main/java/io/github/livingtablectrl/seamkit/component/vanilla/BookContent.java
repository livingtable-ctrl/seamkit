package io.github.livingtablectrl.seamkit.component.vanilla;

import java.util.List;

/**
 * The pages of a book, the 1.20.1 stand-in for 1.21's {@code BookContent}.
 *
 * @param <T> the page type
 * @param <C> the content type itself
 */
public interface BookContent<T, C> {
    /**
     * The pages.
     *
     * @return the pages, unmodifiable
     */
    List<Filterable<T>> pages();

    /**
     * A copy with other pages.
     *
     * @param pages the new pages
     * @return the copy
     */
    C withReplacedPages(List<Filterable<T>> pages);
}
