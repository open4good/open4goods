package org.open4goods.mcpserver.client;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.open4goods.mcpserver.client.dto.FrontApiDtos.CategoriesStats;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CategoryDetails;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CommercialEvent;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.FieldOptions;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.GlobalSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.GlobalSearchResponse;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ImpactScoreStats;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * HTTP client of the front-api endpoints used by the MCP tools.
 *
 * <p>Every call asks for French content ({@code domainLanguage=fr}) and the smallest set of product
 * facets that the tools need. front-api stays the only owner of the data: it applies the offer
 * freshness rules and builds the affiliation tokens.</p>
 */
@Component
public class FrontApiClient {

    /** Facets of a product sheet. */
    public static final String PRODUCT_INCLUDE = "base,identity,names,scores,eprel,offers,attributes";

    /** Facets of a search result: no EPREL block, to keep the pages small. */
    public static final String SEARCH_INCLUDE = "base,identity,names,scores,offers";

    /** Smallest facet, for searches read for their counts or aggregations only (no include maps every facet). */
    public static final String COUNT_INCLUDE = "base";

    /** Facets of a search read for the offer prices of its products. */
    public static final String OFFERS_INCLUDE = "base,offers";

    /** Facets of a search read for the ImpactScore of its products. */
    public static final String SCORES_INCLUDE = "base,scores";

    private static final Logger LOGGER = LoggerFactory.getLogger(FrontApiClient.class);
    private static final String LANGUAGE = "fr";

    private final RestClient restClient;

    /**
     * @param frontApiRestClient client preconfigured with the front-api base URL and the shared token
     */
    public FrontApiClient(RestClient frontApiRestClient) {
        this.restClient = frontApiRestClient;
    }

    /**
     * Lists the enabled categories (verticals).
     *
     * @return enabled categories, possibly empty
     */
    @Cacheable("categories")
    public List<Category> categories() {
        return call("categories", () -> restClient.get()
                .uri(uri -> uri.path("/category")
                        .queryParam("domainLanguage", LANGUAGE)
                        .queryParam("onlyEnabled", true)
                        .build())
                .retrieve()
                .body(new ParameterizedTypeReference<List<Category>>() {
                }));
    }

    /**
     * Reads the configuration of one category.
     *
     * @param categoryId vertical identifier
     * @return the category, empty when front-api does not know it
     */
    @Cacheable("categoryDetails")
    public Optional<CategoryDetails> category(String categoryId) {
        return callOptional("category", () -> restClient.get()
                .uri(uri -> uri.path("/category/{id}").queryParam("domainLanguage", LANGUAGE).build(categoryId))
                .retrieve()
                .body(CategoryDetails.class));
    }

    /**
     * Reads one product.
     *
     * @param gtin product GTIN
     * @return the product, empty when front-api does not know it
     */
    public Optional<Product> product(long gtin) {
        return callOptional("product", () -> restClient.get()
                .uri(uri -> uri.path("/products/{gtin}")
                        .queryParam("include", PRODUCT_INCLUDE)
                        .queryParam("domainLanguage", LANGUAGE)
                        .build(gtin))
                .retrieve()
                .body(Product.class));
    }

    /**
     * Searches products inside one category.
     *
     * @param categoryId vertical identifier
     * @param query      optional free text
     * @param request    sort and filters
     * @param size       page size
     * @return the matching products, possibly empty
     */
    public List<Product> searchInCategory(String categoryId, String query, ProductSearchRequest request, int size) {
        return searchProducts(categoryId, query, request, SEARCH_INCLUDE, 0, size).data();
    }

    /**
     * Searches products inside one category and returns the whole page: products, total and aggregations.
     *
     * <p>front-api only lists products with a recent offer that are not excluded, whatever the filters.</p>
     *
     * @param categoryId vertical identifier
     * @param query      optional free text
     * @param request    sort, aggregations and filters
     * @param include    product facets to map
     * @param pageNumber zero-based page; {@code (pageNumber + 1) * pageSize} must stay within 10000
     * @param pageSize   page size, at least 1
     * @return the page, never {@code null}
     */
    public ProductSearchResponse searchProducts(String categoryId, String query, ProductSearchRequest request,
            String include, int pageNumber, int pageSize) {
        ProductSearchResponse response = call("searchProducts", () -> restClient.post()
                .uri(uri -> {
                    uri.path("/products")
                            .queryParam("verticalId", categoryId)
                            .queryParam("include", include)
                            .queryParam("domainLanguage", LANGUAGE)
                            .queryParam("pageNumber", pageNumber)
                            .queryParam("pageSize", pageSize);
                    if (query != null && !query.isBlank()) {
                        uri.queryParam("query", query);
                    }
                    return uri.build();
                })
                .body(request)
                .retrieve()
                .body(ProductSearchResponse.class));
        return response == null ? new ProductSearchResponse(null, null) : response;
    }

