package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.dto.product.FieldMetadataDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto.ProductDtoFilterFields;
import org.open4goods.nudgerfrontapi.dto.product.ProductFieldOptionsResponse;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Guards {@link SearchService#MAX_AGGREGATIONS} against the real vertical YAML files (GOU-3113):
 * a category page requests one aggregation per filter of its vertical, and the bound must never
 * cut them silently.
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

    @BeforeAll
    static void loadVerticals() {
        verticalsConfigService = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        searchService = new SearchService(mock(ProductRepository.class), verticalsConfigService,
                mock(ProductMappingService.class), mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties());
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
