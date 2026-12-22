package org.open4goods.services.wikidataservice.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.open4goods.services.wikidataservice.client.WikidataApiClient;
import org.open4goods.services.wikidataservice.client.WikidataUnavailableException;
import org.open4goods.services.wikidataservice.config.WikidataServiceProperties;
import org.open4goods.services.wikidataservice.util.WikidataConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Every GTIN known to Wikidata (P3962, about 3 200 values), loaded by a single SPARQL query and kept in memory,
 * instead of one query per product (GOU-4862).
 *
 * <p>The table is loaded on first use, by one thread, and reloaded once older than
 * {@code gtinIndexRefreshInHours}. When a load fails, the previous table keeps serving; without one, callers get a
 * {@link WikidataUnavailableException}. In both cases no other query is sent before
 * {@code circuitBreakerOpenDurationMs}.
 *
 * <p>An answer without any usable GTIN counts as a failure: taken as is, it would mark the whole catalogue as unknown
 * to Wikidata.
 */
class WikidataGtinIndex {

    private static final Logger LOGGER = LoggerFactory.getLogger(WikidataGtinIndex.class);

    private static final String ALL_GTINS_QUERY =
            "SELECT ?item ?gtin WHERE { ?item wdt:" + WikidataConstants.P_GTIN + " ?gtin }";

    /** Digits only; the group drops the leading zeros, since Wikidata mixes 12, 13 and 14 digit forms. */
    private static final Pattern NUMERIC_GTIN = Pattern.compile("0*([1-9][0-9]*)");

    private final WikidataApiClient apiClient;
    private final WikidataServiceProperties properties;

    private final ReentrantLock loading = new ReentrantLock();
    private volatile Table table;
    /** Date before which no load is attempted after a failure, in epoch milliseconds. */
    private volatile long retryAt;

    private record Table(Map<String, List<String>> qIdsByGtin, long loadedAt) {
    }

    WikidataGtinIndex(WikidataApiClient apiClient, WikidataServiceProperties properties) {
        this.apiClient = apiClient;
        this.properties = properties;
    }

    /**
     * @param gtin a GTIN, with or without leading zeros
     * @return Q-ids carrying this GTIN, empty when Wikidata has none or when the value is not numeric
     * @throws WikidataUnavailableException when no table could be loaded
     */
    List<String> findQids(String gtin) {
        String key = key(gtin);
        if (key == null) {
            return List.of();
        }
        return currentTable().qIdsByGtin().getOrDefault(key, List.of());
    }

    private Table currentTable() {
        Table current = table;
        if (current != null) {
            // Another thread already reloading: the previous table serves meanwhile.
            if (isLoadDue(current) && loading.tryLock()) {
                try {
                    loadIfDue();
                } finally {
                    loading.unlock();
                }
            }
            return table;
        }
        loading.lock();
        try {
            loadIfDue();
            current = table;
        } finally {
            loading.unlock();
        }
        if (current == null) {
            throw new WikidataUnavailableException("Wikidata GTIN table not loaded, next attempt in "
                    + Math.max(0, retryAt - System.currentTimeMillis()) + " ms");
        }
        return current;
    }

    private boolean isLoadDue(Table current) {
        long now = System.currentTimeMillis();
        if (now < retryAt) {
            return false;
        }
        return current == null
                || now - current.loadedAt() >= Duration.ofHours(properties.getGtinIndexRefreshInHours()).toMillis();
    }

    /** Called with the lock held: checks again, since the previous holder may have loaded the table or failed. */
    private void loadIfDue() {
        if (!isLoadDue(table)) {
            return;
        }
        try {
            Map<String, List<String>> qIdsByGtin = fetchAll();
            table = new Table(qIdsByGtin, System.currentTimeMillis());
            LOGGER.info("Wikidata GTIN table loaded: {} GTINs", qIdsByGtin.size());
        } catch (RuntimeException e) {
            long delayMs = properties.getCircuitBreakerOpenDurationMs();
            retryAt = System.currentTimeMillis() + delayMs;
            LOGGER.warn("Wikidata GTIN table not loaded, {}, next attempt in {} ms: {}",
                    table == null ? "no table to serve" : "the previous one keeps serving", delayMs, e.getMessage());
        }
    }

    private Map<String, List<String>> fetchAll() {
        Map<String, List<String>> qIdsByGtin = new HashMap<>();
        for (Map<String, String> row : apiClient.sparqlSelect(ALL_GTINS_QUERY)) {
            String key = key(row.get("gtin"));
            String qId = WikidataSearchService.extractQid(row.get("item"));
            if (key == null || qId == null) {
                continue;
            }
            List<String> qIds = qIdsByGtin.computeIfAbsent(key, k -> new ArrayList<>(1));
            if (!qIds.contains(qId)) {
                qIds.add(qId);
            }
        }
        if (qIdsByGtin.isEmpty()) {
            throw new WikidataUnavailableException("Wikidata answered without any GTIN");
        }
        return qIdsByGtin;
    }

    /** @return the GTIN without leading zeros, or null when it is not a number */
    private static String key(String gtin) {
        if (gtin == null) {
            return null;
        }
        Matcher matcher = NUMERIC_GTIN.matcher(gtin.trim());
        return matcher.matches() ? matcher.group(1) : null;
    }
}
