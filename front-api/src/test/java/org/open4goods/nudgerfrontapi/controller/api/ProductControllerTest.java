package org.open4goods.nudgerfrontapi.controller.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.dto.PageDto;
import org.open4goods.nudgerfrontapi.dto.PageMetaDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.Filter;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterOperator;
import org.open4goods.nudgerfrontapi.dto.search.ProductSearchRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.ProductSearchResponseDto;
import org.open4goods.model.localization.Edition;
import org.open4goods.nudgerfrontapi.service.ProductMappingService;
import org.open4goods.nudgerfrontapi.service.SearchService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Unit tests for {@link ProductController}.
 */
@ExtendWith(MockitoExtension.class)
class ProductControllerTest {

    @Mock
    private ProductMappingService productMappingService;

    @Mock
    private VerticalsConfigService verticalsConfigService;

    @Mock
    private SearchService searchService;

    private ProductController controller;

    @BeforeEach
    void setUp() {
        controller = new ProductController(productMappingService, verticalsConfigService, searchService,
                new org.open4goods.nudgerfrontapi.config.properties.ApiProperties(),
                new org.open4goods.nudgerfrontapi.service.ProductCardMappingService(verticalsConfigService),
                new org.open4goods.nudgerfrontapi.service.SameProductViewService(verticalsConfigService,
                        new org.open4goods.nudgerfrontapi.config.properties.SameProductProperties()));
        // Default lenient mock for vertical existence check
        org.mockito.Mockito.lenient().when(verticalsConfigService.getConfigById(any())).thenReturn(new VerticalConfig());
    }

