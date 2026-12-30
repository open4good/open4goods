package org.open4goods.mcpserver.service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Agg;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationBucket;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationResult;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AttributeConfig;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CategoryDetails;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.FieldOptions;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Filter;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchResponse;
import org.open4goods.mcpserver.dto.ToolInputs.ProductFilter;
import org.open4goods.mcpserver.dto.ToolResults.CategoryFiltersResult;
import org.open4goods.mcpserver.dto.ToolResults.FilterView;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.exception.InvalidInputException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Technical filters an agent may apply to a category: the single source of the keys of
 * {@code list_category_filters} and of their validation in {@code search_products}.
 *
 * <p>The filters are the indexed attributes the site offers in its filter panel
 * ({@code GET /products/fields/filters/{verticalId}}: money, eco and technical attribute filters), then the other
 * typed attributes of the vertical configuration (dimensions...), which front-api also accepts, plus the brand.
 * A key is the attribute key ({@code WIDTH}, {@code ENERGY_CLASS}...), mapped to its index path
 * ({@code attributes.indexed.WIDTH.numericValue}). front-api does not validate filter fields, so this table is
 * the only guard: price, condition, ImpactScore and offers have their own parameters, and no other field (such as
 * the moderation causes) can reach front-api.</p>
 *
 * <p>{@code search_products} accepts the keys {@code list_category_filters} lists and no other: a typed attribute
 * that no product with an active offer fills in is in neither.</p>
 */
@Service
public class CategoryFilterService {

    /** Type of a filter taking min and max. */
    public static final String NUMERIC = "numeric";

    /** Type of a filter taking values. */
    public static final String KEYWORD = "keyword";

    static final String BRAND_KEY = "BRAND";
    /** Internal measure of the data, not a product feature. */
    static final String DATA_QUALITY_KEY = "DATA_QUALITY";
    /** Most filters of one search. */
    public static final int MAX_FILTERS = 10;
    static final int MAX_VALUES = 25;

    private static final Logger LOGGER = LoggerFactory.getLogger(CategoryFilterService.class);
    private static final String INDEXED_PREFIX = "attributes.indexed.";
    private static final String NUMERIC_SUFFIX = ".numericValue";
    private static final String KEYWORD_SUFFIX = ".value";
    /** {@code attributeValuesOrdering} of an attribute whose values follow its configuration. */
    private static final String MAPPED_ORDER = "MAPPED";
    private static final String BRAND_FIELD = "attributes.referentielAttributes.BRAND";
    /** front-api computes at most 20 aggregations per search. */
    private static final int AGGREGATIONS_PER_CALL = 20;
    /** One histogram bucket: only the exact bounds of the range aggregation are read. */
    private static final double BOUNDS_ONLY_STEP = 1.0E9;

    private final FrontApiClient frontApiClient;
    private final CategoryCatalogService catalog;

    /**
     * @param frontApiClient front-api client (cached field lists and category details)
     * @param catalog        covered categories
     */
    public CategoryFilterService(FrontApiClient frontApiClient, CategoryCatalogService catalog) {
        this.frontApiClient = frontApiClient;
        this.catalog = catalog;
    }

    /**
     * Lists the filters of a covered category with their observed bounds or most frequent values, computed on
     * its products with an active offer on the market of the edition. Filters that no such product fills in are left
     * out.
     *
     * <p>Cached one hour under the edition and the trimmed identifier. A front-api failure is not cached: it reaches the
     * agent as unavailable, and a search with these keys would fail the same way. No {@code sync}: waiters of a failing
     * loader would each run it in turn, outside the bulkhead; the normalized key, the bulkhead and the TTL bound the
     * load.</p>
     *
     * @param edition    edition of the call
     * @param categoryId covered category identifier
     * @return the filters
     */
    @Cacheable(value = "categoryFilters",
            key = "{#edition, T(org.open4goods.mcpserver.service.CategoryCatalogService).normalizedId(#categoryId)}")
    public CategoryFiltersResult describe(Edition edition, String categoryId) {
        Category category = catalog.requireCovered(edition, categoryId);
        LOGGER.info("MCP tool list_category_filters category {}", category.id());
        List<FilterDefinition> definitions = definitions(edition, category.id());
        Map<String, AggregationResult> aggregations = new LinkedHashMap<>();
        for (int start = 0; start < definitions.size(); start += AGGREGATIONS_PER_CALL) {
            List<Agg> aggs = definitions.subList(start, Math.min(definitions.size(), start + AGGREGATIONS_PER_CALL))
                    .stream()
                    .map(CategoryFilterService::aggregation)
                    .toList();
            ProductSearchResponse response = frontApiClient.searchProducts(edition, category.id(), null,
                    new ProductSearchRequest(null, new AggregationRequest(aggs), null), FrontApiClient.COUNT_INCLUDE,
                    0, 1);
            if (response.aggregations() != null) {
                response.aggregations().stream()
                        .filter(Objects::nonNull)
                        .filter(aggregation -> aggregation.name() != null)
                        .forEach(aggregation -> aggregations.put(aggregation.name(), aggregation));
            }
        }
        List<FilterView> filters = new ArrayList<>();
        for (FilterDefinition definition : definitions) {
            FilterView view = measuredView(definition, aggregations.get(definition.key()));
            if (view != null) {
                filters.add(view);
            }
        }
        return new CategoryFiltersResult(category.id(), filters, "Utilise ces clés dans search_products.filters : min "
                + "et/ou max pour un filtre numeric, values pour un filtre keyword. Bornes et valeurs observées sur les "
                + "produits ayant une offre active.");
    }

