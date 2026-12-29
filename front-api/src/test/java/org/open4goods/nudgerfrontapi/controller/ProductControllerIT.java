package org.open4goods.nudgerfrontapi.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.kohsuke.github.GHRepository;
import org.open4goods.icecat.repository.IcecatCategoryRepository;
import org.open4goods.icecat.repository.IcecatFeatureGroupRepository;
import org.open4goods.icecat.repository.IcecatFeatureRepository;
import org.open4goods.icecat.repository.IcecatSupplierRepository;
import org.open4goods.model.RolesConstants;
import org.open4goods.nudgerfrontapi.controller.api.ProductController;
import org.open4goods.nudgerfrontapi.dto.PageDto;
import org.open4goods.nudgerfrontapi.dto.PageMetaDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.Filter;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterOperator;
import org.open4goods.nudgerfrontapi.dto.search.ProductSearchResponseDto;
import org.open4goods.model.localization.Edition;
import org.open4goods.nudgerfrontapi.service.ProductMappingService;
import org.open4goods.nudgerfrontapi.service.SearchService;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.SameProductConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.mockito.ArgumentCaptor;
import org.open4goods.nudgerfrontapi.service.ProductDtoFixtures;


@SpringBootTest(properties = {"front.cache.path=${java.io.tmpdir}",
        "front.security.enabled=true",
        "front.security.shared-token=test-token"})
@AutoConfigureMockMvc

class ProductControllerIT {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GHRepository ghRepository;

    @MockitoBean
    private IcecatFeatureRepository icecatFeatureRepository;

    @MockitoBean
    private IcecatCategoryRepository icecatCategoryRepository;

    @MockitoBean
    private IcecatFeatureGroupRepository icecatFeatureGroupRepository;

    @MockitoBean
    private IcecatSupplierRepository icecatSupplierRepository;

    @Autowired
    private ProductController controller;

    @MockitoBean
    private ProductMappingService service;

    @MockitoBean
    private VerticalsConfigService verticalsConfigService;

    @MockitoBean
    private SearchService searchService;

    @Autowired
    private HealthEndpoint healthEndpoint;
    private static final String SHARED_TOKEN = "test-token";

    @BeforeEach
    void configureSearchCapabilities() {
        SearchService capabilityResolver = new SearchService(null, verticalsConfigService, service, null, null, null, null, null);
        given(searchService.buildSearchCapabilities(any(), any(), any())).willAnswer(invocation ->
                capabilityResolver.buildSearchCapabilities(invocation.getArgument(0), invocation.getArgument(1),
                        invocation.getArgument(2)));
        given(searchService.resolveVerticalFields(any(), any(), any())).willAnswer(invocation ->
                capabilityResolver.resolveVerticalFields(invocation.getArgument(0), invocation.getArgument(1),
                        invocation.getArgument(2)));
    }
    @Test
    void includeParameterFiltersFields() throws Exception {
        long gtin = 321L;
        given(service.getProduct(anyLong(), anySet(), any(Edition.class), anyBoolean()))
                .willReturn(new ProductDto(gtin, null, null, null, null, null, null, null, null, null, null, null, null));

        mockMvc.perform(get("/products/{gtin}", gtin)
                        .param("include", "gtin")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gtin").value(gtin))
                .andExpect(jsonPath("$.metadatas").doesNotExist());
    }

    @Test
    void productEndpointReturns404WhenServiceThrows() throws Exception {
        long gtin = 999L;
        given(service.getProduct(anyLong(), nullable(java.util.Set.class), any(Edition.class), anyBoolean()))
                .willThrow(new ResourceNotFoundException());

        mockMvc.perform(get("/products/{gtin}", gtin)
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isNotFound());
    }

    @Test
    void productsEndpointReturnsPage() throws Exception {
        var product = new ProductDto(0L, null, null, null, null, null, null, null, null, null, null, null, null);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(product));
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        given(searchService.searchProducts(any(Pageable.class), anySet(), nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), nullable(FilterRequestDto.class), anyBoolean()))
                .willReturn(responseDto);

