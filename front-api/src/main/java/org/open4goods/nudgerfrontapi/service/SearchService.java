package org.open4goods.nudgerfrontapi.service;

import java.text.Normalizer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.constants.CacheConstants;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductDuplicateGroups;
import org.open4goods.model.product.ProductIndexability;
import org.open4goods.model.product.Score;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.vertical.AggregationConfiguration;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.dto.PageDto;
import org.open4goods.nudgerfrontapi.dto.PageMetaDto;
import org.open4goods.nudgerfrontapi.dto.product.FieldMetadataDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto.ProductDtoSortableFields;
import org.open4goods.nudgerfrontapi.dto.product.ProductFieldOptionsResponse;
import org.open4goods.nudgerfrontapi.dto.search.AggregationBucketDto;
import org.open4goods.nudgerfrontapi.service.exception.SearchResponseTooLargeException;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.AggType;
import org.open4goods.nudgerfrontapi.dto.search.AggregationResponseDto;
import org.open4goods.nudgerfrontapi.dto.search.AllowedGlobalAggregations;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.Filter;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterField;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterOperator;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterValueType;
import org.open4goods.nudgerfrontapi.dto.search.ProductSearchResponseDto;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.MarketPriceFields;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.NoSuchIndexException;
import org.springframework.data.elasticsearch.UncategorizedElasticsearchException;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchAggregation;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchAggregations;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.Script;
import co.elastic.clients.elasticsearch._types.SortOptions;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregation;
import co.elastic.clients.elasticsearch._types.aggregations.FiltersBucket;
import co.elastic.clients.elasticsearch._types.aggregations.HistogramAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.HistogramBucket;
import co.elastic.clients.elasticsearch._types.aggregations.LongTermsAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.LongTermsBucket;
import co.elastic.clients.elasticsearch._types.aggregations.MissingAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.StatsAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import co.elastic.clients.elasticsearch._types.mapping.FieldType;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.FunctionBoostMode;
import co.elastic.clients.elasticsearch._types.query_dsl.FunctionScoreMode;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.json.JsonData;
import jakarta.annotation.PostConstruct;

/**
 * Dedicated search service tailored for the frontend API.
 *
 * <p>
 * The implementation mirrors the behaviour of the historical
 * {@code verticalSearch} method located in the commons module while remaining
 * self contained. It supports vertical scoping, textual queries and aggregation
 * descriptors defined by {@link AggregationRequestDto} so the Nuxt frontend can
 * build charts with a single API call.
 * </p>
 */
@Service
public class SearchService {

	private static final Logger LOGGER = LoggerFactory.getLogger(SearchService.class);
	private static final String MISSING_BUCKET = "ES-UNKNOWN";
	/** Conditions of a second-hand offer, one single choice for the reader. */
	private static final List<String> SECOND_HAND = List.of(ProductCondition.OCCASION.name(),
			ProductCondition.REFURBISHED.name());
	private static final int DEFAULT_BUCKET_COUNT = 10;
	private static final int DEFAULT_TERMS_SIZE = 50;
	/** Maximum page size served by product searches, whatever the client asks. */
	public static final int MAX_PAGE_SIZE = 100;
	/** Maximum buckets returned per terms or histogram aggregation. */
	public static final int MAX_AGG_BUCKETS = 200;
	/**
	 * Maximum number of aggregations honoured in one search request. Sized above the largest
	 * category page (all filters of a vertical, see {@code SearchServiceAggregationBoundTest}) so
	 * that the bound only protects against abusive requests and never drops a facet silently.
	 */
	public static final int MAX_AGGREGATIONS = 64;
	private static final String COUNTS_AGGREGATION = "counts";
	private static final int GLOBAL_SEARCH_LIMIT = 20;
	/**
	 * Order of a search that names a category ({@link #categoryNamedBy}). Its products have the same score when they
	 * have no offer on the market of the edition: the number of offers on all markets decides, then the GTIN.
	 */
	private static final List<SortOptions> NAMED_CATEGORY_SORT = List.of(
			SortOptions.of(s -> s.score(o -> o.order(SortOrder.Desc))),
			SortOptions.of(s -> s.field(f -> f.field("offersCount").order(SortOrder.Desc).missing(0L))),
			SortOptions.of(s -> s.field(f -> f.field(ProductRepository.STABLE_SORT_TIE_BREAK_FIELD).order(SortOrder.Asc)
					.unmappedType(FieldType.Keyword).missing("_last"))));
	/** A query of 8 to 14 digits is a GTIN (EAN-8 to GTIN-14). */
	private static final Pattern GTIN_QUERY = Pattern.compile("\\d{8,14}");
	/** Typo tolerance of the global search fallback: 0 edit up to 2 letters, 1 up to 5, 2 beyond. */
	private static final String FUZZINESS = "AUTO";
	/** Leading characters that must match exactly in the fallback, which also bounds the term expansion. */
	private static final int FUZZY_PREFIX_LENGTH = 1;
	private static final int SUGGEST_RESULT_LIMIT = 5;
	/**
	 * Source fields read by {@code mapSuggestHit}: the best price is the cheapest fresh offer, so the offers are read,
	 * not the precomputed minimal price (GOU-2960). The ImpactScore comes with the fields of the rule that shows it.
	 */
	static final String[] SUGGEST_SOURCE_INCLUDES = StringUtils.concatenateStringArrays(
			new String[] { "attributes.referentielAttributes.MODEL", "attributes.referentielAttributes.BRAND",
					"attributes.referentielAttributes.GTIN", "coverImagePath", "vertical", "names.displayName" },
			ProductIndexability.SHOWN_IMPACT_SCORE_FIELDS.toArray(String[]::new));
	private static final String DEFAULT_LANGUAGE_KEY = "default";
	private static final String OFFER_NAMES_DENSITY_SCRIPT = """
			if (params.tokens == null || params.tokens.isEmpty()) { return _score; }
			def offers = params['_source'].offerNames;
			if (offers == null) { return _score; }
			double matched = 0;
			for (token in params.tokens) {
			    if (token == null) { continue; }
			    for (offer in offers) {
			        if (offer == null) { continue; }
			        if (offer.toLowerCase().contains(token)) {
			            matched += 1;
			            break;
			        }
			    }
			}
			double density = matched / params.tokens.size();
			if (density <= 0) { return _score; }
			return _score * (1.0 + density);
			""";
	private static final String EXCLUDED_FIELD = "excluded";
	private static final String EXCLUDED_CAUSES_FIELD = FilterField.excludedCauses.fieldPath();
	private static final Set<String> BOOLEAN_AGGREGATION_FIELDS = Set.of();
	private static final String SORT_FIELD_PRICE = MarketPriceFields.MIN_PRICE;
	private static final String SORT_FIELD_BRAND = "attributes.referentielAttributes.BRAND";
	private static final String SORT_FIELD_ECOSCORE = ProductRepository.IMPACT_SCORE_FIELD;
	private static final String CURRENT_HISTOGRAM = "histogram";
	private static final String CURRENT_STATS = "stats";
	private static final String IMPACT_SCORE_FIELD_PREFIX = "scores.ECOSCORE.";
	private static final String RANKING_SUFFIX = ".ranking";
	/** Lifetime of a {@link #rankedCount}: the one of the cached {@link #search} results. */
	private static final Duration RANKED_COUNT_TTL = Duration.ofHours(1);
	private static final String DUPLICATE_GROUP_VERTICAL_FIELD = "duplicateGroup.vertical";
	private static final String DUPLICATE_GROUP_CANONICALISED_FIELD = "duplicateGroup.canonicalised";
	private static final String MODEL_GROUP_HEAD_FIELD = "modelGroup.head";
    private static final String VALUE_TYPE_NUMERIC = "numeric";
    private static final String VALUE_TYPE_TEXT = "text";
    private static final String NUMERIC_VALUE_SUFFIX = ".numericValue";
    private static final String KEYWORD_VALUE_SUFFIX = ".value";
    private static final String INDEXED_ATTRIBUTE_PREFIX = "attributes.indexed.";

	private final ProductRepository repository;
	private final VerticalsConfigService verticalsConfigService;
	private final ProductMappingService productMappingService;
	private final ApiProperties apiProperties;
	private final OfferFreshnessService offerFreshnessService;
	private final GlobalSearchRelevance globalSearchRelevance;
	/** Relevance rules per query language: stop words, {@code of} and {@code for} words (GOU-4418). */
	private final Map<SearchLanguage, GlobalSearchRelevance> languageRelevances = new EnumMap<>(SearchLanguage.class);
	private final MasterCanonicalProperties masterCanonicalProperties;
	private final SameProductViewService sameProductViewService;
	private volatile List<VerticalSuggestionEntry> verticalSuggestions = List.of();
	/** {@link #rankedCount} per vertical and score. */
	private final Map<String, RankedCount> rankedCounts = new ConcurrentHashMap<>();

	public SearchService(ProductRepository repository, VerticalsConfigService verticalsConfigService,
			@Lazy ProductMappingService productMappingService, ApiProperties apiProperties,
			OfferFreshnessService offerFreshnessService, GlobalSearchProperties globalSearchProperties,
			MasterCanonicalProperties masterCanonicalProperties, SameProductViewService sameProductViewService) {
		this.repository = repository;
		this.verticalsConfigService = verticalsConfigService;
		this.productMappingService = productMappingService;
		this.apiProperties = apiProperties;
		this.offerFreshnessService = offerFreshnessService;
		for (SearchLanguage language : SearchLanguage.values()) {
			languageRelevances.put(language,
					new GlobalSearchRelevance(globalSearchProperties, offerFreshnessService, language));
		}
		this.globalSearchRelevance = languageRelevances.get(SearchLanguage.FR);
		this.masterCanonicalProperties = masterCanonicalProperties;
		this.sameProductViewService = sameProductViewService;
	}

	@PostConstruct
	void initializeSuggestIndex() {
		rebuildVerticalSuggestions();
	}


    /**
     * Resolve the search capabilities for the requested vertical.
     *
     * @param normalizedVerticalId optional vertical identifier supplied by the client
     * @param edition       edition of the site
     * @param globalFields         list of fields available regardless of the vertical
     * @return aggregation, sort and filter capabilities derived from the vertical configuration
     */
    public SearchCapabilities buildSearchCapabilities(String normalizedVerticalId, Edition edition,
            List<FieldMetadataDto> globalFields) {
        LOGGER.info(
                "Entering buildSearchCapabilities(normalizedVerticalId={}, edition={}, globalFieldCount={})",
                normalizedVerticalId, edition, globalFields != null ? globalFields.size() : 0);
        boolean hasVertical = StringUtils.hasText(normalizedVerticalId);
        VerticalConfig config = hasVertical ? verticalsConfigService.getConfigById(normalizedVerticalId) : null;
        ProductFieldOptionsResponse fieldOptions = resolveVerticalFields(config, edition, globalFields);
        Set<String> allowedFilters = collectAllowedFieldMappings(fieldOptions);
        augmentWithAttributesConfig(allowedFilters, config);
        augmentWithAggregatedScores(allowedFilters, config);
        Set<String> allowedSorts = collectGlobalSortMappings();
        if (hasVertical) {
            allowedSorts.addAll(allowedFilters);
        }
        Set<String> allowedAggregations = collectAllowedAggregationMappings(allowedFilters, config);
        return new SearchCapabilities(allowedFilters, allowedSorts, allowedAggregations);
    }

    public ProductFieldOptionsResponse resolveVerticalFields(VerticalConfig config, Edition edition,
            List<FieldMetadataDto> globalFields) {
        LOGGER.info(
                "Entering resolveVerticalFields(config={}, edition={}, globalFieldCount={})",
                config, edition, globalFields != null ? globalFields.size() : 0);
        List<FieldMetadataDto> immutableGlobal = List.copyOf(globalFields);
        if (config == null) {
            return new ProductFieldOptionsResponse(immutableGlobal, List.of(), List.of());
        }

        // Global ("Les sous") = core global numeric fields (price, offersCount) followed by the
        // vertical money filters (e.g. USAGE_COST_YEAR), which therefore appear last in the group.
        List<FieldMetadataDto> globalCombined = new ArrayList<>(immutableGlobal);
        List<FieldMetadataDto> moneyFields = mapVerticalAttributeFilters(config.getMoneyFilters(), config, edition);
        // Without the electricity price of the market, the usage cost is unknown: no filter on it
        boolean usageCostKnown = config.usageCostFactor(Edition.orDefault(edition).market()) != null;
        moneyFields.stream().filter(field -> usageCostKnown || !UsageCostConversion.FIELD.equals(field.mapping()))
                .forEach(globalCombined::add);
        List<FieldMetadataDto> globalWithAggregation = augmentFieldsWithAggregationMetadata(globalCombined, config);
        List<FieldMetadataDto> impactFields = new ArrayList<>();

        // Prepend the main ECOSCORE entries so they appear first in the impact section.
        FieldMetadataDto.AggregationMetadata ecoscoreAgg = resolveAggregationMetadata(config, "scores.ECOSCORE.value", "ECOSCORE");
        impactFields.add(new FieldMetadataDto("scores.ECOSCORE.value", "Impact Score", null, VALUE_TYPE_NUMERIC, ecoscoreAgg));

        // Manufacturing country (resolved from the GTIN prefix) belongs to the "La planète" group.
        // Title is left null so the frontend localises it (category.filters.fields.country).
        impactFields.add(new FieldMetadataDto("gtinInfos.country", null, null, VALUE_TYPE_TEXT, null));

        // Eco filters are vertical-level ecological filters configured in YAML and
        // should be rendered with impact filters in the frontend.
        impactFields.addAll(mapVerticalAttributeFilters(config.getEcoFilters(), config, edition));
        mapImpactScores(config, edition).forEach(impactFields::add);

        List<FieldMetadataDto> technicalFields = new ArrayList<>();
        technicalFields.addAll(mapVerticalAttributeFilters(config.getGlobalTechnicalFilters(), config, edition));
        technicalFields.addAll(mapVerticalAttributeFilters(config.getTechnicalFilters(), config, edition));

        // Deduplicate technical fields by mapping to prevent duplicates when the same
        // attribute appears in both technical filter lists (globalTechnicalFilters, technicalFilters)
        Map<String, FieldMetadataDto> deduplicatedTechnical = new LinkedHashMap<>();
        for (FieldMetadataDto field : technicalFields) {
            if (field != null && StringUtils.hasText(field.mapping())) {
                deduplicatedTechnical.putIfAbsent(field.mapping(), field);
            }
        }
        List<FieldMetadataDto> uniqueTechnicalFields = new ArrayList<>(deduplicatedTechnical.values());

        return new ProductFieldOptionsResponse(globalWithAggregation, List.copyOf(impactFields), List.copyOf(uniqueTechnicalFields));
    }

    private Set<String> collectAllowedFieldMappings(ProductFieldOptionsResponse fieldOptions) {
        LOGGER.info("Entering collectAllowedFieldMappings(fieldOptions={})", fieldOptions);
        Set<String> allowed = new HashSet<>();
        if (fieldOptions == null) {
            return allowed;
        }
        addFieldMappings(allowed, fieldOptions.global());
        addFieldMappings(allowed, fieldOptions.impact());
        addFieldMappings(allowed, fieldOptions.technical());
        return allowed;
    }

    private void addFieldMappings(Set<String> target, List<FieldMetadataDto> fields) {
        LOGGER.info("Entering addFieldMappings(currentTargetSize={}, fieldsSize={})",
                target != null ? target.size() : 0, fields != null ? fields.size() : null);
        if (fields == null) {
            return;
        }
        for (FieldMetadataDto field : fields) {
            if (field == null) {
                continue;
            }
            if (StringUtils.hasText(field.mapping())) {
                target.add(field.mapping());
            }
        }
    }

    private void augmentWithAttributesConfig(Set<String> target, VerticalConfig config) {
        LOGGER.info("Entering augmentWithAttributesConfig(targetSize={}, config={})",
                target != null ? target.size() : 0, config);
        if (target == null || config == null || config.getAttributesConfig() == null
                || config.getAttributesConfig().getConfigs() == null) {
            return;
        }
        for (AttributeConfig attribute : config.getAttributesConfig().getConfigs()) {
            if (attribute == null || !StringUtils.hasText(attribute.getKey())) {
                continue;
            }
            String mapping = toIndexedAttribute(attribute.getKey().trim(), config);
            if (mapping != null) {
                target.add(mapping);
            }
        }
    }

    private void augmentWithAggregatedScores(Set<String> target, VerticalConfig config) {
        LOGGER.info("Entering augmentWithAggregatedScores(targetSize={}, config={})",
                target != null ? target.size() : 0, config);
        if (target == null || config == null || config.getAggregatedScores() == null) {
            return;
        }
        for (String score : config.getAggregatedScores()) {
            if (!StringUtils.hasText(score)) {
                continue;
            }
            String mapping = "scores." + score.trim()+".value";
            target.add(mapping);
        }

        if (config.getCompositeScores() == null) {
            return;
        }
        for (String score : config.getCompositeScores()) {
            if (!StringUtils.hasText(score)) {
                continue;
            }
            String mapping = "scores." + score.trim()+".value";
            target.add(mapping);
        }
    }

    private Set<String> collectAllowedAggregationMappings(Set<String> allowedFilterMappings, VerticalConfig config) {
        LOGGER.info("Entering collectAllowedAggregationMappings(allowedFilterMappingsSize={}, config={})",
                allowedFilterMappings != null ? allowedFilterMappings.size() : 0, config);
        Set<String> allowed = new HashSet<>(allowedFilterMappings);
        
        // Always allow global aggregations (like offersCount) regardless of vertical configuration
        Arrays.stream(AllowedGlobalAggregations.values())
                .map(AllowedGlobalAggregations::fieldPath)
                .forEach(allowed::add);

        if (config == null || config.getAggregationConfiguration() == null) {
            return allowed;
        }
        config.getAggregationConfiguration().keySet()
                .forEach(candidate -> addAggregationKeyVariants(allowed, candidate, config));
        return allowed;
    }

