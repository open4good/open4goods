package org.open4goods.services.productrepository.services;

import java.time.Duration;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

import org.open4goods.model.product.Product;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.SearchShardStatistics;
import org.springframework.data.elasticsearch.core.TotalHitsRelation;

/**
 * Reads every product matching a query from a point in time, page by page after a {@code search_after} cursor, and
 * fails rather than return part of them (GOU-3417).
 *
 * <p>Elasticsearch answers a search with HTTP 200 when only some shards fail, and Spring Data Elasticsearch drops the
 * {@code _shards} section of a scroll: a shard lost at the start of a scroll silently removed its products from the
 * whole read. Here each page is checked: a page with a failed shard is read again from the same cursor, after a pause,
 * up to {@value #ATTEMPTS} times, then the read fails with the reasons of the shards. At the end, the number of
 * products read must equal the total of the point in time, counted by the first page.
 */
final class CompleteProductReader implements Iterator<Product> {

    private static final Logger LOGGER = LoggerFactory.getLogger(CompleteProductReader.class);

    /** Reads of a page with a failed shard before the read fails. */
    static final int ATTEMPTS = 3;

    /**
     * One page of the read, in a stable order whose sort values are a cursor.
     */
    @FunctionalInterface
    interface PageSource {

        /**
         * @param after sort values of the last product read, {@code null} for the first page
         * @param size  products in the page
         * @param first {@code true} for the first page, which must count the exact total of hits
         * @return the hits of the page, with their shard statistics
         */
        SearchHits<Product> page(List<Object> after, int size, boolean first);
    }

    private final PageSource source;
    private final int pageSize;
    private final Duration retryPause;
    private final String label;

    private List<Object> after;
    private Iterator<SearchHit<Product>> current = Collections.emptyIterator();
    private long total = -1;
    private long read;
    private boolean exhausted;

    /**
     * @param source     the pages of the read
     * @param pageSize   products per page
     * @param retryPause pause before the second read of a page, doubled before the third
     * @param label      what is read, for the logs and errors
     */
    CompleteProductReader(PageSource source, int pageSize, Duration retryPause, String label) {
        if (pageSize < 1) {
            throw new IllegalArgumentException("pageSize must be at least 1");
        }
        this.source = source;
        this.pageSize = pageSize;
        this.retryPause = retryPause;
        this.label = label;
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
        SearchHit<Product> hit = current.next();
        after = hit.getSortValues();
        read++;
        return hit.getContent();
    }

    private void fetch() {
        SearchHits<Product> hits = completePage();
        if (total < 0) {
            if (hits.getTotalHitsRelation() != TotalHitsRelation.EQUAL_TO) {
                throw new IllegalStateException("Read of " + label + " : the first page does not count the exact total ("
                        + hits.getTotalHitsRelation() + " " + hits.getTotalHits() + ")");
            }
            total = hits.getTotalHits();
        }
        List<SearchHit<Product>> page = hits.getSearchHits();
        if (page.isEmpty()) {
            exhausted = true;
            if (read != total) {
                throw new IllegalStateException(
                        "Read of " + label + " : " + read + " products read for " + total + " in the point in time");
            }
            return;
        }
        current = page.iterator();
    }

    /** The next page, read again while one of its shards fails. */
    private SearchHits<Product> completePage() {
        boolean first = total < 0;
        String failures = null;
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            if (attempt > 1) {
                pause(attempt);
            }
            SearchHits<Product> hits = source.page(after, pageSize, first);
            failures = failures(hits.getSearchShardStatistics());
            if (failures == null) {
                return hits;
            }
            LOGGER.warn("Read of {} : shards failed after {} products (attempt {}/{}) : {}", label, read, attempt,
                    ATTEMPTS, failures);
        }
        throw new IllegalStateException("Read of " + label + " : shards still failed after " + ATTEMPTS + " attempts, "
                + read + " products read : " + failures);
    }

    /** The failed shards and their reasons, {@code null} when none failed. */
    private static String failures(SearchShardStatistics shards) {
        if (shards == null || shards.getFailed() == null || shards.getFailed().intValue() == 0) {
            return null;
        }
        String reasons = shards.getFailures().stream()
                .map(f -> "shard " + f.getShard() + " (" + f.getStatus() + ") "
                        + (f.getElasticsearchErrorCause() == null ? "" : f.getElasticsearchErrorCause().getReason()))
                .collect(Collectors.joining(" ; "));
        return shards.getFailed() + " of " + shards.getTotal() + " shards : " + reasons;
    }

    private void pause(int attempt) {
        try {
            Thread.sleep(retryPause.multipliedBy(1L << (attempt - 2)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Read of " + label + " interrupted", e);
        }
    }
}