    /**
     * Checks the size of the filters given by the agent, before any front-api call: count, key length, number and
     * length of the values.
     *
     * @param requested filters of {@code search_products}, possibly {@code null}
     * @throws InvalidInputException when a bound is exceeded
     */
    public static void checkBounds(List<ProductFilter> requested) {
        if (requested == null) {
            return;
        }
        if (requested.size() > MAX_FILTERS) {
            throw new InvalidInputException("Donne au plus " + MAX_FILTERS + " filtres.");
        }
        for (ProductFilter filter : requested) {
            if (filter == null) {
                continue;
            }
            InputLimits.checkFilterKey(filter.key());
            if (filter.values() != null && filter.values().size() > MAX_VALUES) {
                throw new InvalidInputException("Un filtre keyword attend au plus " + MAX_VALUES + " valeurs (voir "
                        + "list_category_filters).");
            }
            InputLimits.checkFilterValues(filter.values());
        }
    }

    /**
     * Converts the filters given by the agent to front-api filters. The accepted keys are the ones
     * {@code list_category_filters} lists ({@code listed}, the cached result of {@link #describe}, read by the
     * caller through the bean so that the cache applies): a typed attribute that no product with an active offer fills
     * in is refused, as it is not listed.
     *
     * @param edition   edition of the call
     * @param listed    filters of the category as {@code list_category_filters} gives them
     * @param requested filters of {@code search_products}, possibly {@code null}
     * @return the front-api filters, possibly empty
     * @throws InvalidInputException for a filter too large, an unknown key (named, bounded) or a filter without
     *                               bounds or values
     */
    public List<Filter> toFilters(Edition edition, CategoryFiltersResult listed, List<ProductFilter> requested) {
        if (requested == null || requested.isEmpty()) {
            return List.of();
        }
        checkBounds(requested);
        Set<String> listedKeys = listed.filters() == null ? Set.of() : listed.filters().stream()
                .map(FilterView::key)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, FilterDefinition> byKey = new LinkedHashMap<>();
        // The mapping of a key comes from the table only, never from the agent.
        definitions(edition, listed.categoryId()).stream()
                .filter(definition -> listedKeys.contains(definition.key()))
                .forEach(definition -> byKey.put(definition.key().toUpperCase(Locale.ROOT), definition));
        List<Filter> filters = new ArrayList<>();
        for (ProductFilter filter : requested) {
            String key = filter == null || filter.key() == null ? null : filter.key().trim().toUpperCase(Locale.ROOT);
            FilterDefinition definition = key == null ? null : byKey.get(key);
            if (definition == null) {
                // Only a key of the table reaches front-api; the agent's key is repeated bounded, to be fixed.
                throw new InvalidInputException("Filtre inconnu pour cette catégorie : "
                        + InputLimits.echo(filter == null ? null : filter.key()) + ". Filtres possibles : "
                        + String.join(", ", byKey.values().stream().map(FilterDefinition::key).toList())
                        + " (voir list_category_filters).");
            }
            filters.add(toFilter(definition, filter));
        }
        return filters;
    }