    private void addAggregationKeyVariants(Set<String> target, String candidate, VerticalConfig config) {
        LOGGER.info("Entering addAggregationKeyVariants(candidate={}, config={})", candidate, config);
        if (!StringUtils.hasText(candidate)) {
            return;
        }
        String normalized = candidate.trim();
        target.add(normalized);
        if (normalized.endsWith(NUMERIC_VALUE_SUFFIX)) {
            String base = normalized.substring(0, normalized.length() - NUMERIC_VALUE_SUFFIX.length());
            if (!base.isEmpty()) {
                target.add(base);
            }
            return;
        }
        if (normalized.endsWith(KEYWORD_VALUE_SUFFIX)) {
            String base = normalized.substring(0, normalized.length() - KEYWORD_VALUE_SUFFIX.length());
            if (!base.isEmpty()) {
                target.add(base);
            }
            return;
        }
        if (normalized.startsWith(INDEXED_ATTRIBUTE_PREFIX)) {
            String attributeKey = normalized.substring(INDEXED_ATTRIBUTE_PREFIX.length());
            String valueType = resolveAttributeValueType(config, attributeKey);
            if (VALUE_TYPE_NUMERIC.equals(valueType)) {
                target.add(normalized + NUMERIC_VALUE_SUFFIX);
            } else if (VALUE_TYPE_TEXT.equals(valueType)) {
                target.add(normalized + KEYWORD_VALUE_SUFFIX);
            }
        }
    }

    private Set<String> collectGlobalSortMappings() {
        LOGGER.info("Entering collectGlobalSortMappings()");
        Set<String> fields = new HashSet<>();
        for (ProductDtoSortableFields field : ProductDtoSortableFields.values()) {
            fields.add(field.getText());
        }
        return fields;
    }

    private List<FieldMetadataDto> augmentFieldsWithAggregationMetadata(List<FieldMetadataDto> fields, VerticalConfig config) {
        LOGGER.info("Entering augmentFieldsWithAggregationMetadata(fieldsSize={}, config={})",
                fields != null ? fields.size() : null, config);
        if (fields == null || fields.isEmpty()) {
            return List.of();
        }
        List<FieldMetadataDto> results = new ArrayList<>(fields.size());
        for (FieldMetadataDto field : fields) {
            if (field == null) {
                continue;
            }
            if (!StringUtils.hasText(field.mapping())) {
                results.add(field);
                continue;
            }
            FieldMetadataDto.AggregationMetadata existing = field.aggregationConfiguration();
            if (existing != null) {
                results.add(field);
                continue;
            }
            FieldMetadataDto.AggregationMetadata resolved = resolveAggregationMetadata(config, field.mapping());
            if (resolved == null) {
                results.add(field);
            } else {
                results.add(new FieldMetadataDto(field.mapping(), field.title(), field.description(), field.valueType(), resolved));
            }
        }
        return List.copyOf(results);
    }

    private FieldMetadataDto.AggregationMetadata resolveAggregationMetadata(VerticalConfig config, String mapping,
            String... fallbackKeys) {
        LOGGER.info("Entering resolveAggregationMetadata(mapping={}, fallbackKeysCount={}, config={})", mapping,
                fallbackKeys != null ? fallbackKeys.length : 0, config);
        AggregationConfiguration aggregationConfig = findAggregationConfiguration(config, mapping, fallbackKeys);
        if (aggregationConfig == null) {
            return null;
        }
        Integer buckets = aggregationConfig.getBuckets();
        Double interval = aggregationConfig.getInterval();
        if (buckets == null && interval == null) {
            return null;
        }
        return new FieldMetadataDto.AggregationMetadata(buckets, interval);
    }

    private AggregationConfiguration findAggregationConfiguration(VerticalConfig config, String mapping,
            String... fallbackKeys) {
        LOGGER.info("Entering findAggregationConfiguration(mapping={}, fallbackKeysCount={}, config={})", mapping,
                fallbackKeys != null ? fallbackKeys.length : 0, config);
        if (config == null) {
            return null;
        }
        List<String> candidates = new ArrayList<>();
        addAggregationCandidate(candidates, mapping);
        if (fallbackKeys != null) {
            for (String fallback : fallbackKeys) {
                addAggregationCandidate(candidates, fallback);
            }
        }
        for (String candidate : candidates) {
            AggregationConfiguration resolved = config.getAggregationConfigurationFor(candidate);
            if (resolved != null) {
                return resolved;
            }
        }
        return null;
    }

    private void addAggregationCandidate(List<String> target, String value) {
        LOGGER.info("Entering addAggregationCandidate(value={})", value);
        if (!StringUtils.hasText(value)) {
            return;
        }
        String normalized = value.trim();
        if (!target.contains(normalized)) {
            target.add(normalized);
        }
        if (normalized.endsWith(NUMERIC_VALUE_SUFFIX)) {
            String shortened = normalized.substring(0, normalized.length() - NUMERIC_VALUE_SUFFIX.length());
            if (!shortened.isEmpty() && !target.contains(shortened)) {
                target.add(shortened);
            }
        }
        if (normalized.endsWith(KEYWORD_VALUE_SUFFIX)) {
            String shortened = normalized.substring(0, normalized.length() - KEYWORD_VALUE_SUFFIX.length());
            if (!shortened.isEmpty() && !target.contains(shortened)) {
                target.add(shortened);
            }
        }
    }

    private List<FieldMetadataDto> mapImpactScores(VerticalConfig config, Edition edition) {
        LOGGER.info("Entering mapImpactScores(config={}, edition={})", config, edition);
        List<FieldMetadataDto> results = new ArrayList<>();
        for (String normalizedKey : impactScoreCriteriaKeys(config)) {
            AttributeConfig attributeConfig = config.getAttributesConfig() == null
                    ? null
                    : config.getAttributesConfig().getAttributeConfigByKey(normalizedKey);
            if (attributeConfig == null) {
                // A score listed in no matrix (BRAND_RELIABILITY) takes its labels from the catalogue (GOU-4705).
                attributeConfig = verticalsConfigService.getCatalogAttributeConfig(normalizedKey);
            }

            // Titles and descriptions now rely on attribute metadata when available.
            String title = resolveImpactScoreTitle(attributeConfig, normalizedKey, edition);
            String description = resolveImpactScoreDescription(attributeConfig, edition);

            String mapping = "scores." + normalizedKey + ".value";
            FieldMetadataDto.AggregationMetadata aggregation = resolveAggregationMetadata(config, mapping, normalizedKey);
            // relativ is not indexed (enabled: false): only the raw value is a filter (ADR 0026, section 5).
            results.add(new FieldMetadataDto(mapping, title, description, VALUE_TYPE_NUMERIC, aggregation));
        }
        return List.copyOf(results);
    }

    /**
     * Criteria whose {@code scores.<key>.value} is published and aggregatable: {@code availableImpactScoreCriterias}
     * followed by the keys of the active ImpactScore matrix. In V2 the matrix holds criteria absent from the V1 list
     * (e.g. {@code ENERGY_EFFICIENCY_INDEX}), which the product page aggregates (GOU-3803).
     *
     * @param config the vertical configuration
     * @return the trimmed, non-blank keys, deduplicated, in that order
     */
    private Set<String> impactScoreCriteriaKeys(VerticalConfig config) {
        Set<String> keys = new LinkedHashSet<>();
        if (config.getAvailableImpactScoreCriterias() != null) {
            config.getAvailableImpactScoreCriterias().forEach(key -> addTrimmedKey(keys, key));
        }
        if (config.getImpactScoreConfig() != null) {
            config.getImpactScoreConfig().activeCriteriasPonderation().keySet().forEach(key -> addTrimmedKey(keys, key));
        }
        return keys;
    }

    private static void addTrimmedKey(Set<String> keys, String key) {
        if (StringUtils.hasText(key)) {
            keys.add(key.trim());
        }
    }

    private String resolveImpactScoreTitle(AttributeConfig attributeConfig, String key, Edition edition) {
        String localizedTitle = attributeConfig == null ? null : edition.localise(attributeConfig.getScoreTitle());
        if (!StringUtils.hasText(localizedTitle) && attributeConfig != null) {
            localizedTitle = edition.localise(attributeConfig.getName());
        }
        return StringUtils.hasText(localizedTitle) ? localizedTitle : key;
    }

    private String resolveImpactScoreDescription(AttributeConfig attributeConfig, Edition edition) {
        if (attributeConfig == null) {
            return null;
        }
        String localizedDescription = edition.localise(attributeConfig.getScoreDescription());
        return StringUtils.hasText(localizedDescription) ? localizedDescription : null;
    }

    private List<FieldMetadataDto> mapVerticalAttributeFilters(List<String> filters, VerticalConfig config,
            Edition edition) {
        LOGGER.info("Entering mapVerticalAttributeFilters(filtersSize={}, config={}, edition={})",
                filters != null ? filters.size() : null, config, edition);
        if (filters == null || filters.isEmpty()) {
            return List.of();
        }

        List<FieldMetadataDto> results = new ArrayList<>();
        for (String filterName : filters) {
            if (!StringUtils.hasText(filterName)) {
                continue;
            }
            String normalizedName = filterName.trim();
            String mapping = toIndexedAttribute(normalizedName, config);
            if (mapping == null) {
                // Shared filter (globalTechnicalFilters) on an attribute the vertical does not configure
                continue;
            }
            String title = resolveAttributeTitle(config, normalizedName, edition);
            String valueType = resolveAttributeValueType(config, normalizedName);
            FieldMetadataDto.AggregationMetadata aggregation = resolveAggregationMetadata(config, mapping, normalizedName);
            FieldMetadataDto dto = new FieldMetadataDto(mapping, title, null, valueType, aggregation);
            results.add(dto);
        }
        return List.copyOf(results);
    }

    /**
     * Leaf field to filter, sort and aggregate on for an attribute.
     *
     * @return the typed sub-field, or {@code null} when the vertical does not configure the attribute: its bare path is
     *         an object, on which a sort fails and a filter or an aggregation finds nothing (GOU-4871)
     */
    private String toIndexedAttribute(String filterName, VerticalConfig config) {
        LOGGER.info("Entering toIndexedAttribute(filterName={}, config={})", filterName, config);
        AttributeConfig attributeConfig = config.getAttributesConfig() == null ? null
                : config.getAttributesConfig().getAttributeConfigByKey(filterName);
        if (attributeConfig == null || attributeConfig.getFilteringType() == null) {
            return null;
        }
        // A BOOLEAN attribute is indexed as an object whose keyword "value" holds "TRUE" (GOU-3030).
        return "attributes.indexed." + filterName + switch (attributeConfig.getFilteringType()) {
        case NUMERIC -> NUMERIC_VALUE_SUFFIX;
        case TEXT, BOOLEAN -> KEYWORD_VALUE_SUFFIX;
        };
    }

    private String resolveAttributeTitle(VerticalConfig config, String attributeKey, Edition edition) {
        LOGGER.info("Entering resolveAttributeTitle(attributeKey={}, edition={}, config={})", attributeKey,
                edition, config);
        if (config.getAttributesConfig() == null) {
            return null;
        }
        AttributeConfig attributeConfig = config.getAttributesConfig().getAttributeConfigByKey(attributeKey);
        if (attributeConfig == null || attributeConfig.getName() == null) {
            return null;
        }
        return edition.localise(attributeConfig.getName());
    }

    private String resolveAttributeValueType(VerticalConfig config, String attributeKey) {
        LOGGER.info("Entering resolveAttributeValueType(attributeKey={}, config={})", attributeKey, config);
        if (config.getAttributesConfig() == null) {
            return VALUE_TYPE_TEXT;
        }
        AttributeConfig attributeConfig = config.getAttributesConfig().getAttributeConfigByKey(attributeKey);
        if (attributeConfig == null || attributeConfig.getFilteringType() == null) {
            return VALUE_TYPE_TEXT;
        }
        return switch (attributeConfig.getFilteringType()) {
        case NUMERIC -> VALUE_TYPE_NUMERIC;
        case BOOLEAN, TEXT -> VALUE_TYPE_TEXT;
        };
    }



	/**
	 * Executes a lexical product search and maps its hits and aggregation buckets for
	 * the frontend.
	 *
	 * @param pageable       pagination information requested by the caller
	 * @param includes       product components requested by the caller
	 * @param aggregation    optional aggregation definition mirroring the Nuxt contract
	 * @param edition edition of the site
	 * @param verticalId     optional vertical identifier used to scope the search
	 * @param query          optional free text query applied on offer names
	 * @param filters        optional structured filters applied on the search query
	 * @param joinedOffers   whether to list the products with the offers of their joined pages (ADR 0027, GOU-5504), once
	 *                       each where the vertical enables the canonical to the master page: only for a search on one vertical whose joined view is on and which has its own index;
	 *                       otherwise the result is the one without this parameter. Where the lines of the vertical are
	 *                       on (ADR 0031), a list without text query has one entry per line instead
	 * @return the mapped product page and its aggregation metadata
	 */
	@io.micrometer.core.annotation.Timed(value = "search.products", description = "Time taken to search products", extraTags = {"service", "search"})
	@Cacheable(cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME, keyGenerator = CacheConstants.KEY_GENERATOR)
    public ProductSearchResponseDto searchProducts(Pageable pageable, Set<String> includes,
            AggregationRequestDto aggregation, Edition edition, String verticalId, String query,
            FilterRequestDto filters, boolean joinedOffers) {

        pageable = boundPageable(pageable);
        // The usage cost is indexed at the French electricity price: the edition reads and writes its own (GOU-5238)
        UsageCostConversion costs = UsageCostConversion.of(
                StringUtils.hasText(verticalId) ? verticalsConfigService.getConfigById(verticalId) : null, edition);
        SearchResult result = search(pageable, verticalId, query, costs.toIndexed(aggregation),
                costs.toIndexed(filters), Edition.orDefault(edition).market(), categoryNamedBy(query, edition),
                joinedOffers);
        SearchHits<Product> hits = result.hits();

        List<ProductDto> items = hits.getSearchHits().stream()
                .map(SearchHit::getContent)
                .map(product -> result.view() instanceof LineOffersQuery line
                        ? productMappingService.mapLine(product, includes, edition, line.bucket())
                        : productMappingService.mapProduct(product, includes, edition, false, result.view() != null))
                .toList();

        Page<ProductDto> page = new PageImpl<>(items, pageable, hits.getTotalHits());
        PageMetaDto meta = new PageMetaDto(page.getNumber(), page.getSize(), page.getTotalElements(),
                page.getTotalPages());
        PageDto<ProductDto> pageDto = new PageDto<>(meta, items);

        return new ProductSearchResponseDto(pageDto,
                withValueLabels(costs.toMarket(result.aggregations()), verticalId, edition));
    }

	/**
	 * Adds to the terms buckets of an indexed attribute the label of their code in the language of the edition
	 * ({@link AttributeConfig#valueLabel}, ADR 0025 section 10): the attribute of the vertical, else its catalogue
	 * definition. A code without label in that language keeps no label, the front shows the code as before.
	 * {@link #search} is cached without the language, so the labels are added here.
	 *
	 * @param aggregations   aggregations computed by {@link #search}
	 * @param verticalId     vertical of the search, may be {@code null}
	 * @param edition edition of the site
	 * @return the aggregations, with labels when the catalogue has some
	 */
	List<AggregationResponseDto> withValueLabels(List<AggregationResponseDto> aggregations, String verticalId,
			Edition edition) {
		if (aggregations == null || aggregations.isEmpty() || edition == null) {
			return aggregations;
		}
		VerticalConfig config = StringUtils.hasText(verticalId) ? verticalsConfigService.getConfigById(verticalId) : null;
		List<AggregationResponseDto> labelled = new ArrayList<>(aggregations.size());
		for (AggregationResponseDto aggregation : aggregations) {
			AttributeConfig attribute = aggregation == null || aggregation.type() != AggType.terms ? null
					: valueAttributeConfig(config, aggregation.field());
			if (attribute == null || attribute.getValues().isEmpty() || aggregation.buckets() == null) {
				labelled.add(aggregation);
				continue;
			}
			List<AggregationBucketDto> buckets = aggregation.buckets().stream()
					.map(bucket -> bucket.missing() ? bucket
							: bucket.withLabel(attribute.valueLabel(bucket.key(), edition.language())))
					.toList();
			labelled.add(new AggregationResponseDto(aggregation.name(), aggregation.field(), aggregation.type(),
					buckets, aggregation.min(), aggregation.max()));
		}
		return labelled;
	}

	private AttributeConfig valueAttributeConfig(VerticalConfig config, String field) {
		if (field == null || !field.startsWith(INDEXED_ATTRIBUTE_PREFIX)) {
			return null;
		}
		String key = field.substring(INDEXED_ATTRIBUTE_PREFIX.length());
		if (key.endsWith(KEYWORD_VALUE_SUFFIX)) {
			key = key.substring(0, key.length() - KEYWORD_VALUE_SUFFIX.length());
		}
		AttributeConfig attribute = config == null || config.getAttributesConfig() == null ? null
				: config.getAttributesConfig().getAttributeConfigByKey(key);
		return attribute != null ? attribute : verticalsConfigService.getCatalogAttributeConfig(key);
	}

	/**
	 * Executes a product search and computes aggregation buckets tailored for the
	 * frontend.
	 *
	 * @param pageable              pagination information requested by the caller
	 * @param verticalId            optional vertical identifier used to scope the
	 *                              search
	 * @param query                 optional free text query applied on offer names
	 * @param aggregationQuery      optional aggregation definition mirroring the
	 *                              Nuxt contract
	 * @param filters               optional structured filters applied on the
	 *                              search query
	 * @param market                market of the edition: the price fields of the sort, the filters and the
	 *                              aggregations are given under their public names and read on this market
	 *                              ({@link MarketFieldConversion})
	 * @return a {@link SearchResult} bundling {@link SearchHits} and aggregation
	 *         metadata
	 */
	@io.micrometer.core.annotation.Timed(value = "search.internal", description = "Time taken to execute internal search", extraTags = {"service", "search"})
	@Cacheable(cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME, keyGenerator = CacheConstants.KEY_GENERATOR)
	public SearchResult search(Pageable pageable, String verticalId, String query,
			AggregationRequestDto requestedAggregations, FilterRequestDto filters, Market market) {
		return search(pageable, verticalId, query, requestedAggregations, filters, market, null, false);
	}

