package org.open4goods.mcpserver;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.open4goods.mcpserver.service.EcoProductService;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The tool contract as an MCP client sees it: the server boots against a stub of front-api serving the fixtures, and
 * every tool is called over HTTP with answers full of absent values (product without category, not rated, without
 * offer or history; empty category figures). Each answer must pass the SDK's validation against the tool's
 * {@code outputSchema}: a nullable component left required turns the answer into an error.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "mcp.rate-limit.requests-per-minute=10000", "mcp.rate-limit.global-requests-per-minute=10000",
                "mcp.rate-limit.global-non-exempt-requests-per-minute=0", "mcp.rate-limit.tool-calls-per-minute=0",
                "mcp.rate-limit.tool-calls-per-day=0" })
@ExtendWith(OutputCaptureExtension.class)
class ToolContractTest {

    private static final String RATED = "4242005321452";
    private static final String NOT_RATED = "4242005999999";
    private static final String UNCLASSIFIED = "3016661234567";
    private static final String UNCOVERED_CATEGORY = "4242005777777";
    private static final String HISENSE = "6901101830371";
    private static final String NO_OFFER = "4242005000001";
    private static final String UNKNOWN = "4242005000002";
    /** A television rated in methodology 3, in a category of version 3 (GOU-5825). */
    private static final String TV_V3 = "8806095491998";
    private static final List<String> TOOLS = List.of("list_categories", "search_products", "get_category_stats",
            "list_category_filters", "get_product", "compare_products", "find_used_alternatives", "price_advice",
            "explain_impact_score", "find_better_alternatives");

    private static final String EMPTY_SEARCH = "{\"verticalGroups\":[],\"missingVerticalResults\":[],"
            + "\"accessoryResults\":[]}";
    private static final HttpServer FRONT_API = frontApiStub();
    private static final AtomicInteger IDS = new AtomicInteger();

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @DynamicPropertySource
    static void frontApi(DynamicPropertyRegistry registry) {
        registry.add("mcp.front-api-url", () -> "http://127.0.0.1:" + FRONT_API.getAddress().getPort());
    }

    @AfterAll
    static void stopFrontApi() {
        FRONT_API.stop(0);
    }