    /**
     * @param edition    edition of the call
     * @param categoryId covered category identifier
     * @return the filters of the category, in the order of the site's filter panel
     */
    List<FilterDefinition> definitions(Edition edition, String categoryId) {
        Optional<FieldOptions> options = frontApiClient.filterFields(edition, categoryId);
        Map<String, AttributeConfig> configs = attributeConfigs(edition, categoryId);
        Map<String, FilterDefinition> definitions = new LinkedHashMap<>();
        options.ifPresent(fields -> Stream.of(fields.global(), fields.impact(), fields.technical())
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .filter(Objects::nonNull)
                .map(field -> definition(field.mapping(), field.title(), configs))
                .filter(Objects::nonNull)
                .forEach(definition -> definitions.putIfAbsent(definition.key(), definition)));
        configs.values().stream()
                .map(config -> definition(indexedMapping(config), null, configs))
                .filter(Objects::nonNull)
                .forEach(definition -> definitions.putIfAbsent(definition.key(), definition));
        definitions.remove(DATA_QUALITY_KEY);
        definitions.putIfAbsent(BRAND_KEY, new FilterDefinition(BRAND_KEY, "Marque", KEYWORD, null, BRAND_FIELD,
                List.of()));
        return List.copyOf(definitions.values());
    }

    private Map<String, AttributeConfig> attributeConfigs(Edition edition, String categoryId) {
        Map<String, AttributeConfig> configs = new LinkedHashMap<>();
        frontApiClient.category(edition, categoryId)
                .map(CategoryDetails::attributesConfig)
                .filter(config -> config.configs() != null)
                .ifPresent(config -> config.configs().stream()
                        .filter(Objects::nonNull)
                        .filter(attribute -> attribute.key() != null)
                        .forEach(attribute -> configs.putIfAbsent(attribute.key(), attribute)));
        return configs;
    }

    /**
     * Same rule as front-api ({@code SearchService.toIndexedAttribute}): the typed sub-field of a numeric attribute,
     * the keyword {@code value} of a text or boolean attribute (a boolean holds {@code TRUE} there, GOU-3030).
     */
    private static String indexedMapping(AttributeConfig config) {
        if ("NUMERIC".equals(config.filteringType())) {
            return INDEXED_PREFIX + config.key() + NUMERIC_SUFFIX;
        }
        if ("TEXT".equals(config.filteringType()) || "BOOLEAN".equals(config.filteringType())) {
            return INDEXED_PREFIX + config.key() + KEYWORD_SUFFIX;
        }
        return null;
    }

    private static FilterDefinition definition(String mapping, String title, Map<String, AttributeConfig> configs) {
        if (mapping == null || !mapping.startsWith(INDEXED_PREFIX)) {
            return null;
        }
        String type;
        String key;
        if (mapping.endsWith(NUMERIC_SUFFIX)) {
            type = NUMERIC;
            key = mapping.substring(INDEXED_PREFIX.length(), mapping.length() - NUMERIC_SUFFIX.length());
        }
        else if (mapping.endsWith(KEYWORD_SUFFIX)) {
            type = KEYWORD;
            key = mapping.substring(INDEXED_PREFIX.length(), mapping.length() - KEYWORD_SUFFIX.length());
        }
        else {
            // A bare object path (no typed sub-field) cannot be filtered or aggregated.
            return null;
        }
        if (!StringUtils.hasText(key) || key.indexOf('.') >= 0) {
            return null;
        }
        AttributeConfig config = configs.get(key);
        String name = StringUtils.hasText(title) ? title
                : config != null && StringUtils.hasText(config.name()) ? config.name() : key;
        String unit = config == null ? null : StringUtils.hasText(config.unit()) ? config.unit()
                : StringUtils.hasText(config.suffix()) ? config.suffix().trim() : null;
        return new FilterDefinition(key, name, type, unit, mapping, KEYWORD.equals(type) ? valueOrder(config) : List.of());
    }

    /**
     * The configured order of the values of a keyword attribute: {@code MAPPED} orders them as its parser's
     * {@code tokenMatch} ({@code A+++} to {@code G} for the energy class), reversed by
     * {@code attributeValuesReverseOrder}. front-api returns them by count and does not apply it.
     *
     * @param config attribute configuration, possibly {@code null}
     * @return the values in order, empty when the attribute is ordered by count
     */
    private static List<String> valueOrder(AttributeConfig config) {
        if (config == null || !MAPPED_ORDER.equals(config.attributeValuesOrdering()) || config.parser() == null
                || config.parser().tokenMatch() == null) {
            return List.of();
        }
        List<String> order = new ArrayList<>(config.parser().tokenMatch().stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .distinct()
                .toList());
        if (Boolean.TRUE.equals(config.attributeValuesReverseOrder())) {
            Collections.reverse(order);
        }
        return List.copyOf(order);
    }

