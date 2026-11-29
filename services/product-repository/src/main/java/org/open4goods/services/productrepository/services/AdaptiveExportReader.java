package org.open4goods.services.productrepository.services;

import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

import org.open4goods.model.product.Product;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.core.SearchHit;

/**
 * Reads products page by page after a {@code search_after} cursor, with a page that adapts to the response buffer of
 * the Elasticsearch client (GOU-2956). A page whose response is above the buffer is read again from the same cursor
 * with half the products, so nothing already read is lost or read twice; each page read afterwards doubles the size
 * back up to the nominal one. When a page of one product is still above the buffer, that product is skipped: its
 * cursor is read with the {@code id} field only, then the read goes on after it. Each reduction and each skipped
 * product is logged at WARN and counted in the {@link ExportReadReport}.
 */
final class AdaptiveExportReader implements Iterator<Product> {

    private static final Logger LOGGER = LoggerFactory.getLogger(AdaptiveExportReader.class);

    /** Causes walked to recognize an overflow of the buffer. */
    private static final int MAX_CAUSE_DEPTH = 20;

    /**
     * One page of the read, in a stable order whose sort values are a cursor.
     */
    @FunctionalInterface
    interface PageSource {

        /**
         * @param after  sort values of the last product read, {@code null} for the first page
         * @param size   products in the page
         * @param idOnly {@code true} to read the {@code id} field only, to skip a product too heavy to read
         * @return the hits of the page, empty at the end of the read
         */
        List<SearchHit<Product>> page(List<Object> after, int size, boolean idOnly);
    }

    private final PageSource source;
    private final int nominalSize;
    private final ExportReadReport report;

    private int size;
    private List<Object> after;
    private Iterator<SearchHit<Product>> current = Collections.emptyIterator();
    private boolean exhausted;

    AdaptiveExportReader(PageSource source, int nominalSize, ExportReadReport report) {
        if (nominalSize < 1) {
            throw new IllegalArgumentException("nominalSize must be at least 1");
        }
        this.source = source;
        this.nominalSize = nominalSize;
        this.size = nominalSize;
        this.report = report;
    }

    @Override
    public boolean hasNext() {
        while (!current.hasNext() && !exhausted) {
            fetch();
        }
        return current.hasNext();
    }

    @Override
    public Product next() {
        if (!hasNext()) {
            throw new NoSuchElementException();
        }
        return current.next().getContent();
    }

    private void fetch() {
        List<SearchHit<Product>> hits;
        try {
            hits = source.page(after, size, false);
        } catch (RuntimeException e) {
            if (!exceedsResponseBuffer(e)) {
                throw e;
            }
            if (size > 1) {
                int reduced = size / 2;
                LOGGER.warn("Export page of {} products above the Elasticsearch response buffer ({}), read again "
                        + "from the same cursor with {} products", size, e.getMessage(), reduced);
                report.pageReduced();
                size = reduced;
            } else {
                skip();
            }
            return;
        }
        if (hits.isEmpty()) {
            exhausted = true;
            return;
        }
        after = hits.getLast().getSortValues();
        current = hits.iterator();
        if (size < nominalSize) {
            size = Math.min(nominalSize, size * 2);
        }
    }

    /**
     * Moves the cursor after the next product, which alone is above the buffer.
     */
    private void skip() {
        List<SearchHit<Product>> next = source.page(after, 1, true);
        if (next.isEmpty()) {
            exhausted = true;
            return;
        }
        SearchHit<Product> hit = next.getFirst();
        after = hit.getSortValues();
        report.productSkipped(hit.getId());
        LOGGER.warn("Product {} skipped from the export: alone, it is above the Elasticsearch response buffer",
                hit.getId());
    }

    /**
     * @return whether {@code e} comes from a response above the buffer of the client ({@code ContentTooLongException},
     *         "entity content is too long [...] for the configured buffer limit [...]"), whatever its wrapping
     */
    static boolean exceedsResponseBuffer(Throwable e) {
        Throwable cause = e;
        for (int depth = 0; cause != null && depth < MAX_CAUSE_DEPTH; depth++) {
            if ("ContentTooLongException".equals(cause.getClass().getSimpleName())) {
                return true;
            }
            String message = cause.getMessage();
            if (message != null && message.contains("for the configured buffer limit")) {
                return true;
            }
            if (cause.getCause() == cause) {
                break;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