    @Test
    void everyToolPublishesTheSchemaOfItsResult() throws Exception {
        Map<String, JsonNode> tools = tools();

        assertThat(tools.keySet()).containsExactlyInAnyOrderElementsOf(TOOLS);
        tools.forEach((name, tool) -> assertThat(tool.path("outputSchema").path("type").asString())
                .as("outputSchema of %s", name).isEqualTo("object"));
        // A nullable component is optional; required ones are those always set.
        JsonNode sheet = tools.get("get_product").path("outputSchema");
        assertThat(names(sheet.path("required"))).containsExactlyInAnyOrder("product", "criteria", "newOffers",
                "usedOffers", "disclosure");
        JsonNode product = property(sheet, sheet, "product");
        JsonNode impactScore = property(sheet, product, "impactScore");
        assertThat(names(impactScore.path("required"))).containsExactly("rated");
        // The level of the position in the category, not a grade of the score: its name and description say so.
        assertThat(impactScore.path("properties").has("level")).isFalse();
        assertThat(impactScore.path("properties").path("positionLevel").path("description").asString())
                .contains("position du produit dans sa catégorie", "explain_impact_score.positionLevels",
                        "pas une appréciation de l'ImpactScore sur 20");
        assertThat(names(product.path("required"))).containsExactlyInAnyOrder("gtin", "categoryCovered", "impactScore",
                "hasUsedOffers");
        assertThat(property(sheet, product, "gtin").path("type").asString()).isEqualTo("string");
        JsonNode prices = property(sheet, sheet, "newPrices");
        assertThat(property(sheet, prices, "historySince").path("format").asString()).isEqualTo("date");
        assertThat(prices.has("required")).isFalse();
        // GOU-3000: the merchant of the usual price and of the compared price, optional, with their meaning.
        assertThat(property(sheet, prices, "medianPrice").path("description").asString())
                .contains("Prix habituel", "medianMerchant");
        assertThat(property(sheet, prices, "medianMerchant").path("description").asString())
                .contains("medianPrice");
        assertThat(property(sheet, prices, "lastVariation").path("description").asString())
                .contains("lastVariationMerchant", "pas une hausse ni une baisse d'un marchand");
        assertThat(property(sheet, prices, "lastVariationMerchant").path("description").asString())
                .contains("lastVariation");
        assertThat(names(property(sheet, property(sheet, sheet, "newOffers"), "items").path("required")))
                .containsExactly("condition");
        // Methodology 1 criteria carry no weight (TVs still run it in prod): weightPercent is optional everywhere.
        JsonNode methodology = tools.get("explain_impact_score").path("outputSchema");
        assertThat(names(property(methodology, property(methodology, methodology, "criteria"), "items")
                .path("required"))).containsExactlyInAnyOrder("id", "name");
        assertThat(names(property(sheet, property(sheet, sheet, "criteria"), "items").path("required")))
                .containsExactlyInAnyOrder("id", "name");
        // GOU-4451: a product's criteria publish the optional fields of a brand entry, as explain_impact_score.
        JsonNode comparison = tools.get("compare_products").path("outputSchema");
        JsonNode compared = property(comparison, property(comparison, comparison, "products"), "items");
        for (JsonNode criterion : List.of(property(sheet, property(sheet, sheet, "criteria"), "items"),
                property(comparison, property(comparison, compared, "criteria"), "items"))) {
            assertThat(criterion.path("properties").path("type").path("description").asString())
                    .startsWith("brand pour une donnée de marque");
            assertThat(List.of("type", "source", "edition", "sourceUrl", "note"))
                    .allMatch(field -> criterion.path("properties").has(field));
        }
        // GOU-5825: the fields of methodology 3 are all optional, absent before version 3.
        assertThat(List.of("knownCriteria", "totalCriteria", "possibleMin", "possibleMax"))
                .allMatch(field -> impactScore.path("properties").has(field));
        assertThat(impactScore.path("properties").path("positionLevel").path("description").asString())
                .contains("Absent pour une note de méthodologie 3");
        assertThat(impactScore.path("properties").path("noPositionReason").path("description").asString())
                .contains("NOT_IN_LAST_RANKING", "seuls les produits avec une offre sont classés");
        for (JsonNode criterion : List.of(property(sheet, property(sheet, sheet, "criteria"), "items"),
                property(comparison, property(comparison, compared, "criteria"), "items"))) {
            assertThat(List.of("status", "points", "maxPoints", "valueLabel"))
                    .allMatch(field -> criterion.path("properties").has(field));
            assertThat(criterion.path("properties").path("valueLabel").path("description").asString())
                    .contains("lue dans une table", "R32", "OLED");
            assertThat(names(criterion.path("required"))).doesNotContain("valueLabel");
            assertThat(criterion.path("properties").path("status").path("description").asString())
                    .contains("known", "unknown", "notApplicable");
        }
        assertThat(names(methodology.path("required"))).containsExactlyInAnyOrder("principles", "methodologyUrl");
        assertThat(List.of("scaleRevision", "scaleDate", "lowValueRule", "positionLevels"))
                .allMatch(field -> methodology.path("properties").has(field));
        JsonNode weight = property(methodology, property(methodology, methodology, "criteria"), "items");
        assertThat(List.of("reason", "reasonSources", "unit", "scaleType", "worstValue", "bestValue", "grades",
                "lowScoreOn20")).allMatch(field -> weight.path("properties").has(field));
        assertThat(names(property(methodology, property(methodology, weight, "grades"), "items").path("required")))
                .containsExactlyInAnyOrder("grade", "scoreOn20");
        assertThat(tools.get("get_product").path("description").asString()).contains("en méthodologie 3",
                "in methodology 3");
        assertThat(tools.get("explain_impact_score").path("description").asString())
                .contains("raison de chaque poids", "the reason of each weight");
        // GOU-3093: the descriptions name the storage in GB and the one line per model.
        assertThat(tools.get("search_products").path("description").asString())
                .contains("pouces, Go)", "une ligne par modèle", "variantGtins");
        assertThat(tools.get("find_better_alternatives").path("description").asString())
                .contains("même stockage pour un smartphone (Go)", "une ligne par modèle", "variantGtins");
        // The SEO description of the category pages is gone.
        JsonNode categories = tools.get("list_categories").path("outputSchema");
        assertThat(property(categories, property(categories, categories, "categories"), "items").path("properties")
                .has("description")).isFalse();
    }

