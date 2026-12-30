package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolInputs.SearchQuery;
import org.open4goods.mcpserver.dto.ToolResults.BetterAlternativesResult;
import org.open4goods.mcpserver.dto.ToolResults.ProductSummary;
import org.open4goods.mcpserver.dto.ToolResults.SearchResult;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.edition.Editions;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.json.JsonMapper;

/**
 * {@code search_products} and {@code find_better_alternatives} give one line per model ({@link ModelVariants}): the
 * grouping comes after the order and before the limit, which counts models. The smartphones are the Crosscall GTINs
 * read on beta on 2026-11-29, as {@code POST /products/cards} gives them.
 */
class ModelVariantsToolsTest {

    private static final String FRONT = "http://front";
    private static final String CARDS = FRONT + "/products/cards?verticalId=smartphones";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private MockRestServiceServer server;
    private EcoProductService service;
    private BetterAlternativesService alternatives;

    @BeforeEach
    void setUp() throws Exception {
        RestClient.Builder builder = RestClient.builder().baseUrl(FRONT);
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        McpServerProperties properties = new McpServerProperties();
        properties.setSiteBaseUrl("https://nudger.fr/");
        FrontApiClient client = new FrontApiClient(builder.build(), properties);
        LinkService links = new LinkService(new Editions(properties));
        CategoryCatalogService catalog = new CategoryCatalogService(client, links);
        ProductViewMapper mapper = new ProductViewMapper(links, properties);
        service = new EcoProductService(client, catalog, new CategoryFilterService(client, catalog), mapper, links,
                new Editions(properties), properties);
        alternatives = new BetterAlternativesService(client, catalog, mapper, links, properties);
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/category?")))
                .andRespond(withSuccess(new ClassPathResource("fixtures/categories-beta.json")
                        .getContentAsString(java.nio.charset.StandardCharsets.UTF_8), MediaType.APPLICATION_JSON));
    }

    @Test
    void theLimitCountsModelsAndTheFirstVariantStandsForTheOthers() {
        // limit 2: pages of 4. The first page holds one model only (four 64 GB CORE-X5): a second page is read.
        expectPage(0, page(phone(3700764737187L, "CORE-X5", 64.0, 17.8, 300.0),
                phone(3700764733707L, "CORE X5 ", 64.0, 17.8, 310.0),
                phone(3700764737188L, "CORE-X5", 64.0, 17.8, 320.0),
                phone(3700764737189L, "CORE-X5", 64.0, 17.8, 330.0)));
        expectPage(1, page(phone(3700764731116L, "CORE-X5", 128.0, 17.8, 400.0),
                phone(3700764734926L, "STELLAR-M6E", 64.0, 16.7, 280.0)));
        server.expect(never(), requestTo(Matchers.containsString("pageNumber=2")));

        SearchResult result = service.search(Edition.FR_FR, search(null, 2), "claude");

        // The 128 GB stays a line of its own; the STELLAR is past the limit.
        assertThat(result.products()).extracting(ProductSummary::gtin, ProductSummary::variantGtins).containsExactly(
                tuple("3700764737187", List.of("3700764733707", "3700764737188", "3700764737189")),
                tuple("3700764731116", null));
        assertThat(result.note()).isNull();
        assertThat(jsonMapper.writeValueAsString(result))
                .contains("\"variantGtins\":[\"3700764733707\",\"3700764737188\",\"3700764737189\"]");
        server.verify();
    }

    @Test
    void inAPriceOrderTheCheapestVariantStandsForTheModel() {
        expectPage(0, page(phone(3700764737187L, "CORE-X5", 64.0, 17.8, 300.0),
                phone(3700764731116L, "CORE-X5", 128.0, 17.8, 350.0),
                phone(3700764734926L, "STELLAR-M6E", 64.0, 16.7, 280.0),
                phone(3700764733707L, "CORE X5", 64.0, 17.8, 250.0)));

        SearchResult result = service.search(Edition.FR_FR, search("prix", 3), "claude");

        assertThat(result.products()).extracting(ProductSummary::gtin, ProductSummary::variantGtins).containsExactly(
                tuple("3700764733707", List.of("3700764737187")), tuple("3700764734926", null),
                tuple("3700764731116", null));
        server.verify();
    }