        mockMvc.perform(post("/products")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("public")))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=3600")))
                .andExpect(jsonPath("$.products.page.number").value(0));

    }
    /*
    @Test
    void productsEndpointParsesAggregationArraySyntax() throws Exception {
         // Legacy array syntax not supported by new DTO structure
    }
    */

    @Test
    void productsEndpointParsesAggregationObjectSyntax() throws Exception {
        var product = new ProductDto(0L, null, null, null, null, null, null, null, null, null, null, null, null);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(product));
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        given(searchService.searchProducts(any(Pageable.class), anySet(), nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), nullable(FilterRequestDto.class), anyBoolean()))
                .willReturn(responseDto);

        VerticalConfig config = new VerticalConfig();
        config.setId("electronics");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);

        mockMvc.perform(post("/products")
                        .content("{\"aggs\": {\"aggs\":[{\"name\":\"per_price\",\"field\":\"price.minPrice.price\",\"type\":\"terms\"}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("verticalId", "electronics")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk());

        ArgumentCaptor<AggregationRequestDto> captor = ArgumentCaptor.forClass(AggregationRequestDto.class);
        then(searchService).should().searchProducts(any(Pageable.class), anySet(), captor.capture(), any(Edition.class), nullable(String.class), nullable(String.class), nullable(FilterRequestDto.class), anyBoolean());

        AggregationRequestDto aggregationRequestDto = captor.getValue();
        assertThat(aggregationRequestDto.aggs()).hasSize(1);
        AggregationRequestDto.Agg agg = aggregationRequestDto.aggs().get(0);
        assertThat(agg.name()).isEqualTo("per_price");
        assertThat(agg.field()).isEqualTo("price.minPrice.price");
    }


    @Test
    void productsEndpointReturns400OnInvalidFilters() throws Exception {
        mockMvc.perform(post("/products")
                        .content("{\"filters\": {\"filters\": [{\"invalid\": true}]}}") // Malformed or invalid schema to trigger 400
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void productsEndpointReturns400OnInvalidSort() throws Exception {
        mockMvc.perform(post("/products")
                        .content("{\"sort\": {\"sorts\": [{\"field\": \"invalid\", \"order\": \"asc\"}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void productsEndpointAllowsGlobalAggregation() throws Exception {
        var product = new ProductDto(0L, null, null, null, null, null, null, null, null, null, null, null, null);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(product));
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        given(searchService.searchProducts(any(Pageable.class), anySet(), any(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), nullable(FilterRequestDto.class), anyBoolean()))
                .willReturn(responseDto);

        mockMvc.perform(post("/products")
                        .content("{\"aggs\": {\"aggs\": [{\"name\":\"by_price\",\"field\":\"price.minPrice.price\",\"type\":\"range\"}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk());
    }

    /** Scores are mapped by the vertical indexes only (ADR 0026, section 5): no global aggregation, filter or sort. */
    @Test
    void productsEndpointRejectsScoreAggregationFilterAndSortWithoutVertical() throws Exception {
        for (String body : List.of(
                "{\"aggs\": {\"aggs\": [{\"name\":\"by_ecoscore\",\"field\":\"scores.ECOSCORE.value\",\"type\":\"range\"}]}}",
                "{\"filters\": {\"filters\": [{\"field\":\"scores.ECOSCORE.value\",\"operator\":\"range\",\"min\":10}]}}",
                "{\"filters\": {\"filters\": [{\"field\":\"attributes.indexed.WEIGHT.numericValue\",\"operator\":\"range\",\"min\":10}]}}",
                "{\"sort\": {\"sorts\": [{\"field\":\"scores.ECOSCORE.value\",\"order\":\"desc\"}]}}")) {
            mockMvc.perform(post("/products")
                            .content(body)
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                            .param("edition", "fr-FR")
                            .header("X-Shared-Token", SHARED_TOKEN)
                            .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void productsEndpointReturns400OnInvalidInclude() throws Exception {
        mockMvc.perform(post("/products")
                        .param("include", "wrong")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void productsEndpointAllowsVerticalAttributeSort() throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);

        var product = new ProductDto(0L, null, null, null, null, null, null, null, null, null, null, null, null);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(product));
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        given(searchService.searchProducts(any(Pageable.class), anySet(), nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), nullable(FilterRequestDto.class), anyBoolean()))
                .willReturn(responseDto);

        mockMvc.perform(post("/products")
                        .param("sort", "attributes.indexed.battery_life.numericValue,asc")
                        .param("verticalId", "electronics")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk());
    }

    @Test
    void productsEndpointAllowsGlobalSortWhenVerticalSpecified() throws Exception {
        VerticalConfig config = new VerticalConfig();
        config.setId("electronics");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);

        var product = new ProductDto(0L, null, null, null, null, null, null, null, null, null, null, null, null);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(product));
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        given(searchService.searchProducts(any(Pageable.class), anySet(), nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), nullable(FilterRequestDto.class), anyBoolean()))
                .willReturn(responseDto);

        mockMvc.perform(post("/products")
                        .param("sort", "attributes.referentielAttributes.BRAND,asc")
                        .param("verticalId", "electronics")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk());
    }

    @Test
    void productsEndpointAcceptsJsonSortSyntax() throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);

        var product = new ProductDto(0L, null, null, null, null, null, null, null, null, null, null, null, null);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(product));
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        given(searchService.searchProducts(any(Pageable.class), anySet(), nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), nullable(FilterRequestDto.class), anyBoolean()))
                .willReturn(responseDto);

        mockMvc.perform(post("/products")
                        .content("{\"sort\": {\"sorts\": [{\"field\":\"attributes.indexed.battery_life.numericValue\",\"order\":\"desc\"}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("verticalId", "electronics")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk());
    }

    @Test
    void productsEndpointRejectsSortOutsideVerticalMetadata() throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);

        mockMvc.perform(post("/products")
                        .content("{\"sort\": {\"sorts\": [{\"field\":\"attributes.indexed.weight.numericValue\",\"order\":\"desc\"}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("verticalId", "electronics")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isBadRequest());
    }

    /** MODEL has no doc_values: sorting on it was a 500 (GOU-4871). */
    @ParameterizedTest
    @ValueSource(strings = { "/products", "/products/cards", "/products/search" })
    void modelSortIsRejected(String path) throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);

        mockMvc.perform(post(path)
                        .content("{\"query\": \"tv\", \"sort\": {\"sorts\": [{\"field\":\"attributes.referentielAttributes.MODEL\",\"order\":\"asc\"}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("verticalId", "electronics")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid sort parameter"));
    }

    @Test
    void productsEndpointAllowsVerticalAggregation() throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);

        var product = new ProductDto(0L, null, null, null, null, null, null, null, null, null, null, null, null);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(product));
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        given(searchService.searchProducts(any(Pageable.class), anySet(), any(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), nullable(FilterRequestDto.class), anyBoolean()))
                .willReturn(responseDto);

        mockMvc.perform(post("/products")
                        .content("{\"aggs\": {\"aggs\":[{\"name\":\"by_battery\",\"field\":\"attributes.indexed.battery_life.numericValue\",\"type\":\"range\"}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("verticalId", "electronics")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk());
    }

    @Test
    void productsEndpointRejectsAggregationOutsideVerticalMetadata() throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);

        mockMvc.perform(post("/products")
                        .content("{\"aggs\": {\"aggs\":[{\"name\":\"by_weight\",\"field\":\"attributes.indexed.weight.numericValue\",\"type\":\"range\"}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("verticalId", "electronics")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void productsEndpointAllowsVerticalAttributeFilter() throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);

        var product = new ProductDto(0L, null, null, null, null, null, null, null, null, null, null, null, null);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(product));
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        given(searchService.searchProducts(any(Pageable.class), anySet(), nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), any(FilterRequestDto.class), anyBoolean()))
                .willReturn(responseDto);

        mockMvc.perform(post("/products")
                        .content("{\"filters\": {\"filters\":[{\"field\":\"attributes.indexed.battery_life.numericValue\",\"operator\":\"range\",\"min\":10,\"max\":50}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("verticalId", "electronics")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk());
    }

    @Test
    void productsEndpointPassesThroughFilterOutsideVerticalMetadata() throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);
        var product = new ProductDto(0L, null, null, null, null, null, null, null, null, null, null, null, null);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(product));
        given(searchService.searchProducts(any(Pageable.class), anySet(),
                nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class),
                nullable(String.class), any(FilterRequestDto.class), anyBoolean()))
                .willReturn(new ProductSearchResponseDto(page, List.of()));

        mockMvc.perform(post("/products")
                        .content("{\"filters\": {\"filters\":[{\"field\":\"attributes.indexed.weight.numericValue\",\"operator\":\"range\",\"min\":10,\"max\":50}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("verticalId", "electronics")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk());
    }

    @Test
    void sortableFieldsEndpointReturnsList() throws Exception {
        mockMvc.perform(get("/products/fields/sortable")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    @Test
    void sortableFieldsForVerticalReturnsList() throws Exception {
        VerticalConfig config = new VerticalConfig();
        config.setId("oven");
        given(verticalsConfigService.getConfigById("oven")).willReturn(config);

        mockMvc.perform(get("/products/fields/sortable/oven")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_FRONTEND)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.global").isArray())
                // A vertical sorts on its ImpactScore, listed with the impact fields, no longer as a global sort
                .andExpect(jsonPath("$.global[?(@.mapping=='scores.ECOSCORE.value')]").isEmpty())
                .andExpect(jsonPath("$.impact[?(@.mapping=='scores.ECOSCORE.value')]").exists())
                // Import and update dates are not buyer sorts (GOU-4604)
                .andExpect(jsonPath("$.global[?(@.mapping=='creationDate')]").isEmpty())
                .andExpect(jsonPath("$.global[?(@.mapping=='lastChange')]").isEmpty());
    }

    /*
    @Test
    void productsEndpointParsesFilterArraySyntax() throws Exception {
         // Legacy array syntax not supported
    }
    */


    @Test
    void productsEndpointParsesFilterObjectSyntax() throws Exception {
        var product = new ProductDto(0L, null, null, null, null, null, null, null, null, null, null, null, null);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(product));
        ProductSearchResponseDto responseDto = new ProductSearchResponseDto(page, List.of());
        given(searchService.searchProducts(any(Pageable.class), anySet(), nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), any(FilterRequestDto.class), anyBoolean()))
                .willReturn(responseDto);

        mockMvc.perform(post("/products")
                        .content("{\"filters\": {\"filters\": [{\"field\":\"price\",\"operator\":\"range\",\"min\":10,\"max\":50}], \"filterGroups\": []}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk());

        ArgumentCaptor<FilterRequestDto> captor = ArgumentCaptor.forClass(FilterRequestDto.class);
        then(searchService).should().searchProducts(any(Pageable.class), anySet(), nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), captor.capture(), anyBoolean());

        FilterRequestDto filterRequestDto = captor.getValue();
        assertThat(filterRequestDto.filters()).hasSize(1);
        Filter filter = filterRequestDto.filters().get(0);
        assertThat(filter.field()).isEqualTo("price");
        assertThat(filter.operator()).isEqualTo(FilterOperator.range);
    }

    @Test
    void productsEndpointKeepsExclusiveRangeBounds() throws Exception {
        var product = new ProductDto(0L, null, null, null, null, null, null, null, null, null, null, null, null);
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(product));
        given(searchService.searchProducts(any(Pageable.class), anySet(), nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), any(FilterRequestDto.class), anyBoolean()))
                .willReturn(new ProductSearchResponseDto(page, List.of()));
        VerticalConfig config = new VerticalConfig();
        config.setId("washing-machine");
        given(verticalsConfigService.getConfigById("washing-machine")).willReturn(config);

        // Sub-category "8-9 kg": GREATER_THAN_OR_EQUAL 8 and LOWER_THAN 10 (GOU-2586)
        mockMvc.perform(post("/products")
                        .param("verticalId", "washing-machine")
                        .content("{\"filters\": {\"filters\": [{\"field\":\"attributes.indexed.WASHING_CAPACITY.numericValue\","
                                + "\"operator\":\"range\",\"min\":8,\"max\":10,\"maxExclusive\":true}],"
                                + " \"filterGroups\": [{\"should\": [{\"field\":\"price.minPrice.price\",\"operator\":\"range\","
                                + "\"min\":450,\"minExclusive\":true}]}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk());

        ArgumentCaptor<FilterRequestDto> captor = ArgumentCaptor.forClass(FilterRequestDto.class);
        then(searchService).should().searchProducts(any(Pageable.class), anySet(), nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class), nullable(String.class), captor.capture(), anyBoolean());

        Filter capacity = captor.getValue().filters().get(0);
        assertThat(capacity.min()).isEqualTo(8.0);
        assertThat(capacity.minExclusive()).isNull();
        assertThat(capacity.max()).isEqualTo(10.0);
        assertThat(capacity.maxExclusive()).isTrue();
        Filter price = captor.getValue().filterGroups().get(0).should().get(0);
        assertThat(price.minExclusive()).isTrue();
        assertThat(price.maxExclusive()).isNull();
    }

    @Test
    void componentsEndpointReturnsList() throws Exception {
        mockMvc.perform(get("/products/fields/components")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    /* Endpoint missing in controller
    @Test
    void aggregatableFieldsEndpointReturnsList() throws Exception {
        mockMvc.perform(get("/products/fields/aggregatable")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }
    */





    @Test
    void postReviewRejectsWithoutAuthentication() throws Exception {
        long gtin = 456L;

        mockMvc.perform(post("/products/{gtin}/review", gtin)
                .param("hcaptchaResponse", "resp")
                .param("edition", "fr-FR"))
            .andExpect(status().isUnauthorized());
    }

    private VerticalConfig verticalConfigWithNumericAttribute(String attributeKey) {
        VerticalConfig config = new VerticalConfig();
        config.setId("electronics");
        config.setTechnicalFilters(List.of(attributeKey));
        AttributeConfig attributeConfig = new AttributeConfig();
        attributeConfig.setKey(attributeKey);
        attributeConfig.setFilteringType(AttributeType.NUMERIC);
        AttributesConfig attributesConfig = new AttributesConfig();
        attributesConfig.setConfigs(List.of(attributeConfig));
        config.setAttributesConfig(attributesConfig);
        return config;
    }

    @Test
    void productCardsEndpointReturnsLightweightCards() throws Exception {
        ProductDto full = ProductDtoFixtures.tvListingProduct();
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(full));
        given(searchService.searchProducts(any(Pageable.class), anySet(),
                nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class),
                nullable(String.class), nullable(FilterRequestDto.class), anyBoolean()))
                .willReturn(new ProductSearchResponseDto(page, List.of()));
        given(verticalsConfigService.getConfigById("tv")).willReturn(ProductDtoFixtures.tvVerticalConfig());

        String body = mockMvc.perform(post("/products/cards")
                        .param("verticalId", "tv")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=3600")))
                .andExpect(jsonPath("$.products.page.totalElements").value(1))
                .andExpect(jsonPath("$.products.data[0].gtin").value(full.gtin()))
                .andExpect(jsonPath("$.products.data[0].fullSlug").value(full.fullSlug()))
                .andExpect(jsonPath("$.products.data[0].base.vertical").value("tv"))
                .andExpect(jsonPath("$.products.data[0].names.cardName").value(full.names().cardName()))
                .andExpect(jsonPath("$.products.data[0].identity.brand").value("PHILIPS"))
                .andExpect(jsonPath("$.products.data[0].resources.coverImagePath").value(full.resources().coverImagePath()))
                .andExpect(jsonPath("$.products.data[0].resources.images.length()").value(1))
                .andExpect(jsonPath("$.products.data[0].scores.scores.ECOSCORE.value").isNumber())
                .andExpect(jsonPath("$.products.data[0].scores.impactScore.status").value("RATED"))
                .andExpect(jsonPath("$.products.data[0].scores.impactScore.methodologyVersion").value(1))
                .andExpect(jsonPath("$.products.data[0].offers.offersCount").value(full.offers().offersCount()))
                .andExpect(jsonPath("$.products.data[0].offers.bestPrice.price").value(full.offers().bestPrice().price()))
                .andExpect(jsonPath("$.products.data[0].offers.offersByCondition.NEW").isArray())
                .andExpect(jsonPath("$.products.data[0].offers.newTrend.trend").value("PRICE_STABLE"))
                .andExpect(jsonPath("$.products.data[0].attributes.indexedAttributes.DIAGONALE_POUCES.numericValue").value(40.0))
                .andExpect(jsonPath("$.products.data[0].attributes.indexedAttributes.DIAGONALE_POUCES.sourcing").doesNotExist())
                .andExpect(jsonPath("$.products.data[0].attributes.indexedAttributes.WEIGHT").doesNotExist())
                .andExpect(jsonPath("$.products.data[0].attributes.allAttributes").doesNotExist())
                .andExpect(jsonPath("$.products.data[0].offers.newHistory").doesNotExist())
                .andExpect(jsonPath("$.products.data[0].scores.scores.DATA_QUALITY").doesNotExist())
                .andExpect(jsonPath("$.products.data[0].resources.videos").doesNotExist())
                .andExpect(jsonPath("$.products.data[0].eprel").doesNotExist())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        org.assertj.core.api.Assertions.assertThat(body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
                .isLessThan(5_000);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Set<String>> includes = ArgumentCaptor.forClass(java.util.Set.class);
        then(searchService).should().searchProducts(any(Pageable.class), includes.capture(),
                nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class),
                nullable(String.class), nullable(FilterRequestDto.class), anyBoolean());
        org.assertj.core.api.Assertions.assertThat(includes.getValue())
                .containsExactlyInAnyOrder("base", "identity", "names", "attributes", "resources", "scores", "offers");
    }

    @Test
    void productCardsEndpointKeepsTheSortedAttribute() throws Exception {
        ProductDto full = ProductDtoFixtures.tvListingProduct();
        PageDto<ProductDto> page = new PageDto<>(new PageMetaDto(0, 20, 1, 1), List.of(full));
        given(searchService.searchProducts(any(Pageable.class), anySet(),
                nullable(AggregationRequestDto.class), any(Edition.class), nullable(String.class),
                nullable(String.class), nullable(FilterRequestDto.class), anyBoolean()))
                .willReturn(new ProductSearchResponseDto(page, List.of()));
        VerticalConfig config = ProductDtoFixtures.tvVerticalConfig();
        given(verticalsConfigService.getConfigById("tv")).willReturn(config);
        org.mockito.BDDMockito.willReturn(new SearchService.SearchCapabilities(java.util.Set.of(),
                        java.util.Set.of("attributes.indexed.WEIGHT.numericValue"), java.util.Set.of()))
                .given(searchService).buildSearchCapabilities(any(), any(), any());

        mockMvc.perform(post("/products/cards")
                        .content("{\"sort\": {\"sorts\": [{\"field\": \"attributes.indexed.WEIGHT.numericValue\", \"order\": \"asc\"}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("verticalId", "tv")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.products.data[0].attributes.indexedAttributes.WEIGHT.value").exists());
    }

    @Test
    void productCardsEndpointValidatesLikeProducts() throws Exception {
        mockMvc.perform(post("/products/cards")
                        .content("{\"sort\": {\"sorts\": [{\"field\": \"invalid\", \"order\": \"asc\"}]}}")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/products/cards")
                        .param("verticalId", "unknown")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/products/cards")
                        .param("pageNumber", "500")
                        .param("pageSize", "100")
                        .param("edition", "fr-FR")
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))))
                .andExpect(status().isBadRequest());
    }

    /** GOU-5127: the filters reach the service by key, the response is {@code {key: number}}. */
    @Test
    void productCountsEndpointReturnsTheNumberOfEachKey() throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);
        given(searchService.countProducts(any(), any(), any(), anyBoolean())).willReturn(java.util.Map.of("cheap", 12L, "all", 40L));

        postCounts("electronics", "{\"counts\": [{\"key\": \"all\"}, {\"key\": \"cheap\", \"filters\": {\"filters\": ["
                + "{\"field\": \"price.minPrice.price\", \"operator\": \"range\", \"max\": 550}], \"filterGroups\": [{\"should\": ["
                + "{\"field\": \"scores.ECOSCORE.ranking\", \"operator\": \"rankingPercentile\", \"min\": 70, \"max\": 100},"
                + "{\"field\": \"attributes.indexed.battery_life.numericValue\", \"operator\": \"range\", \"min\": 5}]}]}}]}")
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=3600")))
                .andExpect(jsonPath("$.cheap").value(12))
                .andExpect(jsonPath("$.all").value(40));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<java.util.Map<String, FilterRequestDto>> captor = ArgumentCaptor.forClass(java.util.Map.class);
        then(searchService).should().countProducts(org.mockito.ArgumentMatchers.eq("electronics"),
                org.mockito.ArgumentMatchers.eq(Edition.FR_BE), captor.capture(), anyBoolean());
        assertThat(captor.getValue()).containsOnlyKeys("all", "cheap").containsEntry("all", null);
        assertThat(captor.getValue().get("cheap").clauses()).extracting(Filter::field).containsExactly(
                "price.minPrice.price", "scores.ECOSCORE.ranking", "attributes.indexed.battery_life.numericValue");
    }

    /** GOU-5504: absent, the parameter is false: the MCP server and the alerts get the answer they had. */
    @ParameterizedTest
    @CsvSource({ "'', true", "false, true", "true, true", "true, false" })
    void joinedOffersReachesEveryReadAndIsOffByDefault(String value, boolean enabled) throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        SameProductConfig sameProduct = new SameProductConfig();
        sameProduct.setEnabled(enabled);
        config.setSameProduct(sameProduct);
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);
        given(verticalsConfigService.getConfigsWithoutDefault()).willReturn(List.of(config));
        // The searches are cached: where no joined offer can show, they are the ones without the parameter
        boolean joined = "true".equals(value) && enabled;
        String body = "{\"counts\": [{\"key\": \"all\"}], \"query\": \"tv\"}";
        for (var request : List.of(get("/products/321"), post("/products").param("verticalId", "electronics"),
                post("/products/cards").param("verticalId", "electronics"),
                post("/products/counts").param("verticalId", "electronics").content(body),
                post("/products/search").content(body), get("/products/suggest").param("query", "tv"))) {
            if (!value.isEmpty()) {
                request.param("joinedOffers", value);
            }
            try {
                mockMvc.perform(request.param("edition", "fr-FR").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .header("X-Shared-Token", SHARED_TOKEN)
                        .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))));
            } catch (jakarta.servlet.ServletException e) {
                // The mocked services answer null: only their arguments are checked
            }
        }
        then(service).should().getProduct(anyLong(), nullable(java.util.Set.class), any(), eq("true".equals(value)));
        then(searchService).should(org.mockito.Mockito.times(2)).searchProducts(any(), any(), any(), any(), any(),
                any(), any(), eq(joined));
        then(searchService).should().countProducts(any(), any(), any(), eq(joined));
        then(searchService).should().globalSearch(any(), any(), any(), any(), any(), eq(joined));
        then(searchService).should().suggest(any(), any(), eq(joined));
    }

    @Test
    void productCountsEndpointBoundsTheNumberOfKeys() throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);

        postCounts("electronics", countsOf(40)).andExpect(status().isOk());
        postCounts("electronics", countsOf(41)).andExpect(status().isBadRequest());
        then(searchService).should(org.mockito.Mockito.times(1)).countProducts(any(), any(), any(), anyBoolean());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "{}",
            "{\"counts\": [null]}",
            "{\"counts\": [{\"key\": \" \"}]}",
            "{\"counts\": [{\"key\": \"a\"}, {\"key\": \"a\"}]}",
            // Fields the vertical does not declare, in each part of the filters
            "{\"counts\": [{\"key\": \"a\", \"filters\": {\"filters\": [{\"field\": \"embedding\", \"operator\": \"term\", \"terms\": [\"1\"]}]}}]}",
            "{\"counts\": [{\"key\": \"a\", \"filters\": {\"filters\": [{\"operator\": \"term\", \"terms\": [\"1\"]}]}}]}",
            "{\"counts\": [{\"key\": \"a\", \"filters\": {\"filterGroups\": [{\"must\": [{\"field\": \"attributes.indexed.weight.numericValue\", \"operator\": \"range\", \"min\": 1}]}]}}]}",
            "{\"counts\": [{\"key\": \"a\", \"filters\": {\"filterGroups\": [{\"should\": [{\"field\": \"scores.UNKNOWN.ranking\", \"operator\": \"rankingPercentile\", \"min\": 1}]}]}}]}",
            "{\"counts\": [{\"key\": \"a\", \"filters\": {\"filters\": [null]}}]}" })
    void productCountsEndpointRejectsInvalidRequests(String body) throws Exception {
        VerticalConfig config = verticalConfigWithNumericAttribute("battery_life");
        given(verticalsConfigService.getConfigById("electronics")).willReturn(config);

        postCounts("electronics", body).andExpect(status().isBadRequest());
        then(searchService).should(org.mockito.Mockito.never()).countProducts(any(), any(), any(), anyBoolean());
    }

    @Test
    void productCountsEndpointReturns404ForAnUnknownVertical() throws Exception {
        postCounts("unknown", countsOf(1)).andExpect(status().isNotFound());
    }

    private static String countsOf(int size) {
        return java.util.stream.IntStream.range(0, size).mapToObj(i -> "{\"key\": \"" + i + "\"}")
                .collect(java.util.stream.Collectors.joining(",", "{\"counts\": [", "]}"));
    }

    private org.springframework.test.web.servlet.ResultActions postCounts(String verticalId, String body)
            throws Exception {
        return mockMvc.perform(post("/products/counts")
                .content(body)
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .param("verticalId", verticalId)
                .param("edition", "fr-BE")
                .header("X-Shared-Token", SHARED_TOKEN)
                .with(jwt().jwt(jwt -> jwt.claim("roles", List.of(RolesConstants.ROLE_XWIKI_ALL)))));
    }
}
