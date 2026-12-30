package org.open4goods.mcpserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.mcpserver.FrontApiStub.HISENSE;
import static org.open4goods.mcpserver.FrontApiStub.RATED;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.github.benmanes.caffeine.cache.Cache;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The tools with a second edition, opened as an environment will do it: by its public address only (GOU-5699). The
 * contract with France alone open is in {@link ToolContractTest}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "mcp.edition-base-urls.fr-BE=https://nudger.be/", "mcp.edition-base-urls.de-AT=https://nudger.at",
                "mcp.rate-limit.requests-per-minute=10000", "mcp.rate-limit.global-requests-per-minute=10000",
                "mcp.rate-limit.global-non-exempt-requests-per-minute=0", "mcp.rate-limit.tool-calls-per-minute=0",
                "mcp.rate-limit.tool-calls-per-day=0" })
class EditionToolsTest {

    private static final FrontApiStub FRONT_API = FrontApiStub.start();

    /** The ten tools, on a product with an offer in Belgium and on its category. */
    private static final Map<String, Map<String, Object>> CALLS = Map.of(
            "list_categories", Map.of(),
            "search_products", Map.of("categoryId", "washing-machine"),
            "get_category_stats", Map.of("categoryId", "washing-machine", "subcategoryId", "washing_machine_front_9kg"),
            "list_category_filters", Map.of("categoryId", "washing-machine"),
            "get_product", Map.of("gtin", RATED),
            "compare_products", Map.of("gtins", List.of(RATED, HISENSE)),
            "find_used_alternatives", Map.of("gtin", RATED),
            "price_advice", Map.of("gtin", RATED),
            "explain_impact_score", Map.of("categoryId", "washing-machine"),
            "find_better_alternatives", Map.of("gtin", FrontApiStub.NO_OFFER));

    @LocalServerPort
    private int port;

    @Autowired
    private CacheManager caches;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @DynamicPropertySource
    static void frontApi(DynamicPropertyRegistry registry) {
        registry.add("mcp.front-api-url", FRONT_API::url);
    }

    @BeforeEach
    void coldCaches() {
        FRONT_API.measured(true);
        caches.getCacheNames().forEach(name -> caches.getCache(name).clear());
        FRONT_API.takeRequests();
    }

    @AfterAll
    static void stopFrontApi() {
        FRONT_API.close();
    }

    @Test
    void everyToolAsksFrontApiForBelgiumAndLinksToTheBelgianSite() throws Exception {
        for (Map.Entry<String, Map<String, Object>> call : CALLS.entrySet()) {
            String tool = call.getKey();
            JsonNode answer = answer(tool, call.getValue(), "fr-BE");

            assertThat(answer.path("market").asString("none")).as("market of %s", tool)
                    .isEqualTo(ToolContractTest.PRICED_TOOLS.contains(tool) ? "BE" : "none");
            assertThat(FRONT_API.takeRequests()).as("requests of %s", tool)
                    .allSatisfy(request -> assertThat(request.query().split("&")).contains("edition=fr-BE"));
            assertThat(texts(answer)).as("texts of %s", tool).noneMatch(text -> text.contains("nudger.fr"));
            List<String> links = texts(answer).stream().filter(text -> text.contains("/contrib/")).toList();
            assertThat(links).as("offer links of %s", tool)
                    .allMatch(link -> link.matches("https://nudger\\.be/contrib/[^?]+\\?from=/mcp/claude"));
        }
        JsonNode sheet = answer("get_product", Map.of("gtin", RATED), "fr-BE");
        assertThat(sheet.path("product").path("bestOffer").path("link").asString())
                .isEqualTo("https://nudger.be/contrib/occasion.be?from=/mcp/claude");
        assertThat(sheet.path("product").path("productUrl").asString()).startsWith("https://nudger.be/lave-linge/");
        JsonNode methodology = answer("explain_impact_score", Map.of("categoryId", "washing-machine"), "fr-BE");
        assertThat(methodology.path("categoryUrl").asString()).startsWith("https://nudger.be/lave-linge?");
        assertThat(methodology.path("methodologyUrl").asString()).isEqualTo("https://nudger.be/impact-score");
    }

    @Test
    void anEditionWithoutTextsStaysClosedWhateverItsAddress() throws Exception {
        assertThat(texts(answer("list_categories", Map.of(), null).path("openEditions")))
                .containsExactly("fr-FR", "fr-BE");
        FRONT_API.takeRequests();

        JsonNode refused = call("get_product", Map.of("gtin", RATED), "de-AT");

        assertThat(refused.path("isError").asBoolean()).isTrue();
        assertThat(refused.path("content").path(0).path("text").asString())
                .startsWith("Nudger ne couvre pas encore ce pays : l'édition « de-AT » n'est pas ouverte. "
                        + "Éditions ouvertes : fr-FR, fr-BE.");
        assertThat(FRONT_API.takeRequests()).isEmpty();
    }

    @Test
    void anOfferOfAMerchantInAnotherCountryNamesIt() throws Exception {
        JsonNode sheet = answer("get_product", Map.of("gtin", RATED), "fr-BE");

        assertThat(sheet.path("newOffers")).hasSize(2);
        assertThat(sheet.path("newOffers").path(0).path("merchant").asString()).isEqualTo("marchand.be");
        assertThat(sheet.path("newOffers").path(0).has("homeMarket")).isFalse();
        assertThat(sheet.path("newOffers").path(1).path("merchant").asString()).isEqualTo("marchand.fr");
        assertThat(sheet.path("newOffers").path(1).path("homeMarket").asString()).isEqualTo("FR");
    }