    @Test
    void everyToolIsDescribedInFrenchThenInEnglish() throws Exception {
        Map<String, JsonNode> tools = tools();

        tools.forEach((name, tool) -> {
            assertBilingual(name, tool.path("description").asString());
            assertThat(tool.path("description").asString()).as(name).hasSizeLessThanOrEqualTo(1024)
                    .containsIgnoringCase("neu").contains("occasion", "reconditionné", "new", "used", "refurbished");
            tool.path("inputSchema").path("properties").propertyStream().forEach(argument ->
                    assertBilingual(name + "." + argument.getKey(), argument.getValue().path("description").asString()));
            // Never "the best price" alone, in any text of the tool: Nudger compares the merchants it tracks.
            assertThat(tool.toString().replaceAll("(?i)meilleurs? prix parmi les marchands suivis"
                    + "|best prices? among tracked merchants|ce meilleur prix", ""))
                    .as(name).doesNotContainIgnoringCase("meilleur prix").doesNotContainIgnoringCase("best price");
        });
        // The index holds French offer names (GOU-5513): said in both languages, with an example.
        assertThat(tools.get("search_products").path("description").asString())
                .contains("attend des mots français", "expects French words");
        assertThat(tools.get("search_products").path("inputSchema").path("properties").path("query")
                .path("description").asString()).contains("lave-linge silencieux 8 kg", "quiet washing machine 8 kg");
        JsonNode search = tools.get("search_products").path("outputSchema");
        JsonNode notCovered = property(search, property(search, search, "notCovered"), "items");
        assertThat(names(notCovered.path("required"))).containsExactly("gtin");
    }

    private static void assertBilingual(String name, String description) {
        assertThat(description.split("\n")).as("description of %s: French, then English", name).hasSize(2)
                .allSatisfy(text -> assertThat(text).isNotBlank());
    }

    @Test
    void theTopLevelArgumentsPublishTheirBounds() throws Exception {
        Map<String, JsonNode> tools = tools();

        JsonNode search = tools.get("search_products").path("inputSchema").path("properties");
        assertThat(names(search.path("sortBy").path("enum"))).containsExactly("impact", "prix", "price");
        assertThat(names(search.path("condition").path("enum"))).containsExactly("neuf", "occasion", "reconditionné",
                "new", "used", "refurbished");
        // No maximum: the server brings a larger limit down to 20 and says so.
        assertThat(search.path("limit").has("maximum")).isFalse();
        assertThat(search.path("limit").path("minimum").asInt()).isEqualTo(1);
        assertThat(search.path("query").path("maxLength").asInt()).isEqualTo(200);
        assertThat(search.path("filters").path("maxItems").asInt()).isEqualTo(10);
        // Bounds of the record components stay.
        assertThat(search.path("filters").path("items").path("properties").path("key").path("maxLength").asInt())
                .isEqualTo(64);
        assertThat(search.path("minImpactScore").path("maximum").asInt()).isEqualTo(20);
        assertThat(tools.get("get_product").path("inputSchema").path("properties").path("gtin").path("pattern")
                .asString()).isEqualTo(EcoProductService.GTIN_PATTERN);
        JsonNode gtins = tools.get("compare_products").path("inputSchema").path("properties").path("gtins");
        assertThat(gtins.path("minItems").asInt()).isEqualTo(2);
        assertThat(gtins.path("maxItems").asInt()).isEqualTo(3);
        assertThat(gtins.path("items").path("pattern").asString()).isEqualTo(EcoProductService.GTIN_PATTERN);
        assertThat(tools.get("get_category_stats").path("inputSchema").path("properties").path("subcategoryId")
                .path("maxLength").asInt()).isEqualTo(64);
        assertThat(tools.get("get_product").path("title").asString()).isEqualTo("Fiche produit");
        assertThat(tools.get("get_product").path("annotations").path("readOnlyHint").asBoolean()).isTrue();

        JsonNode alternatives = tools.get("find_better_alternatives");
        JsonNode arguments = alternatives.path("inputSchema").path("properties");
        assertThat(arguments.path("gtin").path("pattern").asString()).isEqualTo(EcoProductService.GTIN_PATTERN);
        assertThat(arguments.path("limit").path("minimum").asInt()).isEqualTo(1);
        assertThat(arguments.path("limit").has("maximum")).isFalse();
        assertThat(arguments.path("maxPrice").has("exclusiveMinimum")).isTrue();
        assertThat(arguments.path("maxPrice").path("exclusiveMinimum").asInt()).isZero();
        assertThat(names(alternatives.path("inputSchema").path("required"))).containsExactly("gtin");
        assertThat(alternatives.path("title").asString()).isEqualTo("Alternatives mieux notées");
        JsonNode annotations = alternatives.path("annotations");
        assertThat(annotations.path("readOnlyHint").asBoolean()).isTrue();
        assertThat(annotations.path("destructiveHint").asBoolean()).isFalse();
        assertThat(annotations.path("idempotentHint").asBoolean()).isTrue();
        assertThat(annotations.path("openWorldHint").asBoolean()).isFalse();
        // Only what is always set is required: a reference without rating has no filters, no order, no disclosure.
        JsonNode output = alternatives.path("outputSchema");
        assertThat(names(output.path("required"))).containsExactlyInAnyOrder("reference", "alternatives", "note");
        JsonNode applied = property(output, output, "appliedFilters");
        assertThat(names(applied.path("required"))).containsExactlyInAnyOrder("impactScoreAbove", "priceRule");
        JsonNode alternative = property(output, property(output, output, "alternatives"), "items");
        assertThat(names(alternative.path("required"))).containsExactlyInAnyOrder("product", "impactScoreGain");
    }