	/**
	 * {@link #search(Pageable, String, String, AggregationRequestDto, FilterRequestDto, Market)} with the category named
	 * by the query, whose products match too.
	 *
	 * @param namedCategory vertical given by {@link #categoryNamedBy}, or {@code null}
	 * @param joinedOffers  see {@link #searchProducts}
	 */
	private SearchResult search(Pageable pageable, String verticalId, String query,
			AggregationRequestDto requestedAggregations, FilterRequestDto filters, Market market,
			String namedCategory, boolean joinedOffers) {
		String sanitizedQuery = sanitize(query);
		String normalizedVerticalId = normalizeVerticalId(verticalId);
		FilterRequestDto normalizedFilters = normalizeFilters(
				new MarketFieldConversion(Market.orDefault(market)).toIndexed(filters));
		String index = searchIndex(normalizedVerticalId, normalizedFilters);
		OffersView joined = joinedOffers
				? listView(percentileVertical(normalizedVerticalId, normalizedFilters),
						StringUtils.hasText(normalizedVerticalId), index, market, sanitizedQuery, normalizedFilters)
				: null;

		Pageable requestedPageable = pageable;
		MarketFieldConversion fields = new MarketFieldConversion(Market.orDefault(market), joined);
		AggregationRequestDto aggregationQuery = fields.toIndexed(requestedAggregations);
		pageable = withStableTieBreak(fields.toIndexed(boundPageable(pageable)));

		boolean hasExcludedOverride = hasExcludedOverride(normalizedFilters);
		boolean applyDefaultExclusion = !hasExcludedOverride;
		Query searchQuery = buildProductSearchQuery(normalizedVerticalId, sanitizedQuery, normalizedFilters,
				applyDefaultExclusion, fields.market(), namedCategory, joined);

		List<Agg> excludedAggregations = extractExcludedAggregations(aggregationQuery);
		boolean requiresAdminExcludedAggregation = applyDefaultExclusion && !excludedAggregations.isEmpty();
		Query adminAggregationQuery = requiresAdminExcludedAggregation
				? buildProductSearchQuery(normalizedVerticalId, sanitizedQuery, normalizedFilters, false, fields.market(),
						namedCategory, joined)
				: null;

		List<AggregationDescriptor> descriptors = new ArrayList<>();
		var nativeQueryBuilder = new org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder()
				.withQuery(searchQuery)
				.withSourceFilter(ProductRepository.productFieldsWithoutEmbeddingSourceFilter())
				.withPageable(pageable);
		if (impactScoreLeadsSort(pageable.getSort())) {
			// Native sort options come before the pageable sort in the request: a product without a score of its
			// vertical's current methodology goes after all the others, whatever the direction (GOU-4588)
			nativeQueryBuilder.withSort(ProductRepository.currentImpactScoreSort(impactScoreConfigs()));
			if (pageable.getSort().iterator().next().isDescending()) {
				reservedPlacesSort(percentileVertical(normalizedVerticalId, normalizedFilters))
						.ifPresent(nativeQueryBuilder::withSort);
			}
		}
		if (namedCategory != null && pageable.getSort().isUnsorted()) {
			nativeQueryBuilder.withSort(NAMED_CATEGORY_SORT);
		}

		if (aggregationQuery != null && aggregationQuery.aggs() != null) {
			for (Agg agg : aggregationQuery.aggs()) {
				if (!isValidAggregation(agg)) {
					continue;
				}
				if (descriptors.size() >= MAX_AGGREGATIONS) {
					LOGGER.warn(
							"Too many aggregations requested: vertical={}, requested={}, served={}, first ignored='{}' (max={})",
							normalizedVerticalId, aggregationQuery.aggs().size(), descriptors.size(), agg.name(),
							MAX_AGGREGATIONS);
					break;
				}
				switch (agg.type()) {
				case terms -> descriptors.add(configureTermsAggregation(nativeQueryBuilder, agg,
						fields.isConditions(agg.field())));
				case range -> descriptors.add(configureRangeAggregation(nativeQueryBuilder, agg));
				default -> LOGGER.warn("Unsupported aggregation type {}", agg.type());
				}
			}
		}

		if (joined != null) {
			nativeQueryBuilder.withRuntimeFields(joined.runtimeFields(Stream.concat(
					pageable.getSort().stream().map(Sort.Order::getProperty),
					descriptors.stream().map(d -> d.request.field())).toList()));
		}

		SearchHits<Product> hits;
		try {
			hits = joined == null ? searchIn(nativeQueryBuilder.build(), index)
					: repository.search(nativeQueryBuilder.build(), index);
		} catch (Exception e) {
			if (joined != null && e instanceof NoSuchIndexException) {
				LOGGER.warn("Vertical index {} missing, search served by the global index without joined offers", index);
				return search(requestedPageable, verticalId, query, requestedAggregations, filters, market,
						namedCategory, false);
			}
			if (isResponseTooLarge(e)) {
				LOGGER.warn(
						"Elasticsearch response exceeds the client buffer: vertical={}, queryLength={}, page={}, size={}, aggregations={}",
						normalizedVerticalId, sanitizedQuery == null ? 0 : sanitizedQuery.length(),
						pageable.isPaged() ? pageable.getPageNumber() : null,
						pageable.isPaged() ? pageable.getPageSize() : null,
						descriptors.stream().map(d -> d.request.name() + ":" + d.request.field()).toList());
				throw new SearchResponseTooLargeException("Search response too large, narrow the request", e);
			}
			elasticLog(e);
			throw e;
		}
		List<AggregationResponseDto> aggregations = extractAggregationResults(hits, descriptors);
		if (requiresAdminExcludedAggregation) {
			List<AggregationResponseDto> overrides = computeExcludedAggregations(adminAggregationQuery,
					excludedAggregations, index, joined);
			aggregations = mergeAggregationOverrides(aggregations, overrides);
		}
		return new SearchResult(hits, List.copyOf(fields.toPublic(aggregations, requestedAggregations)),
				joined);
	}

	/**
	 * Counts the products of several filter sets of a vertical in one Elasticsearch request: {@code size: 0} and one
	 * {@code filters} aggregation (GOU-5127). Each count equals the total of {@link #searchProducts} for the same
	 * vertical, edition and filters: same product scope, same filter translation, same index.
	 *
	 * <p>A {@code rankingPercentile} filter also needs the number of ranked products of the vertical
	 * ({@link #rankedCount}), kept in memory and shared with {@link #search}: the first use reads it apart.</p>
	 *
	 * @param verticalId   vertical of the products
	 * @param edition      edition of the site: its market gives the price fields and the electricity price of a usage
	 *                     cost filter
	 * @param filtersByKey filters of each count; a {@code null} value counts every product of the vertical
	 * @param joinedOffers see {@link #searchProducts}
	 * @return the number of products of each key, in the order of {@code filtersByKey}
	 */
	@io.micrometer.core.annotation.Timed(value = "search.counts", description = "Time taken to count products per filter set", extraTags = {"service", "search"})
	@Cacheable(cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME, keyGenerator = CacheConstants.KEY_GENERATOR)
	public Map<String, Long> countProducts(String verticalId, Edition edition,
			Map<String, FilterRequestDto> filtersByKey, boolean joinedOffers) {
		if (filtersByKey.isEmpty()) {
			return Map.of();
		}
		String vertical = normalizeVerticalId(verticalId);
		// Same conversion as searchProducts, else a choice announces another number than its list (GOU-5238)
		UsageCostConversion costs = UsageCostConversion.of(verticalsConfigService.getConfigById(verticalId), edition);
		MarketFieldConversion fields = new MarketFieldConversion(Edition.orDefault(edition).market());
		String index = searchIndex(vertical, null);
		// The scope leaves the excluded products out unless a count asks for them; the others then do it themselves
		boolean excludedInScope = filtersByKey.values().stream().anyMatch(this::hasExcludedOverride);
		OffersView joined = !joinedOffers ? null
				: listView(vertical, true, index, fields.market(), null,
						filtersByKey.values().stream().filter(this::hasExcludedOverride).findFirst().orElse(null));
		Map<String, Query> queries = new LinkedHashMap<>();
		filtersByKey.forEach((key, filters) -> queries.put(key, Query.of(q -> q.bool(b -> {
			if (excludedInScope && !hasExcludedOverride(filters)) {
				b.filter(f -> f.term(t -> t.field(EXCLUDED_FIELD).value(false)));
			}
			if (filters != null) {
				FilterRequestDto indexed = normalizeFilters(fields.toIndexed(costs.toIndexed(filters)));
				applyFilterRequest(indexed, b, vertical,
						joined instanceof LineOffersQuery line ? line.forFilters(indexed) : joined);
			}
			return b;
		}))));
		NativeQueryBuilder counted = new NativeQueryBuilder()
				.withQuery(buildProductSearchQuery(vertical, null, null, !excludedInScope, fields.market(), null,
						joined))
				.withAggregation(COUNTS_AGGREGATION,
						Aggregation.of(a -> a.filters(f -> f.filters(buckets -> buckets.keyed(queries)))))
				.withMaxResults(0);
		if (joined != null) {
			counted.withRuntimeFields(joined.runtimeFields(List.of()));
		}
		NativeQuery query = counted.build();

		SearchHits<Product> hits;
		try {
			hits = joined == null ? searchIn(query, index) : repository.search(query, index);
		} catch (Exception e) {
			if (joined != null && e instanceof NoSuchIndexException) {
				LOGGER.warn("Vertical index {} missing, counts served by the global index without joined offers", index);
				return countProducts(verticalId, edition, filtersByKey, false);
			}
			elasticLog(e);
			throw e;
		}
		Map<String, FiltersBucket> buckets = ((ElasticsearchAggregations) hits.getAggregations())
				.get(COUNTS_AGGREGATION).aggregation().getAggregate().filters().buckets().keyed();
		Map<String, Long> counts = new LinkedHashMap<>();
		queries.keySet().forEach(key -> counts.put(key, buckets.get(key).docCount()));
		return Collections.unmodifiableMap(counts);
	}

	/**
	 * Index of a search (ADR 0026, section 5): {@code products-v-<id>} for a vertical, else for the verticals of a
	 * {@code vertical} filter (navigation of several verticals) their index or {@code products-verticals}, else null for
	 * the global index. The query keeps its {@code vertical} filter, so the global index gives the same result.
	 */
	private String searchIndex(String verticalId, FilterRequestDto filters) {
		if (StringUtils.hasText(verticalId)) {
			return repository.verticalSearchIndex(verticalId);
		}
		List<String> verticals = verticalTerms(filters);
		return verticals.isEmpty() ? null : repository.verticalsSearchIndex(verticals);
	}

	/**
	 * Verticals of the first {@code vertical} term filter that every product must match (top-level filters, then
	 * {@code must} of the groups); a {@code should} clause does not restrict the verticals.
	 *
	 * @return the vertical ids, empty when no filter restricts them
	 */
	private static List<String> verticalTerms(FilterRequestDto filters) {
		if (filters == null) {
			return List.of();
		}
		Stream<Filter> required = Stream.concat(
				filters.filters() == null ? Stream.empty() : filters.filters().stream(),
				filters.filterGroups() == null ? Stream.empty() : filters.filterGroups().stream()
						.filter(Objects::nonNull)
						.flatMap(g -> g.must() == null ? Stream.empty() : g.must().stream()));
		return required.filter(f -> f != null && f.operator() == FilterOperator.term && f.terms() != null
				&& StringUtils.hasText(f.field()) && FilterField.vertical.fieldPath().equals(f.field().trim()))
				.map(f -> f.terms().stream().filter(StringUtils::hasText).map(String::trim).distinct().toList())
				.filter(terms -> !terms.isEmpty())
				.findFirst().orElse(List.of());
	}

	/**
	 * Vertical whose rankings a percentile filter reads: the searched vertical, else the single vertical of a
	 * {@code vertical} filter.
	 *
	 * @return the vertical id, or null when the search spans no vertical or several
	 */
	private static String percentileVertical(String verticalId, FilterRequestDto filters) {
		if (StringUtils.hasText(verticalId)) {
			return verticalId;
		}
		List<String> verticals = verticalTerms(filters);
		return verticals.size() == 1 ? verticals.get(0) : null;
	}

	/**
	 * View of a list: its lines where they are on (ADR 0031), else its joined pages (ADR 0027, GOU-5504). A text query
	 * keeps one page per GTIN, since its words may name a colour that the head of the line does not have, with the offers
	 * of its exact duplicates, like the page it opens. The admin view of the excluded products keeps the pages alone.
	 *
	 * @param verticalId single vertical of the list, {@code null} otherwise
	 * @param named      whether the caller names it, else it comes from a filter: a full search, without lines
	 * @param index      index of the search, {@code null} for the global one, where no field is computed
	 * @return the view, {@code null} when the list keeps one page per GTIN
	 */
	private OffersView listView(String verticalId, boolean named, String index, Market market, String query,
			FilterRequestDto filters) {
		if (index != null && sameProductViewService.hasLines(verticalId)) {
			if (hasExcludedOverride(filters)) {
				return null;
			}
			if (!named || StringUtils.hasText(query)) {
				return new JoinedOffersQuery(market, offerFreshnessService.freshSince(), offerFreshnessService.now(),
						List.of(verticalId), true, List.of(verticalId));
			}
			return new LineOffersQuery(market, offerFreshnessService.freshSince(), offerFreshnessService.now(),
							verticalId, VariantLines.colourAttribute(verticalsConfigService.getConfigById(verticalId)),
							null).forFilters(filters);
		}
		return index == null || !sameProductViewService.isEnabled(verticalId) ? null
				: new JoinedOffersQuery(market, offerFreshnessService.freshSince(),
						offerFreshnessService.now(), List.of(verticalId), true, List.of());
	}

	/**
	 * Joined view of the global search and of the suggestions: clauses on the verticals whose pages show the offers of
	 * their twins, no computed field, so the ranking of Elasticsearch does not change.
	 *
	 * @return the joined view, {@code null} when it is not asked for or on nowhere
	 */
	private JoinedOffersQuery joinedSearch(boolean joinedOffers, Market market) {
		List<String> verticals = joinedOffers ? sameProductViewService.joinedVerticals() : List.of();
		return verticals.isEmpty() ? null
				: new JoinedOffersQuery(market, offerFreshnessService.freshSince(),
						offerFreshnessService.now(), verticals, false,
						sameProductViewService.lineVerticals());
	}

	/** Fresh offers that the global search or a suggestion shows for a product. */
	private AggregatedPrices freshPrices(Product product, Market market, boolean joinedOffers) {
		return offerFreshnessService.freshPrices(product, market, isJoined(product, joinedOffers));
	}

	private boolean isJoined(Product product, boolean joinedOffers) {
		return joinedOffers && sameProductViewService.joinsDuplicates(product.getVertical());
	}

	/**
	 * Searches the vertical index, or the global index when {@code verticalIndex} is null or not created yet by the
	 * api.
	 */
	private SearchHits<Product> searchIn(NativeQuery query, String verticalIndex) {
		if (verticalIndex == null) {
			return repository.search(query);
		}
		try {
			return repository.search(query, verticalIndex);
		} catch (NoSuchIndexException e) {
			LOGGER.warn("Vertical index {} missing, search served by the global index", verticalIndex);
			return repository.search(query);
		}
	}

	/**
	 * ImpactScore configuration of every vertical that has one: the input of the shared rule
	 * {@link ProductRepository#currentImpactScoreQuery(Map)} (version GOU-4588, revision GOU-4734). A vertical without
	 * configuration has no rule: any score counts, as in {@link ImpactScoreConfig#isCurrentMethodology}.
	 *
	 * @return the configuration of each vertical, by id
	 */
	private Map<String, ImpactScoreConfig> impactScoreConfigs() {
		Map<String, ImpactScoreConfig> configs = new LinkedHashMap<>();
		for (VerticalConfig config : verticalsConfigService.getConfigsWithoutDefault()) {
			if (config != null && StringUtils.hasText(config.getId()) && config.getImpactScoreConfig() != null) {
				configs.put(config.getId(), config.getImpactScoreConfig());
			}
		}
		return configs;
	}

	/**
	 * Whether a field is an ImpactScore field of the index ({@code scores.ECOSCORE.*}): a filter or an aggregation on
	 * it only counts the products rated with their vertical's current methodology.
	 */
	private static boolean isImpactScoreField(String fieldPath) {
		return fieldPath != null && fieldPath.trim().startsWith(IMPACT_SCORE_FIELD_PREFIX);
	}

	/** Reserved places of the single vertical of a list (GOU-5744); empty over several verticals. */
	private Optional<SortOptions> reservedPlacesSort(String verticalId) {
		return StringUtils.hasText(verticalId)
				? ReservedPlaces.sort(repository, verticalsConfigService.getConfigById(verticalId))
				: Optional.empty();
	}

	/** Whether the first sort criterion of the request is the ImpactScore. */
	private static boolean impactScoreLeadsSort(Sort sort) {
		if (sort == null || sort.isUnsorted()) {
			return false;
		}
		return SORT_FIELD_ECOSCORE.equals(sort.iterator().next().getProperty());
	}

