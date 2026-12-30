package org.open4goods.mcpserver.client;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.open4goods.mcpserver.client.dto.FrontApiDtos.CategoriesStats;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CategoryDetails;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.FieldOptions;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Filter;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.FilterRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.GlobalSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.GlobalSearchResponse;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ImpactScoreStats;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchResponse;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.exception.InvalidInputException;
import org.open4goods.mcpserver.exception.NotFoundException;
import org.open4goods.mcpserver.exception.UnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * HTTP client of the front-api endpoints used by the MCP tools.
 *
 * <p>Every call names the {@link Edition} of the tool call and the smallest set of product facets that the tools
 * need. front-api stays the only owner of the data: it applies the offer freshness rules and builds the affiliation
 * tokens. The caches have the edition in their key, as an argument of the cached method.</p>
 *
 * <p>front-api also lists the products offered in France only in the other editions, as the site does. The searches
 * leave them out ({@link #ACTIVE_OFFER}), {@link #searchCohort} aside.</p>
 *
 * <p>Every call goes through a bulkhead ({@code mcp.bulkhead.*}): at most {@code max-concurrent-calls} front-api
 * calls run at once, from the public and the internal listener alike, and a call that waits longer than
 * {@code acquire-timeout} for a permit fails at once as unavailable. A cache hit takes no permit.</p>
 *
 * <p>Failures become agent-facing errors: HTTP 413 and 414 an input error (too large), 404 a not found error (an
 * empty result for the lookups), anything else unavailable. A 400 or 422 is a contract bug of mcp-server, which
 * builds every validated parameter from constants or checked ids: it is logged at ERROR and shown as an internal
 * error. Logs name the operation, the status and the exception classes only: the messages hold the request URI,
 * which may carry the agent's text.</p>
 */
@Component
public class FrontApiClient {

    /** Facets of a product sheet. */
    public static final String PRODUCT_INCLUDE = "base,identity,names,scores,eprel,offers,attributes";

    /** Smallest facet, for searches read for their counts or aggregations only (no include maps every facet). */
    public static final String COUNT_INCLUDE = "base";

    /** Facets of a search read for the offer prices of its products. */
    public static final String OFFERS_INCLUDE = "base,offers";

    /** Facets of a search read for the ImpactScore of its products. */
    public static final String SCORES_INCLUDE = "base,scores";

    /** Products with an offer indexed on the market of the edition: front-api reads the field for that market. */
    public static final Filter ACTIVE_OFFER = new Filter("offersCount", "range", null, 1.0, null);

    private static final Logger LOGGER = LoggerFactory.getLogger(FrontApiClient.class);

    private final RestClient restClient;
    private final Semaphore permits;
    private final long acquireTimeoutNanos;

    /**
     * @param frontApiRestClient client preconfigured with the front-api base URL and the shared token
     * @param properties         server settings ({@code mcp.bulkhead.*})
     */
    public FrontApiClient(RestClient frontApiRestClient, McpServerProperties properties) {
        this.restClient = frontApiRestClient;
        McpServerProperties.Bulkhead bulkhead = properties.getBulkhead();
        if (bulkhead.getMaxConcurrentCalls() <= 0) {
            throw new IllegalStateException("mcp.bulkhead.max-concurrent-calls must be at least 1");
        }
        this.permits = new Semaphore(bulkhead.getMaxConcurrentCalls(), true);
        Duration timeout = bulkhead.getAcquireTimeout();
        this.acquireTimeoutNanos = timeout == null || timeout.isNegative() ? 0 : timeout.toNanos();
    }

    /**
     * Lists the enabled categories (verticals). An empty answer is not cached.
     *
     * @param edition edition of the call
     * @return enabled categories, possibly empty
     */
    @Cacheable(value = "categories", unless = "#result.isEmpty()")
    public List<Category> categories(Edition edition) {
        List<Category> categories = call("categories", () -> restClient.get()
                .uri(uri -> uri.path("/category")
                        .queryParam("edition", edition.tag())
                        .queryParam("onlyEnabled", true)
                        .build())
                .retrieve()
                .body(new ParameterizedTypeReference<List<Category>>() {
                }));
        return categories == null ? List.of() : categories;
    }

    /**
     * Reads the configuration of one category. An unknown category is not cached.
     *
     * @param edition edition of the call
     * @param categoryId vertical identifier
     * @return the category, empty when front-api does not know it
     */
    @Cacheable(value = "categoryDetails", unless = "#result == null")
    public Optional<CategoryDetails> category(Edition edition, String categoryId) {
        return callOptional("category", () -> restClient.get()
                .uri(uri -> uri.path("/category/{id}").queryParam("edition", edition.tag()).build(categoryId))
                .retrieve()
                .body(CategoryDetails.class));
    }

    /**
     * Reads one product.
     *
     * @param edition edition of the call
     * @param gtin product GTIN
     * @return the product, empty when front-api does not know it
     */
    public Optional<Product> product(Edition edition, long gtin) {
        return callOptional("product", () -> restClient.get()
                .uri(uri -> uri.path("/products/{gtin}")
                        .queryParam("include", PRODUCT_INCLUDE)
                        .queryParam("edition", edition.tag())
                        .build(gtin))
                .retrieve()
                .body(Product.class));
    }

    /**
     * Searches products inside one category, as product cards ({@code POST /products/cards}): the search of
     * {@code POST /products}, but each product carries what a listing shows only, among which the indexed attributes
     * of the vertical's popular attributes and filters (capacity, diagonal...) without their sourcing.
     *
     * @param edition edition of the call
     * @param categoryId vertical identifier
     * @param query      optional free text
     * @param request    sort and filters
     * @param size       page size
     * @return the matching products, possibly empty
     */
    public List<Product> searchInCategory(Edition edition, String categoryId, String query,
            ProductSearchRequest request, int size) {
        return searchInCategory(edition, categoryId, query, request, 0, size);
    }

    /**
     * One page of {@link #searchInCategory(Edition, String, String, ProductSearchRequest, int)}.
     *
     * @param edition edition of the call
     * @param categoryId vertical identifier
     * @param query      optional free text
     * @param request    sort and filters
     * @param pageNumber zero-based page; {@code (pageNumber + 1) * size} must stay within 10000
     * @param size       page size
     * @return the matching products of the page, possibly empty
     */
    public List<Product> searchInCategory(Edition edition, String categoryId, String query,
            ProductSearchRequest request, int pageNumber, int size) {
        return search("searchCards", "/products/cards", edition, categoryId, query, onMarket(edition, request), null,
                pageNumber, size).data();
    }

    /**
     * Searches products inside one category and returns the whole page: products, total and aggregations.
     *
     * <p>front-api only lists products with a recent offer that are not excluded, whatever the filters.</p>
     *
     * @param edition edition of the call
     * @param categoryId vertical identifier
     * @param query      optional free text
     * @param request    sort, aggregations and filters
     * @param include    product facets to map
     * @param pageNumber zero-based page; {@code (pageNumber + 1) * pageSize} must stay within 10000
     * @param pageSize   page size, at least 1
     * @return the page, never {@code null}
     */
    public ProductSearchResponse searchProducts(Edition edition, String categoryId, String query,
            ProductSearchRequest request, String include, int pageNumber, int pageSize) {
        return search("searchProducts", "/products", edition, categoryId, query, onMarket(edition, request), include,
                pageNumber, pageSize);
    }

    /**
     * {@link #searchProducts} without the market filter: the products front-api lists in the edition, those offered in
     * France only included. For the ImpactScore figures, which are not per market.
     *
     * @param edition    edition of the call
     * @param categoryId vertical identifier
     * @param request    sort, aggregations and filters
     * @param include    product facets to map
     * @param pageNumber zero-based page
     * @param pageSize   page size, at least 1
     * @return the page, never {@code null}
     */
    public ProductSearchResponse searchCohort(Edition edition, String categoryId, ProductSearchRequest request,
            String include, int pageNumber, int pageSize) {
        return search("searchCohort", "/products", edition, categoryId, null, request, include, pageNumber, pageSize);
    }

    private static ProductSearchRequest onMarket(Edition edition, ProductSearchRequest request) {
        return new ProductSearchRequest(request.sort(), request.aggs(), onMarket(edition, request.filters()));
    }

    /**
     * Adds {@link #ACTIVE_OFFER} for a market other than France, where front-api already lists the products with a
     * French offer only.
     */
    private static FilterRequest onMarket(Edition edition, FilterRequest request) {
        List<Filter> filters = request == null || request.filters() == null ? List.of() : request.filters();
        if (edition == Edition.FR_FR || filters.contains(ACTIVE_OFFER)) {
            return request;
        }
        List<Filter> onMarket = new ArrayList<>(filters);
        onMarket.add(ACTIVE_OFFER);
        return new FilterRequest(onMarket);
    }

    /**
     * Runs {@code POST /products} or {@code POST /products/cards}, which share their parameters but the include.
     */
    private ProductSearchResponse search(String operation, String path, Edition edition, String categoryId,
            String query, ProductSearchRequest request, String include, int pageNumber, int pageSize) {
        ProductSearchResponse response = call(operation, () -> restClient.post()
                .uri(uri -> {
                    Map<String, Object> variables = new HashMap<>();
                    variables.put("verticalId", categoryId);
                    uri.path(path).queryParam("verticalId", "{verticalId}");
                    if (include != null) {
                        uri.queryParam("include", include);
                    }
                    uri.queryParam("edition", edition.tag())
                            .queryParam("pageNumber", pageNumber)
                            .queryParam("pageSize", pageSize);
                    if (query != null && !query.isBlank()) {
                        // A URI variable, encoded as a value: braces in the agent's text are not a template.
                        uri.queryParam("query", "{query}");
                        variables.put("query", query);
                    }
                    return uri.build(variables);
                })
                .body(request)
                .retrieve()
                .body(ProductSearchResponse.class));
        return response == null ? new ProductSearchResponse(null, null) : response;
    }

    /**
     * Reads the filterable fields of a category, as the site's filter panel does. An unknown vertical is not
     * cached.
     *
     * @param edition edition of the call
     * @param categoryId vertical identifier
     * @return the fields, empty when front-api does not know the vertical
     */
    @Cacheable(value = "filterFields", unless = "#result == null")
    public Optional<FieldOptions> filterFields(Edition edition, String categoryId) {
        return callOptional("filterFields", () -> restClient.get()
                .uri(uri -> uri.path("/products/fields/filters/{id}").queryParam("edition", edition.tag())
                        .build(categoryId))
                .retrieve()
                .body(FieldOptions.class));
    }

    /**
     * Reads the measured ImpactScore figures of a category (its method page).
     *
     * @param edition edition of the call
     * @param categoryId vertical identifier
     * @return the figures, empty when the vertical is unknown or has no ImpactScore
     */
    public Optional<ImpactScoreStats> impactScoreStats(Edition edition, String categoryId) {
        return callOptional("impactScoreStats", () -> restClient.get()
                .uri(uri -> uri.path("/category/{id}/impact-score-stats").queryParam("edition", edition.tag())
                        .build(categoryId))
                .retrieve()
                .body(ImpactScoreStats.class));
    }

    /**
     * Reads the catalogue counts of every enabled category. An empty answer is not cached.
     *
     * @param edition edition of the call
     * @return the counts, never {@code null}
     */
    @Cacheable(value = "categoriesStats", unless = "#result.detailedStats() == null")
    public CategoriesStats categoriesStats(Edition edition) {
        CategoriesStats stats = call("categoriesStats", () -> restClient.get()
                .uri(uri -> uri.path("/stats/categories").queryParam("edition", edition.tag()).build())
                .retrieve()
                .body(CategoriesStats.class));
        return stats == null ? new CategoriesStats(null) : stats;
    }

    /**
     * Runs the site-wide search (the {@code /rechercher} page).
     *
     * @param edition edition of the call
     * @param request query, filters, sort and page
     * @return the grouped results
     */
    public GlobalSearchResponse globalSearch(Edition edition, GlobalSearchRequest request) {
        GlobalSearchRequest onMarket = new GlobalSearchRequest(request.query(), onMarket(edition, request.filters()),
                request.sort(), request.pageNumber(), request.pageSize());
        return call("globalSearch", () -> restClient.post()
                .uri(uri -> uri.path("/products/search").queryParam("edition", edition.tag()).build())
                .body(onMarket)
                .retrieve()
                .body(GlobalSearchResponse.class));
    }

    /**
     * Runs a lookup whose 404 means "unknown": it becomes an empty result.
     */
    private <T> Optional<T> callOptional(String operation, Supplier<T> request) {
        try {
            return Optional.ofNullable(call(operation, request));
        }
        catch (NotFoundException exception) {
            return Optional.empty();
        }
    }

    /**
     * Runs one front-api call inside the bulkhead and maps its failure to an agent-facing error.
     */
    private <T> T call(String operation, Supplier<T> request) {
        acquire(operation);
        try {
            return request.get();
        }
        catch (RestClientResponseException exception) {
            throw mapStatus(operation, exception.getStatusCode().value(), exception);
        }
        catch (ResourceAccessException exception) {
            LOGGER.warn("front-api call '{}' failed: {}", operation, classes(exception));
            throw new UnavailableException(UnavailableException.UNAVAILABLE);
        }
        catch (RestClientException exception) {
            // An unreadable body: the JSON contract of front-api changed.
            LOGGER.error("front-api call '{}' failed: {}", operation, classes(exception));
            throw new UnavailableException(UnavailableException.UNAVAILABLE);
        }
        finally {
            permits.release();
        }
    }

    private void acquire(String operation) {
        boolean acquired;
        try {
            acquired = permits.tryAcquire(acquireTimeoutNanos, TimeUnit.NANOSECONDS);
        }
        catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            acquired = false;
        }
        if (!acquired) {
            LOGGER.warn("front-api call '{}' refused: every bulkhead permit is taken", operation);
            throw new UnavailableException(UnavailableException.BUSY);
        }
    }

    private static RuntimeException mapStatus(String operation, int status, RestClientResponseException exception) {
        switch (status) {
            case 413, 414 -> {
                LOGGER.warn("front-api call '{}' refused the input as too large: HTTP {}", operation, status);
                return new InvalidInputException(InvalidInputException.REJECTED_BY_FRONT_API);
            }
            case 400, 422 -> {
                // Every parameter front-api validates is built here from constants or checked ids: a contract bug.
                LOGGER.error("front-api call '{}' rejected a request built by mcp-server: HTTP {}", operation, status);
                return new UnavailableException(UnavailableException.INTERNAL);
            }
            case 404 -> {
                return new NotFoundException(NotFoundException.UNKNOWN_TO_FRONT_API);
            }
            case 401, 403 -> {
                LOGGER.error("front-api call '{}' was denied: HTTP {}, check mcp.shared-token", operation, status);
                return new UnavailableException(UnavailableException.UNAVAILABLE);
            }
            default -> {
                if (status == 429 || status >= 500) {
                    LOGGER.warn("front-api call '{}' failed: HTTP {}", operation, status);
                }
                else {
                    LOGGER.error("front-api call '{}' failed: unexpected HTTP {} ({})", operation, status,
                            classes(exception));
                }
                return new UnavailableException(UnavailableException.UNAVAILABLE);
            }
        }
    }

    /**
     * @param exception a failure
     * @return the class names of the exception and of its causes, without their messages
     */
    static String classes(Throwable exception) {
        StringBuilder names = new StringBuilder(exception.getClass().getSimpleName());
        Throwable cause = exception.getCause();
        for (int depth = 0; cause != null && depth < 5; depth++, cause = cause.getCause()) {
            names.append(" < ").append(cause.getClass().getSimpleName());
        }
        return names.toString();
    }
}