    @Test
    void betterAlternativesComeInImpactScoreOrderWithTheirGainAndTheFiltersApplied() throws Exception {
        // Rated 12.0, without size, offer nor matching sub-category: the whole category, no price ceiling.
        JsonNode result = assertStructured(call("find_better_alternatives", Map.of("gtin", NO_OFFER,
                "includeLinks", false)));

        assertThat(result.path("categoryId").asString()).isEqualTo("washing-machine");
        assertThat(result.path("appliedFilters").path("impactScoreAbove").asDouble()).isEqualTo(12.0);
        assertThat(result.path("appliedFilters").has("maxPrice")).isFalse();
        assertThat(result.path("appliedFilters").has("capacity")).isFalse();
        JsonNode alternatives = result.path("alternatives");
        assertThat(alternatives).hasSize(2);
        assertThat(alternatives.path(0).path("product").path("gtin").asString()).isEqualTo(RATED);
        assertThat(alternatives.path(0).path("impactScoreGain").asDouble()).isEqualTo(4.2);
        assertThat(alternatives.path(0).path("product").path("capacity").asString()).isEqualTo("9 kg");
        assertThat(alternatives.path(0).path("product").path("bestOffer").path("condition").asString())
                .isEqualTo("neuf");
        assertThat(alternatives.path(0).path("product").path("bestOffer").has("link")).isFalse();
        // Rated without position, an active offer but none shown: listed without best offer, since no ceiling applies.
        assertThat(alternatives.path(1).path("impactScoreGain").asDouble()).isEqualTo(0.5);
        assertThat(alternatives.path(1).path("product").has("bestOffer")).isFalse();
        assertThat(result.has("disclosure")).isFalse();
    }

    @Test
    void theSdkEnforcesTheBoundsAndKeepsTheEnglishSpellingsAgentsSend() throws Exception {
        assertThat(assertStructured(call("search_products", Map.of("categoryId", "washing-machine", "limit", 50)))
                .path("note").asString()).endsWith("limit ramené à 20 produit(s) (maximum).");
        assertThat(call("search_products", Map.of("categoryId", "washing-machine", "limit", 0))
                .path("isError").asBoolean()).isTrue();
        assertThat(call("search_products", Map.of("categoryId", "washing-machine", "sortBy", "cheapest"))
                .path("isError").asBoolean()).isTrue();
        assertThat(call("get_product", Map.of("gtin", "12AB")).path("isError").asBoolean()).isTrue();
        assertThat(call("compare_products", Map.of("gtins", List.of(RATED, NOT_RATED, HISENSE, UNKNOWN)))
                .path("isError").asBoolean()).isTrue();
        assertThat(call("find_better_alternatives", Map.of("gtin", "12AB")).path("isError").asBoolean()).isTrue();
        assertThat(call("find_better_alternatives", Map.of("gtin", RATED, "maxPrice", 0)).path("isError").asBoolean())
                .isTrue();
        assertThat(call("find_better_alternatives", Map.of("gtin", RATED, "limit", 0)).path("isError").asBoolean())
                .isTrue();
        assertThat(call("find_better_alternatives", Map.of("gtin", UNKNOWN)).path("isError").asBoolean()).isTrue();

        assertStructured(call("search_products", Map.of("categoryId", "washing-machine", "sortBy", "price",
                "condition", "used")));
        assertStructured(call("search_products", Map.of("categoryId", "washing-machine", "condition", "reconditionné")));
        assertStructured(call("get_product", Map.of("gtin", " " + RATED + " ")));
    }

