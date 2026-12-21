package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.dto.product.FieldMetadataDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductFieldOptionsResponse;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.ImpactScoreMethodology;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-4705: the score fields of the sort and filter menus ({@code /products/fields/sortable/{verticalId}}) carry a
 * label, never their raw key. Reads the real verticals with every brand criterion active, as in beta for
 * {@code BRAND_RELIABILITY}, which no matrix lists.
 */
class SearchServiceFieldTitlesTest {

    private static final String SCORE_PREFIX = "scores.";

    @Test
    void noScoreFieldFallsBackOnItsKey() {
        VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver(), "",
                ImpactScoreMethodology.parseBrandCriteriaVerticals(
                        "air-conditioner,dishwasher,freezer,oven,refrigerator,smartphones,tv,washing-machine,wine-cooler"));
        SearchService searchService = new SearchService(mock(ProductRepository.class), verticals,
                mock(ProductMappingService.class), mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties());

        List<String> rawTitles = new ArrayList<>();
        List<String> checked = new ArrayList<>();
        for (VerticalConfig vertical : verticals.getConfigsWithoutDefault()) {
            for (DomainLanguage language : DomainLanguage.values()) {
                ProductFieldOptionsResponse fields = searchService.resolveVerticalFields(vertical, language, List.of());
                Stream.of(fields.global(), fields.impact(), fields.technical()).flatMap(List::stream)
                        .filter(field -> field.mapping().startsWith(SCORE_PREFIX))
                        .forEach(field -> {
                            String key = scoreKey(field);
                            checked.add(vertical.getId() + " " + key);
                            if (field.title() == null || field.title().isBlank() || field.title().equals(key)) {
                                rawTitles.add(vertical.getId() + " (" + language + "): " + field.mapping() + " -> "
                                        + field.title());
                            }
                        });
            }
        }

        assertThat(checked).contains("smartphones BRAND_RELIABILITY", "tv BRAND_RELIABILITY");
        assertThat(rawTitles).as("score fields titled with their key").isEmpty();
    }

    @Test
    void brandReliabilityIsLabelledInBothLanguages() {
        VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver(), "",
                ImpactScoreMethodology.parseBrandCriteriaVerticals("smartphones"));
        SearchService searchService = new SearchService(mock(ProductRepository.class), verticals,
                mock(ProductMappingService.class), mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties());
        VerticalConfig smartphones = verticals.getConfigById("smartphones");

        assertThat(title(searchService.resolveVerticalFields(smartphones, DomainLanguage.fr, List.of())))
                .isEqualTo("Fiabilité de la marque");
        assertThat(title(searchService.resolveVerticalFields(smartphones, DomainLanguage.en, List.of())))
                .isEqualTo("Brand reliability");
    }

    private static String title(ProductFieldOptionsResponse fields) {
        return fields.impact().stream()
                .filter(field -> field.mapping().equals("scores.BRAND_RELIABILITY.value"))
                .map(FieldMetadataDto::title)
                .findFirst()
                .orElseThrow();
    }

    private static String scoreKey(FieldMetadataDto field) {
        String rest = field.mapping().substring(SCORE_PREFIX.length());
        int dot = rest.indexOf('.');
        return dot < 0 ? rest : rest.substring(0, dot);
    }
}
