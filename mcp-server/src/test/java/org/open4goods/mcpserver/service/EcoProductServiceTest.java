package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolResults.CategoriesResult;
import org.open4goods.mcpserver.dto.ToolResults.ComparisonResult;
import org.open4goods.mcpserver.dto.ToolResults.MethodologyResult;
import org.open4goods.mcpserver.dto.ToolResults.PriceAdviceResult;
import org.open4goods.mcpserver.dto.ToolResults.PriceTrendView;
import org.open4goods.mcpserver.dto.ToolResults.ProductSheet;
import org.open4goods.mcpserver.dto.ToolResults.SearchResult;
import org.open4goods.mcpserver.dto.ToolResults.UsedAlternativesResult;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.json.JsonMapper;

/**
 * Tool logic against front-api payloads. The fixtures are hand-written from the front-api contract
 * (generated client models, {@code ProductMappingService}): they are not captured responses, so a
 * live check against beta stays necessary when the contract changes.
 */
class EcoProductServiceTest {

    private static final String FRONT = "http://front";
    private static final long RATED = 4242005321452L;
    private static final long NOT_RATED = 4242005999999L;
    private static final long NOT_COVERED = 3016661234567L;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private MockRestServiceServer server;
    private EcoProductService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(FRONT);
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        FrontApiClient client = new FrontApiClient(builder.build());
        McpServerProperties properties = new McpServerProperties();
        properties.setSiteBaseUrl("https://nudger.fr/");
        LinkService links = new LinkService(properties);
        Clock clock = Clock.fixed(Instant.parse("2026-11-28T10:00:00Z"), ZoneId.of("Europe/Paris"));
        service = new EcoProductService(client, new CategoryCatalogService(client, links), new ProductViewMapper(links),
                links, properties, clock);
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/category?")))
                .andExpect(queryParam("onlyEnabled", "true"))
                .andRespond(withSuccess(fixture("categories.json"), MediaType.APPLICATION_JSON));
    }

    @Test
    void listCategoriesKeepsEnabledOnesInSiteOrder() {
        CategoriesResult result = service.listCategories();

        assertThat(result.categories()).extracting("id").containsExactly("washing-machine", "tv");
        assertThat(result.categories().getFirst().url()).isEqualTo("https://nudger.fr/lave-linge");
    }

    @Test
    void searchInCategoryRanksByImpactScoreAndDropsUnratedProducts() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products?verticalId=washing-machine")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(queryParam("pageSize", "10"))
                .andExpect(queryParam("include", FrontApiClient.SEARCH_INCLUDE))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]},
                         "filters":{"filters":[{"field":"price.minPrice.price","operator":"range","max":600.0}]}}
                        """, true))
                .andRespond(withSuccess(page("product-rated.json", "product-not-rated.json"), MediaType.APPLICATION_JSON));

        SearchResult result = service.search(null, "washing-machine", 600.0, null, null, null, "claude");

        assertThat(result.products()).singleElement().satisfies(product -> {
            assertThat(product.gtin()).isEqualTo(RATED);
            assertThat(product.impactScore().rated()).isTrue();
            assertThat(product.impactScore().scoreOn20()).isEqualTo(16.2);
            assertThat(product.impactScore().position()).isEqualTo(3);
            assertThat(product.productUrl()).isEqualTo("https://nudger.fr/lave-linge/lave-linge-bosch-wgg244a9fr");
            assertThat(product.bestOffer().link()).isEqualTo("https://nudger.fr/contrib/H4sI%2Bused1%3D?from=/mcp/claude");
        });
        assertThat(result.rankedBy()).startsWith("ImpactScore décroissant");
        assertThat(result.note()).contains("1 produit(s) sans ImpactScore");
        assertThat(result.disclosure()).isEqualTo(EcoProductService.DISCLOSURE);
        assertNoRawMerchantData(result);
        server.verify();
    }

    @Test
    void searchForUsedProductsFiltersOnConditionAndShowsTheBestUsedOffer() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products?verticalId=washing-machine")))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"price.minPrice.price","order":"asc"}]},
                         "filters":{"filters":[{"field":"price.conditions","operator":"term","terms":["OCCASION"]}]}}
                        """, true))
                .andRespond(withSuccess(page("product-rated.json"), MediaType.APPLICATION_JSON));

        SearchResult result = service.search("bosch", "washing-machine", null, "reconditionné", "prix", 3, "chatgpt");

        assertThat(result.rankedBy()).isEqualTo("prix croissant");
        assertThat(result.products().getFirst().bestOffer().condition()).isEqualTo("occasion");
        assertThat(result.products().getFirst().bestOffer().link()).endsWith("?from=/mcp/chatgpt");
        server.verify();
    }

    @Test
    void searchInAnUncoveredCategoryNeverQueriesProducts() {
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/products")));

        SearchResult result = service.search(null, "wine-cooler", null, null, null, null, "claude");

        assertThat(result.products()).isEmpty();
        assertThat(result.note()).contains("non couverte").contains("washing-machine, tv");
        assertThat(result.disclosure()).isNull();
    }

    @Test
    void globalSearchSeparatesProductsOutsideTheCoveredCategories() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/search")))
                .andExpect(content().json("{\"query\":\"lave-linge bosch\",\"pageNumber\":0,\"pageSize\":5}", true))
                .andRespond(withSuccess("""
                        {"verticalGroups":[{"verticalId":"washing-machine","results":[{"product":%s,"score":3.2}]}],
                         "missingVerticalResults":[{"product":%s}],
                         "accessoryResults":[]}
                        """.formatted(fixture("product-rated.json"), fixture("product-not-covered.json")),
                        MediaType.APPLICATION_JSON));

        SearchResult result = service.search("lave-linge bosch", null, null, null, null, null, "autre");

        assertThat(result.rankedBy()).isEqualTo("pertinence");
        assertThat(result.products()).extracting("gtin").containsExactly(RATED);
        assertThat(result.notCovered()).extracting("gtin").containsExactly(NOT_COVERED);
        server.verify();
    }

    @Test
    void searchNeedsAQueryOrACategory() {
        assertThatThrownBy(() -> service.search(" ", null, null, null, null, null, "claude"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.search("x", null, null, "abimé", null, null, "claude"))
                .hasMessageContaining("neuf ou occasion");
    }

    @Test
    void productSheetListsCriteriaOffersAndPrices() {
        expectProduct(RATED, "product-rated.json");

        ProductSheet sheet = service.productSheet(" 4242005321452 ", "claude");

        assertThat(sheet.energyClass()).isEqualTo("A");
        assertThat(sheet.criteria()).extracting("id").containsExactly("ENERGY_CONSUMPTION", "REPAIRABILITY_INDEX");
        assertThat(sheet.newOffers()).extracting("price").containsExactly(549.0, 579.0, 599.0);
        assertThat(sheet.usedOffers()).extracting("merchant").containsExactly("backmarket.fr");
        PriceTrendView prices = sheet.newPrices();
        assertThat(prices.trend()).isEqualTo("baisse");
        assertThat(prices.lowestPrice()).isEqualTo(529.0);
        assertThat(prices.averagePrice()).isEqualTo(601.3);
        assertThat(sheet.note()).isNull();
        assertNoRawMerchantData(sheet);
    }

    @Test
    void productSheetOutsideTheCoveredCategoriesHasNoScore() {
        expectProduct(NOT_COVERED, "product-not-covered.json");

        ProductSheet sheet = service.productSheet(String.valueOf(NOT_COVERED), "claude");

        assertThat(sheet.product().impactScore().rated()).isFalse();
        assertThat(sheet.product().impactScore().notRatedReason()).isEqualTo("CATEGORY_NOT_COVERED");
        assertThat(sheet.criteria()).isEmpty();
        assertThat(sheet.note()).contains("pas d'ImpactScore");
        // As front-api sends it today: no stored token, the tracked path in url.
        assertThat(sheet.product().bestOffer().link()).isEqualTo("https://nudger.fr/contrib/H4sI%2Bgp%3D?from=/mcp/claude");
    }

    @Test
    void productSheetOfAnUnknownProductIsAToolError() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/12345678"))).andRespond(withResourceNotFound());

        assertThatThrownBy(() -> service.productSheet("12345678", "claude")).hasMessageContaining("introuvable");
        assertThatThrownBy(() -> service.productSheet("12AB", "claude")).hasMessageContaining("GTIN invalide");
    }

    @Test
    void comparisonPicksTheBestRatedProduct() {
        expectProduct(RATED, "product-rated.json");
        expectProduct(NOT_RATED, "product-not-rated.json");

        ComparisonResult result = service.compare(List.of(String.valueOf(NOT_RATED), String.valueOf(RATED)), "claude");

        assertThat(result.products()).hasSize(2);
        assertThat(result.bestImpactGtin()).isEqualTo(RATED);
        assertThat(result.products().getFirst().product().impactScore().notRatedReason()).isEqualTo("LOW_COVERAGE");
        assertThat(result.products().get(1).criteriaOn20()).containsEntry("Consommation d'énergie", 17.2);
        assertThatThrownBy(() -> service.compare(List.of(String.valueOf(RATED)), "claude"))
                .hasMessageContaining("entre 2 et 3");
    }

    @Test
    void usedAlternativesComputeTheSavingAgainstNew() {
        expectProduct(RATED, "product-rated.json");

        UsedAlternativesResult result = service.usedAlternatives(String.valueOf(RATED), "claude");

        assertThat(result.bestNewPrice()).isEqualTo(549.0);
        assertThat(result.usedOffers()).extracting("price").containsExactly(389.0);
        assertThat(result.savingPercent()).isEqualTo(29.1);
        assertThat(result.usedPrices().trend()).isEqualTo("stable");
    }

    @Test
    void priceAdviceComparesTheCurrentPriceAndListsUpcomingEvents() {
        expectProduct(RATED, "product-rated.json");
        server.expect(requestTo(Matchers.startsWith(FRONT + "/commercial-events")))
                .andRespond(withSuccess(fixture("commercial-events.json"), MediaType.APPLICATION_JSON));

        PriceAdviceResult result = service.priceAdvice(String.valueOf(RATED), "claude");

        assertThat(result.signal()).isEqualTo("PRIX_BAS");
        assertThat(result.upcomingEvents()).extracting("label").containsExactly("Black Friday", "Soldes d'hiver");
    }

    @Test
    void priceSignalFollowsItsPublishedRule() {
        PriceTrendView prices = new PriceTrendView(null, null, null, 100.0, null, 120.0, null);

        assertThat(EcoProductService.signal(104.0, prices)).isEqualTo("PRIX_BAS");
        assertThat(EcoProductService.signal(115.0, prices)).isEqualTo("PRIX_HABITUEL");
        assertThat(EcoProductService.signal(132.0, prices)).isEqualTo("PRIX_ELEVE");
        assertThat(EcoProductService.signal(null, prices)).isEqualTo("DONNEES_INSUFFISANTES");
        assertThat(EcoProductService.signal(99.0, null)).isEqualTo("DONNEES_INSUFFISANTES");
    }

    @Test
    void methodologyExposesWeightsButNeverTheInternalPrompts() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/category/washing-machine")))
                .andRespond(withSuccess(fixture("category-washing-machine.json"), MediaType.APPLICATION_JSON));

        MethodologyResult result = service.methodology("washing-machine");

        assertThat(result.criteriaWeightsPercent()).containsExactly(
                org.assertj.core.api.Assertions.entry("ENERGY_CONSUMPTION", 40.0),
                org.assertj.core.api.Assertions.entry("REPAIRABILITY_INDEX", 35.0),
                org.assertj.core.api.Assertions.entry("WATER_CONSUMPTION", 25.0));
        assertThat(result.positionLevels()).extracting("minBetterThanPercent").containsExactly(90.0, 50.0);
        assertThat(result.methodologyUrl()).isEqualTo("https://nudger.fr/impact-score");
        assertThat(jsonMapper.writeValueAsString(result)).doesNotContain("INTERNAL");
        assertThatThrownBy(() -> service.methodology("wine-cooler")).hasMessageContaining("non couverte");
    }

    private void expectProduct(long gtin, String fixture) {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/" + gtin + "?")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(fixture(fixture), MediaType.APPLICATION_JSON));
    }

    private void assertNoRawMerchantData(Object result) {
        String json = jsonMapper.writeValueAsString(result);
        assertThat(json).doesNotContain("merchant.example").doesNotContain("compensation");
    }

    private static String page(String... fixtures) {
        return "{\"products\":{\"data\":[" + String.join(",", java.util.Arrays.stream(fixtures).map(EcoProductServiceTest::fixture).toList())
                + "]}}";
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
