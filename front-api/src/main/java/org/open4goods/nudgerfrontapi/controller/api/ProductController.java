package org.open4goods.nudgerfrontapi.controller.api;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.open4goods.model.RolesConstants;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.model.vertical.AggregationConfiguration;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.controller.CacheControlConstants;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.dto.product.FieldMetadataDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductCardDto;
import org.open4goods.nudgerfrontapi.dto.product.ImpactScoreCalculationDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto.ProductDtoComponent;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto.ProductDtoFilterFields;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto.ProductDtoSortableFields;
import org.open4goods.nudgerfrontapi.dto.product.ProductFieldOptionsResponse;
import org.open4goods.nudgerfrontapi.dto.search.AllowedGlobalAggregations;
import org.open4goods.nudgerfrontapi.dto.search.AllowedGlobalFilters;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterField;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterValueType;
import org.open4goods.nudgerfrontapi.dto.search.GlobalSearchRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.GlobalSearchResponseDto;
import org.open4goods.nudgerfrontapi.dto.search.GlobalSearchResultDto;
import org.open4goods.nudgerfrontapi.dto.search.GlobalSearchVerticalGroupDto;
import org.open4goods.nudgerfrontapi.dto.search.GlobalSearchPageMetaDto;
import org.open4goods.nudgerfrontapi.dto.search.ProductCardSearchResponseDto;
import org.open4goods.nudgerfrontapi.dto.search.ProductCountsRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.ProductSearchRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.ProductSearchResponseDto;
import org.open4goods.nudgerfrontapi.dto.search.SearchSuggestCategoryDto;
import org.open4goods.nudgerfrontapi.dto.search.SearchSuggestProductDto;
import org.open4goods.nudgerfrontapi.dto.search.SearchSuggestResponseDto;
import org.open4goods.nudgerfrontapi.dto.search.SortRequestDto;
import org.open4goods.model.localization.Edition;
import org.open4goods.nudgerfrontapi.service.ProductCardMappingService;
import org.open4goods.nudgerfrontapi.service.ProductMappingService;
import org.open4goods.nudgerfrontapi.service.SameProductViewService;
import org.open4goods.nudgerfrontapi.service.SearchService;
import org.open4goods.nudgerfrontapi.service.SearchService.GlobalSearchHit;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;

/**
 * REST controller exposing read-only information about a product. All endpoints are grouped under the <i>Product</i> tag in the
 * generated OpenAPI contract and share the common base path <code>/product</code>.
 * Texts, slugs and URLs belong to the {@link Edition} of the request.
 */
@RestController
@RequestMapping("/products")
@Validated
@PreAuthorize("hasAnyAuthority('" + RolesConstants.ROLE_FRONTEND + "', '" + RolesConstants.ROLE_EDITOR + "')")
@Tag(name = "Product", description = "Read product data, offers and impact score.")
public class ProductController {

    private final ProductMappingService service;
    private final VerticalsConfigService verticalsConfigService;
    private final SearchService searchService;
    private final ApiProperties apiProperties;
    private final ProductCardMappingService cardMappingService;
    private final SameProductViewService sameProductViewService;

    private static final String JOINED_OFFERS = "Add the offers of the same product sold under other barcodes, each with "
            + "its twinGtin, and on the page of a product the values they have for the attributes it lacks "
            + "(twinAttributes). Where the category keeps one page per product, its lists show that page only. In a "
            + "category whose variants are on, whatever this view, the page of a product and the searches with a text add "
            + "the offers of its exact duplicates, and the page has base.variants. No other effect in a category where "
            + "both are off.";
    private static final String CARDS_JOINED_OFFERS = JOINED_OFFERS + " In a category that enables them, a list or a "
            + "count without query holds one entry per line, that is per model and capacity, instead of one per page: "
            + "offers.line has its price, its number of offers and its colours, and the sort and the filters read them.";
    private static final String PAGE_JOINED_OFFERS = JOINED_OFFERS + " In a category that enables it, whatever this view, "
            + "a page left separate from another one of the same model also gets base.nearModel.";
    private static final String VALUE_TYPE_NUMERIC = "numeric";
    /** Score and indexed attribute fields: mapped only by the vertical indexes (ADR 0026, section 5). */
    private static final String SCORE_FIELD_PREFIX = "scores.";
    private static final String INDEXED_ATTRIBUTE_FIELD_PREFIX = "attributes.indexed.";
    private static final String VALUE_TYPE_TEXT = "text";
    private static final String NUMERIC_VALUE_SUFFIX = ".numericValue";
    private static final String KEYWORD_VALUE_SUFFIX = ".value";
    private static final String RANKING_SUFFIX = ".ranking";
    private static final String INVALID_COUNTS = "Invalid counts parameter";
    private static final String INDEXED_ATTRIBUTE_PREFIX = "attributes.indexed.";
    private static final String ADMIN_EXCLUDED_CAUSES_FIELD = FilterField.excludedCauses.fieldPath();

    private static final Logger LOGGER = LoggerFactory.getLogger(ProductController.class);

    /**
     * Create the product controller.
     *
     * @param service product mapping service
     * @param verticalsConfigService vertical configuration service
     * @param searchService search service
     * @param apiProperties front API settings (Elasticsearch result window)
     * @param cardMappingService projection of listing products to cards
     * @param sameProductViewService verticals whose joined view is on
     */
    public ProductController(ProductMappingService service,
                             VerticalsConfigService verticalsConfigService,
                             SearchService searchService,
                             ApiProperties apiProperties,
                             ProductCardMappingService cardMappingService,
                             SameProductViewService sameProductViewService) {
        this.sameProductViewService = sameProductViewService;
        this.apiProperties = apiProperties;
        this.cardMappingService = cardMappingService;
        this.service = service;
        this.verticalsConfigService = verticalsConfigService;
        this.searchService = searchService;
    }