    @Test
    void aggregatedScoreFiltersArePermitted() {
        // Capabilities not needed for this test anymore as validation is gone
        SearchService.SearchCapabilities capabilities = new SearchService.SearchCapabilities(Set.of(), Set.of(), Set.of());
        when(searchService.buildSearchCapabilities(any(), any(), any())).thenReturn(capabilities);

        Filter filter = new Filter("scores.ENERGY_CONSUMPTION.value", FilterOperator.range, null, 0.0, 100.0, null, null);
        ProductSearchRequestDto searchRequest = new ProductSearchRequestDto(null, null,
                new FilterRequestDto(List.of(filter), List.of()), null, null);

        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of());
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        when(searchService.searchProducts(any(Pageable.class), anySet(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenReturn(responseDto);

        ResponseEntity<ProductSearchResponseDto> response = controller.products(PageRequest.of(0, 20), Set.of(),
                "electronics", null, Edition.FR_FR, false, searchRequest);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        ArgumentCaptor<FilterRequestDto> filterCaptor = ArgumentCaptor.forClass(FilterRequestDto.class);
        verify(searchService).searchProducts(any(Pageable.class), anySet(), any(), any(), any(), any(),
                filterCaptor.capture(), anyBoolean());

        assertThat(filterCaptor.getValue().filters()).extracting(Filter::field)
                .contains("scores.ENERGY_CONSUMPTION.value");
    }

    @Test
    void lastPageInsideResultWindowIsServed() {
        SearchService.SearchCapabilities capabilities = new SearchService.SearchCapabilities(Set.of(), Set.of(), Set.of());
        when(searchService.buildSearchCapabilities(any(), any(), any())).thenReturn(capabilities);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(99, 100, 1, 1), List.of());
        when(searchService.searchProducts(any(Pageable.class), anySet(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenReturn(new ProductSearchResponseDto(page, List.of()));

        ResponseEntity<ProductSearchResponseDto> response = controller.products(PageRequest.of(99, 100), Set.of(),
                "electronics", null, Edition.FR_FR, false, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void firstPageOutsideResultWindowIsRejectedWithoutCallingSearch() {
        ResponseEntity<ProductSearchResponseDto> response = controller.products(PageRequest.of(100, 100), Set.of(),
                "electronics", null, Edition.FR_FR, false, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        org.mockito.Mockito.verifyNoInteractions(searchService);
    }

    @Test
    void attributeFiltersNotListedExplicitlyArePermitted() {
        // Capabilities not needed for this test anymore as validation is gone
        SearchService.SearchCapabilities capabilities = new SearchService.SearchCapabilities(Set.of(), Set.of(), Set.of());
        when(searchService.buildSearchCapabilities(any(), any(), any())).thenReturn(capabilities);

        Filter filter = new Filter("attributes.indexed.DATA_QUALITY.value", FilterOperator.term,
                List.of("AA"), null, null, null, null);
        ProductSearchRequestDto searchRequest = new ProductSearchRequestDto(null, null,
                new FilterRequestDto(List.of(filter), List.of()), null, null);

        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of());
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        when(searchService.searchProducts(any(Pageable.class), anySet(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenReturn(responseDto);

        ResponseEntity<ProductSearchResponseDto> response = controller.products(PageRequest.of(0, 20), Set.of(),
                "tv", null, Edition.FR_FR, false, searchRequest);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        ArgumentCaptor<FilterRequestDto> filterCaptor = ArgumentCaptor.forClass(FilterRequestDto.class);
        verify(searchService).searchProducts(any(Pageable.class), anySet(), any(), any(), any(), any(),
                filterCaptor.capture(), anyBoolean());

        assertThat(filterCaptor.getValue().filters()).extracting(Filter::field)
                .contains("attributes.indexed.DATA_QUALITY.value");
    }


    @Test
    void compositeScoreFiltersArePermitted() {
        SearchService.SearchCapabilities capabilities = new SearchService.SearchCapabilities(Set.of(), Set.of(), Set.of());
        when(searchService.buildSearchCapabilities(any(), any(), any())).thenReturn(capabilities);

        Filter filter = new Filter("scores.ECOSCORE.value", FilterOperator.range, null, 0.0, 100.0, null, null);
        ProductSearchRequestDto searchRequest = new ProductSearchRequestDto(null, null,
                new FilterRequestDto(List.of(filter), List.of()), null, null);

        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of());
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        when(searchService.searchProducts(any(Pageable.class), anySet(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenReturn(responseDto);

        ResponseEntity<ProductSearchResponseDto> response = controller.products(PageRequest.of(0, 20), Set.of(),
                "tv", null, Edition.FR_FR, false, searchRequest);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void unknownFilterShouldBeAccepted() {
        SearchService.SearchCapabilities capabilities = new SearchService.SearchCapabilities(Collections.emptySet(), Set.of(), Set.of());
        when(searchService.buildSearchCapabilities(any(), any(), any())).thenReturn(capabilities);

        Filter filter = new Filter("scores.UNKNOWN_FIELD.ranking", FilterOperator.rankingPercentile, null, 0.0, 100.0, null, null);
        ProductSearchRequestDto searchRequest = new ProductSearchRequestDto(null, null,
                new FilterRequestDto(List.of(filter), List.of()), null, null);

        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of());
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        
        when(searchService.searchProducts(
                any(Pageable.class), 
                anySet(), 
                any(),
                any(),
                any(),
                any(),
                any(), anyBoolean()))
                .thenReturn(responseDto);

        ResponseEntity<ProductSearchResponseDto> response = controller.products(
                PageRequest.of(0, 20), 
                Set.of(),
                "tv", 
                null, 
                Edition.FR_FR, false, 
                searchRequest);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void globalSearchCapsTotalPagesToResultWindow() {
        when(searchService.globalSearch(any(), any(), any(), any(), any(), anyBoolean())).thenReturn(
                new SearchService.GlobalSearchResult(List.of(), List.of(), 5_000_000L, 250_000, 0, 20, null));

        ResponseEntity<org.open4goods.nudgerfrontapi.dto.search.GlobalSearchResponseDto> response =
                controller.globalSearch(Edition.FR_FR, false, new org.open4goods.nudgerfrontapi.dto.search.GlobalSearchRequestDto(
                        "tv", null, null, null, 0, 20));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().missingVerticalPage().totalPages()).isEqualTo(500);
    }

    @Test
    void globalSearchReturnsAccessoriesApart() {
        ProductDto accessory = org.mockito.Mockito.mock(ProductDto.class);
        SearchService.GlobalSearchHit accessoryHit = new SearchService.GlobalSearchHit(null, accessory, 3.5);
        when(searchService.globalSearch(any(), any(), any(), any(), any(), anyBoolean())).thenReturn(
                new SearchService.GlobalSearchResult(List.of(), List.of(), 0L, 0, 0, 20, null, List.of(accessoryHit)));

        ResponseEntity<org.open4goods.nudgerfrontapi.dto.search.GlobalSearchResponseDto> response =
                controller.globalSearch(Edition.FR_FR, false, new org.open4goods.nudgerfrontapi.dto.search.GlobalSearchRequestDto(
                        "machine a cafe", null, null, null, 0, 20));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().missingVerticalResults()).isEmpty();
        assertThat(response.getBody().accessoryResults()).singleElement()
                .satisfies(dto -> assertThat(dto.product()).isSameAs(accessory));
    }

    @Test
    void globalSearchWithEmptyAggsShouldBeAllowed() {
        // Setup SearchCapabilities mock for Global Search
        SearchService.SearchCapabilities capabilities = new SearchService.SearchCapabilities(Collections.emptySet(), Set.of(), Set.of());
        // For global search, buildSearchCapabilities might be called with verticalId=null.
        // We can match any args.
        when(searchService.buildSearchCapabilities(any(), any(), any())).thenReturn(capabilities);

        ProductSearchRequestDto searchRequest = new ProductSearchRequestDto(null, null,
                new FilterRequestDto(List.of(), List.of()), null, null);

        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of());
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        
        // Mock service call to succeed
        when(searchService.searchProducts(
                any(Pageable.class), 
                anySet(), 
                any(),    // aggs
                any(),    // edition
                any(),    // verticalId
                any(),    // query
                any(), anyBoolean()))   // filter
                .thenReturn(responseDto);

        ResponseEntity<ProductSearchResponseDto> response = controller.products(
                PageRequest.of(0, 20), 
                Set.of(),
                null, // verticalId = null for global
                null, 
                Edition.FR_FR, false, 
                searchRequest);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    /**
     * Verifies legacy semantic flags remain deserializable without reaching the
     * search service contract.
     */
    @Test
    @SuppressWarnings("removal")
    void legacySemanticFlagsAreAcceptedAndIgnored() {
        SearchService.SearchCapabilities capabilities = new SearchService.SearchCapabilities(Set.of(), Set.of(), Set.of());
        when(searchService.buildSearchCapabilities(any(), any(), any())).thenReturn(capabilities);

        ProductSearchRequestDto request = new ProductSearchRequestDto(null, null, null, true, "SEMANTIC");
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 0, 0), List.of());
        when(searchService.searchProducts(any(Pageable.class), anySet(), any(), any(), any(), any(), any(), anyBoolean()))
                .thenReturn(new ProductSearchResponseDto(page, List.of()));

        ResponseEntity<ProductSearchResponseDto> response = controller.products(PageRequest.of(0, 20), Set.of(),
                null, "television", Edition.FR_FR, false, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(searchService).searchProducts(any(Pageable.class), anySet(), any(), any(), any(),
                org.mockito.ArgumentMatchers.eq("television"), any(), anyBoolean());
    }

    @Test
    void impactScoreCalculationIsSentAsAFileToKeepAnHour() throws Exception {
        // GOU-5825
        org.open4goods.nudgerfrontapi.dto.product.ImpactScoreCalculationDto file =
                new org.open4goods.nudgerfrontapi.dto.product.ImpactScoreCalculationDto(8806095491998L, "tv", 12.5, 3,
                        "0123abcd", "3f9a1c2e", "2026-12-27", "P25", 1L, "formula", 1.0, 12.5, 12.5, List.of());
        when(productMappingService.getImpactScoreCalculation(8806095491998L, Edition.FR_BE)).thenReturn(file);

        ResponseEntity<org.open4goods.nudgerfrontapi.dto.product.ImpactScoreCalculationDto> response = controller
                .impactScoreCalculation(8806095491998L, Edition.FR_BE);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(file);
        assertThat(response.getHeaders().getFirst("Content-Disposition"))
                .isEqualTo("attachment; filename=\"impact-score-8806095491998.json\"");
        assertThat(response.getHeaders().getCacheControl()).contains("max-age=3600", "public");
    }

    @Test
    void impactScoreCalculationOfAScoreWithoutDetailIsNotFound() throws Exception {
        when(productMappingService.getImpactScoreCalculation(1L, Edition.FR_FR))
                .thenThrow(new org.open4goods.model.exceptions.ResourceNotFoundException("no calculation"));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> controller.impactScoreCalculation(1L, Edition.FR_FR))
                .as("GlobalExceptionHandler answers 404").isInstanceOf(
                        org.open4goods.model.exceptions.ResourceNotFoundException.class);
    }
}
