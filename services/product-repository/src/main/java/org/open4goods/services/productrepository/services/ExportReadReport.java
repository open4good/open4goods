package org.open4goods.services.productrepository.services;

import java.util.ArrayList;
import java.util.List;

/**
 * What an adaptive export read had to do to stay below the response buffer of the Elasticsearch client (GOU-2956):
 * the page reductions and the products skipped because a page of that product alone is above the buffer. One report
 * per read, filled by the thread that consumes the stream.
 */
public final class ExportReadReport {

    /** Identifiers kept for the logs; the count goes on past it. */
    static final int MAX_SKIPPED_IDS = 100;

    private long pageReductions;
    private long skippedProducts;
    private final List<String> skippedIds = new ArrayList<>();

    /**
     * Records a page read again with half the products (called by the reader).
     */
    public void pageReduced() {
        pageReductions++;
    }

    /**
     * Records a product left out of the read (called by the reader).
     *
     * @param id identifier of the product, from its {@code _id}
     */
    public void productSkipped(String id) {
        skippedProducts++;
        if (skippedIds.size() < MAX_SKIPPED_IDS) {
            skippedIds.add(id);
        }
    }

    /**
     * @return pages read again from the same cursor with half the products, after a response above the buffer
     */
    public long pageReductions() {
        return pageReductions;
    }

    /**
     * @return products left out of the read, each alone above the buffer
     */
    public long skippedProducts() {
        return skippedProducts;
    }

    /**
     * @return the identifiers of the first {@value #MAX_SKIPPED_IDS} skipped products
     */
    public List<String> skippedIds() {
        return List.copyOf(skippedIds);
    }
}
