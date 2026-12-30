package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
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
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.edition.Editions;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code search_products} on beta-like fixtures: the 7 categories as beta lists them and beta's top 20 dishwashers of
 * 2026-11-28 with their offers (fake affiliation tokens of beta's length).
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
        LinkService links = new LinkService(new Editions(properties));
        CategoryCatalogService catalog = new CategoryCatalogService(client, links);
        service = new EcoProductService(client, catalog, new CategoryFilterService(client, catalog),
                new ProductViewMapper(links, properties), links,
                new Editions(properties), properties);
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/category?")))
                .andRespond(withSuccess(fixture("categories-beta.json"), MediaType.APPLICATION_JSON));
    }

    @Test
    void capacityShowsTheCompactDishwashersAtTheTopWithoutReorderingThem() {
        SearchResult result = searchTopDishwashers();

        // front-api's order, untouched: the capacity is shown, never used to rank. The second QLK-T18 and the second
        // MD 37763 (same brand, model and place settings, another GTIN) are variants of the line above them.
        JsonNode page = jsonMapper.readTree(fixture("search-dishwasher-20.json"));
        List<String> frontApiOrder = page.path("products").path("data").valueStream()
                .map(product -> ProductViewMapper.gtin(product.path("gtin").asLong()))
                .filter(gtin -> !gtin.equals("7676716858490") && !gtin.equals("4061275230390"))
                .toList();
        assertThat(result.products()).extracting(ProductSummary::gtin).containsExactlyElementsOf(frontApiOrder);
        assertThat(result.products()).filteredOn(product -> product.variantGtins() != null)
                .extracting(ProductSummary::model, ProductSummary::gtin, ProductSummary::variantGtins)
                .containsExactly(tuple("QLK-T18", "7676716856748", List.of("7676716858490")),
                        tuple("MD 37763", "4061275230406", List.of("4061275230390")));
        // 17th by ImpactScore, a countertop model for 3 place settings.
        assertThat(result.products()).filteredOn(product -> product.gtin().equals("0684910432559")).singleElement()
                .satisfies(product -> {
                    assertThat(product.capacity()).isEqualTo("3 couverts");
                    assertThat(product.impactScore().position()).isEqualTo(17);
                });
        assertThat(result.products()).extracting(ProductSummary::capacity).doesNotContainNull();
    }

    private SearchResult searchTopDishwashers() {
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/products")))
                .andRespond(withSuccess(fixture("search-dishwasher-20.json"), MediaType.APPLICATION_JSON));
        return service.search(Edition.FR_FR, new SearchQuery(null, "dishwasher", null, null, null, null, 20, null, null, null, null),
                "claude");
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