    @Test
    void anArgumentRefusedByTheSdkNeverReachesTheLogs(CapturedOutput output) throws Exception {
        // The SDK logs a refused input at WARN, with its validator's message: never the agent's text.
        String marker = "MARQUEUR-TEXTE-UTILISATEUR";
        assertThat(call("search_products", Map.of("query", marker + "x".repeat(300))).path("isError").asBoolean())
                .isTrue();
        assertThat(call("search_products", Map.of("categoryId", "washing-machine", "sortBy", marker))
                .path("isError").asBoolean()).isTrue();
        assertThat(call("search_products", Map.of("categoryId", marker + "-".repeat(80))).path("isError").asBoolean())
                .isTrue();
        assertThat(call("get_product", Map.of("gtin", marker)).path("isError").asBoolean()).isTrue();
        assertThat(call("search_products", Map.of("categoryId", "washing-machine", "filters",
                List.of(Map.of("key", "BRAND", "values", List.of(marker + "y".repeat(120)))))).path("isError")
                .asBoolean()).isTrue();

        assertThat(output.getAll()).contains("input validation failed").doesNotContain(marker);
    }

    @Test
    void everyAnswerMatchesItsSchemaEvenFullOfAbsentValues() throws Exception {
        List<JsonNode> answers = new ArrayList<>();
        answers.add(call("list_categories", Map.of()));
        answers.add(call("search_products", Map.of("categoryId", "washing-machine", "limit", 20)));
        answers.add(call("search_products", Map.of("categoryId", "washing-machine", "includeLinks", false,
                "activeOffersOnly", false)));
        answers.add(call("search_products", Map.of("categoryId", "wine-cooler")));
        answers.add(call("search_products", Map.of("categoryId", "lave-linge")));
        answers.add(call("search_products", Map.of("query", "vide lave linge pour deux")));
        answers.add(call("search_products", Map.of("query", "lave-linge bosch", "limit", 20)));
        for (String gtin : List.of(RATED, NOT_RATED, UNCLASSIFIED, UNCOVERED_CATEGORY, HISENSE, NO_OFFER)) {
            answers.add(call("get_product", Map.of("gtin", gtin)));
            answers.add(call("find_used_alternatives", Map.of("gtin", gtin)));
            answers.add(call("price_advice", Map.of("gtin", gtin)));
        }
        answers.add(call("compare_products", Map.of("gtins", List.of(RATED, UNCLASSIFIED, UNKNOWN))));
        answers.add(call("compare_products", Map.of("gtins", List.of(NOT_RATED, NO_OFFER))));
        answers.add(call("explain_impact_score", Map.of()));
        answers.add(call("explain_impact_score", Map.of("categoryId", "washing-machine")));
        answers.add(call("get_category_stats", Map.of("categoryId", "washing-machine")));
        answers.add(call("get_category_stats", Map.of("categoryId", "washing-machine",
                "subcategoryId", "washing_machine_front_9kg")));
        answers.add(call("list_category_filters", Map.of("categoryId", "washing-machine")));
        for (String gtin : List.of(RATED, NOT_RATED, UNCLASSIFIED, UNCOVERED_CATEGORY, HISENSE, NO_OFFER)) {
            answers.add(call("find_better_alternatives", Map.of("gtin", gtin)));
        }
        answers.add(call("find_better_alternatives", Map.of("gtin", RATED, "maxPrice", 900, "limit", 50,
                "includeLinks", false)));
        // GOU-5825: a category and a score of methodology 3, with every field of version 3
        answers.add(call("get_product", Map.of("gtin", TV_V3)));
        answers.add(call("compare_products", Map.of("gtins", List.of(TV_V3, RATED))));
        answers.add(call("explain_impact_score", Map.of("categoryId", "tv")));
        answers.add(call("find_better_alternatives", Map.of("gtin", TV_V3)));

        answers.forEach(this::assertStructured);
    }

    @Test
    void theTextContentCarriesTheSameJsonForClientsWithoutStructuredContent() throws Exception {
        JsonNode result = call("get_product", Map.of("gtin", UNCLASSIFIED));

        JsonNode structured = assertStructured(result);
        assertThat(structured.path("product").path("gtin").asString()).isEqualTo("3016661234567");
        assertThat(structured.path("product").path("impactScore").path("notRatedReason").asString())
                .isEqualTo("UNCLASSIFIED");
        assertThat(structured.path("product").has("capacity")).isFalse();
    }