	/**
	 * Appends the GTIN ({@link ProductRepository#stableSortTieBreak()}) as last sort criterion of an explicitly
	 * sorted page, so that products with the same sort value (typically the same ImpactScore) keep the same position
	 * from one request to the next and never move between two pages. The tie-break must not use {@code id}: it has no
	 * doc values and Elasticsearch then rejects the whole search (500 on every sorted listing, GOU-1940).
	 *
	 * @param pageable bounded pageable, possibly unsorted or unpaged
	 * @return the same pageable when it has no sort or already ends on the GTIN, otherwise a copy with the tie-break
	 */
	static Pageable withStableTieBreak(Pageable pageable) {
		if (pageable == null || pageable.isUnpaged() || pageable.getSort().isUnsorted()
				|| pageable.getSort().getOrderFor(ProductRepository.STABLE_SORT_TIE_BREAK_FIELD) != null) {
			return pageable;
		}
		return org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				pageable.getSort().and(Sort.by(ProductRepository.stableSortTieBreak())));
	}

	/**
	 * Caps the page size so that a search response stays well below the HTTP client buffer.
	 */
	static Pageable boundPageable(Pageable pageable) {
		if (pageable == null || pageable.isUnpaged() || pageable.getPageSize() <= MAX_PAGE_SIZE) {
			return pageable;
		}
		LOGGER.warn("Requested page size {} exceeds the maximum, capped to {}", pageable.getPageSize(), MAX_PAGE_SIZE);
		return org.springframework.data.domain.PageRequest.of(pageable.getPageNumber(), MAX_PAGE_SIZE,
				pageable.getSort());
	}

	private static boolean isResponseTooLarge(Throwable error) {
		for (Throwable t = error; t != null; t = t.getCause()) {
			String message = t.getMessage();
			if (t.getClass().getSimpleName().equals("ContentTooLongException")
					|| (message != null && message.contains("entity content is too long"))) {
				return true;
			}
			if (t.getCause() == t) {
				break;
			}
		}
		return false;
	}

	/**
	 * Query of the products listed on the French category page of a vertical, without text or filter: recent offers,
	 * {@link #singleStaleOfferQuery(Market, long, long)}, {@code excluded=false} and canonicalised duplicates left out. Used by
	 * aggregations that must count the same products as the category page ({@link BrandScoreService}).
	 *
	 * @param verticalId vertical identifier
	 * @return the query of the vertical's listed products
	 */
	public Query verticalProductsQuery(String verticalId) {
		return buildProductSearchQuery(normalizeVerticalId(verticalId), null, null, true, Market.FR);
	}

	Query buildProductSearchQuery(String normalizedVerticalId, String sanitizedQuery, FilterRequestDto filters,
			boolean applyDefaultExclusion, Market market) {
		return buildProductSearchQuery(normalizedVerticalId, sanitizedQuery, filters, applyDefaultExclusion, market,
				null, null);
	}

	private Query buildProductSearchQuery(String normalizedVerticalId, String sanitizedQuery, FilterRequestDto filters,
			boolean applyDefaultExclusion, Market market, String namedCategory, OffersView joined) {
		return buildBaseBoolQuery(normalizedVerticalId, sanitizedQuery, filters, applyDefaultExclusion, false, false,
				false, SearchLanguage.FR, market, namedCategory, joined);
	}

	/**
	 * Builds the product query: freshness and offer filters (including {@link #singleStaleOfferQuery(Market, long, long)}),
	 * vertical scope, text clause and request filters.
	 *
	 * @param fuzzy    whether the text clause tolerates typos ({@code fuzziness: AUTO}, first letter exact); only the
	 *                 global search fallback sets it (see {@link #globalSearch})
	 * @param language language of the query: the offer name fields of the text clause (GOU-4403)
	 * @param market   market of the edition: the offers that list a product ({@link #listedQuery})
	 * @param namedCategory vertical named by the query ({@link #categoryNamedBy}): its products match the text clause
	 *                      whatever their offer names; {@code null} leaves the query unchanged
	 * @param joined   joined view of the same product, {@code null} for one page per GTIN
	 */
	private Query buildBaseBoolQuery(String verticalId, String query, FilterRequestDto filters,
			boolean applyDefaultExclusion, boolean mustHaveVertical, boolean mustNotHaveVertical, boolean fuzzy,
			SearchLanguage language, Market market, String namedCategory, OffersView joined) {
		List<String> textFields = Stream.concat(language.textFields().stream(),
				Stream.of("attributes.referentielAttributes.BRAND.keyword", "attributes.referentielAttributes.MODEL.keyword"))
				.toList();
		Query recent = recentQuery(market);
		Query listed = listedQuery(market, offerFreshnessService.freshSince(), offerFreshnessService.now());
		String rankedVertical = percentileVertical(verticalId, filters);

		return Query.of(q -> q.bool(b -> {
			keepListed(b, recent, listed, joined);
			if (applyDefaultExclusion) {
				b.filter(f -> f.term(t -> t.field(EXCLUDED_FIELD).value(false)));
			}
			if (StringUtils.hasText(verticalId)) {
				b.filter(f -> f.term(t -> t.field("vertical").value(verticalId)));
			} else if (mustHaveVertical) {
				b.filter(f -> f.exists(e -> e.field("vertical")));
			} else if (mustNotHaveVertical) {
				b.mustNot(m -> m.exists(e -> e.field("vertical")));
			}
			if (!StringUtils.hasText(verticalId) && !mustNotHaveVertical) {
				excludeDisabledVerticals(b);
			}
			if (!mustNotHaveVertical) {
				leaveDuplicatesOut(b, verticalId, StringUtils.hasText(query) ? gtinDocumentId(query) : null, joined);
			}

			if (StringUtils.hasText(query)) {
				Query names = Query.of(m -> m.multiMatch(mm -> {
					mm.query(query)
							.fields(textFields)
							.operator(co.elastic.clients.elasticsearch._types.query_dsl.Operator.And)
							.type(co.elastic.clients.elasticsearch._types.query_dsl.TextQueryType.BestFields);
					if (fuzzy) {
						mm.fuzziness(FUZZINESS).prefixLength(FUZZY_PREFIX_LENGTH);
					}
					return mm;
				}));
				// Constant score: the frequency of a vertical differs between shards and would break the ties that
				// NAMED_CATEGORY_SORT settles
				Query text = namedCategory == null ? names : Query.of(m -> m.bool(c -> c
						.should(names)
						.should(s -> s.constantScore(cs -> cs
								.filter(f -> f.term(t -> t.field("vertical").value(namedCategory)))))
						.minimumShouldMatch("1")));
				String gtinId = gtinDocumentId(query);
				if (gtinId == null) {
					b.must(text);
				} else {
					// A GTIN typed as text matches the product of that GTIN (its document id), or offer names
					// holding the digits. The clauses sit in a nested bool: a should next to the filters would
					// be optional and match every product.
					b.must(m -> m.bool(g -> g
							.should(text)
							.should(s -> s.ids(i -> i.values(gtinId)))
							.minimumShouldMatch("1")));
				}
			}

			if (filters != null) {
				applyFilterRequest(filters, b, rankedVertical, joined);
			}
			return b;
		}));
	}

	/**
	 * Products listed in an edition for their offers: on one of its listing markets
	 * ({@link OfferFreshnessService#listingMarkets}), at least one indexed offer and not a single stale one
	 * ({@link #singleStaleOfferQuery(Market, long, long)}). Java applies the same rule to the full offers
	 * ({@link OfferFreshnessService#isListedIn}).
	 *
	 * @param market     market of the edition
	 * @param freshSince oldest timestamp of a fresh offer
	 * @param now        current instant: an offer whose {@code expiresAt} is after it is fresh (GOU-5705)
	 * @return the query of the listed products
	 */
	static Query listedQuery(Market market, long freshSince, long now) {
		List<Query> living = OfferFreshnessService.listingMarkets(market).stream().map(listing -> Query.of(q -> q.bool(b -> b
				.filter(f -> f.range(r -> r.number(n -> n
						.field(MarketPriceFields.path(listing, MarketPriceFields.OFFERS_COUNT)).gt(0.0))))
				.mustNot(singleStaleOfferQuery(listing, freshSince, now))))).toList();
		return living.size() == 1 ? living.getFirst()
				: Query.of(q -> q.bool(b -> b.should(living).minimumShouldMatch("1")));
	}

	/**
	 * Products whose only indexed offer on a market is stale, to exclude from every product query.
	 *
	 * <p>The indexed {@code offersCount} and {@code price.minPrice} are computed when the api aggregates the
	 * product, and the product stays searchable while its {@code lastChange} is recent: an offer that expired since
	 * is still counted, while front-api no longer serves it ({@link OfferFreshnessService}). With a single indexed
	 * offer, that offer is {@code price.minPrice}, so a stale {@code price.minPrice.timeStamp} proves the product
	 * has no fresh offer at all: excluding it never hides a product front-api would show with an offer. A missing
	 * timestamp counts as stale, as in {@link OfferFreshnessService#isFresh}. A product with several indexed offers
	 * is kept: one of the others may still be fresh, and {@code price.offers} is not indexed to tell.
	 * A product without offer on the market matches too: a market absent from the index means no offer.</p>
	 *
	 * @param market     market of the offers
	 * <p>An offer whose {@code expiresAt} is after {@code now} is not stale, whatever its timestamp (GOU-5705,
	 * {@link org.open4goods.model.price.OfferValidity}).</p>
	 *
	 * @param freshSince oldest timestamp of a fresh offer, {@link OfferFreshnessService#freshSince()}
	 * @param now        current instant, {@link OfferFreshnessService#now()}
	 * @return the query matching the products to exclude
	 */
	static Query singleStaleOfferQuery(Market market, long freshSince, long now) {
		String offersCount = MarketPriceFields.path(market, MarketPriceFields.OFFERS_COUNT);
		String seen = MarketPriceFields.path(market, MarketPriceFields.MIN_PRICE_TIMESTAMP);
		String expiresAt = MarketPriceFields.path(market, MarketPriceFields.MIN_PRICE_EXPIRES_AT);
		return Query.of(q -> q.bool(b -> b
				.mustNot(m -> m.range(r -> r.number(n -> n.field(offersCount).gt(1.0))))
				.mustNot(m -> m.range(r -> r.date(d -> d.field(expiresAt).gt(String.valueOf(now)))))
				.should(s -> s.range(r -> r.date(d -> d.field(seen).lt(String.valueOf(freshSince)))))
				.should(s -> s.bool(missing -> missing.mustNot(m -> m.exists(e -> e.field(seen)))))
				.minimumShouldMatch("1")));
	}

	/**
	 * Elasticsearch document id of the product whose GTIN is typed as the whole query.
	 *
	 * <p>A product is indexed under its GTIN as a number ({@code String.valueOf(Long)}), so leading zeros are
	 * dropped: {@code 0684910432559} and {@code 684910432559} name the same product.</p>
	 *
	 * @param query search text, trimmed or sanitized
	 * @return the document id when the query is 8 to 14 digits, {@code null} otherwise
	 */
	static String gtinDocumentId(String query) {
		if (query == null) {
			return null;
		}
		String candidate = query.trim();
		if (!GTIN_QUERY.matcher(candidate).matches()) {
			return null;
		}
		return String.valueOf(Long.parseLong(candidate));
	}

	/**
	 * Builds a lexical query targeting products without a vertical assignment.
	 *
	 * @param sanitizedQuery        sanitized query string
	 * @param filters               optional filters to apply
	 * @param applyDefaultExclusion whether to apply the default exclusion filter
	 * @param market                market of the edition
	 * @return a query limited to missing-vertical products
	 */
	private Query buildMissingVerticalSearchQuery(String sanitizedQuery, FilterRequestDto filters,
			boolean applyDefaultExclusion, boolean fuzzy, SearchLanguage language, Market market) {
		return buildBaseBoolQuery(null, sanitizedQuery, filters, applyDefaultExclusion, false, true, fuzzy, language,
				market, null, null);
	}

	private String normalizeVerticalId(String verticalId) {
		if (!StringUtils.hasText(verticalId)) {
			return null;
		}
		if (verticalsConfigService.getConfigById(verticalId) != null) {
			return verticalId;
		}
		LOGGER.warn("Requested vertical {} not found. Returning empty result set.", verticalId);
		return "__unknown__";
	}

	/**
	 * Execute a lexical global search for categorized and uncategorized products.
	 * <p>
	 * Relevance rules (GOU-2029, see {@link GlobalSearchRelevance}): both levels are ranked by text score, exact
	 * expression bonus and {@code log1p(offersCount)}. Unless the query asks for an accessory, accessories are demoted
	 * in the category groups and set apart from the long tail into {@code accessoryResults}. Long tail products are
	 * kept only with a fresh offer, an image and a readable title.
	 * </p>
	 *
	 * @param query                    raw user query
	 * @param edition           language of the query ({@link SearchLanguage#of}): offer name fields and
	 *                                 relevance rules, French when {@code null}
	 * @param filters                  optional filter criteria scoped to the global search
	 * @param sort                     optional sort definition for global search results
	 * @param missingVerticalPageable  pagination for missing-vertical results
	 * @param joinedOffers             whether to show the products of the verticals whose joined view is on with the offers
	 *                                 of their joined pages (ADR 0027, GOU-5504)
	 * @return grouped search results, unassigned hits and accessories set apart
	 */
	@io.micrometer.core.annotation.Timed(value = "search.global", description = "Time taken to execute global search", extraTags = {"service", "search"})
	@Cacheable(cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME, keyGenerator = CacheConstants.KEY_GENERATOR)
	public GlobalSearchResult globalSearch(String query, Edition edition, FilterRequestDto filters,
			Sort sort, Pageable missingVerticalPageable, boolean joinedOffers) {

		String sanitizedQuery = sanitize(query);
		FilterRequestDto normalizedFilters = normalizeFilters(
				new MarketFieldConversion(edition.market()).toIndexed(filters));
		CategorySuggestion verticalCta = findExactVerticalMatch(sanitizedQuery, edition);

		Pageable effectivePageable = missingVerticalPageable != null
				? missingVerticalPageable
				: PageRequest.of(0, GLOBAL_SEARCH_LIMIT);

		GlobalSearchRelevance relevance = languageRelevances.get(SearchLanguage.of(edition));
		Query accessoryQuery = relevance.accessoryQuery(sanitizedQuery);
		Query longTailAccessoryQuery = relevance.longTailAccessoryQuery(sanitizedQuery);
		MissingVerticalPagedResult missingVerticalResult = executeMissingVerticalLexicalSearchPaged(sanitizedQuery, edition,
				normalizedFilters, sort, effectivePageable, longTailAccessoryQuery, false);

		List<GlobalSearchHit> lexicalVerticalHits = executeVerticalLexicalSearch(sanitizedQuery, edition,
				normalizedFilters, sort, accessoryQuery, false, joinedOffers);
		List<GlobalSearchVerticalGroup> verticalGroups = groupHitsByVertical(lexicalVerticalHits, sort);

		// Nothing found: one more pass tolerating typos ("lave linge hisence"), never for codes holding digits
		if (lexicalVerticalHits.isEmpty() && missingVerticalResult.totalElements() == 0
				&& missingVerticalResult.accessoryHits().isEmpty() && isTypoTolerant(sanitizedQuery)) {
			// No query text in the log: it may come from an AI assistant's user (ADR 0022, directory policy)
			LOGGER.info("Global search found nothing, retrying with typo tolerance");
			missingVerticalResult = executeMissingVerticalLexicalSearchPaged(sanitizedQuery, edition,
					normalizedFilters, sort, effectivePageable, longTailAccessoryQuery, true);
			lexicalVerticalHits = executeVerticalLexicalSearch(sanitizedQuery, edition, normalizedFilters, sort,
					accessoryQuery, true, joinedOffers);
			verticalGroups = groupHitsByVertical(lexicalVerticalHits, sort);
		}

		return new GlobalSearchResult(verticalGroups,
				missingVerticalResult.hits(),
				missingVerticalResult.totalElements(),
				missingVerticalResult.totalPages(),
					effectivePageable.getPageNumber(),
					effectivePageable.getPageSize(),
					verticalCta,
					missingVerticalResult.accessoryHits());
	}

	/**
	 * Generate suggest data by combining vertical matches and product hits.
	 *
	 * @param query          user input fragment
	 * @param edition localisation hint for categories
	 * @param joinedOffers   see {@link #globalSearch}
	 * @return bundle of category and product suggestions
	 */
	@io.micrometer.core.annotation.Timed(value = "search.suggest", description = "Time taken to execute suggest", extraTags = {"service", "search"})
	@Cacheable(cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME, keyGenerator = CacheConstants.KEY_GENERATOR)
	public SuggestResult suggest(String query, Edition edition, boolean joinedOffers) {
		String sanitizedQuery = sanitize(query);
		if (!StringUtils.hasText(sanitizedQuery)) {
			return new SuggestResult(List.of(), List.of());
		}

		List<String> categoryTokens = normalizedTokens(normalizeForComparison(sanitizedQuery));
		List<CategorySuggestion> categoryMatches = categoryTokens.isEmpty() ? List.of()
				: findCategoryMatches(categoryTokens, edition);

		List<String> scriptTokens = tokenizeForScript(sanitizedQuery);
		SearchHits<Product> productHits = executeSuggestProductSearch(sanitizedQuery, scriptTokens, edition.market(),
				joinedSearch(joinedOffers, edition.market()));
		List<ProductSuggestHit> productMatches = mapSuggestHits(productHits, edition, joinedOffers);

		LOGGER.info("Suggest for {} : {} categories match, {} product matched", query, categoryMatches.size(),
				productMatches.size());
		return new SuggestResult(categoryMatches, productMatches);
	}

	private List<CategorySuggestion> findCategoryMatches(List<String> tokens, Edition edition) {
		if (tokens == null || tokens.isEmpty()) {
			return List.of();
		}
		return verticalSuggestions.stream().filter(entry -> entry.belongsTo(edition))
				.filter(entry -> entry.matches(tokens)).limit(SUGGEST_RESULT_LIMIT).map(this::toCategorySuggestion)
				.toList();
	}

	/**
	 * Enabled vertical whose name in the language of the edition, singular ({@code productType}) or plural
	 * ({@code verticalHomeTitle}), is the whole query. The offer names are French: without it, a German category name
	 * finds almost none of its products (GOU-5361). Equality and not {@link #findCategoryMatches}, whose inclusion would
	 * make {@code Kühlschrank} name the {@code Weinkühlschränke} too.
	 *
	 * @param query   user query
	 * @param edition edition of the site
	 * @return the vertical identifier, {@code null} when the query names none or in French, the language of the offer
	 *         names, whose search does not change
	 */
	private String categoryNamedBy(String query, Edition edition) {
		if (SearchLanguage.of(edition) == SearchLanguage.FR) {
			return null;
		}
		String name = normalizeForComparison(query);
		if (name.isEmpty()) {
			return null;
		}
		return verticalSuggestions.stream().filter(entry -> entry.belongsTo(edition))
				.filter(entry -> name.equals(entry.normalizedProductType()) || name.equals(entry.normalizedTitle()))
				.map(VerticalSuggestionEntry::verticalId).findFirst().orElse(null);
	}

	private CategorySuggestion toCategorySuggestion(VerticalSuggestionEntry entry) {
		return new CategorySuggestion(entry.verticalId(), entry.imageSmall(), entry.title(), entry.url());
	}

	private List<ProductSuggestHit> mapSuggestHits(SearchHits<Product> hits, Edition edition, boolean joinedOffers) {
		if (hits == null || hits.isEmpty()) {
			return List.of();
		}
		return hits.getSearchHits().stream().map(hit -> mapSuggestHit(hit, edition, joinedOffers)).filter(Objects::nonNull)
				.toList();
	}

	private ProductSuggestHit mapSuggestHit(SearchHit<Product> hit, Edition edition, boolean joinedOffers) {
		if (hit == null || hit.getContent() == null) {
			return null;
		}
		Product product = hit.getContent();
		Map<ReferentielKey, String> referentiel = product.getAttributes() != null
				? product.getAttributes().getReferentielAttributes()
				: null;
		String model = referentiel != null ? referentiel.get(ReferentielKey.MODEL) : null;
		String brand = referentiel != null ? referentiel.get(ReferentielKey.BRAND) : null;
		String gtin = referentiel != null ? referentiel.get(ReferentielKey.GTIN) : null;
		Score ecoscore = ProductIndexability.shownImpactScore(product,
				product.getVertical() == null ? null : verticalsConfigService.getConfigById(product.getVertical()));
		Double ecoscoreValue = ecoscore != null ? ecoscore.getValue() : null;
		AggregatedPrices fresh = freshPrices(product, edition.market(), joinedOffers);
		AggregatedPrice bestPrice = fresh == null ? null : fresh.getMinPrice();
		Double bestPriceValue = bestPrice != null ? bestPrice.getPrice() : null;
		Currency bestPriceCurrency = bestPrice != null ? bestPrice.getCurrency() : null;
		String displayName = null;
		if (product.getNames() != null && product.getNames().getDisplayName() != null) {
			displayName = edition.localise(product.getNames().getDisplayName());
		}
		return new ProductSuggestHit(model, brand, gtin, product.getCoverImagePath(), product.getVertical(),
				ecoscoreValue, bestPriceValue, bestPriceCurrency, (double) hit.getScore(), displayName);
	}

	private SearchHits<Product> executeSuggestProductSearch(String sanitizedQuery, List<String> tokens,
			Market market, JoinedOffersQuery joined) {
		if (!StringUtils.hasText(sanitizedQuery)) {
			return null;
		}
		Query query = buildSuggestProductQuery(sanitizedQuery, tokens, market, joined);
		String[] sources = GlobalSearchRelevance.withOffers(SUGGEST_SOURCE_INCLUDES, market);
		NativeQueryBuilder builder = new NativeQueryBuilder().withQuery(query)
				.withPageable(PageRequest.of(0, SUGGEST_RESULT_LIMIT))
				.withSourceFilter(ProductRepository.customSourceFilter(
						joined == null ? sources : StringUtils.concatenateStringArrays(sources,
								new String[] { MarketPriceFields.TWINS, "modelGroup.vertical" }), null));
		try {
			return repository.search(builder.build());
		} catch (Exception e) {
			elasticLog(e);
			throw e;
		}
	}

	private Query buildSuggestProductQuery(String sanitizedQuery, List<String> tokens, Market market,
			JoinedOffersQuery joined) {
		Query recent = recentQuery(market);
		Query listed = listedQuery(market, offerFreshnessService.freshSince(), offerFreshnessService.now());

		return Query.of(q -> q.functionScore(fs -> {
			fs.scoreMode(FunctionScoreMode.Multiply);
			fs.boostMode(FunctionBoostMode.Multiply);
			fs.query(inner -> inner.bool(b -> {
				keepListed(b, recent, listed, joined);
				b.filter(f -> f.term(t -> t.field(EXCLUDED_FIELD).value(false)));
				b.filter(f -> f.exists(e -> e.field("vertical")));
				excludeDisabledVerticals(b);
				leaveDuplicatesOut(b, null, null, joined);
				b.must(m -> m.matchPhrasePrefix(mq -> mq.field("offerNames").query(sanitizedQuery)));
				return b;
			}));
			if (tokens != null && !tokens.isEmpty()) {
				fs.functions(func -> func.scriptScore(ss -> ss.script(Script.of(s -> s.lang("painless")
						.source(src -> src.scriptString(OFFER_NAMES_DENSITY_SCRIPT)).params(Map.of("tokens", JsonData.of(tokens)))))));
			}
			return fs;
		}));
	}

	private void rebuildVerticalSuggestions() {
		List<VerticalSuggestionEntry> entries = verticalsConfigService.getConfigsWithoutDefault(true).stream()
				.flatMap(config -> buildSuggestionsForConfig(config).stream()).toList();
		verticalSuggestions = List.copyOf(entries);
	}

	private List<VerticalSuggestionEntry> buildSuggestionsForConfig(VerticalConfig config) {
		if (config == null) {
			return List.of();
		}
		List<VerticalSuggestionEntry> entries = new ArrayList<>();
		if (config.getI18n() != null) {
			config.getI18n().forEach((languageKey, elements) -> buildVerticalSuggestion(config, languageKey, elements)
					.ifPresent(entries::add));
		}
		if (entries.isEmpty()) {
			buildMinimalVerticalSuggestion(config).ifPresent(entries::add);
		}
		return entries;
	}

	private Optional<VerticalSuggestionEntry> buildVerticalSuggestion(VerticalConfig config, String languageKey,
			ProductI18nElements i18n) {
		if (config == null || i18n == null) {
			return Optional.empty();
		}
		String verticalId = config.getId();
		String title = StringUtils.hasText(i18n.getVerticalHomeTitle()) ? i18n.getVerticalHomeTitle().trim() : null;
		String url = StringUtils.hasText(i18n.getVerticalHomeUrl()) ? i18n.getVerticalHomeUrl().trim() : null;
		if (!StringUtils.hasText(verticalId) || !StringUtils.hasText(title) || !StringUtils.hasText(url)) {
			return Optional.empty();
		}
		String language = StringUtils.hasText(languageKey) ? languageKey.trim() : DEFAULT_LANGUAGE_KEY;
		String normalizedTitle = normalizeForComparison(title);
		String normalizedId = normalizeForComparison(verticalId);
		String normalizedUrl = normalizeForComparison(url);
		String imageSmall = buildVerticalImageSmall(verticalId);
		VerticalSuggestionEntry entry = new VerticalSuggestionEntry(verticalId, language, imageSmall, title, url,
				normalizedTitle, normalizeForComparison(i18n.getProductType()), normalizedId, normalizedUrl);
		return Optional.of(entry);
	}

	private Optional<VerticalSuggestionEntry> buildMinimalVerticalSuggestion(VerticalConfig config) {
		if (config == null || !StringUtils.hasText(config.getId())) {
			return Optional.empty();
		}
		String verticalId = config.getId().trim();
		String normalizedId = normalizeForComparison(verticalId);
		String imageSmall = buildVerticalImageSmall(verticalId);
		VerticalSuggestionEntry entry = new VerticalSuggestionEntry(verticalId, DEFAULT_LANGUAGE_KEY, imageSmall,
				verticalId, verticalId, normalizedId, normalizedId, normalizedId, normalizedId);
		return Optional.of(entry);
	}

	private String buildVerticalImageSmall(String verticalId) {
		if (!StringUtils.hasText(apiProperties.getResourceRootPath()) || !StringUtils.hasText(verticalId)) {
			return null;
		}
		return apiProperties.getResourceRootPath() + "/images/verticals/" + verticalId + "-100.webp";
	}

	private String normalizeForComparison(String value) {
		if (!StringUtils.hasText(value)) {
			return "";
		}
		String normalized = Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
				.replaceAll("[^\\p{Alnum}\\s]", " ").replaceAll("\\s+", " ").trim();
		return normalized.toLowerCase(Locale.ROOT);
	}

	private List<String> normalizedTokens(String normalized) {
		if (!StringUtils.hasText(normalized)) {
			return List.of();
		}
		return Arrays.stream(normalized.split("\\s+")).map(String::trim).filter(StringUtils::hasText).distinct()
				.toList();
	}

	private List<String> tokenizeForScript(String value) {
		if (!StringUtils.hasText(value)) {
			return List.of();
		}
		return Arrays.stream(value.toLowerCase(Locale.ROOT).split("\\s+")).map(String::trim)
				.filter(StringUtils::hasText).distinct().toList();
	}

	private boolean isValidAggregation(Agg agg) {
		return agg != null && StringUtils.hasText(agg.name()) && StringUtils.hasText(agg.field()) && agg.type() != null;
	}

	FilterRequestDto normalizeFilters(FilterRequestDto filters) {
		if (filters == null) {
			return null;
		}
		List<Filter> normalizedLegacy = mergeRangeFilters(filters.filters());
		List<FilterRequestDto.FilterGroup> normalizedGroups = normalizeGroups(filters.filterGroups());
		return new FilterRequestDto(normalizedLegacy, normalizedGroups);
	}

	private List<FilterRequestDto.FilterGroup> normalizeGroups(List<FilterRequestDto.FilterGroup> filterGroups) {
		if (filterGroups == null) {
			return List.of();
		}
		List<FilterRequestDto.FilterGroup> normalized = new ArrayList<>();
		for (FilterRequestDto.FilterGroup group : filterGroups) {
			if (group == null) {
				continue;
			}
			List<Filter> must = mergeRangeFilters(group.must());
			List<Filter> should = group.should() == null ? List.of() : List.copyOf(group.should());
			if (!must.isEmpty() || !should.isEmpty()) {
				normalized.add(new FilterRequestDto.FilterGroup(must, should));
			}
		}
		return normalized;
	}

	private List<Filter> mergeRangeFilters(List<Filter> filters) {
		if (filters == null || filters.isEmpty()) {
			return List.of();
		}
		Map<String, RangeBounds> rangeByField = new LinkedHashMap<>();
		List<Filter> merged = new ArrayList<>();
		for (Filter filter : filters) {
			if (filter == null) {
				continue;
			}
			if (filter.operator() == FilterOperator.range && StringUtils.hasText(filter.field())) {
				String field = filter.field().trim();
				RangeBounds bounds = rangeByField.computeIfAbsent(field, ignored -> new RangeBounds());
				bounds.accept(filter.min(), filter.max(), Boolean.TRUE.equals(filter.minExclusive()),
						Boolean.TRUE.equals(filter.maxExclusive()));
			} else {
				merged.add(filter);
			}
		}
		for (Map.Entry<String, RangeBounds> entry : rangeByField.entrySet()) {
			RangeBounds bounds = entry.getValue();
			if (bounds.isEmpty()) {
				continue;
			}
			Double min = bounds.computeMin();
			Double max = bounds.computeMax();
			if (min != null && max != null && min > max) {
				continue;
			}
			merged.add(new Filter(entry.getKey(), FilterOperator.range, null, min, max,
					min != null && bounds.isMinExclusive() ? Boolean.TRUE : null,
					max != null && bounds.isMaxExclusive() ? Boolean.TRUE : null));
		}
		return merged;
	}

	private void applyFilterRequest(FilterRequestDto filters,
			co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery.Builder builder, String rankedVertical,
			OffersView joined) {
		if (filters.filters() != null) {
			filters.filters().stream().map(f -> toQuery(f, rankedVertical, joined)).filter(Objects::nonNull)
					.forEach(builder::filter);
		}
		if (filters.filterGroups() != null) {
			for (FilterRequestDto.FilterGroup group : filters.filterGroups()) {
				Query groupQuery = buildGroupQuery(group, rankedVertical, joined);
				if (groupQuery != null) {
					builder.filter(groupQuery);
				}
			}
		}
	}

	private Query buildGroupQuery(FilterRequestDto.FilterGroup group, String rankedVertical, OffersView joined) {
		if (group == null) {
			return null;
		}
		boolean hasShould = group.should() != null && !group.should().isEmpty();
		boolean hasMust = group.must() != null && !group.must().isEmpty();
		if (!hasMust && !hasShould) {
			return null;
		}
		return Query.of(q -> q.bool(b -> {
			if (hasMust) {
				group.must().stream().map(f -> toQuery(f, rankedVertical, joined)).filter(Objects::nonNull).forEach(b::filter);
			}
			if (hasShould) {
				group.should().stream().map(f -> toQuery(f, rankedVertical, joined)).filter(Objects::nonNull).forEach(b::should);
				b.minimumShouldMatch("1");
			}
			return b;
		}));
	}

	private boolean hasExcludedOverride(FilterRequestDto filters) {
		return filters != null && filters.clauses().filter(Objects::nonNull).map(Filter::field)
				.filter(StringUtils::hasText).map(String::trim).anyMatch(EXCLUDED_CAUSES_FIELD::equals);
	}

	/**
	 * @param rankedVertical vertical whose rankings a percentile filter reads ({@link #percentileVertical}), may be null
	 * @param joined         joined view of the same product, may be null
	 */
	private Query toQuery(Filter filter, String rankedVertical, OffersView joined) {
		if (filter == null || !StringUtils.hasText(filter.field()) || filter.operator() == null) {
			return null;
		}
		String fieldPath = filter.field().trim();
		FilterOperator operator = filter.operator();

		FilterValueType valueType = resolveValueType(fieldPath, operator);
		if (joined != null && joined.covers(fieldPath) && operator != FilterOperator.rankingPercentile) {
			return toJoinedQuery(filter, fieldPath, valueType, joined);
		}

		Query query = switch (operator) {
		case term -> buildTermQuery(fieldPath, valueType, filter.terms());
		case range -> buildRangeQuery(fieldPath, filter.min(), filter.max(), Boolean.TRUE.equals(filter.minExclusive()),
				Boolean.TRUE.equals(filter.maxExclusive()));
		case rankingPercentile -> buildRankingPercentileQuery(fieldPath, filter.min(), filter.max(), rankedVertical);
		case contains -> buildContainsQuery(fieldPath, filter.terms());
		};
		if (query == null || !isImpactScoreField(fieldPath)) {
			return query;
		}
		// A stale score (another methodology than its vertical's) is not a score: no filter lets it in (GOU-4588)
		Query current = ProductRepository.currentImpactScoreQuery(impactScoreConfigs());
		return Query.of(q -> q.bool(b -> b.filter(query).filter(current)));
	}

	/** Filter on a field that the view covers: the price, the number of offers, the conditions or the line colours. */
	private Query toJoinedQuery(Filter filter, String fieldPath, FilterValueType valueType, OffersView joined) {
		if (joined.isKeyword(fieldPath)) {
			return joined.keyword(fieldPath, path -> filter.operator() == FilterOperator.contains
					? buildContainsQuery(path, filter.terms())
					: buildTermQuery(path, valueType, filter.terms()));
		}
		if (filter.operator() == FilterOperator.range) {
			return filter.min() == null && filter.max() == null ? null
					: joined.range(fieldPath, new OffersView.Bounds(filter.min(), filter.max(),
							Boolean.TRUE.equals(filter.minExclusive()), Boolean.TRUE.equals(filter.maxExclusive())));
		}
		List<Query> values = filter.terms() == null ? List.of() : parseNumericTerms(fieldPath, filter.terms()).stream()
				.map(value -> joined.range(fieldPath, new OffersView.Bounds(value, value, false, false)))
				.toList();
		return values.isEmpty() ? null : Query.of(q -> q.bool(b -> b.should(values).minimumShouldMatch("1")));
	}

	private Query buildContainsQuery(String fieldPath, List<String> terms) {
		if (terms == null || terms.isEmpty()) {
			return null;
		}
		String searchTerm = terms.get(0).trim();
		if (!StringUtils.hasText(searchTerm)) {
			return null;
		}
		return Query.of(q -> q.wildcard(w -> w.field(fieldPath).value("*" + searchTerm + "*").caseInsensitive(true)));
	}

	private Query buildTermQuery(String fieldPath, FilterValueType valueType, List<String> terms) {
		if (terms == null || terms.isEmpty()) {
			return null;
		}

		if (valueType == FilterValueType.numeric) {
			Collection<Double> numericTerms = parseNumericTerms(fieldPath, terms);
			if (numericTerms.isEmpty()) {
				return null;
			}
			List<FieldValue> values = numericTerms.stream().map(FieldValue::of).toList();
			return Query.of(q -> q.terms(t -> t.field(fieldPath).terms(v -> v.value(values))));
		}

		Set<String> sanitized = terms.stream().filter(StringUtils::hasText).map(String::trim)
				.collect(Collectors.toSet());
		if (sanitized.isEmpty()) {
			return null;
		}
		List<FieldValue> values = sanitized.stream().map(FieldValue::of).toList();
		return Query.of(q -> q.terms(t -> t.field(fieldPath).terms(v -> v.value(values))));
	}

	private Collection<Double> parseNumericTerms(String fieldPath, List<String> terms) {
		List<Double> values = new ArrayList<>();
		for (String term : terms) {
			if (!StringUtils.hasText(term)) {
				continue;
			}
			try {
				values.add(Double.valueOf(term.trim()));
			} catch (NumberFormatException ex) {
				LOGGER.warn("Ignoring filter term '{}' for field {} due to invalid number format", term, fieldPath, ex);
				return Collections.emptyList();
			}
		}
		return values;
	}

	/**
	 * Builds a numeric range query.
	 *
	 * @param fieldPath    indexed field
	 * @param min          lower bound, ignored when {@code null}
	 * @param max          upper bound, ignored when {@code null}
	 * @param minExclusive {@code true} to apply {@code gt} instead of {@code gte}
	 * @param maxExclusive {@code true} to apply {@code lt} instead of {@code lte}
	 * @return the range query, or {@code null} when no bound is set
	 */
	private Query buildRangeQuery(String fieldPath, Double min, Double max, boolean minExclusive,
			boolean maxExclusive) {
		if (min == null && max == null) {
			return null;
		}
		return Query.of(q -> q.range(r -> r.number(n -> {
			n.field(fieldPath);
			if (min != null) {
				if (minExclusive) {
					n.gt(min);
				} else {
					n.gte(min);
				}
			}
			if (max != null) {
				if (maxExclusive) {
					n.lt(max);
				} else {
					n.lte(max);
				}
			}
			return n;
		})));
	}

	/**
	 * Builds the percentile filter on a ranking field (ADR 0026, section 5): a {@code range} on
	 * {@code scores.<KEY>.ranking}, whose bounds come from the number of ranked products of the vertical
	 * ({@link #rankedCount}).
	 *
	 * <p>The ranking is 0 for the worst ranked product and {@code count - 1} for the best. The filter keeps
	 * {@code count * fromPercent / 100 <= ranking < count * toPercent / 100}: {@code [70, 100]} keeps the best 30 %.
	 *
	 * @param fieldPath      the ranking field path (e.g. {@code scores.ECOSCORE.ranking})
	 * @param fromPercent    the lower percentile bound, 0 when null
	 * @param toPercent      the upper percentile bound, 100 when null
	 * @param rankedVertical the vertical whose rankings are read; without it, or without a ranked product, the filter
	 *                       matches nothing
	 * @return the range query, or null when both bounds are missing or the field is not a ranking
	 */
	private Query buildRankingPercentileQuery(String fieldPath, Double fromPercent, Double toPercent,
			String rankedVertical) {
		if (fromPercent == null && toPercent == null) {
			return null;
		}
		if (fieldPath == null || !fieldPath.startsWith("scores.") || !fieldPath.endsWith(RANKING_SUFFIX)) {
			LOGGER.warn("rankingPercentile filter requires a ranking field path, got: {}", fieldPath);
			return null;
		}
		String scoreName = fieldPath.substring("scores.".length(), fieldPath.length() - RANKING_SUFFIX.length());
		Integer count = StringUtils.hasText(rankedVertical) ? rankedCount(rankedVertical, scoreName) : null;
		if (count == null) {
			// Rankings are per vertical: across verticals, or with no ranked product, no product is in a percentile
			LOGGER.warn("rankingPercentile filter on {} without ranked products of a single vertical (vertical={})",
					fieldPath, rankedVertical);
			return Query.of(q -> q.matchNone(m -> m));
		}
		double from = count * (fromPercent != null ? fromPercent : 0.0) / 100.0;
		double to = count * (toPercent != null ? toPercent : 100.0) / 100.0;
		return Query.of(q -> q.range(r -> r.number(n -> n.field(fieldPath).gte(from).lt(to))));
	}

	/**
	 * Number of ranked products of a vertical for a score ({@code scores.<KEY>.absolute.count}): the batch writes the
	 * same value on every product it ranks. Read once per vertical and score from the best ranked product of the
	 * vertical index, then kept {@link #RANKED_COUNT_TTL}, the lifetime of the cached {@link #search} results.
	 *
	 * @param verticalId the vertical
	 * @param scoreName  the score key (e.g. {@code ECOSCORE})
	 * @return the count, or null when no product of the vertical is ranked on the score
	 */
	private Integer rankedCount(String verticalId, String scoreName) {
		String key = verticalId + '|' + scoreName;
		long now = System.nanoTime();
		RankedCount cached = rankedCounts.get(key);
		if (cached != null && now - cached.readAt() < RANKED_COUNT_TTL.toNanos()) {
			return cached.count();
		}
		Integer count = readRankedCount(verticalId, scoreName);
		rankedCounts.put(key, new RankedCount(count, now));
		return count;
	}

	private Integer readRankedCount(String verticalId, String scoreName) {
		String rankingField = "scores." + scoreName + RANKING_SUFFIX;
		Query query = Query.of(q -> q.bool(b -> {
			b.filter(f -> f.term(t -> t.field("vertical").value(verticalId)));
			b.filter(f -> f.exists(e -> e.field(rankingField)));
			if (isImpactScoreField(rankingField)) {
				// A stale ImpactScore keeps the count of the batch of its methodology (GOU-4588)
				b.filter(ProductRepository.currentImpactScoreQuery(impactScoreConfigs()));
			}
			return b;
		}));
		NativeQuery nativeQuery = new NativeQueryBuilder().withQuery(query)
				.withSort(Sort.by(Sort.Order.desc(rankingField)))
				.withSourceFilter(ProductRepository.customSourceFilter(
						new String[] { "scores." + scoreName + ".absolute.count" }, null))
				.withPageable(PageRequest.of(0, 1))
				.build();
		SearchHits<Product> hits = searchIn(nativeQuery, repository.verticalSearchIndex(verticalId));
		if (!hits.hasSearchHits()) {
			return null;
		}
		Product product = hits.getSearchHit(0).getContent();
		Score score = product.getScores() == null ? null : product.getScores().get(scoreName);
		Integer count = score == null || score.getAbsolute() == null ? null : score.getAbsolute().getCount();
		return count == null || count <= 0 ? null : count;
	}

	/** Cached {@link #rankedCount}, with the {@link System#nanoTime()} of its read. */
	private record RankedCount(Integer count, long readAt) {
	}

	private FilterValueType resolveValueType(String fieldPath, FilterOperator operator) {
		return FilterField.fromFieldPath(fieldPath).map(FilterField::valueType)
				.orElseGet(() -> inferValueType(fieldPath, operator));
	}

	private FilterValueType inferValueType(String fieldPath, FilterOperator operator) {
		if (operator == FilterOperator.range) {
			return FilterValueType.numeric;
		}
		if (fieldPath != null && (fieldPath.endsWith(".numericValue") || fieldPath.startsWith("scores."))) {
			return FilterValueType.numeric;
		}
		return FilterValueType.keyword;
	}

	/**
	 * Intersects the range clauses targeting the same field: the highest lower bound and the lowest upper bound win.
	 * When two clauses share the same bound value, the exclusive one wins since it is the stricter.
	 */
	private static final class RangeBounds {

		private Double highestMin;
		private Double lowestMax;
		private boolean minExclusive;
		private boolean maxExclusive;
		private boolean hasMin;
		private boolean hasMax;

		void accept(Double min, Double max, boolean minIsExclusive, boolean maxIsExclusive) {
			if (min != null) {
				hasMin = true;
				if (highestMin == null || min > highestMin) {
					highestMin = min;
					minExclusive = minIsExclusive;
				} else if (min.equals(highestMin)) {
					minExclusive = minExclusive || minIsExclusive;
				}
			}
			if (max != null) {
				hasMax = true;
				if (lowestMax == null || max < lowestMax) {
					lowestMax = max;
					maxExclusive = maxIsExclusive;
				} else if (max.equals(lowestMax)) {
					maxExclusive = maxExclusive || maxIsExclusive;
				}
			}
		}

		boolean isMinExclusive() {
			return minExclusive;
		}

		boolean isMaxExclusive() {
			return maxExclusive;
		}

		boolean isEmpty() {
			return !hasMin && !hasMax;
		}

		Double computeMin() {
			return highestMin;
		}

		Double computeMax() {
			return lowestMax;
		}
	}

	private boolean isBooleanAggregationField(String fieldPath) {
		if (!StringUtils.hasText(fieldPath)) {
			return false;
		}
		return BOOLEAN_AGGREGATION_FIELDS.contains(fieldPath);
	}

	/**
	 * @param conditions whether the field holds the conditions of the offers: its second-hand products are then counted
	 *                   apart, once each, for {@link #mergeSecondHand}
	 */
	private AggregationDescriptor configureTermsAggregation(
			org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder builder, Agg agg, boolean conditions) {
		int size = Math.min(MAX_AGG_BUCKETS,
				agg.buckets() != null && agg.buckets() > 0 ? agg.buckets() : DEFAULT_TERMS_SIZE);
		boolean booleanField = isBooleanAggregationField(agg.field());
		String missingAggregationName = booleanField ? agg.name() + "_missing" : null;

		builder.withAggregation(agg.name(), Aggregation.of(a -> {
			a.terms(t -> {
				t.field(agg.field()).size(size);
				if (!booleanField) {
					t.missing(MISSING_BUCKET);
				}
				return t;
			});
			return a;
		}));

		if (booleanField) {
			builder.withAggregation(missingAggregationName, Aggregation.of(a -> a.missing(m -> m.field(agg.field()))));
		}

		String secondHandName = conditions ? agg.name() + "_second_hand" : null;
		if (conditions) {
			builder.withAggregation(secondHandName, Aggregation.of(a -> a.filter(f -> f.terms(t -> t.field(agg.field())
					.terms(v -> v.value(SECOND_HAND.stream().map(FieldValue::of).toList()))))));
		}

		return AggregationDescriptor.forTerms(agg, missingAggregationName, secondHandName);
	}

	private AggregationDescriptor configureRangeAggregation(
			org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder builder, Agg agg) {
		double interval = resolveRangeInterval(agg);

		String histogramName = agg.name();
		String missingName = agg.name() + "_missing";
		String statsName = agg.name() + "_stats";
		if (isImpactScoreField(agg.field())) {
			return configureCurrentImpactScoreRangeAggregation(builder, agg, interval);
		}

		builder.withAggregation(histogramName, Aggregation.of(a -> a.histogram(h -> {
			h.field(agg.field()).interval(interval).minDocCount(1);
			if (agg.min() != null || agg.max() != null) {
				h.extendedBounds(b -> {
					if (agg.min() != null) {
						b.min(agg.min());
					}
					if (agg.max() != null) {
						b.max(agg.max());
					}
					return b;
				});
			}
			return h;
		}))).withAggregation(missingName, Aggregation.of(a -> a.missing(m -> m.field(agg.field()))))
				.withAggregation(statsName, Aggregation.of(a -> a.stats(s -> s.field(agg.field()))));

		return AggregationDescriptor.forRange(agg, interval, histogramName, missingName, statsName);
	}

	/**
	 * Range aggregation on an ImpactScore field: histogram and stats only see the products rated with their
	 * vertical's current methodology, and the missing bucket counts every other product, stale score included
	 * (GOU-4588). The results sit in a {@code filter} aggregation, read by {@link #extractRangeAggregation}.
	 */
	private AggregationDescriptor configureCurrentImpactScoreRangeAggregation(
			org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder builder, Agg agg, double interval) {
		Query current = ProductRepository.currentImpactScoreQuery(impactScoreConfigs());
		String missingName = agg.name() + "_missing";
		builder.withAggregation(agg.name(), Aggregation.of(a -> a.filter(current)
				.aggregations(CURRENT_HISTOGRAM, Aggregation.of(h -> h.histogram(hist -> {
					hist.field(agg.field()).interval(interval).minDocCount(1);
					if (agg.min() != null || agg.max() != null) {
						hist.extendedBounds(b -> {
							if (agg.min() != null) {
								b.min(agg.min());
							}
							if (agg.max() != null) {
								b.max(agg.max());
							}
							return b;
						});
					}
					return hist;
				})))
				.aggregations(CURRENT_STATS, Aggregation.of(st -> st.stats(s -> s.field(agg.field()))))))
				.withAggregation(missingName, Aggregation.of(a -> a.filter(Query.of(q -> q.bool(b -> b.mustNot(current))))));
		return AggregationDescriptor.forRange(agg, interval, agg.name(), missingName, null);
	}

	private double resolveRangeInterval(Agg agg) {
		if (agg.step() != null && agg.step() > 0d) {
			double step = agg.step();
			if (agg.min() != null && agg.max() != null && agg.max() > agg.min()) {
				step = Math.max(step, (agg.max() - agg.min()) / MAX_AGG_BUCKETS);
			}
			return step;
		}
		int buckets = Math.min(MAX_AGG_BUCKETS,
				agg.buckets() != null && agg.buckets() > 0 ? agg.buckets() : DEFAULT_BUCKET_COUNT);
		return computeInterval(agg.min(), agg.max(), buckets);
	}

	private double computeInterval(Double min, Double max, int buckets) {
		double effectiveMin = min != null ? min : 0d;
		double effectiveMax = max != null ? max : effectiveMin + buckets;
		if (effectiveMax <= effectiveMin) {
			effectiveMax = effectiveMin + buckets;
		}
		double span = effectiveMax - effectiveMin;
		double interval = span / Math.max(1, buckets);
		if (interval <= 0d) {
			interval = Math.max(1d, Math.abs(effectiveMax));
		}
		return interval;
	}

	private List<AggregationResponseDto> extractAggregationResults(SearchHits<Product> hits,
			List<AggregationDescriptor> descriptors) {
		if (descriptors.isEmpty() || hits == null || hits.getAggregations() == null) {
			return Collections.emptyList();
		}

		if (!(hits.getAggregations() instanceof ElasticsearchAggregations aggregations)) {
			return Collections.emptyList();
		}

		List<AggregationResponseDto> responses = new ArrayList<>();
		for (AggregationDescriptor descriptor : descriptors) {
			if (descriptor.type == AggType.terms) {
				responses.add(extractTermsAggregation(aggregations, descriptor));
			} else if (descriptor.type == AggType.range) {
				responses.add(extractRangeAggregation(aggregations, descriptor));
			}
		}
		return responses;
	}

	/**
	 * Keeps the products of a disabled vertical ({@code enabled: false}) out of a query not scoped to a vertical:
	 * suggest, global search and search without vertical (GOU-3170). The category page, scoped to its vertical,
	 * still lists them: QA reviews a hidden vertical there before its opening.
	 *
	 * @param b bool query to complete
	 */
	private void excludeDisabledVerticals(BoolQuery.Builder b) {
		List<FieldValue> disabled = verticalsConfigService.getConfigsWithoutDefault().stream()
				.filter(config -> !config.isEnabled() && StringUtils.hasText(config.getId()))
				.map(config -> FieldValue.of(config.getId()))
				.toList();
		if (!disabled.isEmpty()) {
			b.mustNot(m -> m.terms(t -> t.field("vertical").terms(v -> v.value(disabled))));
		}
	}

	/**
	 * Verticals whose duplicate pages point their canonical to the master page, by the same rule as the product page
	 * ({@link ProductDuplicateGroups#isEnabled}, with {@code front.master-canonical.enabled-verticals}).
	 *
	 * @param verticalId vertical the query is scoped to, {@code null} or blank for a query on every vertical
	 * @return that vertical when it enables the canonical to the master page, or every such vertical without scope
	 */
	List<String> canonicalisingVerticals(String verticalId) {
		Set<String> extraEnabled = masterCanonicalProperties == null ? null
				: masterCanonicalProperties.getEnabledVerticals();
		if (StringUtils.hasText(verticalId)) {
			return ProductDuplicateGroups.isEnabled(verticalsConfigService.getConfigById(verticalId), extraEnabled)
					? List.of(verticalId)
					: List.of();
		}
		return verticalsConfigService.getConfigsWithoutDefault().stream()
				.filter(config -> ProductDuplicateGroups.isEnabled(config, extraEnabled))
				.map(VerticalConfig::getId)
				.toList();
	}

	/**
	 * Duplicate pages to keep out of a product list (GOU-3326): a grouped page that is not the master of its group
	 * points its canonical to the master page ({@link ProductDuplicateGroups#isCanonicalisedDuplicate}), so the list
	 * shows the master page only. The batch writes {@code duplicateGroup.canonicalised} because Elasticsearch cannot
	 * compare the master id with the document id. As for the product page, the group only counts in the vertical it
	 * was computed in, a vertical that enables the canonical to the master page. A page whose GTIN is the whole query
	 * stays: the visitor looked for that very product.
	 *
	 * <p>The clause sits in the base query, so the total, the facets and the counters follow it.</p>
	 *
	 * @param verticalIds verticals that enable the canonical to the master page ({@link #canonicalisingVerticals})
	 * @param gtinId      document id of the GTIN typed as the whole query, {@code null} otherwise
	 * @return the query matching the pages to exclude, empty when no vertical enables it
	 */
	static Optional<Query> canonicalisedDuplicatesQuery(Collection<String> verticalIds, String gtinId) {
		return duplicatesQuery(Query.of(q -> q.term(t -> t.field(DUPLICATE_GROUP_CANONICALISED_FIELD).value(true))),
				verticalIds, gtinId);
	}

	/**
	 * Products still alive in an edition ({@link ProductRepository#aliveQuery}): changed since
	 * {@link ProductRepository#expirationClause()}, or with a best offer on a listing market whose {@code expiresAt} is
	 * in the future (GOU-5705). A product whose feed rows are skipped is not written again.
	 */
	private Query recentQuery(Market market) {
		return ProductRepository.aliveQuery(repository.expirationClause(), offerFreshnessService.now(),
				OfferFreshnessService.listingMarkets(market));
	}

	/** Keeps the recent products listed for their offers or, in the joined view, for those of their twins. */
	private static void keepListed(BoolQuery.Builder b, Query recent, Query listed, OffersView joined) {
		if (joined == null) {
			b.filter(recent);
			b.filter(listed);
		} else {
			// A page whose own offers expired is not written any more: its twins list it whatever its lastChange
			b.filter(joined.listed(Query.of(own -> own.bool(o -> o.filter(recent).filter(listed)))));
		}
	}

	/**
	 * Leaves out of a list the duplicate pages of the verticals that enable the canonical to the master page. In the
	 * joined view, only the pages joined to another one go (ADR 0027, section 4): a page without proof comes back.
	 */
	private void leaveDuplicatesOut(BoolQuery.Builder b, String verticalId, String gtinId, OffersView joined) {
		List<String> joinedVerticals = joined == null ? List.of() : joined.verticals();
		Map<Boolean, List<String>> verticals = canonicalisingVerticals(verticalId).stream()
				.collect(Collectors.partitioningBy(joinedVerticals::contains));
		canonicalisedDuplicatesQuery(verticals.get(false), gtinId).ifPresent(b::mustNot);
		duplicatesQuery(Query.of(q -> q.term(t -> t.field(MODEL_GROUP_HEAD_FIELD).value(false))), verticals.get(true),
				gtinId).ifPresent(b::mustNot);
	}

	private static Optional<Query> duplicatesQuery(Query duplicate, Collection<String> verticalIds, String gtinId) {
		if (verticalIds == null || verticalIds.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(Query.of(q -> q.bool(b -> {
			b.filter(duplicate);
			for (String verticalId : verticalIds) {
				b.should(s -> s.bool(v -> v
						.filter(f -> f.term(t -> t.field("vertical").value(verticalId)))
						.filter(f -> f.term(t -> t.field(DUPLICATE_GROUP_VERTICAL_FIELD).value(verticalId)))));
			}
			b.minimumShouldMatch("1");
			if (gtinId != null) {
				b.mustNot(m -> m.ids(i -> i.values(gtinId)));
			}
			return b;
		})));
	}

	private boolean isVerticalEnabled(String verticalId) {
		VerticalConfig config = verticalsConfigService.getConfigById(verticalId);
		return config != null && config.isEnabled();
	}

	/**
	 * Group mapped hits by vertical identifier.
	 *
	 * @param hits mapped global search hits
	 * @param sort optional sort definition for global search results
	 * @return grouped vertical results preserving the requested ordering
	 */
	private List<GlobalSearchVerticalGroup> groupHitsByVertical(List<GlobalSearchHit> hits, Sort sort) {
		if (hits == null || hits.isEmpty()) {
			return List.of();
		}

		Map<String, List<GlobalSearchHit>> grouped = new LinkedHashMap<>();
		for (GlobalSearchHit hit : hits) {
			if (hit == null || !StringUtils.hasText(hit.verticalId()) || !isVerticalEnabled(hit.verticalId())) {
				continue;
			}
			grouped.computeIfAbsent(hit.verticalId(), key -> new ArrayList<>()).add(hit);
		}

		List<GlobalSearchVerticalGroup> groups = grouped.entrySet().stream()
				.map(entry -> new GlobalSearchVerticalGroup(entry.getKey(), List.copyOf(entry.getValue())))
				.toList();
		if (sort == null || sort.isUnsorted()) {
			return groups.stream()
					.map(group -> new GlobalSearchVerticalGroup(group.verticalId(),
							group.results().stream().sorted(Comparator.comparing(GlobalSearchHit::score).reversed())
									.toList()))
					.sorted(Comparator.comparing(
							(GlobalSearchVerticalGroup group) -> group.results().isEmpty() ? Double.NEGATIVE_INFINITY
									: group.results().get(0).score())
							.reversed())
					.toList();
		}
		return groups;
	}


	/**
	 * Paginated result for missing-vertical search.
	 *
	 * @param hits          product hits for the current page
	 * @param totalElements number of displayable elements, estimated when the candidates were not all read
	 * @param totalPages    total number of pages
	 * @param accessoryHits accessories set apart from the long tail
	 */
	private record MissingVerticalPagedResult(List<GlobalSearchHit> hits, long totalElements, int totalPages,
			List<GlobalSearchHit> accessoryHits) {
		MissingVerticalPagedResult {
			hits = List.copyOf(hits);
			accessoryHits = List.copyOf(accessoryHits);
		}
	}

	/**
	 * Executes a paginated lexical search scoped to products without a vertical
	 * assignment (the long tail).
	 * <p>
	 * Image and title cannot be filtered in Elasticsearch (not indexed for these products), so the search reads
	 * the first {@code (page + 1) * pageSize * overRead} candidates with a light source, keeps the displayable ones
	 * in order and serves the requested slice; only that slice is then fetched in full. {@code totalElements} is
	 * exact when every candidate was read, otherwise it is the Elasticsearch total scaled by the share of
	 * displayable candidates read. Pages beyond {@code longTailMaxCandidates} candidates are not reachable.
	 * Displayable candidates whose names put the object of the query after another head noun
	 * ({@link GlobalSearchRelevance#isForeignHeadProduct}) join the accessories, merged by score.
	 * </p>
	 *
	 * @param sanitizedQuery sanitized query string
	 * @param edition localisation hint for result mapping
	 * @param filters        optional filters to apply
	 * @param sort           optional sort definition
	 * @param pageable       pagination parameters
	 * @param accessoryQuery accessory query, {@code null} when accessories are not set apart
	 * @return paged result with hits, pagination metadata and accessories set apart
	 */
	private MissingVerticalPagedResult executeMissingVerticalLexicalSearchPaged(String sanitizedQuery,
			Edition edition, FilterRequestDto filters, Sort sort, Pageable pageable,
			Query accessoryQuery, boolean fuzzy) {

		SearchLanguage language = SearchLanguage.of(edition);
		Market market = edition.market();
		Query base = buildMissingVerticalSearchQuery(sanitizedQuery, filters, false, fuzzy, language, market);
		Query longTailQuery = accessoryQuery == null ? base
				: Query.of(q -> q.bool(b -> b.must(base).mustNot(accessoryQuery)));
		int pageSize = Math.max(1, pageable.getPageSize());
		int pageNumber = Math.max(0, pageable.getPageNumber());
		int candidatesToRead = globalSearchRelevance.longTailCandidates(pageNumber, pageSize);
		SearchHits<Product> candidates = searchCandidates(
				globalSearchRelevance.rank(longTailQuery, sanitizedQuery, market), candidatesToRead, market);
		List<SearchHit<Product>> displayable = displayableCandidates(candidates, market);
		List<SearchHit<Product>> foreignHeads = List.of();
		if (accessoryQuery != null) {
			// Names "<part> <query object>" that Elasticsearch cannot tell (GOU-2474): set apart in Java.
			Map<Boolean, List<SearchHit<Product>>> split = displayable.stream().collect(Collectors.partitioningBy(
					hit -> languageRelevances.get(language).isForeignHeadProduct(sanitizedQuery, hit.getContent())));
			foreignHeads = split.get(true);
			displayable = split.get(false);
		}

		int from = pageNumber * pageSize;
		List<SearchHit<Product>> pageCandidates = from >= displayable.size() ? List.of()
				: displayable.subList(from, Math.min(displayable.size(), from + pageSize));

		List<SearchHit<Product>> accessoryCandidates = List.of();
		int accessoryLimit = globalSearchRelevance.accessoryResultsLimit();
		if (accessoryQuery != null && accessoryLimit > 0) {
			Query accessories = Query.of(q -> q.bool(b -> b.must(base).filter(accessoryQuery)));
			List<SearchHit<Product>> displayableAccessories = displayableCandidates(searchCandidates(
					globalSearchRelevance.rank(accessories, sanitizedQuery, market),
					accessoryLimit * globalSearchRelevance.overRead(), market), market);
			accessoryCandidates = Stream.concat(displayableAccessories.stream(), foreignHeads.stream())
					.sorted(Comparator.comparing(SearchHit<Product>::getScore).reversed())
					.limit(accessoryLimit)
					.toList();
		}

		Map<String, SearchHit<Product>> products = fetchProducts(Stream
				.concat(pageCandidates.stream(), accessoryCandidates.stream()).map(SearchHit::getId).toList());
		List<GlobalSearchHit> hits = mapCandidates(pageCandidates, products, edition, sort);
		List<GlobalSearchHit> accessoryHits = mapCandidates(accessoryCandidates, products, edition, sort);

		int read = candidates == null ? 0 : candidates.getSearchHits().size();
		long totalElements = displayable.size();
		if (read >= candidatesToRead && read > 0) {
			// Not every candidate was read: scale the Elasticsearch total by the displayable share.
			totalElements = Math.max(totalElements,
					Math.round((double) candidates.getTotalHits() * displayable.size() / read));
		}
		int totalPages = (int) Math.min((totalElements + pageSize - 1) / pageSize,
				globalSearchRelevance.longTailReachablePages(pageSize));

		return new MissingVerticalPagedResult(hits, totalElements, totalPages, accessoryHits);
	}

	/**
	 * Reads global search candidates with the light source of
	 * {@link GlobalSearchRelevance#candidateSourceFilter(Market)}.
	 *
	 * @param query ranked query
	 * @param size  number of candidates to read from the first one
	 * @param market market of the edition
	 * @return candidate hits, possibly {@code null} when the repository returns nothing
	 */
	private SearchHits<Product> searchCandidates(Query query, int size, Market market) {
		NativeQueryBuilder builder = new NativeQueryBuilder()
				.withQuery(query)
				.withPageable(PageRequest.of(0, Math.max(1, size)))
				.withSourceFilter(GlobalSearchRelevance.candidateSourceFilter(market));
		try {
			return repository.search(builder.build());
		} catch (Exception e) {
			elasticLog(e);
			throw e;
		}
	}

	/**
	 * Keeps the candidates that the long tail may display, in their ranking order.
	 *
	 * @param candidates candidate hits, may be {@code null}
	 * @param market     market of the edition
	 * @return displayable candidates
	 */
	private List<SearchHit<Product>> displayableCandidates(SearchHits<Product> candidates, Market market) {
		if (candidates == null || candidates.isEmpty()) {
			return List.of();
		}
		return candidates.getSearchHits().stream()
				.filter(hit -> hit != null && hit.getId() != null
						&& globalSearchRelevance.isDisplayable(hit.getContent(), market))
				.toList();
	}

	/**
	 * Fetches the complete products of the displayed candidates.
	 *
	 * @param ids Elasticsearch identifiers
	 * @return complete hits by identifier
	 */
	private Map<String, SearchHit<Product>> fetchProducts(List<String> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		NativeQueryBuilder builder = new NativeQueryBuilder()
				.withQuery(Query.of(q -> q.ids(i -> i.values(ids))))
				.withPageable(PageRequest.of(0, ids.size()))
				.withSourceFilter(ProductRepository.productFieldsWithoutEmbeddingSourceFilter());
		SearchHits<Product> hits;
		try {
			hits = repository.search(builder.build());
		} catch (Exception e) {
			elasticLog(e);
			throw e;
		}
		if (hits == null || hits.isEmpty()) {
			return Map.of();
		}
		Map<String, SearchHit<Product>> byId = new LinkedHashMap<>();
		hits.getSearchHits().stream().filter(hit -> hit.getId() != null)
				.forEach(hit -> byId.putIfAbsent(hit.getId(), hit));
		return byId;
	}

	/**
	 * Maps the displayed candidates to global search hits, keeping the candidate score and order (or the requested
	 * sort).
	 *
	 * @param candidates     displayed candidates, in ranking order
	 * @param products       complete products by identifier
	 * @param edition localisation hint for result mapping
	 * @param sort           optional sort definition
	 * @return mapped hits
	 */
	private List<GlobalSearchHit> mapCandidates(List<SearchHit<Product>> candidates,
			Map<String, SearchHit<Product>> products, Edition edition, Sort sort) {
		if (candidates.isEmpty()) {
			return List.of();
		}
		Map<String, Float> scores = new LinkedHashMap<>();
		candidates.forEach(candidate -> scores.put(candidate.getId(), candidate.getScore()));
		List<SearchHit<Product>> complete = candidates.stream().map(candidate -> products.get(candidate.getId()))
				.filter(Objects::nonNull).toList();
		List<SearchHit<Product>> ordered = sort == null || sort.isUnsorted() ? complete
				: sortGlobalHits(complete, sort, edition.market(), false);
		return ordered.stream()
				.map(hit -> mapHit(hit, edition, scores.get(hit.getId()), false))
				.filter(Objects::nonNull)
				.toList();
	}

	/**
	 * Executes a lexical fallback search scoped to products WITH a vertical assignment.
	 *
	 * @param sanitizedQuery sanitized query string
	 * @param edition localisation hint for result mapping
	 * @param filters        optional filters to apply
	 * @param sort           optional sort definition
	 * @param accessoryQuery accessory query demoted in the groups, {@code null} when accessories are not demoted
	 * @return list of mapped hits with a vertical assignment
	 */
	private List<GlobalSearchHit> executeVerticalLexicalSearch(String sanitizedQuery,
			Edition edition, FilterRequestDto filters, Sort sort, Query accessoryQuery, boolean fuzzy,
			boolean joinedOffers) {


		Pageable pageable = PageRequest.of(0, GLOBAL_SEARCH_LIMIT);

		String namedCategory = categoryNamedBy(sanitizedQuery, edition);
		// Build a query similar to buildProductSearchQuery but ensuring vertical exists, then rank it
		Query query = globalSearchRelevance.demoteAccessories(globalSearchRelevance.rank(
				buildBaseBoolQuery(null, sanitizedQuery, filters, true, true, false, fuzzy, SearchLanguage.of(edition),
						edition.market(), namedCategory, joinedSearch(joinedOffers, edition.market())),
				sanitizedQuery, edition.market()), accessoryQuery);

		NativeQueryBuilder builder = new NativeQueryBuilder()
				.withQuery(query)
				.withPageable(pageable)
				.withSourceFilter(ProductRepository.productFieldsWithoutEmbeddingSourceFilter());
		if (namedCategory != null) {
			builder.withSort(NAMED_CATEGORY_SORT);
		}

		SearchHits<Product> hits;
		try {
			hits = repository.search(builder.build());
		} catch (Exception e) {
			elasticLog(e);
			throw e;
		}

		return mapHits(hits, edition, sort, joinedOffers);
	}

	private List<GlobalSearchHit> mapHits(SearchHits<Product> hits, Edition edition, Sort sort,
			boolean joinedOffers) {
		if (hits == null || hits.isEmpty()) {
			return List.of();
		}
		List<SearchHit<Product>> sortedHits = sortGlobalHits(hits.getSearchHits(), sort, edition.market(),
				joinedOffers);
		// GOU-2590: the indexed offersCount keeps expired offers, a product whose offers all expired is not listed
		return sortedHits.stream()
				.filter(hit -> hit.getContent() != null
						&& offerFreshnessService.isListedIn(hit.getContent(), edition.market(),
								isJoined(hit.getContent(), joinedOffers)))
				.map(hit -> mapHit(hit, edition, hit.getScore(), joinedOffers))
				.filter(Objects::nonNull)
				.toList();
	}

	private GlobalSearchHit mapHit(SearchHit<Product> hit, Edition edition, double score, boolean joinedOffers) {
		if (hit == null || hit.getContent() == null) {
			return null;
		}
		Product product = hit.getContent();
		ProductDto productDto = productMappingService.mapProduct(product, null, edition, false, joinedOffers);
		if (productDto == null) {
			return null;
		}
		return new GlobalSearchHit(product.getVertical(), productDto, score);
	}

	/**
	 * Sort global search hits according to the provided sort definition.
	 *
	 * @param hits search hits to sort
	 * @param sort optional sort definition
	 * @param market market of the edition, whose prices are compared
	 * @return sorted hits list
	 */
	private List<SearchHit<Product>> sortGlobalHits(List<SearchHit<Product>> hits, Sort sort, Market market,
			boolean joinedOffers) {
		if (hits == null || hits.isEmpty()) {
			return List.of();
		}
		Comparator<SearchHit<Product>> comparator = buildGlobalSortComparator(sort, market, joinedOffers);
		List<SearchHit<Product>> sorted = hits.stream().sorted(comparator).toList();
		return impactScoreLeadsSort(sort) && sort.iterator().next().isDescending() ? withReservedPlaces(sorted) : sorted;
	}

	/**
	 * Puts the reserved places first among the hits of each vertical that has some (GOU-5744). The hits of a vertical
	 * share the positions they held together, so the order between verticals stays the one of the scores.
	 */
	private List<SearchHit<Product>> withReservedPlaces(List<SearchHit<Product>> sorted) {
		Map<String, Iterator<SearchHit<Product>>> ordered = new HashMap<>();
		sorted.stream().filter(hit -> hit.getContent().getVertical() != null)
				.collect(Collectors.groupingBy(hit -> hit.getContent().getVertical()))
				.forEach((vertical, hits) -> {
					if (ReservedPlaces.isActive(verticalsConfigService.getConfigById(vertical))) {
						ordered.put(vertical, hits.stream()
								.sorted(Comparator.comparing(SearchHit::getContent, ReservedPlaces.FIRST)).iterator());
					}
				});
		return ordered.isEmpty() ? sorted : sorted.stream().map(hit -> {
			Iterator<SearchHit<Product>> hits = ordered.get(hit.getContent().getVertical());
			return hits == null ? hit : hits.next();
		}).toList();
	}

	/**
	 * Build a comparator for global search hits based on user-defined sort rules.
	 *
	 * @param sort optional sort definition
	 * @return comparator used to order global search hits
	 */
	private Comparator<SearchHit<Product>> buildGlobalSortComparator(Sort sort, Market market,
			boolean joinedOffers) {
		if (sort == null || sort.isUnsorted()) {
			return Comparator.comparingDouble(SearchHit<Product>::getScore).reversed();
		}

		Comparator<SearchHit<Product>> comparator = null;
		for (Sort.Order order : sort) {
			Comparator<Comparable<Object>> valueComparator = order.isDescending()
					? Comparator.nullsLast(Comparator.reverseOrder())
					: Comparator.nullsLast(Comparator.naturalOrder());
			Comparator<SearchHit<Product>> fieldComparator = Comparator.comparing(
					hit -> (Comparable<Object>) resolveSortValue(hit != null ? hit.getContent() : null,
							order.getProperty(), market, joinedOffers),
					valueComparator);
			comparator = comparator == null ? fieldComparator : comparator.thenComparing(fieldComparator);
		}
		return comparator == null
				? Comparator.comparingDouble(SearchHit<Product>::getScore).reversed()
				: comparator.thenComparing(Comparator.comparingDouble(SearchHit<Product>::getScore).reversed())
						.thenComparing(hit -> hit != null && hit.getContent() != null ? hit.getContent().getId() : null,
								Comparator.nullsLast(Comparator.naturalOrder()));
	}

	/**
	 * Resolve the sort value for a given product and field mapping.
	 *
	 * @param product product used for sorting
	 * @param field   elastic field mapping requested by the client
	 * @param market  market of the edition
	 * @return comparable sort value or {@code null} when unavailable
	 */
	private Comparable<?> resolveSortValue(Product product, String field, Market market, boolean joinedOffers) {
		if (product == null || !StringUtils.hasText(field)) {
			return null;
		}
		return switch (field) {
		case SORT_FIELD_PRICE -> {
			AggregatedPrices fresh = freshPrices(product, market, joinedOffers);
			yield fresh != null && fresh.getMinPrice() != null ? fresh.getMinPrice().getPrice() : null;
		}
		case MarketPriceFields.OFFERS_COUNT -> {
			AggregatedPrices fresh = freshPrices(product, market, joinedOffers);
			yield fresh == null ? 0 : fresh.getOffers().size();
		}
		case SORT_FIELD_BRAND -> normalizeSortText(resolveReferentielValue(product, ReferentielKey.BRAND));
		case SORT_FIELD_ECOSCORE -> {
			// Only a score of the vertical's current methodology counts, as on the page (GOU-4588)
			Score score = ProductIndexability.shownImpactScore(product,
					product.getVertical() == null ? null : verticalsConfigService.getConfigById(product.getVertical()));
			yield score != null ? score.getValue() : null;
		}
		default -> null;
		};
	}

	private String resolveReferentielValue(Product product, ReferentielKey key) {
		if (product == null || product.getAttributes() == null
				|| product.getAttributes().getReferentielAttributes() == null) {
			return null;
		}
		return product.getAttributes().getReferentielAttributes().get(key);
	}

	private String normalizeSortText(String value) {
		if (!StringUtils.hasText(value)) {
			return null;
		}
		return value.trim().toLowerCase(Locale.ROOT);
	}

	private AggregationResponseDto extractTermsAggregation(ElasticsearchAggregations aggregations,
			AggregationDescriptor descriptor) {
		var aggregation = aggregations.get(descriptor.histogramName);
		if (aggregation == null) {
			return new AggregationResponseDto(descriptor.request.name(), descriptor.request.field(), descriptor.type,
					List.of(), null, null);
		}

		var aggregate = aggregation.aggregation().getAggregate();
		List<AggregationBucketDto> buckets = new ArrayList<>();
		boolean booleanField = isBooleanAggregationField(descriptor.request.field());
		if (aggregate.isSterms()) {
			StringTermsAggregate terms = aggregate.sterms();
			for (StringTermsBucket bucket : terms.buckets().array()) {
				String key = normalizeTermsKey(bucket.key().stringValue(), booleanField);
				buckets.add(
						new AggregationBucketDto(key, null, bucket.docCount(), Objects.equals(key, MISSING_BUCKET)));
			}
		} else if (aggregate.isLterms()) {
			LongTermsAggregate terms = aggregate.lterms();
			for (LongTermsBucket bucket : terms.buckets().array()) {
				String key = normalizeTermsKey(bucket.key(), booleanField);
				buckets.add(
						new AggregationBucketDto(key, null, bucket.docCount(), Objects.equals(key, MISSING_BUCKET)));
			}
		}
		if (descriptor.missingName != null) {
			var missingAggregation = aggregations.get(descriptor.missingName);
			if (missingAggregation != null && missingAggregation.aggregation().getAggregate().isMissing()) {
				MissingAggregate missing = missingAggregation.aggregation().getAggregate().missing();
				if (missing.docCount() > 0) {
					buckets.add(new AggregationBucketDto(MISSING_BUCKET, null, missing.docCount(), true));
				}
			}
		}
		if (descriptor.secondHandName != null) {
			mergeSecondHand(buckets, aggregations.get(descriptor.secondHandName));
		}
		buckets.sort((a, b) -> Long.compare(b.count(), a.count()));
		return new AggregationResponseDto(descriptor.request.name(), descriptor.request.field(), descriptor.type,
				buckets, null, null);
	}

	/**
	 * Gives the occasion and refurbished offers one {@code OCCASION} bucket, the single second-hand condition that the
	 * site offers as a filter. Its count is the one of the products: the sum of the two buckets counts twice a product
	 * that has both conditions (GOU-5975).
	 */
	private static void mergeSecondHand(List<AggregationBucketDto> buckets, ElasticsearchAggregation secondHand) {
		if (secondHand == null || !buckets.removeIf(bucket -> SECOND_HAND.contains(bucket.key()))) {
			return;
		}
		buckets.add(new AggregationBucketDto(ProductCondition.OCCASION.name(), null,
				secondHand.aggregation().getAggregate().filter().docCount(), false));
	}

	private String normalizeTermsKey(String key, boolean booleanField) {
		if (!booleanField || !StringUtils.hasText(key)) {
			return key;
		}
		if ("1".equals(key) || Boolean.TRUE.toString().equalsIgnoreCase(key)) {
			return Boolean.TRUE.toString();
		}
		if ("0".equals(key) || Boolean.FALSE.toString().equalsIgnoreCase(key)) {
			return Boolean.FALSE.toString();
		}
		return key;
	}

	private String normalizeTermsKey(long key, boolean booleanField) {
		if (!booleanField) {
			return Long.toString(key);
		}
		if (key == 1L) {
			return Boolean.TRUE.toString();
		}
		if (key == 0L) {
			return Boolean.FALSE.toString();
		}
		return Long.toString(key);
	}

	private AggregationResponseDto extractRangeAggregation(ElasticsearchAggregations aggregations,
			AggregationDescriptor descriptor) {
		var histogramAgg = aggregations.get(descriptor.histogramName);
		var missingAgg = aggregations.get(descriptor.missingName);
		var statsAgg = descriptor.statsName == null ? null : aggregations.get(descriptor.statsName);

		List<AggregationBucketDto> buckets = new ArrayList<>();
		Double min = null;
		Double max = null;
		// ImpactScore fields: histogram and stats are inside a filter aggregation (current methodology only)
		boolean filtered = histogramAgg != null && histogramAgg.aggregation().getAggregate().isFilter();
		var histogramAggregate = histogramAgg == null ? null : histogramAgg.aggregation().getAggregate();
		if (filtered) {
			var inner = histogramAggregate.filter().aggregations();
			histogramAggregate = inner.get(CURRENT_HISTOGRAM);
			var innerStats = inner.get(CURRENT_STATS);
			if (innerStats != null && innerStats.isStats()) {
				min = innerStats.stats().min();
				max = innerStats.stats().max();
			}
		} else if (statsAgg != null && statsAgg.aggregation().getAggregate().isStats()) {
			StatsAggregate stats = statsAgg.aggregation().getAggregate().stats();
			min = stats.min();
			max = stats.max();
		}

		if (histogramAggregate != null && histogramAggregate.isHistogram()) {
			HistogramAggregate histogram = histogramAggregate.histogram();
			for (HistogramBucket bucket : histogram.buckets().array()) {
				double from = bucket.key();
				double to = from + descriptor.interval;
				buckets.add(new AggregationBucketDto(Double.toString(from), to, bucket.docCount(), false));
			}
		}

		if (missingAgg != null && missingAgg.aggregation().getAggregate().isMissing()) {
			MissingAggregate missing = missingAgg.aggregation().getAggregate().missing();
			if (missing.docCount() > 0) {
				buckets.add(new AggregationBucketDto(MISSING_BUCKET, null, missing.docCount(), true));
			}
		} else if (filtered && missingAgg != null && missingAgg.aggregation().getAggregate().isFilter()) {
			long notRated = missingAgg.aggregation().getAggregate().filter().docCount();
			if (notRated > 0) {
				buckets.add(new AggregationBucketDto(MISSING_BUCKET, null, notRated, true));
			}
		}

		if (min == null && descriptor.request.min() != null) {
			min = descriptor.request.min();
		}
		if (max == null && descriptor.request.max() != null) {
			max = descriptor.request.max();
		}
		if ((min == null || max == null) && !buckets.isEmpty()) {
			if (min == null) {
				min = firstNumericRangeBucketKey(buckets);
			}
			if (max == null) {
				max = lastNumericRangeBucketTo(buckets);
			}
		}

		return new AggregationResponseDto(descriptor.request.name(), descriptor.request.field(), descriptor.type,
				buckets, min, max);
	}

	/**
	 * Returns the first numeric lower bound from range buckets, ignoring the missing
	 * bucket because its {@code ES-UNKNOWN} key is not numeric.
	 *
	 * @param buckets range aggregation buckets
	 * @return first numeric lower bound, or {@code null} when none exists
	 */
	static Double firstNumericRangeBucketKey(List<AggregationBucketDto> buckets) {
		if (buckets == null) {
			return null;
		}
		for (AggregationBucketDto bucket : buckets) {
			if (bucket == null || bucket.missing() || bucket.key() == null) {
				continue;
			}
			try {
				return Double.parseDouble(bucket.key());
			} catch (NumberFormatException ignored) {
				LOGGER.debug("Ignoring non-numeric range aggregation bucket key '{}'", bucket.key());
			}
		}
		return null;
	}

	/**
	 * Returns the last numeric upper bound from range buckets, ignoring missing
	 * buckets that do not represent a numeric interval.
	 *
	 * @param buckets range aggregation buckets
	 * @return last numeric upper bound, or {@code null} when none exists
	 */
	static Double lastNumericRangeBucketTo(List<AggregationBucketDto> buckets) {
		if (buckets == null) {
			return null;
		}
		for (int i = buckets.size() - 1; i >= 0; i--) {
			AggregationBucketDto bucket = buckets.get(i);
			if (bucket != null && !bucket.missing() && bucket.to() != null) {
				return bucket.to();
			}
		}
		return null;
	}

	private List<Agg> extractExcludedAggregations(AggregationRequestDto aggregationQuery) {
		if (aggregationQuery == null || aggregationQuery.aggs() == null) {
			return List.of();
		}
		return aggregationQuery.aggs().stream().filter(Objects::nonNull).filter(agg -> StringUtils.hasText(agg.field()))
				.filter(agg -> EXCLUDED_CAUSES_FIELD.equals(agg.field().trim())).toList();
	}

	/**
	 * Aggregations of the exclusion causes over the products of the search, excluded ones included. Aggregations
	 * only: the request asks for no hit ({@code size: 0}), since an unpaged request returned every product of the
	 * vertical and exceeded the client buffer (GOU-4751).
	 */
	private List<AggregationResponseDto> computeExcludedAggregations(Query query, List<Agg> aggregations,
			String index, OffersView joined) {
		if (query == null || aggregations == null || aggregations.isEmpty()) {
			return List.of();
		}

		var builder = new NativeQueryBuilder().withQuery(query).withMaxResults(0);
		if (joined != null) {
			// The filters of the lines read computed fields, as in the search itself
			builder.withRuntimeFields(joined.runtimeFields(List.of()));
		}

		List<AggregationDescriptor> descriptors = new ArrayList<>();
		for (Agg agg : aggregations) {
			descriptors.add(configureTermsAggregation(builder, agg, false));
		}

		SearchHits<Product> hits;
		try {
			hits = searchIn(builder.build(), index);
		} catch (Exception e) {
			if (isResponseTooLarge(e)) {
				LOGGER.warn("Elasticsearch excluded aggregations response exceeds the client buffer: aggregations={}",
						descriptors.stream().map(d -> d.request.name() + ":" + d.request.field()).toList());
				throw new SearchResponseTooLargeException("Search response too large, narrow the request", e);
			}
			elasticLog(e);
			throw e;
		}
		return extractAggregationResults(hits, descriptors);
	}

	private List<AggregationResponseDto> mergeAggregationOverrides(List<AggregationResponseDto> original,
			List<AggregationResponseDto> overrides) {
		if (overrides == null || overrides.isEmpty()) {
			return original;
		}
		Map<String, AggregationResponseDto> overrideByName = overrides.stream().collect(Collectors
				.toMap(AggregationResponseDto::name, Function.identity(), (left, right) -> right, LinkedHashMap::new));

		List<AggregationResponseDto> merged = new ArrayList<>(original.size() + overrides.size());
		for (AggregationResponseDto response : original) {
			merged.add(overrideByName.getOrDefault(response.name(), response));
		}

		for (AggregationResponseDto response : overrides) {
			boolean alreadyPresent = original.stream().anyMatch(existing -> existing.name().equals(response.name()));
			if (!alreadyPresent) {
				merged.add(response);
			}
		}
		return List.copyOf(merged);
	}

	/**
	 * Whether the global search may retry a query with typo tolerance: words only, without digit, since a model
	 * reference or a GTIN with one character changed names another product.
	 *
	 * @param sanitizedQuery sanitized query
	 * @return true when the query holds a letter and no digit
	 */
	static boolean isTypoTolerant(String sanitizedQuery) {
		return StringUtils.hasText(sanitizedQuery) && sanitizedQuery.chars().anyMatch(Character::isLetter)
				&& sanitizedQuery.chars().noneMatch(Character::isDigit);
	}

	private String sanitize(String value) {
		if (!StringUtils.hasText(value)) {
			return null;
		}
		String sanitized = value.replaceAll("[^\\p{IsAlphabetic}\\p{IsDigit}\\s]", " ");
		sanitized = sanitized.replaceAll("\\s+", " ").trim();
		return sanitized;
	}

	/**
	 * Look for a vertical strictly matching the query to provide a navigational
	 * shortcut.
	 *
	 * @param query          user query
	 * @param edition localisation hint
	 * @return a category suggestion if a strict match is found
	 */
	private CategorySuggestion findExactVerticalMatch(String query, Edition edition) {
		if (!StringUtils.hasText(query)) {
			return null;
		}

		List<String> tokens = normalizedTokens(normalizeForComparison(query));
		if (tokens.isEmpty()) {
			return null;
		}

		// 1. Try to find a match in the suggestions
		List<CategorySuggestion> matches = findCategoryMatches(tokens, edition);

		if (matches.isEmpty()) {
			return null;
		}

		// 2. We want a "certain" match.
		// For now, we consider a certain match if we have exactly one proposal
		// and if the match quality is high (checked via token inclusion in
		// findCategoryMatches)
		if (matches.size() == 1) {
			return matches.get(0);
		}

		return null;
	}

	/**
	 * Global search result including grouped hits and missing-vertical results.
	 *
	 * @param verticalGroups             vertical-grouped hits
	 * @param missingVerticalResults     paginated hits without a vertical
	 * @param missingVerticalTotalElements total count of missing-vertical hits
	 * @param missingVerticalTotalPages    total pages for missing-vertical results
	 * @param missingVerticalPageNumber    current page number (zero-based)
	 * @param missingVerticalPageSize      page size used
	 * @param verticalCta                category suggestion if found
	 * @param accessoryResults           accessories without a vertical set apart from the long tail, empty when
	 *                                   the query asks for an accessory
	 */
	public record GlobalSearchResult(List<GlobalSearchVerticalGroup> verticalGroups,
			List<GlobalSearchHit> missingVerticalResults,
			long missingVerticalTotalElements,
			int missingVerticalTotalPages,
			int missingVerticalPageNumber,
			int missingVerticalPageSize,
			CategorySuggestion verticalCta,
			List<GlobalSearchHit> accessoryResults) {

		public GlobalSearchResult {
			verticalGroups = List.copyOf(verticalGroups);
			missingVerticalResults = List.copyOf(missingVerticalResults);
			accessoryResults = accessoryResults == null ? List.of() : List.copyOf(accessoryResults);
		}

		/**
		 * Result without accessories set apart.
		 */
		public GlobalSearchResult(List<GlobalSearchVerticalGroup> verticalGroups,
				List<GlobalSearchHit> missingVerticalResults, long missingVerticalTotalElements,
				int missingVerticalTotalPages, int missingVerticalPageNumber, int missingVerticalPageSize,
				CategorySuggestion verticalCta) {
			this(verticalGroups, missingVerticalResults, missingVerticalTotalElements, missingVerticalTotalPages,
					missingVerticalPageNumber, missingVerticalPageSize, verticalCta, List.of());
		}
	}

	/**
	 * Group of hits belonging to the same vertical.
	 */
	public record GlobalSearchVerticalGroup(String verticalId, List<GlobalSearchHit> results) {

		public GlobalSearchVerticalGroup {
			results = List.copyOf(results);
		}
	}

	/**
	 * Lightweight representation of a product hit used by the controller layer.
	 */
	public record GlobalSearchHit(String verticalId, ProductDto product, double score) {
	}

	/**
	 * Result returned by the suggest feature combining category and product
	 * matches.
	 */
	public record SuggestResult(List<CategorySuggestion> categoryMatches, List<ProductSuggestHit> productMatches) {

		public SuggestResult {
			categoryMatches = List.copyOf(categoryMatches);
			productMatches = List.copyOf(productMatches);
		}
	}

	/**
	 * Category suggestion projected from the in-memory vertical index.
	 */
	public record CategorySuggestion(String verticalId, String imageSmall, String verticalHomeTitle,
			String verticalHomeUrl) {
	}

	/**
	 * Product suggestion built from a lightweight Elasticsearch hit.
	 */
	public record ProductSuggestHit(String model, String brand, String gtin, String coverImagePath, String verticalId,
			Double ecoscoreValue, Double bestPrice, Currency bestPriceCurrency, Double score, String displayName) {
	}

	private record VerticalSuggestionEntry(String verticalId, String languageKey, String imageSmall, String title,
			String url, String normalizedTitle, String normalizedProductType, String normalizedId,
			String normalizedUrl) {

		boolean belongsTo(Edition edition) {
			return edition.keys().contains(languageKey);
		}

		boolean matches(List<String> tokens) {
			if (tokens == null || tokens.isEmpty()) {
				return false;
			}
			return tokens.stream().anyMatch(token -> normalizedTitle.contains(token) || normalizedId.contains(token)
					|| normalizedUrl.contains(token));
		}
	}

	/**
	 * Wrapper holding the {@link SearchHits} and the aggregation response DTOs.
	 *
	 * @param view view of the list, {@code null} for one page per GTIN: its products must be mapped with it
	 */
	public record SearchResult(SearchHits<Product> hits, List<AggregationResponseDto> aggregations, OffersView view) {
	}

    public record SearchCapabilities(Set<String> allowedFilters, Set<String> allowedSorts,
            Set<String> allowedAggregations) {
    }

	private record AggregationDescriptor(Agg request, AggType type, double interval, String histogramName,
			String missingName, String statsName, String secondHandName) {

		private static AggregationDescriptor forTerms(Agg request, String missingName, String secondHandName) {
			return new AggregationDescriptor(request, request.type(), 0d, request.name(), missingName, null,
					secondHandName);
		}

		private static AggregationDescriptor forRange(Agg request, double interval, String histogramName,
				String missingName, String statsName) {
			return new AggregationDescriptor(request, request.type(), interval, histogramName, missingName, statsName,
					null);
		}
	}

	private void elasticLog(Exception e) {
		if (e instanceof UncategorizedElasticsearchException uee) {
			LOGGER.error("Elasticsearch Uncategorized Error. Body: {}", uee.getResponseBody());
			Throwable cause = e.getCause();
			if (cause instanceof ElasticsearchException ee) {
				LOGGER.error("Elasticsearch error: " + ee.response());
			} else {
				LOGGER.error("Error : ", e);
			}
		} else {
			LOGGER.error("Error executing elasticsearch query", e);
		}
	}
}