    @Test
    void betterAlternativesGiveOneLinePerModel() {
        // An iPhone 15 Plus 128 GB at 700 EUR rated 12: up to 840 EUR, strictly above 12.
        long iphone = 195949037733L;
        server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/" + iphone + "?")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(card(iphone, "APPLE", "IPHONE 15 PLUS", 128.0, 12.0, 700.0),
                        MediaType.APPLICATION_JSON));
        expectPage(0, page(phone(3700764737187L, "CORE-X5", 64.0, 17.8, 300.0),
                phone(3700764733707L, "CORE X5", 64.0, 17.8, 310.0),
                phone(3700764731116L, "CORE-X5", 128.0, 17.8, 400.0),
                phone(3700764734926L, "STELLAR-M6E", 64.0, 16.7, 280.0)));

        BetterAlternativesResult result = alternatives.find(Edition.FR_FR, String.valueOf(iphone), null, 2, null, "claude");

        assertThat(result.alternatives()).extracting(item -> item.product().gtin(),
                item -> item.product().variantGtins(), item -> item.impactScoreGain()).containsExactly(
                        tuple("3700764737187", List.of("3700764733707"), 5.8),
                        tuple("3700764731116", null, 5.8));
        assertThat(result.note()).startsWith("2 alternative(s)");
        server.verify();
    }

    @Test
    void anAlternativeWithoutStorageJoinsTheOnlyStorageOfItsModel() {
        // Beta, 2026-11-30 (GOU-3207): the iPhone 15 Plus and one CORE-X5 come without storage from beta's index, so
        // no band applies, and the CORE-X5 was listed twice.
        long iphone = 195949041020L;
        server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/" + iphone + "?")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(card(iphone, "APPLE", "A3094", null, 9.7, 847.0), MediaType.APPLICATION_JSON));
        expectPage(0, page(phone(3700764731116L, "CORE-X5", 128.0, 20.0, 636.4),
                phone(3700764733707L, "CORE-X5", null, 20.0, 650.0),
                phone(3700764733752L, "CORE-Z5", 128.0, 19.0, 700.0)));

        BetterAlternativesResult result = alternatives.find(Edition.FR_FR, String.valueOf(iphone), null, 5, null, "claude");

        assertThat(result.alternatives()).extracting(item -> item.product().gtin(),
                item -> item.product().capacity(), item -> item.product().variantGtins()).containsExactly(
                        tuple("3700764731116", "128 Go", List.of("3700764733707")),
                        tuple("3700764733752", "128 Go", null));
        assertThat(result.note()).contains("Capacité non comparée");
        server.verify();
    }

    @Test
    void aSecondStorageSplitsAModelFromItsUnsizedVariantAndTheLimitStillHolds() {
        long iphone = 195949041020L;
        server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/" + iphone + "?")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(card(iphone, "APPLE", "A3094", null, 9.7, 847.0), MediaType.APPLICATION_JSON));
        expectPage(0, page(phone(3700764731116L, "CORE-X5", 128.0, 20.0, 636.4),
                phone(3700764733707L, "CORE-X5", null, 20.0, 650.0),
                phone(3700764737187L, "CORE-X5", 64.0, 20.0, 500.0),
                phone(3700764733752L, "CORE-Z5", 128.0, 19.0, 700.0)));

        BetterAlternativesResult result = alternatives.find(Edition.FR_FR, String.valueOf(iphone), null, 2, null, "claude");

        // Which storage the unsized CORE-X5 has is unknown: it stands alone, and the limit cuts the list at 2.
        assertThat(result.alternatives()).extracting(item -> item.product().gtin(),
                item -> item.product().variantGtins()).containsExactly(
                        tuple("3700764731116", null),
                        tuple("3700764733707", null));
        server.verify();
    }

    private void expectPage(int page, String body) {
        server.expect(once(), requestTo(Matchers.startsWith(CARDS)))
                .andExpect(method(HttpMethod.POST))
                .andExpect(queryParam("pageNumber", String.valueOf(page)))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private static SearchQuery search(String sortBy, int limit) {
        return new SearchQuery(null, "smartphones", null, null, null, sortBy, limit, null, null, null, null);
    }

    private static String phone(long gtin, String model, Double storage, double score, double newPrice) {
        return card(gtin, "CROSSCALL", model, storage, score, newPrice);
    }

    /**
     * A rated smartphone card with its storage ({@code null}: none) and one new offer, as {@code POST /products/cards}
     * gives it.
     */
    private static String card(long gtin, String brand, String model, Double storage, double score, double newPrice) {
        String offer = "{\"datasourceName\":\"boulanger.com\",\"condition\":\"NEW\",\"affiliationToken\":\"fake-token-"
                + gtin + "\",\"url\":\"/contrib/fake-token-" + gtin + "\",\"price\":" + newPrice
                + ",\"currency\":\"EUR\"}";
        return "{\"gtin\":" + gtin + ",\"fullSlug\":\"/smartphones/" + gtin + "\",\"base\":{\"gtin\":" + gtin
                + ",\"vertical\":\"smartphones\"},\"identity\":{\"brand\":\"" + brand + "\",\"model\":\"" + model
                + "\"},\"attributes\":{\"indexedAttributes\":{" + (storage == null ? ""
                        : "\"STORAGE_CAPACITY\":{\"name\":\"STORAGE_CAPACITY\",\"value\":\"" + storage.intValue()
                                + "\",\"numericValue\":" + storage + "}")
                + "}},\"scores\":{\"scores\":"
                + "{\"ECOSCORE\":{\"id\":\"ECOSCORE\",\"value\":" + score + "}},\"impactScore\":{\"status\":\"RATED\","
                + "\"methodologyVersion\":2,\"currentMethodologyVersion\":2}},\"offers\":{\"offersCount\":1,"
                + "\"bestPrice\":" + offer + ",\"bestNewOffer\":" + offer + ",\"offersByCondition\":{\"NEW\":[" + offer
                + "]}}}";
    }

    private static String page(String... products) {
        return "{\"products\":{\"page\":{\"totalElements\":" + products.length + "},\"data\":["
                + String.join(",", products) + "]},\"aggregations\":[]}";
    }
}