    /**
     * List allowed component names that can be requested via the {@code include} parameter.
     */
    @GetMapping("/fields/components")
    @Operation(
            summary = "Get available components",
            description = "Return the list of components that can be included in product responses.",
            parameters = {
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Components returned",

                            content = @Content(mediaType = "application/json",
                                    array = @ArraySchema(schema = @Schema(type = "string"))))
            }
    )
    public ResponseEntity<List<String>> components(@RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        LOGGER.info("Entering components(edition={})", edition);
        List<String> body = Arrays.stream(ProductDtoComponent.values())
                .map(Enum::name)
                .toList();
        return ResponseEntity.ok(body);
    }

    /**
     * List product fields that can be used for sorting.
     */
    @GetMapping("/fields/sortable")
    @Operation(
            summary = "Get sortable fields",
            description = "Return the list of fields accepted by the sort parameter.",
            parameters = {
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Fields returned",

                            content = @Content(mediaType = "application/json",
                                    array = @ArraySchema(schema = @Schema(type = "string"))))
            }
    )
    public ResponseEntity<List<String>> sortableFields(@RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        LOGGER.info("Entering sortableFields(edition={})", edition);
        List<String> body = Arrays.stream(ProductDtoSortableFields.values())
                .map(ProductDtoSortableFields::getText)
                .toList();
        return ResponseEntity.ok(body);
    }

    /**
     * List product field metadata that can be used for sorting for a specific vertical.
     */
    @GetMapping("/fields/sortable/{verticalId}")
    @Operation(
            summary = "Get sortable fields for a vertical",
            description = "Return the field metadata accepted by the sort parameter, grouped by scope and enriched with vertical specific filters.",
            parameters = {
                    @Parameter(name = "verticalId", in = ParameterIn.PATH, required = true,
                            description = "Identifier of the vertical whose sortable fields are requested.",
                            schema = @Schema(type = "string", example = "tv")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Fields returned",
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = ProductFieldOptionsResponse.class))),
                    @ApiResponse(responseCode = "404", description = "Vertical not found")
            }
    )
    public ResponseEntity<ProductFieldOptionsResponse> sortableFieldsForVertical(
            @PathVariable("verticalId") String verticalId,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        LOGGER.info("Entering sortableFieldsForVertical(verticalId={}, edition={})", verticalId, edition);
        List<FieldMetadataDto> global = Arrays.stream(ProductDtoSortableFields.values())
                .map(field -> new FieldMetadataDto(field.getText(), null, null, determineSortableValueType(field), null))
                .toList();
        return buildVerticalFieldsResponse(verticalId, edition, global);
    }

    /**
     * List product fields that can be used for filtering.
     */
    @GetMapping("/fields/filters")
    @Operation(
            summary = "Get filterable fields",
            description = "Return the list of fields accepted by the filters parameter.",
            parameters = {
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Fields returned",

                            content = @Content(mediaType = "application/json",
                                    array = @ArraySchema(schema = @Schema(type = "string"))))
            }
    )
    public ResponseEntity<List<String>> filterableFields(
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        LOGGER.info("Entering filterableFields(edition={})", edition);
        List<String> body = Arrays.stream(AllowedGlobalFilters.values())
                .map(AllowedGlobalFilters::fieldPath)
                .toList();
        return ResponseEntity.ok(body);
    }

    /**
     * List product field metadata that can be used for filtering for a specific vertical.
     */
    @GetMapping("/fields/filters/{verticalId}")
    @Operation(
            summary = "Get filterable fields for a vertical",
            description = "Return the field metadata accepted by the filters parameter, grouped by scope and enriched with vertical specific filters.",
            parameters = {
                    @Parameter(name = "verticalId", in = ParameterIn.PATH, required = true,
                            description = "Identifier of the vertical whose filterable fields are requested.",
                            schema = @Schema(type = "string", example = "tv")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Fields returned",
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = ProductFieldOptionsResponse.class))),
                    @ApiResponse(responseCode = "404", description = "Vertical not found")
            }
    )
    public ResponseEntity<ProductFieldOptionsResponse> filterableFieldsForVertical(
            @PathVariable("verticalId") String verticalId,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        LOGGER.info("Entering filterableFieldsForVertical(verticalId={}, edition={})", verticalId, edition);
        List<FieldMetadataDto> global = Arrays.stream(ProductDtoFilterFields.values())
                .map(field -> new FieldMetadataDto(field.getText(), null, null, determineFilterValueType(field), null))
                .toList();
        return buildVerticalFieldsResponse(verticalId, edition, global);
    }


    /**
     * List products.
     *
     * <p>Error codes:</p>
     * <ul>
     *   <li><b>UNAUTHORIZED</b> – 401</li>
     *   <li><b>FORBIDDEN</b> – 403</li>
     *   <li><b>INTERNAL_ERROR</b> – 500</li>
     * </ul>
     */
    @PostMapping
    @Operation(
            summary = "List products",
            description = "Return paginated products.",
            security = @SecurityRequirement(name = "bearer-jwt"),
            parameters = {
                    @Parameter(name = "include", in = ParameterIn.QUERY, description = "Components to include (can be coma separated)",
                            array = @ArraySchema(
                                    schema = @Schema(implementation = ProductDtoComponent.class)
                            )),
                    @Parameter(name = "pageNumber", in = ParameterIn.QUERY,
                            description = "Zero-based page index",
                            schema = @Schema(type = "integer", minimum = "0")),
                    @Parameter(name = "pageSize", in = ParameterIn.QUERY,
                            description = "Page size, capped server-side to 100. (pageNumber + 1) * pageSize must not exceed 10000 (400 otherwise).",
                            schema = @Schema(type = "integer", minimum = "0", maximum = "100")),
                    @Parameter(name = "verticalId", in = ParameterIn.QUERY,
                            description = "Optional vertical identifier used to scope the search.",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "query", in = ParameterIn.QUERY,
                            description = "Optional free text search applied on offer names.",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Optional JSON payload carrying sort, aggregation and filter definitions.",
                    required = false,
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ProductSearchRequestDto.class))
            ),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Products returned",
                            headers = {
                                    @Header(name = "Link", description = "Pagination links as defined by RFC 8288")
                            },
                            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ProductSearchResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid request parameters, or page outside the result window ((pageNumber + 1) * pageSize > 10000)",
                            content = @Content(mediaType = "application/problem+json",
                                    schema = @Schema(implementation = ProblemDetail.class))),
                    @ApiResponse(responseCode = "401", description = "Authentication required"),
                    @ApiResponse(responseCode = "403", description = "Access forbidden"),
                    @ApiResponse(responseCode = "500", description = "Internal server error"),
                    @ApiResponse(responseCode = "503", description = "Search response too large for the backend buffer, reduce page size or aggregations",
                            content = @Content(mediaType = "application/problem+json",
                                    schema = @Schema(implementation = ProblemDetail.class)))
            }
    )
    public ResponseEntity<ProductSearchResponseDto> products(
            @Parameter(hidden = true) @PageableDefault(size = 20) Pageable page,
            @RequestParam(required = false) Set<String> include,
            @RequestParam(required = false) String verticalId,
            @RequestParam(required = false) String query,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition,
            @Parameter(description = JOINED_OFFERS)
            @RequestParam(name = "joinedOffers", defaultValue = "false") boolean joinedOffers,
            @RequestBody(required = false) ProductSearchRequestDto searchPayload) {

        LOGGER.info(
                "Entering products(page={}, include={}, verticalId={}, query={}, edition={}, hasSearchPayload={})",
                page, include, verticalId, query, edition, searchPayload != null);

        ProductSearchExecution execution = executeProductSearch(page, include, verticalId, query, edition,
                searchPayload, joinedOffers, false);
        if (execution.error() != null) {
            return castError(execution.error());
        }
        return ResponseEntity.ok().cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE).body(execution.body());
    }

    /**
     * List product cards: the lightweight variant of {@link #products} used by listings (GOU-2710).
     *
     * <p>Same search, pagination, sort, filters and aggregations as {@code POST /products}, but each product is
     * returned as a {@link ProductCardDto} (about 4 KB instead of about 50 KB): no attribute sourcing, price history,
     * other scores, videos or PDFs. The product page keeps {@code GET /products/{gtin}}.</p>
     *
     * <p>Error codes:</p>
     * <ul>
     *   <li><b>UNAUTHORIZED</b> – 401</li>
     *   <li><b>FORBIDDEN</b> – 403</li>
     *   <li><b>INTERNAL_ERROR</b> – 500</li>
     * </ul>
     */
    @PostMapping("/cards")
    @Operation(
            summary = "List product cards",
            description = "Return paginated lightweight product cards for listings (category grids, guides, "
                    + "alternatives). Same search contract as POST /products, without the include parameter: a card "
                    + "carries identity, card and display names, the indexed attributes of the vertical popular "
                    + "attributes, technical and eco filters and active sort, the cover image, the ECOSCORE value and "
                    + "ImpactScore status, best offers, offers per condition and price trends. Absent values are "
                    + "omitted.",
            security = @SecurityRequirement(name = "bearer-jwt"),
            parameters = {
                    @Parameter(name = "pageNumber", in = ParameterIn.QUERY,
                            description = "Zero-based page index",
                            schema = @Schema(type = "integer", minimum = "0")),
                    @Parameter(name = "pageSize", in = ParameterIn.QUERY,
                            description = "Page size, capped server-side to 100. (pageNumber + 1) * pageSize must not exceed 10000 (400 otherwise).",
                            schema = @Schema(type = "integer", minimum = "0", maximum = "100")),
                    @Parameter(name = "verticalId", in = ParameterIn.QUERY,
                            description = "Optional vertical identifier used to scope the search.",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "query", in = ParameterIn.QUERY,
                            description = "Optional free text search applied on offer names.",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Optional JSON payload carrying sort, aggregation and filter definitions.",
                    required = false,
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ProductSearchRequestDto.class))
            ),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Product cards returned",
                            headers = {
                            },
                            content = @Content(mediaType = "application/json", schema = @Schema(implementation = ProductCardSearchResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid request parameters, or page outside the result window ((pageNumber + 1) * pageSize > 10000)",
                            content = @Content(mediaType = "application/problem+json",
                                    schema = @Schema(implementation = ProblemDetail.class))),
                    @ApiResponse(responseCode = "401", description = "Authentication required"),
                    @ApiResponse(responseCode = "403", description = "Access forbidden"),
                    @ApiResponse(responseCode = "404", description = "Unknown vertical"),
                    @ApiResponse(responseCode = "500", description = "Internal server error"),
                    @ApiResponse(responseCode = "503", description = "Search response too large for the backend buffer, reduce page size or aggregations",
                            content = @Content(mediaType = "application/problem+json",
                                    schema = @Schema(implementation = ProblemDetail.class)))
            }
    )
    public ResponseEntity<ProductCardSearchResponseDto> productCards(
            @Parameter(hidden = true) @PageableDefault(size = 20) Pageable page,
            @RequestParam(required = false) String verticalId,
            @RequestParam(required = false) String query,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition,
            @Parameter(description = CARDS_JOINED_OFFERS)
            @RequestParam(name = "joinedOffers", defaultValue = "false") boolean joinedOffers,
            @RequestBody(required = false) ProductSearchRequestDto searchPayload) {

        LOGGER.info(
                "Entering productCards(page={}, verticalId={}, query={}, edition={}, hasSearchPayload={})",
                page, verticalId, query, edition, searchPayload != null);

        ProductSearchExecution execution = executeProductSearch(page, ProductCardMappingService.CARD_COMPONENTS,
                verticalId, query, edition, searchPayload, joinedOffers, true);
        if (execution.error() != null) {
            return castError(execution.error());
        }
        ProductCardSearchResponseDto body = cardMappingService.toCardResponse(execution.body(), execution.sort());
        return ResponseEntity.ok().cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE).body(body);
    }

    /**
     * Count the products of several filter sets of a vertical, e.g. one per choice of a category page (GOU-5127).
     *
     * <p>Each count is the total {@code POST /products/cards} returns for the same vertical and filters. The client
     * composes the filters; the server knows nothing about the choices. Unlike the search, a field the
     * vertical does not declare is refused: its index does not map it, so the count would always be zero.</p>
     *
     * <p>Error codes:</p>
     * <ul>
     *   <li><b>UNAUTHORIZED</b> – 401</li>
     *   <li><b>FORBIDDEN</b> – 403</li>
     *   <li><b>INTERNAL_ERROR</b> – 500</li>
     * </ul>
     */
    @PostMapping("/counts")
    @Operation(
            summary = "Count products per filter set",
            description = "Return the number of products of each filter set of a vertical, computed in one request. "
                    + "Each number is the total of POST /products/cards for the same vertical and filters.",
            security = @SecurityRequirement(name = "bearer-jwt"),
            parameters = {
                    @Parameter(name = "verticalId", in = ParameterIn.QUERY, required = true,
                            description = "Vertical whose products are counted.",
                            schema = @Schema(type = "string")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Filter sets to count, 40 at most, each with a distinct key.",
                    required = true,
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ProductCountsRequestDto.class))
            ),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Number of products of each key",
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(type = "object", example = "{\"price:0-550\": 214}"),
                                    additionalPropertiesSchema = @Schema(types = "integer", format = "int64"))),
                    @ApiResponse(responseCode = "400",
                            description = "More than 40 keys, missing or duplicate key, or filter field the vertical does not declare",
                            content = @Content(mediaType = "application/problem+json",
                                    schema = @Schema(implementation = ProblemDetail.class))),
                    @ApiResponse(responseCode = "401", description = "Authentication required"),
                    @ApiResponse(responseCode = "403", description = "Access forbidden"),
                    @ApiResponse(responseCode = "404", description = "Unknown vertical"),
                    @ApiResponse(responseCode = "500", description = "Internal server error")
            }
    )
    public ResponseEntity<Map<String, Long>> productCounts(
            @RequestParam String verticalId,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition,
            @Parameter(description = CARDS_JOINED_OFFERS)
            @RequestParam(name = "joinedOffers", defaultValue = "false") boolean joinedOffers,
            @RequestBody(required = false) ProductCountsRequestDto request) {

        List<ProductCountsRequestDto.Count> counts = request == null ? null : request.counts();
        LOGGER.info("Entering productCounts(verticalId={}, edition={}, counts={})",
                verticalId, edition, counts == null ? null : counts.size());

        String vertical = verticalId.trim();
        if (verticalsConfigService.getConfigById(vertical) == null) {
            LOGGER.warn("Vertical configuration not found for id='{}'", verticalId);
            return ResponseEntity.notFound().build();
        }
        if (counts == null || counts.size() > ProductCountsRequestDto.MAX_COUNTS) {
            return castError(badRequest(INVALID_COUNTS,
                    "counts is mandatory and holds at most " + ProductCountsRequestDto.MAX_COUNTS + " entries"));
        }
        Set<String> allowedFields = searchService.buildSearchCapabilities(vertical, edition, List.of())
                .allowedFilters();
        Map<String, FilterRequestDto> filtersByKey = new LinkedHashMap<>();
        for (ProductCountsRequestDto.Count count : counts) {
            if (count == null || !StringUtils.hasText(count.key()) || filtersByKey.containsKey(count.key())) {
                return castError(badRequest(INVALID_COUNTS, "Each count needs its own key"));
            }
            List<FilterRequestDto.Filter> clauses = count.filters() == null ? List.of()
                    : count.filters().clauses().toList();
            for (FilterRequestDto.Filter clause : clauses) {
                if (clause == null || !isDeclaredFilterField(clause.field(), allowedFields)) {
                    return castError(badRequest("Invalid filters parameter",
                            "Unknown filter field: " + (clause == null ? null : clause.field())));
                }
            }
            filtersByKey.put(count.key(), count.filters());
        }
        return ResponseEntity.ok().cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE)
                .body(searchService.countProducts(vertical, edition, filtersByKey,
                        sameProductViewService.appliesToCards(joinedOffers, vertical)));
    }

    /**
     * Whether a vertical declares a filter field: a {@link FilterField}, a filter field of its capabilities, or the
     * other indexed form of one of them (ranking of a score, text value of a numeric attribute).
     *
     * @param field         filter field of the request, may be {@code null}
     * @param allowedFields {@link SearchService.SearchCapabilities#allowedFilters()} of the vertical
     */
    private static boolean isDeclaredFilterField(String field, Set<String> allowedFields) {
        if (!StringUtils.hasText(field)) {
            return false;
        }
        String mapping = field.trim();
        if (FilterField.fromFieldPath(mapping).isPresent() || allowedFields.contains(mapping)) {
            return true;
        }
        int leaf = mapping.lastIndexOf('.');
        if (mapping.startsWith(SCORE_FIELD_PREFIX) && mapping.endsWith(RANKING_SUFFIX)) {
            return allowedFields.contains(mapping.substring(0, leaf) + KEYWORD_VALUE_SUFFIX);
        }
        return mapping.startsWith(INDEXED_ATTRIBUTE_FIELD_PREFIX) && mapping.endsWith(KEYWORD_VALUE_SUFFIX)
                && allowedFields.contains(mapping.substring(0, leaf) + NUMERIC_VALUE_SUFFIX);
    }

    /**
     * Outcome of {@link #executeProductSearch}: either a validation error or the search response with the sort
     * that produced it.
     *
     * @param error validation error response, {@code null} on success
     * @param body  search response, {@code null} on error
     * @param sort  effective sort of the search, {@code null} on error
     */
    private record ProductSearchExecution(ResponseEntity<?> error, ProductSearchResponseDto body, Sort sort) {

        static ProductSearchExecution failure(ResponseEntity<?> error) {
            return new ProductSearchExecution(error, null, null);
        }
    }

    /**
     * Validate and run a product search shared by {@code POST /products} and {@code POST /products/cards}.
     *
     * @param page           requested page
     * @param include        DTO components to map, all when {@code null} or empty
     * @param verticalId     optional vertical identifier
     * @param query          optional free text query
     * @param edition language driving localisation
     * @param searchPayload  optional sort, aggregation and filter definitions
     * @param joinedOffers   whether to add the offers of the joined pages of each product
     * @param cards          whether the products are mapped to cards, which stand for their line where lines are on
     * @return the validation error (400, 404) or the search response and its effective sort
     */
    private ProductSearchExecution executeProductSearch(Pageable page, Set<String> include, String verticalId,
            String query, Edition edition, ProductSearchRequestDto searchPayload, boolean joinedOffers,
            boolean cards) {

        ResponseEntity<?> windowError = checkResultWindow(page.getPageNumber(), page.getPageSize());
        if (windowError != null) {
            return ProductSearchExecution.failure(windowError);
        }

        String normalizedVerticalId = StringUtils.hasText(verticalId) ? verticalId.trim() : null;

        if (StringUtils.hasText(normalizedVerticalId)) {
        	// We just check existence of vertical
        	if(verticalsConfigService.getConfigById(normalizedVerticalId) == null) {
        		LOGGER.warn("Vertical configuration not found for id='{}'", verticalId);
                return ProductSearchExecution.failure(ResponseEntity.notFound().build());
        	}
        }
        
        // Capabilities are used for Aggregation and Sort validation. 
        // We pass empty global fields as we don't need to validate filter fields anymore.
        SearchService.SearchCapabilities capabilities = searchService.buildSearchCapabilities(normalizedVerticalId, edition, List.of());
        Set<String> allowedSortMappings = capabilities.allowedSorts();

        // Preserve the legacy query-parameter and JSON sort inputs during the hotfix.
        Pageable effectivePageable = page;
        SortRequestDto sortDto = searchPayload == null ? null : searchPayload.sort();
        Validation<Pageable> sortValidation = sanitizeSort(page, sortDto, allowedSortMappings);
        if (sortValidation.hasError()) {
            LOGGER.warn("Sort validation failed for request: {}", sortDto);
            return ProductSearchExecution.failure(sortValidation.error());
        }
        effectivePageable = sortValidation.value();

        if (include != null) {
            for (String component : include) {
                try {
                    ProductDtoComponent.valueOf(component);
                } catch (IllegalArgumentException ex) {
                    LOGGER.warn("Invalid include parameter encountered: {}", component, ex);
                    return ProductSearchExecution.failure(badRequest("Invalid include parameter", "Unknown component: " + component));
                }
            }
        }

        AggregationRequestDto aggDto = searchPayload == null ? null : searchPayload.aggs();
        Validation<AggregationRequestDto> aggregationValidation = sanitizeAggregations(aggDto, normalizedVerticalId,
                capabilities.allowedAggregations());
        if (aggregationValidation.hasError()) {
            LOGGER.warn("Aggregation validation failed for request: {}", aggDto);
            return ProductSearchExecution.failure(aggregationValidation.error());
        }
        aggDto = aggregationValidation.value();

        FilterRequestDto filterDto = searchPayload == null ? null : searchPayload.filters();
        Validation<FilterRequestDto> filterValidation = sanitizeFilters(filterDto, normalizedVerticalId);
        if (filterValidation.hasError()) {
            LOGGER.warn("Filter validation failed for request: {}", filterDto);
            return ProductSearchExecution.failure(filterValidation.error());
        }
        filterDto = filterValidation.value();

        String normalizedQuery = StringUtils.hasText(query) ? query.trim() : null;
        Set<String> requestedComponents = include == null ? Set.of() : include;

        ProductSearchResponseDto body = searchService.searchProducts(effectivePageable, requestedComponents, aggDto,
                edition, normalizedVerticalId, normalizedQuery, filterDto,
                cards ? sameProductViewService.appliesToCards(joinedOffers, normalizedVerticalId)
                        : sameProductViewService.applies(joinedOffers, normalizedVerticalId));

        return new ProductSearchExecution(null, body, effectivePageable.getSort());
    }

    /**
     * Execute a lexical global search with optional filters and sort rules.
     *
     * <p>Error codes:</p>
     * <ul>
     *   <li><b>UNAUTHORIZED</b> – 401</li>
     *   <li><b>FORBIDDEN</b> – 403</li>
     *   <li><b>INTERNAL_ERROR</b> – 500</li>
     * </ul>
     */
    @PostMapping("/search")
    @Operation(
            summary = "Execute a global search",
            description = "Runs a lexical Elasticsearch search with optional filters and sorting. Results are ranked "
                    + "by text relevance, exact expression and number of offers. Unless the query names an accessory, "
                    + "accessories are demoted in the vertical groups and returned apart in accessoryResults; "
                    + "missing-vertical results only hold products with a fresh offer, an image and a readable title.",
            security = @SecurityRequirement(name = "bearer-jwt"),
            parameters = {
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Global search payload containing the query.",
                    required = true,
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = GlobalSearchRequestDto.class))
            ),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Search executed successfully",
                            headers = {
                            },
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = GlobalSearchResponseDto.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid request parameters, or missing-vertical page outside the result window ((pageNumber + 1) * pageSize > 10000)",
                            content = @Content(mediaType = "application/problem+json",
                                    schema = @Schema(implementation = ProblemDetail.class))),
                    @ApiResponse(responseCode = "401", description = "Authentication required"),
                    @ApiResponse(responseCode = "403", description = "Access forbidden"),
                    @ApiResponse(responseCode = "500", description = "Internal server error")
            }
    )
    public ResponseEntity<GlobalSearchResponseDto> globalSearch(
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition,
            @Parameter(description = JOINED_OFFERS)
            @RequestParam(name = "joinedOffers", defaultValue = "false") boolean joinedOffers,
            @RequestBody GlobalSearchRequestDto request) {
        LOGGER.info("Entering globalSearch(edition={}, request={})", edition, request);
        String query = request != null ? request.query() : null;
        FilterRequestDto filterDto = request != null ? request.filters() : null;
        SortRequestDto sortDto = request != null ? request.sort() : null;

        Validation<FilterRequestDto> filterValidation = sanitizeFilters(filterDto, null);
        if (filterValidation.hasError()) {
            LOGGER.warn("Filter validation failed for global search request: {}", filterDto);
            return castError(filterValidation.error());
        }
        filterDto = filterValidation.value();

        Set<String> allowedSortMappings = Arrays.stream(ProductDtoSortableFields.values())
                .map(ProductDtoSortableFields::getText)
                .collect(Collectors.toSet());
        Pageable globalPageable = PageRequest.of(0, 100);
        Validation<Pageable> sortValidation = sanitizeSort(globalPageable, sortDto, allowedSortMappings);
        if (sortValidation.hasError()) {
            LOGGER.warn("Sort validation failed for global search request: {}", sortDto);
            return castError(sortValidation.error());
        }

        // Build pageable for missing-vertical results with defaults
        int pageNumber = request != null && request.pageNumber() != null ? request.pageNumber() : 0;
        int pageSize = request != null && request.pageSize() != null ? request.pageSize() : 20;
        pageSize = Math.max(1, Math.min(pageSize, 100)); // Clamp between 1 and 100
        ResponseEntity<?> windowError = checkResultWindow(pageNumber, pageSize);
        if (windowError != null) {
            return castError(windowError);
        }
        Pageable missingVerticalPageable = PageRequest.of(pageNumber, pageSize);

        SearchService.GlobalSearchResult result = searchService.globalSearch(query, edition, filterDto,
                sortValidation.value().getSort(), missingVerticalPageable,
                sameProductViewService.applies(joinedOffers, null));

        List<GlobalSearchVerticalGroupDto> groups = result.verticalGroups().stream()
                .map(group -> new GlobalSearchVerticalGroupDto(
                        group.verticalId(),
                        group.results().stream().map(this::toDto).toList()))
                .toList();
        List<GlobalSearchResultDto> missingVerticalResults = result.missingVerticalResults().stream()
                .map(this::toDto)
                .toList();

        if (result.verticalCta() != null) {
            LOGGER.info("Vertical CTA found for query '{}': {}", query, result.verticalCta().verticalId());
        }

        GlobalSearchPageMetaDto pageMetaDto = new GlobalSearchPageMetaDto(
                result.missingVerticalPageNumber(),
                result.missingVerticalPageSize(),
                result.missingVerticalTotalElements(),
                (int) Math.min(result.missingVerticalTotalPages(),
                        apiProperties.maxReachablePages(result.missingVerticalPageSize())));

        List<GlobalSearchResultDto> accessoryResults = result.accessoryResults().stream()
                .map(this::toDto)
                .toList();

        GlobalSearchResponseDto body = new GlobalSearchResponseDto(groups,
                missingVerticalResults,
                pageMetaDto,
                toCategoryDto(result.verticalCta()),
                accessoryResults);
        return ResponseEntity.ok()
                .cacheControl(CacheControlConstants.FIVE_MINUTES_PUBLIC_CACHE)
                .body(body);
    }

    /**
     * Provide typeahead suggestions mixing vertical matches and product hits.
     *
     * @param query          free text value entered by the end user
     * @param edition localisation hint used for category lookup
     * @return category and product matches tailored for suggest usage
     */
    @GetMapping("/suggest")
    @Operation(
            summary = "Retrieve search suggestions",
            description = "Returns category matches resolved from an in-memory index and product hits fetched from Elasticsearch.",
            parameters = {
                    @Parameter(name = "query", in = ParameterIn.QUERY, required = true,
                            description = "Free-text fragment typed by the user.",
                            schema = @Schema(type = "string", example = "télév")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Suggestions generated successfully",
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = SearchSuggestResponseDto.class)),
                            headers = {
                            })
            }
    )
    public ResponseEntity<SearchSuggestResponseDto> suggest(
            @RequestParam(name = "query") String query,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition,
            @Parameter(description = JOINED_OFFERS)
            @RequestParam(name = "joinedOffers", defaultValue = "false") boolean joinedOffers) {
        LOGGER.info("Entering suggest(query='{}', edition={})", query, edition);
        SearchService.SuggestResult result = searchService.suggest(query, edition,
                sameProductViewService.applies(joinedOffers, null));

        List<SearchSuggestCategoryDto> categoryMatches = result.categoryMatches().stream()
                .map(this::toCategoryDto)
                .toList();
        List<SearchSuggestProductDto> productMatches = result.productMatches().stream()
                .map(this::toProductDto)
                .toList();

        SearchSuggestResponseDto body = new SearchSuggestResponseDto(categoryMatches, productMatches);
        return ResponseEntity.ok()
                .cacheControl(CacheControlConstants.FIVE_MINUTES_PUBLIC_CACHE)
                .body(body);
    }

    private SearchSuggestCategoryDto toCategoryDto(SearchService.CategorySuggestion suggestion) {
        if (suggestion == null) {
            return null;
        }
        return new SearchSuggestCategoryDto(suggestion.verticalId(), suggestion.imageSmall(),
                suggestion.verticalHomeTitle(), suggestion.verticalHomeUrl());
    }

    /**
     * Rejects pages outside the Elasticsearch result window before any search is issued.
     *
     * @return a 400 response, or {@code null} when the page is reachable
     */
    private ResponseEntity<?> checkResultWindow(int pageNumber, int pageSize) {
        if (apiProperties.isWithinResultWindow(pageNumber, pageSize)) {
            return null;
        }
        LOGGER.warn("Page outside the result window rejected: pageNumber={}, pageSize={}, maxResultWindow={}",
                pageNumber, pageSize, apiProperties.getMaxResultWindow());
        return badRequest("Page out of range", "pageNumber and pageSize must satisfy (pageNumber + 1) * pageSize <= "
                + apiProperties.getMaxResultWindow());
    }

    private ResponseEntity<?> badRequest(String title, String detail) {
        LOGGER.warn("Returning bad request ProblemDetail with title='{}', detail='{}'", title, detail);
        ProblemDetail pd = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        pd.setTitle(title);
        pd.setDetail(detail);
        return ResponseEntity.badRequest().body(pd);
    }

    @SuppressWarnings("unchecked")
    private <T> ResponseEntity<T> castError(ResponseEntity<?> error) {
        return (ResponseEntity<T>) error;
    }

    /**
     * Combine the base field list with the filters configured on the specified vertical.
     *
     * @param verticalId identifier of the vertical to resolve
     * @param fields     base list of field names already allowed globally
     * @return {@link ResponseEntity} wrapping the augmented list or {@code 404} if the vertical is unknown
     */
    private ResponseEntity<ProductFieldOptionsResponse> buildVerticalFieldsResponse(String verticalId,
            Edition edition, List<FieldMetadataDto> globalFields) {
        LOGGER.info(
                "Entering buildVerticalFieldsResponse(verticalId={}, edition={}, globalFieldCount={})",
                verticalId, edition, globalFields != null ? globalFields.size() : 0);
        // Logic moved to SearchService, but we need to resolve vertical config here if passing verticalId
        if (!StringUtils.hasText(verticalId)) {
             return ResponseEntity.ok(searchService.resolveVerticalFields(null, edition, globalFields));
        }
        VerticalConfig vConfig = verticalsConfigService.getConfigById(verticalId);
        if (vConfig == null) {
            LOGGER.warn("Vertical configuration not found for id='{}'", verticalId);
            return ResponseEntity.notFound().build();
        }
        ProductFieldOptionsResponse body = searchService.resolveVerticalFields(vConfig, edition, globalFields);
        if (body == null) {
            LOGGER.warn("No vertical configuration found for id='{}'", verticalId);
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(body);
    }



    /**
     * Validate and normalise the requested sort specification.
     */
    private Validation<Pageable> sanitizeSort(Pageable requestedPageable, SortRequestDto sortDto,
            Set<String> allowedSortMappings) {
        LOGGER.info("Entering sanitizeSort(requestedPageable={}, sortDto={}, allowedSortMappingsSize={})",
                requestedPageable, sortDto, allowedSortMappings != null ? allowedSortMappings.size() : 0);
        if (sortDto == null || sortDto.sorts() == null) {
            for (Sort.Order order : requestedPageable.getSort()) {
                if (!allowedSortMappings.contains(order.getProperty())) {
                    LOGGER.warn("Sort order property '{}' is not permitted", order.getProperty());
                    return Validation.error(badRequest("Invalid sort parameter",
                            "Unknown sort field: " + order.getProperty()));
                }
            }
            return Validation.ok(requestedPageable);
        }

        List<Sort.Order> orders = new ArrayList<>();
        for (SortRequestDto.SortOption option : sortDto.sorts()) {
            if (option == null || !StringUtils.hasText(option.field())) {
                LOGGER.warn("Sort option is missing a field definition: {}", option);
                return Validation.error(badRequest("Invalid sort parameter", "Sort field is mandatory"));
            }
            String mapping = option.field().trim();
            if (!allowedSortMappings.contains(mapping)) {
                LOGGER.warn("Sort field '{}' is not permitted", mapping);
                return Validation.error(badRequest("Invalid sort parameter", "Unknown sort field: " + mapping));
            }
            Sort.Direction direction = option.order() == SortRequestDto.SortOrder.desc
                    ? Sort.Direction.DESC
                    : Sort.Direction.ASC;
            orders.add(new Sort.Order(direction, mapping));
        }

        Sort sortSpec = orders.isEmpty() ? Sort.unsorted() : Sort.by(orders);
        Pageable sanitized = PageRequest.of(requestedPageable.getPageNumber(), requestedPageable.getPageSize(), sortSpec);
        return Validation.ok(sanitized);
    }

    /**
     * Validate aggregations and ensure they target authorised mappings.
     */
    private Validation<AggregationRequestDto> sanitizeAggregations(AggregationRequestDto aggregationRequest,
            String normalizedVerticalId, Set<String> allowedAggregationMappings) {
        LOGGER.info(
                "Entering sanitizeAggregations(aggregationRequest={}, normalizedVerticalId={}, allowedAggregationMappingsSize={})",
                aggregationRequest, normalizedVerticalId,
                allowedAggregationMappings != null ? allowedAggregationMappings.size() : 0);
        if (aggregationRequest == null) {
            return Validation.ok(null);
        }

        List<Agg> aggregations = aggregationRequest.aggs();
        if (aggregations == null || aggregations.isEmpty()) {
            if (normalizedVerticalId == null) {
                // Allow empty aggregations for global search (verticalId is null)
                // This enables the frontend to query /products without specific aggregations or vertical
                return Validation.ok(new AggregationRequestDto(List.of()));
            }
            return Validation.ok(new AggregationRequestDto(List.of()));
        }

        if (normalizedVerticalId == null) {
             LOGGER.debug("Aggregation request received without a verticalId - strictly checking against allowed global aggregations");
         }

        List<Agg> sanitized = new ArrayList<>();
        for (Agg aggregation : aggregations) {
            if (aggregation == null || !StringUtils.hasText(aggregation.field())) {
                LOGGER.warn("Aggregation entry is missing a field definition: {}", aggregation);
                return Validation.error(badRequest("Invalid aggregation parameter", "Aggregation field is mandatory"));
            }
            String mapping = aggregation.field().trim();
            // Allow aggregation on admin-only exclusion causes field regardless of vertical configuration
            if (!mapping.equals(ADMIN_EXCLUDED_CAUSES_FIELD) && !allowedAggregationMappings.contains(mapping)) {
                LOGGER.warn("Aggregation field '{}' is not permitted", mapping);
                return Validation.error(badRequest("Invalid aggregation parameter",
                        "Aggregation not permitted for field: " + mapping));
            }
            sanitized.add(new Agg(aggregation.name(), mapping, aggregation.type(), aggregation.min(), aggregation.max(),
                    aggregation.buckets(), aggregation.step()));
        }

        return Validation.ok(new AggregationRequestDto(List.copyOf(sanitized)));
    }

    /**
     * Validate filter clauses.
     */
    /**
     * Trims the filter fields and rejects the invalid ones.
     *
     * @param filterRequest filters of the request, may be {@code null}
     * @param verticalId    searched vertical; without it, a score or indexed attribute field is rejected: only vertical
     *                      indexes map them (ADR 0026, section 5)
     * @return the trimmed filters, or a 400 response
     */
    private Validation<FilterRequestDto> sanitizeFilters(FilterRequestDto filterRequest, String verticalId) {
        LOGGER.info("Entering sanitizeFilters(filterRequest={}, verticalId={})", filterRequest, verticalId);
        if (filterRequest == null) {
            return Validation.ok(null);
        }
        boolean vertical = StringUtils.hasText(verticalId);
        Validation<List<FilterRequestDto.Filter>> legacyValidation = sanitizeFilterList(filterRequest.filters(), vertical);
        if (legacyValidation.hasError()) {
            return Validation.error(legacyValidation.error());
        }

        Validation<List<FilterRequestDto.FilterGroup>> groupValidation = sanitizeFilterGroups(
                filterRequest.filterGroups(), vertical);
        if (groupValidation.hasError()) {
            return Validation.error(groupValidation.error());
        }

        return Validation.ok(new FilterRequestDto(legacyValidation.value(), groupValidation.value()));
    }

    private Validation<List<FilterRequestDto.FilterGroup>> sanitizeFilterGroups(
            List<FilterRequestDto.FilterGroup> filterGroups, boolean vertical) {
        if (filterGroups == null) {
            return Validation.ok(null);
        }

        List<FilterRequestDto.FilterGroup> sanitizedGroups = new ArrayList<>();
        for (FilterRequestDto.FilterGroup group : filterGroups) {
            if (group == null) {
                continue;
            }
            Validation<List<FilterRequestDto.Filter>> sanitizedMust = sanitizeFilterList(group.must(), vertical);
            if (sanitizedMust.hasError()) {
                return Validation.error(sanitizedMust.error());
            }
            Validation<List<FilterRequestDto.Filter>> sanitizedShould = sanitizeFilterList(group.should(), vertical);
            if (sanitizedShould.hasError()) {
                return Validation.error(sanitizedShould.error());
            }

            List<FilterRequestDto.Filter> must = sanitizedMust.value();
            List<FilterRequestDto.Filter> should = sanitizedShould.value();

            boolean hasMust = must != null && !must.isEmpty();
            boolean hasShould = should != null && !should.isEmpty();

            if (hasMust || hasShould) {
                sanitizedGroups.add(new FilterRequestDto.FilterGroup(
                        hasMust ? List.copyOf(must) : List.of(),
                        hasShould ? List.copyOf(should) : List.of()));
            }
        }

        return Validation.ok(sanitizedGroups.isEmpty() ? List.of() : List.copyOf(sanitizedGroups));
    }

    private Validation<List<FilterRequestDto.Filter>> sanitizeFilterList(List<FilterRequestDto.Filter> filters,
            boolean vertical) {
        if (filters == null) {
            return Validation.ok(null);
        }

        List<FilterRequestDto.Filter> sanitized = new ArrayList<>();
        for (FilterRequestDto.Filter filter : filters) {
            if (filter == null || !StringUtils.hasText(filter.field())) {
                LOGGER.warn("Filter entry is missing a field definition: {}", filter);
                return Validation.error(badRequest("Invalid filters parameter", "Filter field is mandatory"));
            }
            String mapping = filter.field().trim();
            if (!vertical && (mapping.startsWith(SCORE_FIELD_PREFIX) || mapping.startsWith(INDEXED_ATTRIBUTE_FIELD_PREFIX))) {
                LOGGER.warn("Filter on {} without vertical rejected", mapping);
                return Validation.error(badRequest("Invalid filters parameter",
                        "Filter field requires a verticalId: " + mapping));
            }
            sanitized.add(new FilterRequestDto.Filter(mapping, filter.operator(), filter.terms(), filter.min(), filter.max(),
                    filter.minExclusive(), filter.maxExclusive()));
        }
        return Validation.ok(sanitized.isEmpty() ? List.of() : List.copyOf(sanitized));
    }



    private record Validation<T>(T value, ResponseEntity<?> error) {

        static <T> Validation<T> ok(T value) {
            return new Validation<>(value, null);
        }

        static <T> Validation<T> error(ResponseEntity<?> error) {
            return new Validation<>(null, error);
        }

        boolean hasError() {
            return error != null;
        }
    }


    private String determineGlobalFilterValueType(AllowedGlobalFilters field) {
        LOGGER.info("Entering determineGlobalFilterValueType(field={})", field);
        return field.valueType() == FilterValueType.numeric ? VALUE_TYPE_NUMERIC : VALUE_TYPE_TEXT;
    }

    private String determineSortableValueType(ProductDtoSortableFields field) {
        LOGGER.info("Entering determineSortableValueType(field={})", field);
        return switch (field) {
        case price, offersCount -> VALUE_TYPE_NUMERIC;
		case brand -> VALUE_TYPE_TEXT;
		default -> throw new IllegalArgumentException("Unexpected value: " + field);
        };
    }

    private String determineFilterValueType(ProductDtoFilterFields field) {
        LOGGER.info("Entering determineFilterValueType(field={})", field);
        FilterValueType delegateType = field.getDelegate().valueType();
        return delegateType == FilterValueType.numeric ? VALUE_TYPE_NUMERIC : VALUE_TYPE_TEXT;
    }

    /**
     * Map a global search hit to the API DTO.
     *
     * @param hit hit returned by the search service
     * @return mapped global search result DTO
     */
    private GlobalSearchResultDto toDto(GlobalSearchHit hit) {
        return new GlobalSearchResultDto(hit.product(), hit.score());
    }

    /**
     * Map a product suggestion hit to its DTO representation.
     *
     * @param hit suggestion hit returned by the search service
     * @return mapped product suggestion DTO
     */
    private SearchSuggestProductDto toProductDto(SearchService.ProductSuggestHit hit) {
        return new SearchSuggestProductDto(hit.model(), hit.brand(), hit.gtin(), hit.coverImagePath(), hit.verticalId(),
                hit.ecoscoreValue(), hit.bestPrice(), hit.bestPriceCurrency(), hit.score(), hit.displayName());
    }

    /**
     * Return high level information for a product.
     *
     * <p>Error codes:</p>
     * <ul>
     *   <li><b>INVALID_GTIN</b> – 400</li>
     *   <li><b>UNAUTHORIZED</b> – 401</li>
     *   <li><b>FORBIDDEN</b> – 403</li>
     *   <li><b>NOT_FOUND</b> – 404</li>
     *   <li><b>INTERNAL_ERROR</b> – 500</li>
     * </ul>
     */
    @GetMapping("/{gtin}")
    @Operation(
            summary = "Get product view",
            description = "Return high-level product information, aggregated scores, datasource favicons and offers.",
            security = @SecurityRequirement(name = "bearer-jwt"),
            parameters = {
                    @Parameter(name = "gtin",
                            description = "Global Trade Item Number (8–14 digit numeric code)",
                            example = "8806095491998",
                            required = true,
                            schema = @Schema(type = "integer", format = "int64", minimum = "0")),
                    @Parameter(
                            name        = "include",
                            in          = ParameterIn.QUERY,
                            description = "Components to include in the response (repeatable parameter)",
                            array       = @ArraySchema(
                                schema = @Schema(implementation = ProductDtoComponent.class)
                            )
                        ),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Product found",
                                    content = @Content(mediaType = "application/json",
                                            schema = @Schema(implementation = ProductDto.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid GTIN or include parameter"),
                    @ApiResponse(responseCode = "401", description = "Authentication required"),
                    @ApiResponse(responseCode = "403", description = "Access forbidden"),
                    @ApiResponse(responseCode = "404", description = "Product not found"),
                    @ApiResponse(responseCode = "500", description = "Internal server error")
            }
    )
    public ResponseEntity<ProductDto> product(@PathVariable Long gtin,
                                                   @RequestParam(required = false)
                                                   Set<String> include,
                                                   @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition,
                                                   @Parameter(description = PAGE_JOINED_OFFERS)
                                                   @RequestParam(name = "joinedOffers", defaultValue = "false") boolean joinedOffers) throws ResourceNotFoundException {
        LOGGER.info("Entering product(gtin={}, include={}, edition={}, joinedOffers={})", gtin, include, edition,
                joinedOffers);
        ProductDto body = service.getProduct(gtin, include, edition, joinedOffers);



        return ResponseEntity.ok()
                .cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE)
                .body(body);
    }

    /**
     * The calculation file of the ImpactScore of a product, as a download (GOU-5825).
     *
     * @param gtin    GTIN of the product
     * @param edition edition of the site, for the names and the units
     * @return the file, as an attachment
     * @throws ResourceNotFoundException when the product does not exist or its score has no detail
     */
    @GetMapping("/{gtin}/impact-score-calculation")
    @Operation(
            summary = "Download the ImpactScore calculation of a product",
            description = "Everything needed to compute the ImpactScore of the product again: its values, the scale "
                    + "and the weight of each criterion, and the rule. Only in methodology version 3, for a score "
                    + "that its criteria explain: the same condition as impactScore.criteria of the product. Sent as "
                    + "an attachment named impact-score-{gtin}.json.",
            security = @SecurityRequirement(name = "bearer-jwt"),
            parameters = {
                    @Parameter(name = "gtin",
                            description = "Global Trade Item Number (8–14 digit numeric code)",
                            example = "8806095491998",
                            required = true,
                            schema = @Schema(type = "integer", format = "int64", minimum = "0")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Calculation file",
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = ImpactScoreCalculationDto.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid GTIN"),
                    @ApiResponse(responseCode = "401", description = "Authentication required"),
                    @ApiResponse(responseCode = "403", description = "Access forbidden"),
                    @ApiResponse(responseCode = "404", description = "Product not found, not rated, not in methodology "
                            + "version 3, or with a score that has no detail"),
                    @ApiResponse(responseCode = "500", description = "Internal server error")
            }
    )
    public ResponseEntity<ImpactScoreCalculationDto> impactScoreCalculation(@PathVariable Long gtin,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition)
            throws ResourceNotFoundException {
        LOGGER.info("Entering impactScoreCalculation(gtin={}, edition={})", gtin, edition);
        ImpactScoreCalculationDto body = service.getImpactScoreCalculation(gtin, edition);
        return ResponseEntity.ok()
                .cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("impact-score-" + gtin + ".json").build().toString())
                .body(body);
    }

}