    /**
     * Reads the filterable fields of a category, as the site's filter panel does.
     *
     * @param categoryId vertical identifier
     * @return the fields, empty when front-api does not know the vertical
     */
    @Cacheable("filterFields")
    public Optional<FieldOptions> filterFields(String categoryId) {
        return callOptional("filterFields", () -> restClient.get()
                .uri(uri -> uri.path("/products/fields/filters/{id}").queryParam("domainLanguage", LANGUAGE)
                        .build(categoryId))
                .retrieve()
                .body(FieldOptions.class));
    }

    /**
     * Reads the measured ImpactScore figures of a category (its method page).
     *
     * @param categoryId vertical identifier
     * @return the figures, empty when the vertical is unknown or has no ImpactScore
     */
    public Optional<ImpactScoreStats> impactScoreStats(String categoryId) {
        return callOptional("impactScoreStats", () -> restClient.get()
                .uri(uri -> uri.path("/category/{id}/impact-score-stats").queryParam("domainLanguage", LANGUAGE)
                        .build(categoryId))
                .retrieve()
                .body(ImpactScoreStats.class));
    }

    /**
     * Reads the catalogue counts of every enabled category.
     *
     * @return the counts, never {@code null}
     */
    @Cacheable("categoriesStats")
    public CategoriesStats categoriesStats() {
        CategoriesStats stats = call("categoriesStats", () -> restClient.get()
                .uri(uri -> uri.path("/stats/categories").queryParam("domainLanguage", LANGUAGE).build())
                .retrieve()
                .body(CategoriesStats.class));
        return stats == null ? new CategoriesStats(null) : stats;
    }

    /**
     * Runs the site-wide search (the {@code /rechercher} page).
     *
     * @param request query, filters, sort and page
     * @return the grouped results
     */
    public GlobalSearchResponse globalSearch(GlobalSearchRequest request) {
        return call("globalSearch", () -> restClient.post()
                .uri(uri -> uri.path("/products/search").queryParam("domainLanguage", LANGUAGE).build())
                .body(request)
                .retrieve()
                .body(GlobalSearchResponse.class));
    }

    /**
     * Lists the commercial events (sales, Black Friday...).
     *
     * @return the events, possibly empty
     */
    @Cacheable("commercialEvents")
    public List<CommercialEvent> commercialEvents() {
        List<CommercialEvent> events = call("commercialEvents", () -> restClient.get()
                .uri(uri -> uri.path("/commercial-events").queryParam("domainLanguage", LANGUAGE).build())
                .retrieve()
                .body(new ParameterizedTypeReference<List<CommercialEvent>>() {
                }));
        return events == null ? List.of() : events;
    }

    private <T> T call(String operation, Supplier<T> request) {
        try {
            return request.get();
        }
        catch (RestClientException exception) {
            LOGGER.warn("front-api call '{}' failed", operation, exception);
            throw new FrontApiUnavailableException();
        }
    }

    private <T> Optional<T> callOptional(String operation, Supplier<T> request) {
        try {
            return Optional.ofNullable(request.get());
        }
        catch (HttpClientErrorException exception) {
            if (exception.getStatusCode() == HttpStatus.NOT_FOUND || exception.getStatusCode() == HttpStatus.BAD_REQUEST) {
                return Optional.empty();
            }
            LOGGER.warn("front-api call '{}' failed", operation, exception);
            throw new FrontApiUnavailableException();
        }
        catch (RestClientException exception) {
            LOGGER.warn("front-api call '{}' failed", operation, exception);
            throw new FrontApiUnavailableException();
        }
    }
}