    @Test
    void aSiteWideSearchAcrossCategoriesMatchesItsSchema() throws Exception {
        JsonNode structured = assertStructured(call("search_products", Map.of("query", "lave-linge bosch")));

        assertThat(structured.path("products")).hasSize(2);
        assertThat(structured.path("products").path(0).path("categoryId").asString()).isEqualTo("washing-machine");
        assertThat(structured.path("products").path(1).path("categoryId").asString()).isEqualTo("tv");
        assertThat(structured.path("products").path(1).path("capacity").asString()).isEqualTo("55 pouces");
        JsonNode tvScore = structured.path("products").path(1).path("impactScore");
        assertThat(tvScore.path("positionLevel").asString()).isEqualTo("excellent");
        assertThat(tvScore.has("level")).isFalse();
        // GOU-5513: a product without rated category gives the offer facts of get_product, without score nor link.
        JsonNode notCovered = structured.path("notCovered").path(0);
        JsonNode sheet = assertStructured(call("get_product", Map.of("gtin", UNCLASSIFIED))).path("product");
        assertThat(notCovered.propertyNames()).containsExactlyInAnyOrder("gtin", "name", "offersCount", "bestOffer");
        assertThat(notCovered.path("gtin")).isEqualTo(sheet.path("gtin"));
        assertThat(notCovered.path("offersCount")).isEqualTo(sheet.path("offersCount"));
        assertThat(notCovered.path("bestOffer").propertyNames()).containsExactlyInAnyOrder("merchant", "condition",
                "price");
        assertThat(sheet.path("bestOffer").has("link")).isTrue();
        for (String field : List.of("merchant", "condition", "price")) {
            assertThat(notCovered.path("bestOffer").path(field)).isEqualTo(sheet.path("bestOffer").path(field));
        }
        // Product cards carry what a search shows: capacity, score, rank, best offer.
        JsonNode cards = assertStructured(call("search_products", Map.of("categoryId", "washing-machine")))
                .path("products");
        assertThat(cards).hasSize(2);
        assertThat(cards.path(0).path("capacity").asString()).isEqualTo("9 kg");
        assertThat(cards.path(0).path("hasUsedOffers").asBoolean()).isTrue();
        assertThat(cards.path(0).path("bestOffer").path("merchant").asString()).isEqualTo("backmarket.fr");
        assertThat(cards.path(1).path("impactScore").path("noPositionReason").asString())
                .isEqualTo("NOT_IN_LAST_RANKING");
    }

    /**
     * @return the structured content of a successful tool result, after checking that the text content is the same
     *         JSON
     */
    private JsonNode assertStructured(JsonNode result) {
        assertThat(result.path("isError").asBoolean()).as("isError of %s", result).isFalse();
        JsonNode structured = result.path("structuredContent");
        assertThat(structured.isObject()).as("structuredContent of %s", result).isTrue();
        assertThat(result.path("content")).hasSize(1);
        assertThat(jsonMapper.readTree(result.path("content").path(0).path("text").asString())).isEqualTo(structured);
        return structured;
    }

    private JsonNode call(String tool, Map<String, Object> arguments) throws Exception {
        Map<String, Object> request = Map.of("jsonrpc", "2.0", "id", IDS.incrementAndGet(), "method", "tools/call",
                "params", Map.of("name", tool, "arguments", arguments));
        HttpResponse<String> response = post(jsonMapper.writeValueAsString(request));
        assertThat(response.statusCode()).isEqualTo(200);
        return jsonMapper.readTree(response.body()).path("result");
    }

    private Map<String, JsonNode> tools() throws Exception {
        HttpResponse<String> response = post("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}");
        Map<String, JsonNode> tools = new HashMap<>();
        jsonMapper.readTree(response.body()).path("result").path("tools")
                .forEach(tool -> tools.put(tool.path("name").asString(), tool));
        return tools;
    }

