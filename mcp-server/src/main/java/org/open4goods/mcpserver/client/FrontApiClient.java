package org.open4goods.mcpserver.client;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CategoryDetails;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CommercialEvent;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.GlobalSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.GlobalSearchResponse;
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
    public static final String PRODUCT_INCLUDE = "base,identity,names,scores,eprel,offers";

    /** Facets of a search result: no EPREL block, to keep the pages small. */
    public static final String SEARCH_INCLUDE = "base,identity,names,scores,offers";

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
        ProductSearchResponse response = call("searchInCategory", () -> restClient.post()
                .uri(uri -> {
                    uri.path("/products")
                            .queryParam("verticalId", categoryId)
                            .queryParam("include", SEARCH_INCLUDE)
                            .queryParam("domainLanguage", LANGUAGE)
                            .queryParam("pageNumber", 0)
                            .queryParam("pageSize", size);
                    if (query != null && !query.isBlank()) {
                        uri.queryParam("query", query);
                    }
                    return uri.build();
                })
                .body(request)
                .retrieve()
                .body(ProductSearchResponse.class));
        if (response == null || response.products() == null || response.products().data() == null) {
            return List.of();
        }
        return response.products().data();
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