    @Test
    void aProductOfferedInFranceOnlyHasNoOfferInBelgiumAndIsInNoListNorCount() throws Exception {
        JsonNode sheet = answer("get_product", Map.of("gtin", HISENSE), "fr-BE");
        assertThat(sheet.path("product").path("offersCount").asInt()).isZero();
        assertThat(sheet.path("product").has("bestOffer")).isFalse();
        assertThat(sheet.path("newOffers")).isEmpty();
        assertThat(sheet.path("usedOffers")).isEmpty();
        assertThat(answer("get_product", Map.of("gtin", HISENSE), null).path("product").has("bestOffer")).isTrue();

        // The French filter is only stated on the market of another edition, activeOffersOnly=false included.
        for (Map<String, Object> search : List.<Map<String, Object>>of(Map.of("categoryId", "washing-machine"),
                Map.of("categoryId", "washing-machine", "activeOffersOnly", false), Map.of("query", "lave-linge bosch"),
                Map.of("query", "lave-linge bosch", "activeOffersOnly", false))) {
            JsonNode found = answer("search_products", search, "fr-BE");
            assertThat(found.path("products")).as("%s", search).hasSize(1);
            assertThat(found.path("products").path(0).path("gtin").asString()).isEqualTo(RATED);
            assertThat(found.has("notCovered")).as("%s", search).isFalse();
            // Left out by front-api, not after it: nothing is said to be discarded.
            assertThat(found.path("note").asString("")).as("%s", search).doesNotContain("écarté");
        }
        assertThat(answer("find_better_alternatives", Map.of("gtin", FrontApiStub.NO_OFFER), "fr-BE")
                .path("alternatives")).hasSize(1);

        JsonNode belgium = answer("get_category_stats", Map.of("categoryId", "washing-machine"), "fr-BE");
        JsonNode france = answer("get_category_stats", Map.of("categoryId", "washing-machine"), null);
        assertThat(belgium.path("withActiveOffersCount").asInt()).isEqualTo(12);
        assertThat(belgium.path("newPrice").path("productsCount").asInt()).isEqualTo(12);
        assertThat(france.path("withActiveOffersCount").asInt()).isEqualTo(40);
        // The score has one cohort: its figures do not change with the country, and the note says so.
        assertThat(belgium.path("ratedCount")).isEqualTo(france.path("ratedCount"));
        assertThat(belgium.path("impactScore")).isEqualTo(france.path("impactScore"));
        assertThat(belgium.path("productsCount")).isEqualTo(france.path("productsCount"));
        assertThat(belgium.path("note").asString()).contains(
                "productsCount, ratedCount et impactScore comptent aussi des produits sans offre sur ce marché");
        Map<String, Object> subcategory = Map.of("categoryId", "washing-machine", "subcategoryId",
                "washing_machine_front_9kg");
        JsonNode belgianSubcategory = answer("get_category_stats", subcategory, "fr-BE");
        assertThat(belgianSubcategory.path("ratedCount").asInt()).isEqualTo(40);
        assertThat(belgianSubcategory.path("note").asString())
                .contains(" ratedCount et impactScore comptent aussi des produits sans offre sur ce marché");

        assertThat(filterValues("fr-BE")).containsExactly("NEW");
        assertThat(filterValues(null)).containsExactly("NEW", "OCCASION");
    }

    @Test
    void twoEditionsShareNoCacheEntry() throws Exception {
        List<String> cached = List.of("list_categories", "get_category_stats", "list_category_filters");
        for (String edition : List.of("fr-FR", "fr-BE")) {
            for (String tool : cached) {
                Map<String, Object> category = "list_categories".equals(tool) ? Map.of()
                        : Map.of("categoryId", "washing-machine");
                JsonNode cold = answer(tool, category, edition);
                assertThat(FRONT_API.takeRequests()).as("%s in %s, cold", tool, edition).isNotEmpty()
                        .allSatisfy(request -> assertThat(request.query()).contains("edition=" + edition));
                assertThat(answer(tool, category, edition)).isEqualTo(cold);
                assertThat(FRONT_API.takeRequests()).as("%s in %s, cached", tool, edition).isEmpty();
            }
        }
        assertThat(caches.getCacheNames()).hasSize(6).allSatisfy(name -> assertThat(
                ((Cache<?, ?>) caches.getCache(name).getNativeCache()).asMap()).as("cache %s", name).hasSize(2));
    }

    private List<String> filterValues(String edition) throws Exception {
        for (JsonNode filter : answer("list_category_filters", Map.of("categoryId", "washing-machine"), edition)
                .path("filters")) {
            if ("BRAND".equals(filter.path("key").asString())) {
                return texts(filter.path("values"));
            }
        }
        throw new AssertionError("no BRAND filter");
    }

    private JsonNode answer(String tool, Map<String, Object> arguments, String edition) throws Exception {
        JsonNode result = call(tool, arguments, edition);
        assertThat(result.path("isError").asBoolean()).as("%s: %s", tool, result).isFalse();
        return result.path("structuredContent");
    }

    private JsonNode call(String tool, Map<String, Object> arguments, String edition) throws Exception {
        Map<String, Object> all = new HashMap<>(arguments);
        if (edition != null) {
            all.put("edition", edition);
        }
        String body = jsonMapper.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/call", "params",
                Map.of("name", tool, "arguments", all)));
        HttpResponse<String> response = http.send(HttpRequest
                .newBuilder(URI.create("http://localhost:" + port + "/mcp?client=claude"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
        return jsonMapper.readTree(response.body()).path("result");
    }

    /** @return every string of a JSON tree */
    private static List<String> texts(JsonNode node) {
        List<String> texts = new ArrayList<>();
        if (node.isString()) {
            texts.add(node.asString());
        }
        node.values().forEach(child -> texts.addAll(texts(child)));
        return texts;
    }
}
