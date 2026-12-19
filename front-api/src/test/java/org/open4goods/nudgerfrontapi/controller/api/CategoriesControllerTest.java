package org.open4goods.nudgerfrontapi.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.ProductCategory;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.dto.category.CategoryNavigationDto;
import org.open4goods.nudgerfrontapi.dto.category.VerticalConfigDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.service.CategoryMappingService;
import org.open4goods.nudgerfrontapi.service.SearchService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.http.ResponseEntity;

/** GOU-2621: {@code onlyEnabled} must exclude disabled verticals. */
class CategoriesControllerTest {

    @Test
    void categories_shouldHonourOnlyEnabled() {
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        CategoryMappingService mapping = mock(CategoryMappingService.class);
        VerticalConfig enabled = new VerticalConfig();
        enabled.setId("tv");
        enabled.setEnabled(true);
        VerticalConfig disabled = new VerticalConfig();
        disabled.setId("frz");
        when(verticals.getConfigsWithoutDefault(true)).thenReturn(List.of(enabled));
        when(verticals.getConfigsWithoutDefault(false)).thenReturn(List.of(enabled, disabled));
        when(mapping.toVerticalConfigDto(any(), eq(DomainLanguage.fr))).thenReturn(mock(VerticalConfigDto.class));

        CategoriesController controller = new CategoriesController(verticals, mapping, null, null, null, null);

        ResponseEntity<List<VerticalConfigDto>> onlyEnabled = controller.categories(DomainLanguage.fr, true);
        ResponseEntity<List<VerticalConfigDto>> all = controller.categories(DomainLanguage.fr, false);

        assertThat(onlyEnabled.getBody()).hasSize(1);
        assertThat(all.getBody()).hasSize(2);
    }

    /**
     * GOU-4578: everything that is not new is second-hand, so the top second-hand products of a category are searched
     * on {@code OCCASION} or {@code REFURBISHED}; the top new products stay on {@code NEW} alone.
     */
    @Test
    @SuppressWarnings("unchecked")
    void navigation_topOccasionProductsAlsoMatchRefurbishedOffers() {
        GoogleTaxonomyService taxonomy = mock(GoogleTaxonomyService.class);
        SearchService search = mock(SearchService.class);
        CategoryMappingService mapping = mock(CategoryMappingService.class);
        VerticalConfig tv = new VerticalConfig();
        tv.setId("tv");
        ProductCategory category = new ProductCategory(404, "Téléviseurs", "fr");
        category.setVertical(tv);
        when(taxonomy.byId(404)).thenReturn(category);
        SearchHits<Product> noHit = mock(SearchHits.class);
        when(noHit.getSearchHits()).thenReturn(List.of());
        when(search.search(any(), isNull(), isNull(), isNull(), any()))
                .thenReturn(new SearchService.SearchResult(noHit, List.of()));
        when(mapping.toCategoryNavigationDto(eq(category), eq(DomainLanguage.fr), anyBoolean(), any(), any()))
                .thenReturn(mock(CategoryNavigationDto.class));
        CategoriesController controller = new CategoriesController(null, mapping, taxonomy, search, null, null);

        assertThat(controller.navigation(DomainLanguage.fr, 404, null).getStatusCode().is2xxSuccessful()).isTrue();

        ArgumentCaptor<FilterRequestDto> filters = ArgumentCaptor.forClass(FilterRequestDto.class);
        verify(search, times(2)).search(any(), isNull(), isNull(), isNull(), filters.capture());
        assertThat(filters.getAllValues())
                .extracting(CategoriesControllerTest::conditionTerms)
                .containsExactly(List.of("NEW"), List.of("OCCASION", "REFURBISHED"));
    }

    private static List<String> conditionTerms(FilterRequestDto request) {
        return request.filters().stream()
                .filter(f -> FilterRequestDto.FilterField.condition.fieldPath().equals(f.field()))
                .findFirst()
                .map(FilterRequestDto.Filter::terms)
                .orElseThrow();
    }
}
