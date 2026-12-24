package org.open4goods.api.services;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import org.open4goods.api.services.productindex.GlobalReindexService;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexInformation;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.index.Settings;
import org.springframework.stereotype.Component;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * Applies the settings and mapping of the products index once the api context is created (GOU-1835). The index is
 * {@code product-index.name}, else the alias {@value Product#INDEX_ALIAS} (GOU-4677). It is created here only under
 * the name {@value Product#DEFAULT_REPO}; under any other name (the alias) an absent index is a failed attempt, never
 * an empty index (GOU-4647, docs/operations/product-index-alias.md).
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
 * <p>
 * <b>Lean global mapping (ADR 0026, section 4, lot 5).</b> When every vertical has its own index
 * ({@code product-index.vertical-indexes} holds every vertical), the searches on scores and indexed attributes read the
 * vertical indexes: the mapping is then created or put with {@code dynamic: false} on {@code scores} and
 * {@code attributes.indexed}. A new key stays in {@code _source} and adds no field to the global index; the keys
 * mapped before stay. Otherwise {@code product-mappings.json} is applied as is ({@code dynamic: true}) and the
 * verticals without index are logged. After each mapping, the fields of each concrete index are counted and logged;
 * above {@code api.product-index-mapping.max-fields} (0 disables the check) an ERROR is logged and the api stops
 * starting: the field limit of the index would soon reject products again (GOU-4461).
 * <p>
 * <b>Lean index (ADR 0026, section 6, lot 6).</b> Once a clean reindex switched the name to an index whose
 * {@code scores} is {@code enabled: false}, the lean mapping of {@link GlobalReindexService} is put instead.
 * <p>
 * At most {@value #MAX_ATTEMPTS} attempts, the delay between two of them doubling from
 * {@code api.product-index-mapping.retry-delay} (default 2 s). Each failure is logged at WARN with its full stack
 * trace, {@code Caused by} included. After the last one, an ERROR is logged and the api keeps starting: the index
 * exists in production and its current mapping stays usable.
 * <p>
 * <b>First runner (GOU-4937).</b> It runs before {@code VerticalIndexManager}, whose copies last tens of minutes when
 * the vertical indexes are created: the root of the mapping is {@code strict}, so every write holding a field added by
 * the release is refused until this mapping is put.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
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
    /** Whether the global mapping is applied lean, read at each run */
    private final Supplier<Boolean> leanGlobal;
    /** Fields above which the api stops starting, 0 or less: no check */
    private final long maxFields;

    /**
     * @param elasticsearchOperations the api Elasticsearch template
     * @param retryDelay              delay before the second attempt, doubled before the third
     * @param maxFields               fields above which the api stops starting, 0 or less: no check
     * @param verticalIndexes         verticals written to their own index
     * @param verticalsConfigService  the configured verticals
     */
    @Autowired
    public ProductIndexMappingRunner(ElasticsearchOperations elasticsearchOperations, ElasticsearchClient client,
            @Value("${api.product-index-mapping.retry-delay:PT2S}") Duration retryDelay,
            @Value("${api.product-index-mapping.max-fields:1800}") long maxFields,
            @Value("${" + ProductIndexWriter.VERTICAL_INDEXES_PROPERTY + ":}") List<String> verticalIndexes,
            VerticalsConfigService verticalsConfigService) {
        this(elasticsearchOperations, retryDelay, delay -> Thread.sleep(delay), clientWriter(client),
                () -> everyVerticalIndexed(verticalIndexes, verticalsConfigService.getConfigsWithoutDefault().stream()
                        .map(VerticalConfig::getId).toList()),
                maxFields);
    }

    /** The global mapping applied as is, without field check. */
    ProductIndexMappingRunner(ElasticsearchOperations elasticsearchOperations, ElasticsearchClient client,
            Duration retryDelay) {
        this(elasticsearchOperations, retryDelay, delay -> Thread.sleep(delay), clientWriter(client), () -> false, 0);
    }

    ProductIndexMappingRunner(ElasticsearchOperations elasticsearchOperations, Duration retryDelay, Sleeper sleeper,
            TotalFieldsLimitWriter totalFieldsLimitWriter) {
        this(elasticsearchOperations, retryDelay, sleeper, totalFieldsLimitWriter, () -> false, 0);
    }

    ProductIndexMappingRunner(ElasticsearchOperations elasticsearchOperations, Duration retryDelay, Sleeper sleeper,
            TotalFieldsLimitWriter totalFieldsLimitWriter, Supplier<Boolean> leanGlobal, long maxFields) {
        this.elasticsearchOperations = elasticsearchOperations;
        this.retryDelay = retryDelay;
        this.sleeper = sleeper;
        this.totalFieldsLimitWriter = totalFieldsLimitWriter;
        this.leanGlobal = leanGlobal;
        this.maxFields = maxFields;
    }

    /**
     * @return true when every configured vertical is written to its own index; the others are logged
     */
    static boolean everyVerticalIndexed(Collection<String> verticalIndexes, Collection<String> verticals) {
        Set<String> missing = GlobalReindexService.verticalsWithoutIndex(verticalIndexes, verticals);
        if (verticals.isEmpty() || !missing.isEmpty()) {
            LOGGER.info("Products index mapping: scores and attributes.indexed stay dynamic, verticals {} have no index"
                    + " of their own ({})", missing, ProductIndexWriter.VERTICAL_INDEXES_PROPERTY);
            return false;
        }
        return true;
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
     * Creates the products index or puts its mapping, retrying on failure. Throws only when the index holds more than
     * {@code max-fields} fields.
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
            Action action;
            long fields;
            try {
                boolean lean = leanGlobal.get();
                action = applyOnce(index, lean);
                fields = fieldCount(elasticsearchOperations.indexOps(Product.class));
                LOGGER.info("Products index mapping: index {}, action {}, attempt {}/{}, {} fields, scores and"
                        + " attributes.indexed {}, {} ms", index, action, attempt, MAX_ATTEMPTS, fields,
                        lean ? "not dynamic" : "dynamic", elapsedMillis(start));
            } catch (RuntimeException e) {
                // Last argument without placeholder: SLF4J prints the full stack trace, Caused by included.
                LOGGER.warn("Products index mapping: index {}, attempt {}/{} failed", index, attempt,
                        MAX_ATTEMPTS, e);
                action = null;
                fields = 0;
            }
            if (action != null) {
                requireFieldCount(index, fields);
                return Optional.of(action);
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

    private Action applyOnce(String index, boolean lean) {
        IndexOperations indexOperations = elasticsearchOperations.indexOps(Product.class);
        if (!indexOperations.exists()) {
            if (!Product.DEFAULT_REPO.equals(index)) {
                throw new IllegalStateException("alias " + index + " absent: create it over "
                        + Product.DEFAULT_REPO + " first (docs/operations/product-index-alias.md)");
            }
            requireAcknowledged(lean
                    ? indexOperations.create(indexOperations.createSettings(), lean(indexOperations.createMapping()))
                    : indexOperations.createWithMapping(), "index creation");
            return Action.CREATED;
        }
        List<IndexInformation> information = indexOperations.getInformation();
        raiseTotalFieldsLimit(indexOperations, information);
        if (information.stream().map(IndexInformation::getMapping)
                .anyMatch(mapping -> mapping != null && GlobalReindexService.isLean(mapping))) {
            // After the switch of a clean reindex, enabled: false cannot go back to an object with fields
            requireAcknowledged(indexOperations.putMapping(GlobalReindexService.leanMapping(
                    indexOperations.createMapping())), "put lean mapping");
            LOGGER.info("Products index mapping: index {} is lean (ADR 0026, section 6), lean mapping put", index);
            return Action.MAPPING_UPDATED;
        }
        requireAcknowledged(lean ? indexOperations.putMapping(lean(indexOperations.createMapping()))
                : indexOperations.putMapping(), "put mapping");
        return Action.MAPPING_UPDATED;
    }

    /**
     * @param mapping {@code product-mappings.json}
     * @return the mapping with {@code dynamic: false} on {@code scores} and {@code attributes.indexed}
     */
    static Document lean(Document mapping) {
        Map<String, Object> properties = asMap(mapping.get("properties"));
        asMap(properties.get("scores")).put("dynamic", "false");
        asMap(asMap(asMap(properties.get("attributes")).get("properties")).get("indexed")).put("dynamic", "false");
        return mapping;
    }

    /**
     * @return the largest number of fields of the concrete indexes behind the name, as Elasticsearch counts them
     *         against {@value #TOTAL_FIELDS_LIMIT}
     */
    private static long fieldCount(IndexOperations indexOperations) {
        long max = 0;
        for (IndexInformation information : indexOperations.getInformation()) {
            Document mapping = information.getMapping();
            if (mapping != null) {
                max = Math.max(max, fieldCount(mapping.get("properties")));
            }
        }
        return max;
    }

    /** Every mapped object and leaf, multi-fields included. */
    static long fieldCount(Object properties) {
        long count = 0;
        if (properties instanceof Map<?, ?> fields) {
            for (Object field : fields.values()) {
                Map<String, Object> definition = asMap(field);
                count += 1 + fieldCount(definition.get("properties")) + fieldCount(definition.get("fields"));
            }
        }
        return count;
    }

    private void requireFieldCount(String index, long fields) {
        if (maxFields > 0 && fields > maxFields) {
            String message = "Products index mapping: index " + index + " holds " + fields
                    + " fields, above api.product-index-mapping.max-fields " + maxFields
                    + ": the api stops starting (ADR 0026, section 4)";
            LOGGER.error(message);
            throw new IllegalStateException(message);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new IllegalStateException("product-mappings.json: object expected, got " + value);
    }

    /**
     * Sets the {@value #TOTAL_FIELDS_LIMIT} of {@code product-settings.json} on each concrete index behind the name when
     * higher than its current one: a limit raised by hand on the index is kept. An alias has no settings of its own,
     * hence one read per concrete index (GOU-4647).
     */
    private void raiseTotalFieldsLimit(IndexOperations indexOperations, List<IndexInformation> concreteIndexes) {
        Long configured = totalFieldsLimit(indexOperations.createSettings());
        if (configured == null) {
            return;
        }
        for (IndexInformation information : concreteIndexes) {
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