    private static Agg aggregation(FilterDefinition definition) {
        return NUMERIC.equals(definition.type())
                ? new Agg(definition.key(), definition.mapping(), "range", null, null, null, BOUNDS_ONLY_STEP)
                : new Agg(definition.key(), definition.mapping(), "terms", null, null, MAX_VALUES, null);
    }

    private static FilterView measuredView(FilterDefinition definition, AggregationResult aggregation) {
        if (aggregation == null || aggregation.buckets() == null) {
            return null;
        }
        List<AggregationBucket> filled = aggregation.buckets().stream()
                .filter(Objects::nonNull)
                .filter(bucket -> !Boolean.TRUE.equals(bucket.missing()))
                .filter(bucket -> bucket.count() != null && bucket.count() > 0)
                .toList();
        if (filled.isEmpty()) {
            return null;
        }
        if (NUMERIC.equals(definition.type())) {
            return new FilterView(definition.key(), definition.name(), definition.type(), definition.unit(),
                    finite(aggregation.min()), finite(aggregation.max()), null, null);
        }
        List<String> order = definition.valueOrder();
        // Configured order first (the sort is stable: values outside it keep their count order, after it).
        List<String> values = filled.stream()
                .map(AggregationBucket::key)
                .filter(StringUtils::hasText)
                .limit(MAX_VALUES)
                .sorted(Comparator.comparingInt(value -> order.contains(value) ? order.indexOf(value) : order.size()))
                .toList();
        // Label of a value code, in the order of the values (ADR 0025 section 10); absent when it has none
        Map<String, String> bucketLabels = filled.stream()
                .filter(bucket -> StringUtils.hasText(bucket.key()) && StringUtils.hasText(bucket.label()))
                .collect(Collectors.toMap(AggregationBucket::key, bucket -> bucket.label().trim(), (a, b) -> a));
        Map<String, String> labels = new LinkedHashMap<>();
        values.stream().filter(bucketLabels::containsKey).forEach(value -> labels.put(value, bucketLabels.get(value)));
        return new FilterView(definition.key(), definition.name(), definition.type(), definition.unit(), null, null,
                values.isEmpty() ? null : values, labels.isEmpty() ? null : labels);
    }

    private static Filter toFilter(FilterDefinition definition, ProductFilter filter) {
        if (NUMERIC.equals(definition.type())) {
            if (filter.min() == null && filter.max() == null) {
                throw new InvalidInputException("Le filtre " + definition.key() + " est numérique : donne min et/ou max.");
            }
            if (!isFinite(filter.min()) || !isFinite(filter.max())
                    || (filter.min() != null && filter.max() != null && filter.min() > filter.max())) {
                throw new InvalidInputException("Le filtre " + definition.key() + " a des bornes invalides.");
            }
            return new Filter(definition.mapping(), "range", null, filter.min(), filter.max());
        }
        List<String> values = filter.values() == null ? List.of() : filter.values().stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                // Brands are indexed upper case without accents, as list_category_filters shows them.
                .map(value -> BRAND_KEY.equals(definition.key()) ? brand(value) : value)
                .distinct()
                .toList();
        if (values.isEmpty() || values.size() > MAX_VALUES) {
            throw new InvalidInputException("Le filtre " + definition.key() + " attend entre 1 et " + MAX_VALUES
                    + " valeurs (voir list_category_filters).");
        }
        return new Filter(definition.mapping(), "term", values, null, null);
    }

    private static String brand(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT);
    }

    private static boolean isFinite(Double value) {
        return value == null || Double.isFinite(value);
    }

    private static Double finite(Double value) {
        return value == null || !Double.isFinite(value) ? null : ProductViewMapper.round2(value);
    }

    /**
     * One filter of a category.
     *
     * @param key        key given to agents
     * @param name       localised name
     * @param type       {@link #NUMERIC} or {@link #KEYWORD}
     * @param unit       unit of a numeric value, possibly {@code null}
     * @param mapping    index path sent to front-api, never shown to agents
     * @param valueOrder configured order of the values of a keyword filter, empty to keep front-api's count order
     */
    record FilterDefinition(String key, String name, String type, String unit, String mapping, List<String> valueOrder) {
    }
}
