package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolInputs.SearchQuery;
import org.open4goods.mcpserver.dto.ToolResults.ProductSummary;
import org.open4goods.mcpserver.dto.ToolResults.SearchResult;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The two heaviest answers on beta-like fixtures: {@code list_categories} (the 7 categories as beta lists them) and
 * {@code search_products} with 20 products and their links (beta's top 20 dishwashers of 2026-11-28, affiliation
 * tokens of beta's length, generated). Prints their size in bytes ({@code PAYLOAD} lines) for the pull requests.
 */
class BetaLikeFixturesTest {

    private static final String FRONT = "http://front";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private MockRestServiceServer server;
    private EcoProductService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(FRONT);
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        McpServerProperties properties = new McpServerProperties();
        properties.setSiteBaseUrl("https://nudger.fr");
        FrontApiClient client = new FrontApiClient(builder.build(), properties);
        LinkService links = new LinkService(properties);
        CategoryCatalogService catalog = new CategoryCatalogService(client, links);
        service = new EcoProductService(client, catalog, new CategoryFilterService(client, catalog),
                new ProductViewMapper(links), links, properties);
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/category?")))
                .andRespond(withSuccess(fixture("categories-beta.json"), MediaType.APPLICATION_JSON));
    }

    @Test
    void listCategoriesSize() {
        int bytes = bytes(service.listCategories());

        System.out.println("PAYLOAD list_categories " + bytes);
        assertThat(bytes).isPositive();
    }

    @Test
    void twentyProductsWithLinksSize() {
        int bytes = bytes(searchTopDishwashers());

        System.out.println("PAYLOAD search_products_20_links " + bytes);
        assertThat(bytes).isPositive();
    }

    @Test
    void capacityShowsTheCompactDishwashersAtTheTopWithoutReorderingThem() {
        SearchResult result = searchTopDishwashers();

        // front-api's order, untouched: the capacity is shown, never used to rank.
        JsonNode page = jsonMapper.readTree(fixture("search-dishwasher-20.json"));
        List<Long> frontApiOrder = page.path("products").path("data").valueStream()
                .map(product -> product.path("gtin").asLong())
                .toList();
        assertThat(result.products()).extracting(ProductSummary::gtin).containsExactlyElementsOf(frontApiOrder);
        // 17th by ImpactScore, a countertop model for 3 place settings.
        assertThat(result.products()).filteredOn(product -> product.gtin() == 684910432559L).singleElement()
                .satisfies(product -> {
                    assertThat(product.capacity()).isEqualTo("3 couverts");
                    assertThat(product.impactScore().position()).isEqualTo(17);
                });
        assertThat(result.products()).extracting(ProductSummary::capacity).doesNotContainNull();
    }

    private SearchResult searchTopDishwashers() {
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/products")))
                .andRespond(withSuccess(fixture("search-dishwasher-20.json"), MediaType.APPLICATION_JSON));
        return service.search(new SearchQuery(null, "dishwasher", null, null, null, null, 20, null, null, null, null),
                "claude");
    }

    private int bytes(Object result) {
        return jsonMapper.writeValueAsString(result).getBytes(StandardCharsets.UTF_8).length;
    }

    private static String fixture(String name) {
        try {
            return new ClassPathResource("fixtures/" + name).getContentAsString(StandardCharsets.UTF_8);
        }
        catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