    private HttpResponse<String> post(String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/mcp?client=claude"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /**
     * @return the schema of a property ({@code items} for an array), its {@code $ref} resolved in the root schema
     */
    private static JsonNode property(JsonNode root, JsonNode schema, String name) {
        JsonNode property = "items".equals(name) ? schema.path("items") : schema.path("properties").path(name);
        String ref = property.path("$ref").asString("");
        if (ref.startsWith("#/$defs/")) {
            property = root.path("$defs").path(ref.substring("#/$defs/".length()));
        }
        assertThat(property.isObject()).as("property %s of %s", name, schema).isTrue();
        return property;
    }

    private static List<String> names(JsonNode array) {
        List<String> names = new ArrayList<>();
        array.forEach(node -> names.add(node.asString()));
        return names;
    }

    /**
     * A front-api answering from the fixtures: the products by GTIN (404 otherwise), the washing-machine category,
     * two cards for its searches, and empty pages for the searches read for their counts and aggregations.
     */
    private static HttpServer frontApiStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", ToolContractTest::answer);
            server.start();
            return server;
        }
        catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void answer(HttpExchange exchange) throws IOException {
        String request = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String path = exchange.getRequestURI().getPath();
        String body = switch (path) {
            case "/category" -> fixture("categories.json");
            case "/category/washing-machine" -> fixture("category-washing-machine.json");
            case "/category/tv" -> fixture("category-tv-v3.json");
            case "/category/washing-machine/impact-score-stats" -> fixture("impact-score-stats-washing-machine.json");
            case "/stats/categories" -> fixture("stats-categories.json");
            case "/products/fields/filters/washing-machine" -> fixture("fields-washing-machine.json");
            case "/products/cards" -> fixture("cards-washing-machine.json");
            case "/products" -> "{\"products\":{\"page\":{\"totalElements\":0},\"data\":[]},\"aggregations\":[]}";
            case "/products/search" -> request.contains("\"query\":\"vide") ? EMPTY_SEARCH : siteWideSearch();
            default -> product(path);
        };
        byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(body == null ? 404 : 200, body == null ? -1 : bytes.length);
        if (body != null) {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    /**
     * A site-wide search across two rated categories, with a product without category apart.
     */
    private static String siteWideSearch() {
        String tv = "{\"gtin\":4242005321469,\"fullSlug\":\"/televiseurs/tv-x\",\"base\":{\"vertical\":\"tv\"},"
                + "\"names\":{\"displayName\":\"TV X 55\"},\"attributes\":{\"indexedAttributes\":{\"DIAGONALE_POUCES\":"
                + "{\"name\":\"Diagonale\",\"value\":\"55\",\"numericValue\":55.0}}},\"scores\":{\"scores\":{\"ECOSCORE\":"
                + "{\"value\":12.0}},\"impactScore\":{\"status\":\"RATED\",\"currentMethodologyVersion\":2,"
                + "\"position\":40,\"ratedCount\":900,\"betterThanPercent\":95,\"level\":\"excellent\"}},"
                + "\"offers\":{\"offersCount\":1,\"bestPrice\":{\"datasourceName\":\"darty.com\",\"condition\":\"NEW\","
                + "\"price\":499.0,\"affiliationToken\":\"H4sI%2Btv%3D\"}}}";
        return "{\"verticalGroups\":[{\"verticalId\":\"washing-machine\",\"results\":[{\"product\":"
                + fixture("product-rated.json") + ",\"score\":3.2}]},{\"verticalId\":\"tv\",\"results\":[{\"product\":"
                + tv + ",\"score\":2.1}]}],\"missingVerticalResults\":[{\"product\":" + fixture("product-not-covered.json")
                + ",\"score\":1.0}],\"accessoryResults\":[]}";
    }

    private static String product(String path) {
        return switch (path.replace("/products/", "")) {
            case RATED -> fixture("product-rated.json");
            case NOT_RATED -> fixture("product-not-rated.json");
            case UNCLASSIFIED -> fixture("product-not-covered.json");
            case UNCOVERED_CATEGORY -> fixture("product-uncovered-category.json");
            case HISENSE -> fixture("product-hisense.json");
            case TV_V3 -> fixture("product-tv-v3.json");
            // Rated, without any offer nor history.
            case NO_OFFER -> "{\"gtin\":" + NO_OFFER + ",\"base\":{\"vertical\":\"washing-machine\"},"
                    + "\"scores\":{\"scores\":{\"ECOSCORE\":{\"value\":12.0}},\"impactScore\":{\"status\":\"RATED\","
                    + "\"currentMethodologyVersion\":2,\"methodologyVersion\":2}}}";
            default -> null;
        };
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
