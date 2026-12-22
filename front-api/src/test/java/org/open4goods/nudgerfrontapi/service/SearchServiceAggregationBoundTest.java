package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.controller.api.ProductController;
import org.open4goods.nudgerfrontapi.dto.product.FieldMetadataDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto.ProductDtoFilterFields;
import org.open4goods.nudgerfrontapi.dto.product.ProductFieldOptionsResponse;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.elasticsearch.core.ResourceUtil;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.util.PatternMatchUtils;

/**
 * Guards {@link SearchService#MAX_AGGREGATIONS} against the real vertical YAML files (GOU-3113):
 * a category page requests one aggregation per filter of its vertical, and the bound must never
 * cut them silently. Guards the sort fields of the same verticals too (GOU-4871).
 */
class SearchServiceAggregationBoundTest {

    /**
     * Same extras as {@code buildAggregationRequest} in {@code CategoryPage.vue}: condition and
     * brand are always aggregated, admins also aggregate the exclusion causes.
     */
    private static final List<String> CATEGORY_PAGE_EXTRA_FIELDS = List.of("price.conditions",
            "attributes.referentielAttributes.BRAND", "excludedCauses");
    /** Fields the category page never aggregates ({@code NON_AGGREGATABLE_FIELDS}). */
    private static final Set<String> NON_AGGREGATABLE_FIELDS = Set.of("attributes.referentielAttributes.MODEL");

    private static VerticalsConfigService verticalsConfigService;
    private static SearchService searchService;
    private static Map<String, Object> productMapping;

    @BeforeAll
    static void loadVerticals() {
        verticalsConfigService = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        searchService = new SearchService(mock(ProductRepository.class), verticalsConfigService,
                mock(ProductMappingService.class), mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties());
        productMapping = Document.parse(ResourceUtil.readFileFromClasspath("/product-mappings.json"));
    }

    @Test
    void everyVerticalCategoryPageFitsInTheAggregationBound() {
        List<VerticalConfig> verticals = verticalsConfigService.getConfigsWithoutDefault(false);
        assertThat(verticals).isNotEmpty();

        for (VerticalConfig vertical : verticals) {
            int requested = categoryPageAggregations(vertical).size();
            assertThat(requested)
                    .as("aggregations requested by the category page of '%s'", vertical.getId())
                    .isLessThanOrEqualTo(SearchService.MAX_AGGREGATIONS);
        }
    }

    @Test
    void fridgeCategoryPageAggregatesTheTechnicalFacetsBeyondTheFormerBound() {
        Set<String> aggregations = categoryPageAggregations(verticalsConfigService.getConfigById("refrigerator"));

        assertThat(aggregations.size()).isGreaterThan(20);
        assertThat(aggregations).contains("attributes.indexed.LOW_NOISE.value",
                "attributes.indexed.CLIMATE_CLASS.value");
    }

    /**
     * GOU-4871: Elasticsearch rejects the whole search (500) when it sorts on an object or on a field without
     * {@code doc_values}. Every field {@code /products/fields/sortable/{verticalId}} announces, and every field the
     * sort validation accepts, must be sortable in the product mapping.
     */
    @Test
    void everySortFieldOfEveryVerticalIsSortableInTheProductMapping() {
        ProductController controller = new ProductController(mock(ProductMappingService.class), verticalsConfigService,
                searchService, new ApiProperties(), new ProductCardMappingService(verticalsConfigService));

        Set<String> unsortable = new TreeSet<>();
        for (VerticalConfig vertical : verticalsConfigService.getConfigsWithoutDefault(false)) {
            ProductFieldOptionsResponse announced = controller
                    .sortableFieldsForVertical(vertical.getId(), DomainLanguage.fr).getBody();
            Set<String> fields = new TreeSet<>(searchService
                    .buildSearchCapabilities(vertical.getId(), DomainLanguage.fr, List.of()).allowedSorts());
            Stream.of(announced.global(), announced.impact(), announced.technical()).flatMap(List::stream)
                    .map(FieldMetadataDto::mapping).forEach(fields::add);
            assertThat(fields).as("sort fields of '%s'", vertical.getId())
                    .contains("price.minPrice.price", "scores.ECOSCORE.value");
            fields.stream().filter(field -> !isSortable(field)).map(field -> vertical.getId() + ": " + field)
                    .forEach(unsortable::add);
        }

        assertThat(unsortable).isEmpty();
    }

    /** Whether {@code product-mappings.json} maps the path to a leaf field with {@code doc_values}. */
    private static boolean isSortable(String path) {
        if (path.matches("scores\\.[^.]+\\.value")) {
            // No template: "scores" is dynamic, Elasticsearch maps this number itself, with doc_values
            return "true".equals(asMap(asMap(productMapping.get("properties")).get("scores")).get("dynamic"));
        }
        Map<String, Object> field = productMapping;
        String parent = "";
        for (String segment : path.split("\\.")) {
            String current = parent + segment;
            Map<String, Object> explicit = asMap(asMap(field.get("properties")).get(segment));
            // Properties win over templates; a dynamic object no template matches is a plain object
            field = explicit.isEmpty() ? dynamicMapping(current) : explicit;
            if (Boolean.FALSE.equals(field.get("enabled"))) {
                return false;
            }
            parent = current + ".";
        }
        Object type = field.get("type");
        return type != null && !Set.of("object", "nested", "text", "dense_vector").contains(type)
                && !Boolean.FALSE.equals(field.get("doc_values"));
    }

    /** Mapping of the first dynamic template matching the path, empty when none does. */
    private static Map<String, Object> dynamicMapping(String path) {
        return ((List<?>) productMapping.get("dynamic_templates")).stream()
                .flatMap(template -> asMap(template).values().stream())
                .map(SearchServiceAggregationBoundTest::asMap)
                .filter(template -> PatternMatchUtils.simpleMatch((String) template.get("path_match"), path)
                        && !PatternMatchUtils.simpleMatch((String) template.get("path_unmatch"), path))
                .map(template -> asMap(template.get("mapping")))
                .findFirst().orElse(Map.of());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    /** Distinct aggregated mappings, as computed by {@code buildAggregationRequest} in {@code CategoryPage.vue}. */
    private static Set<String> categoryPageAggregations(VerticalConfig vertical) {
        // Same global fields as ProductController#filterableFieldsForVertical
        List<FieldMetadataDto> global = Arrays.stream(ProductDtoFilterFields.values())
                .map(field -> new FieldMetadataDto(field.getText(), null, null, null, null))
                .toList();
        ProductFieldOptionsResponse options = searchService.resolveVerticalFields(vertical, DomainLanguage.fr, global);

        Set<String> mappings = new LinkedHashSet<>();
        Stream.of(options.global(), options.impact(), options.technical())
                .flatMap(List::stream)
                .map(FieldMetadataDto::mapping)
                .filter(mapping -> mapping != null && !NON_AGGREGATABLE_FIELDS.contains(mapping))
                .forEach(mappings::add);
        mappings.addAll(CATEGORY_PAGE_EXTRA_FIELDS);
        return mappings;
    }
}
