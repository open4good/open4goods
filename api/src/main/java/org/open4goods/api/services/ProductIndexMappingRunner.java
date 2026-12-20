package org.open4goods.api.services;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Optional;

import org.open4goods.model.product.Product;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexInformation;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.index.Settings;
import org.springframework.stereotype.Component;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * Applies the settings and mapping of the products index once the api context is created (GOU-1835). The index is
 * {@code product-index.name}, else {@value Product#DEFAULT_REPO}; under any other name (the alias
 * {@value Product#INDEX_ALIAS}) it is never created here: an absent alias is a failed attempt, not an empty index
 * (GOU-4647, docs/operations/product-index-alias.md).
 * <p>
 * {@link Product} no longer lets Spring Data Elasticsearch create its index or write its mapping in the repository
 * constructor ({@code createIndex = false}, {@code alwaysWriteMapping = false}): a transient Elasticsearch failure
 * there failed the whole startup of ui and api (GOU-1812). The api is now the only application that writes this
 * mapping, here, as an {@link ApplicationRunner}:
 * <ul>
 * <li>index absent: created with {@code product-settings.json} and {@code product-mappings.json};</li>
 * <li>index present: the {@value #TOTAL_FIELDS_LIMIT} of {@code product-settings.json} is set on it when higher than
 * its current one, then {@code product-mappings.json} is put on it (a mapping change only adds fields).</li>
 * </ul>
 * Elasticsearch rejects a document that would add a field beyond this limit, while the rest of its bulk request is
 * indexed: the products whose attributes need a new field (the {@code provenance} of an attribute never mapped
 * before) kept their former attributes through every batch and sanitisation (GOU-4461). The limit was only read when
 * the index was created; it is now raised on the existing index too, never lowered.
 * At most {@value #MAX_ATTEMPTS} attempts, the delay between two of them doubling from
 * {@code api.product-index-mapping.retry-delay} (default 2 s). Each failure is logged at WARN with its full stack
 * trace, {@code Caused by} included. After the last one, an ERROR is logged and the api keeps starting: the index
 * exists in production and its current mapping stays usable.
 */
@Component
public class ProductIndexMappingRunner implements ApplicationRunner {

    /** Maximum number of attempts before giving up. */
    static final int MAX_ATTEMPTS = 3;

    /** Setting bounding the number of fields of the index mapping. */
    static final String TOTAL_FIELDS_LIMIT = "index.mapping.total_fields.limit";

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductIndexMappingRunner.class);

    /** What a successful attempt did to the products index. */
    enum Action {
        /** The index was absent and has been created with its settings and mapping. */
        CREATED,
        /** The index was present and its mapping has been put again. */
        MAPPING_UPDATED
    }

    /** Waits between two attempts; replaced in tests. */
    @FunctionalInterface
    interface Sleeper {
        void sleep(Duration delay) throws InterruptedException;
    }

    /** Sets {@link #TOTAL_FIELDS_LIMIT} on an existing index; replaced in tests. */
    @FunctionalInterface
    interface TotalFieldsLimitWriter {
        void write(String index, long limit) throws IOException;
    }

    private final ElasticsearchOperations elasticsearchOperations;
    private final Duration retryDelay;
    private final Sleeper sleeper;
    private final TotalFieldsLimitWriter totalFieldsLimitWriter;

    /**
     * @param elasticsearchOperations the api Elasticsearch template
     * @param retryDelay              delay before the second attempt, doubled before the third
     */
    @Autowired
    public ProductIndexMappingRunner(ElasticsearchOperations elasticsearchOperations, ElasticsearchClient client,
            @Value("${api.product-index-mapping.retry-delay:PT2S}") Duration retryDelay) {
        this(elasticsearchOperations, retryDelay, delay -> Thread.sleep(delay), clientWriter(client));
    }

    ProductIndexMappingRunner(ElasticsearchOperations elasticsearchOperations, Duration retryDelay, Sleeper sleeper,
            TotalFieldsLimitWriter totalFieldsLimitWriter) {
        this.elasticsearchOperations = elasticsearchOperations;
        this.retryDelay = retryDelay;
        this.sleeper = sleeper;
        this.totalFieldsLimitWriter = totalFieldsLimitWriter;
    }

    /** Writes the limit with {@code PUT <index>/_settings}, a dynamic setting applied to the open index. */
    static TotalFieldsLimitWriter clientWriter(ElasticsearchClient client) {
        return (index, limit) -> client.indices().putSettings(r -> r.index(index)
                .settings(s -> s.mapping(m -> m.totalFields(t -> t.limit(String.valueOf(limit))))));
    }

    @Override
    public void run(ApplicationArguments args) {
        applyMapping();
    }

    /**
     * Creates the products index or puts its mapping, retrying on failure. Never throws.
     *
     * @return the action applied, or empty when every attempt failed
     */
    Optional<Action> applyMapping() {
        long start = System.nanoTime();
        String index;
        try {
            index = elasticsearchOperations.getIndexCoordinatesFor(Product.class).getIndexName();
        } catch (RuntimeException e) {
            LOGGER.error("Products index mapping: index name not resolved, mapping not applied; the api keeps"
                    + " starting", e);
            return Optional.empty();
        }
        Duration delay = retryDelay;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                Action action = applyOnce(index);
                LOGGER.info("Products index mapping: index {}, action {}, attempt {}/{}, {} ms", index,
                        action, attempt, MAX_ATTEMPTS, elapsedMillis(start));
                return Optional.of(action);
            } catch (RuntimeException e) {
                // Last argument without placeholder: SLF4J prints the full stack trace, Caused by included.
                LOGGER.warn("Products index mapping: index {}, attempt {}/{} failed", index, attempt,
                        MAX_ATTEMPTS, e);
            }
            if (attempt < MAX_ATTEMPTS) {
                try {
                    sleeper.sleep(delay);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    LOGGER.error("Products index mapping: index {}, interrupted after {} attempt(s), {} ms, mapping not"
                            + " applied; the api keeps starting", index, attempt, elapsedMillis(start));
                    return Optional.empty();
                }
                delay = delay.multipliedBy(2);
            }
        }
        LOGGER.error("Products index mapping: index {}, failed after {} attempts, {} ms, mapping not applied; the api"
                + " keeps starting (stack traces in the WARN lines above)", index, MAX_ATTEMPTS,
                elapsedMillis(start));
        return Optional.empty();
    }

    private Action applyOnce(String index) {
        IndexOperations indexOperations = elasticsearchOperations.indexOps(Product.class);
        if (!indexOperations.exists()) {
            if (!Product.DEFAULT_REPO.equals(index)) {
                throw new IllegalStateException("alias " + index + " absent: create it over "
                        + Product.DEFAULT_REPO + " first (docs/operations/product-index-alias.md)");
            }
            requireAcknowledged(indexOperations.createWithMapping(), "index creation");
            return Action.CREATED;
        }
        raiseTotalFieldsLimit(indexOperations);
        requireAcknowledged(indexOperations.putMapping(), "put mapping");
        return Action.MAPPING_UPDATED;
    }

    /**
     * Sets the {@value #TOTAL_FIELDS_LIMIT} of {@code product-settings.json} on each concrete index behind the name when
     * higher than its current one: a limit raised by hand on the index is kept. An alias has no settings of its own,
     * hence one read per concrete index (GOU-4647).
     */
    private void raiseTotalFieldsLimit(IndexOperations indexOperations) {
        Long configured = totalFieldsLimit(indexOperations.createSettings());
        if (configured == null) {
            return;
        }
        for (IndexInformation information : indexOperations.getInformation()) {
            Long current = totalFieldsLimit(information.getSettings());
            if (current != null && current >= configured) {
                continue;
            }
            try {
                totalFieldsLimitWriter.write(information.getName(), configured);
            } catch (IOException e) {
                throw new UncheckedIOException("total fields limit update failed", e);
            }
            LOGGER.info("Products index mapping: index {}, {} raised from {} to {}", information.getName(),
                    TOTAL_FIELDS_LIMIT, current, configured);
        }
    }

    private static Long totalFieldsLimit(Settings settings) {
        Object limit = settings == null ? null : settings.flatten().get(TOTAL_FIELDS_LIMIT);
        return limit == null ? null : Long.valueOf(String.valueOf(limit));
    }

    private static void requireAcknowledged(boolean acknowledged, String operation) {
        if (!acknowledged) {
            throw new IllegalStateException(operation + " not acknowledged by Elasticsearch");
        }
    }

    private static long elapsedMillis(long startNanos) {
        return Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
    }
}
