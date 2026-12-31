package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationBucket;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolInputs.ProductFilter;
import org.open4goods.mcpserver.dto.ToolInputs.SearchQuery;
import org.open4goods.mcpserver.dto.ToolResults;
import org.open4goods.mcpserver.dto.ToolResults.CategoriesResult;
import org.open4goods.mcpserver.dto.ToolResults.CategoryFiltersResult;
import org.open4goods.mcpserver.dto.ToolResults.CategoryStatsResult;
import org.open4goods.mcpserver.dto.ToolResults.ComparisonResult;
import org.open4goods.mcpserver.dto.ToolResults.CriterionView;
import org.open4goods.mcpserver.dto.ToolResults.CriterionWeightView;
import org.open4goods.mcpserver.dto.ToolResults.ImpactScoreView;
import org.open4goods.mcpserver.dto.ToolResults.MethodologyResult;
import org.open4goods.mcpserver.dto.ToolResults.NewPriceStats;
import org.open4goods.mcpserver.dto.ToolResults.OfferView;
import org.open4goods.mcpserver.dto.ToolResults.PriceAdviceResult;
import org.open4goods.mcpserver.dto.ToolResults.PriceTrendView;
import org.open4goods.mcpserver.dto.ToolResults.ProductSheet;
import org.open4goods.mcpserver.dto.ToolResults.ScoreBucket;
import org.open4goods.mcpserver.dto.ToolResults.SearchResult;
import org.open4goods.mcpserver.dto.ToolResults.UsedAlternativesResult;
import org.open4goods.mcpserver.exception.InvalidInputException;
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
    private static final long UNCOVERED_CATEGORY = 4242005777777L;
    private static final long HISENSE = 6901101830371L;
    /** A television rated in methodology 3, with the detail of its score. */
    private static final long TV_V3 = 8806095491998L;
    private static final long REALME = 6941764466838L;
    /** Start of the body of the active offers count, which also counts the products per offer condition. */
    private static final String CONDITIONS_AGG = "{\"aggs\":{\"aggs\":[{\"name\":\"conditions\",\"field\":\"price.conditions\","
            + "\"type\":\"terms\",\"buckets\":5}]}";
    private static final String CONDITIONS_BUCKETS = "{\"name\":\"conditions\",\"type\":\"terms\",\"buckets\":["
            + "{\"key\":\"NEW\",\"count\":580,\"missing\":false},{\"key\":\"OCCASION\",\"count\":90,\"missing\":false}]}";

    /**
     * Aggregations of the washing-machine filters: USAGE_COST_YEAR is filled in by no product, so
     * list_category_filters leaves it out.
     */
    private static final String MEASURED_FILTERS = """
            {"name":"USAGE_COST_YEAR","type":"range","buckets":[{"key":"ES-UNKNOWN","count":612,"missing":true}]},
            {"name":"CLASSE_ENERGY","type":"terms","buckets":[{"key":"C","count":300,"missing":false},
              {"key":"A","count":200,"missing":false},{"key":"INCONNUE","count":20,"missing":false},
              {"key":"A+++","count":15,"missing":false},{"key":"B","count":10,"missing":false},
              {"key":"ES-UNKNOWN","count":112,"missing":true}]},
            {"name":"WIDTH","type":"range","buckets":[{"key":"0.0","to":1.0E9,"count":600,"missing":false},
              {"key":"ES-UNKNOWN","count":12,"missing":true}],"min":44.8,"max":70.0},
            {"name":"WASHING_CAPACITY","type":"range","buckets":[{"key":"0.0","to":1.0E9,"count":590,"missing":false}],
              "min":5.0,"max":12.0},
            {"name":"INSTALLATION_TYPE","type":"terms","buckets":[{"key":"HUBLOT","count":500,"missing":false,
              "label":"Hublot"},{"key":"TOP","count":112,"missing":false}]},
            {"name":"HAS_WIFI","type":"terms","buckets":[{"key":"TRUE","count":140,"missing":false},
              {"key":"ES-UNKNOWN","count":472,"missing":true}]},
            {"name":"SPIN_SPEED","type":"range","buckets":[{"key":"0.0","to":1.0E9,"count":402,"missing":false}],
              "min":1000.0,"max":1600.0},
            {"name":"BRAND","type":"terms","buckets":[{"key":"BOSCH","count":120,"missing":false},
              {"key":"SAMSUNG","count":90,"missing":false}]}
            """;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private MockRestServiceServer server;
    private EcoProductService service;
    private CategoryStatsService statsService;
    private CategoryFilterService filterService;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(FRONT);
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        McpServerProperties properties = new McpServerProperties();
        properties.setSiteBaseUrl("https://nudger.fr/");
        FrontApiClient client = new FrontApiClient(builder.build(), properties);
        LinkService links = new LinkService(properties);
        Clock clock = Clock.fixed(Instant.parse("2026-11-28T10:00:00Z"), ZoneId.of("Europe/Paris"));
        CategoryCatalogService catalog = new CategoryCatalogService(client, links);
        filterService = new CategoryFilterService(client, catalog);
        service = new EcoProductService(client, catalog, filterService, new ProductViewMapper(links, properties), links, properties);
        statsService = new CategoryStatsService(client, catalog, clock);
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/category?")))
                .andExpect(queryParam("onlyEnabled", "true"))
                .andRespond(withSuccess(fixture("categories.json"), MediaType.APPLICATION_JSON));
    }

    @Test
    void listCategoriesKeepsEnabledOnesInSiteOrder() {
        CategoriesResult result = service.listCategories();

        assertThat(result.categories()).extracting("id").containsExactly("washing-machine", "tv");
        assertThat(result.categories().getFirst().url()).isEqualTo("https://nudger.fr/lave-linge?utm_source=mcp&utm_medium=mcp");
    }

    @Test
    void listCategoriesGivesTheSubcategoriesWithTheirSitePage() {
        CategoriesResult result = service.listCategories();

        assertThat(result.categories().getFirst().subcategories()).singleElement().satisfies(subcategory -> {
            assertThat(subcategory.id()).isEqualTo("washing_machine_front_9kg");
            assertThat(subcategory.name()).isEqualTo("Lave-linge hublot 9 kg et plus");
            assertThat(subcategory.url()).isEqualTo("https://nudger.fr/lave-linge/lave-linge-hublot-9-kg?utm_source=mcp&utm_medium=mcp");
        });
        assertThat(result.categories().get(1).subcategories()).isNull();
        assertThat(jsonMapper.writeValueAsString(result)).doesNotContain("activatedFilters");
    }

    @Test
    void searchInCategoryRanksByImpactScoreAndDropsUnratedProducts() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/cards?verticalId=washing-machine")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(queryParam("pageSize", "10"))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]},
                         "filters":{"filters":[{"field":"price.minPrice.price","operator":"range","max":600.0},
                                               {"field":"offersCount","operator":"range","min":1.0}]}}
                        """, true))
                .andRespond(withSuccess(page("product-rated.json", "product-not-rated.json"), MediaType.APPLICATION_JSON));

        SearchResult result = service.search(query(null, "washing-machine", 600.0, null, null, null), "claude");

        assertThat(result.products()).singleElement().satisfies(product -> {
            assertThat(product.gtin()).isEqualTo(String.valueOf(RATED));
            assertThat(product.impactScore().rated()).isTrue();
            assertThat(product.impactScore().scoreOn20()).isEqualTo(16.2);
            assertThat(product.impactScore().position()).isEqualTo(3);
            assertThat(product.impactScore().rankedAmong()).isEqualTo(120);
            assertThat(product.categoryId()).isEqualTo("washing-machine");
            assertThat(product.impactScore().betterThanPercent()).isEqualTo(97);
            assertThat(product.capacity()).isEqualTo("9 kg");
            assertThat(product.productUrl()).isEqualTo("https://nudger.fr/lave-linge/lave-linge-bosch-wgg244a9fr?utm_source=mcp&utm_medium=mcp");
            assertThat(product.bestOffer().link()).isEqualTo("https://nudger.fr/contrib/H4sI%2Bused1%3D?from=/mcp/claude");
        });
        assertThat(result.rankedBy()).startsWith("ImpactScore décroissant");
        assertThat(result.categoryId()).isEqualTo("washing-machine");
        assertThat(result.note()).contains("1 produit(s) sans ImpactScore");
        assertThat(result.disclosure()).isEqualTo(EcoProductService.DISCLOSURE);
        assertNoRawMerchantData(result);
        server.verify();
    }

    @Test
    void searchForUsedProductsFiltersOnConditionAndShowsTheBestUsedOffer() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/cards?verticalId=washing-machine")))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"price.minPrice.price","order":"asc"}]},
                         "filters":{"filters":[{"field":"price.conditions","operator":"term","terms":["OCCASION","REFURBISHED"]},
                                               {"field":"offersCount","operator":"range","min":1.0}]}}
                        """, true))
                .andRespond(withSuccess(page("product-rated.json"), MediaType.APPLICATION_JSON));

        SearchResult result = service.search(query("bosch", "washing-machine", null, "reconditionné", "prix", 3),
                "chatgpt");

        assertThat(result.rankedBy()).isEqualTo("prix croissant");
        assertThat(result.products().getFirst().bestOffer().condition()).isEqualTo("occasion");
        assertThat(result.products().getFirst().bestOffer().link()).endsWith("?from=/mcp/chatgpt");
        server.verify();
    }

    @Test
    void searchInAnUncoveredCategoryNeverQueriesProducts() {
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/products")));

        SearchResult result = service.search(query(null, "wine-cooler", null, null, null, null), "claude");

        assertThat(result.products()).isEmpty();
        assertThat(result.categoryId()).isNull();
        assertThat(result.note()).isEqualTo("Catégorie non couverte par Nudger : wine-cooler n'a pas d'ImpactScore. "
                + "Catégories couvertes : washing-machine, tv.");
        assertThat(result.disclosure()).isNull();
    }

    @Test
    void anUnknownCategoryIdIsNamedWithTheValidIdsAndTheClosestOne() {
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/products")));

        // The page slug of washing-machine, as an agent reading the site would guess it.
        SearchResult bySlug = service.search(query(null, "lave-linge", null, null, null, null), "claude");
        assertThat(bySlug.categoryId()).isNull();
        assertThat(bySlug.note()).isEqualTo("Identifiant de catégorie inconnu : « lave-linge ». Utilise un identifiant "
                + "de list_categories : washing-machine, tv. Le plus proche : washing-machine.");

        assertThatThrownBy(() -> statsService.stats("washing-machin", null))
                .isInstanceOf(InvalidInputException.class)
                .hasMessage("Identifiant de catégorie inconnu : « washing-machin ». Utilise un identifiant de "
                        + "list_categories : washing-machine, tv. Le plus proche : washing-machine.");
        assertThatThrownBy(() -> service.methodology("refrigerator"))
                .hasMessage("Identifiant de catégorie inconnu : « refrigerator ». Utilise un identifiant de "
                        + "list_categories : washing-machine, tv.");
        assertThatThrownBy(() -> service.methodology("wine-cooler")).hasMessageContaining("non couverte par Nudger");
    }

    @Test
    void oversizedTextIsRejectedBeforeAnyFrontApiCall() {
        // No expectation left: any front-api request, even the category list, would fail the test.
        server.reset();
        String tenKilobytes = "x".repeat(10_000);

        assertThatThrownBy(() -> service.search(query(tenKilobytes, null, null, null, null, null), "claude"))
                .isInstanceOf(InvalidInputException.class)
                .hasMessage("query est trop long : 200 caractères au plus. Garde la marque, le modèle ou le type de "
                        + "produit.");
        assertThatThrownBy(() -> service.search(query(tenKilobytes, "washing-machine", null, null, null, null),
                "claude")).hasMessageStartingWith("query est trop long");
        assertThatThrownBy(() -> service.search(new SearchQuery(null, "washing-machine", null, null, null, null, null,
                null, List.of(new ProductFilter("BRAND", null, null, List.of("Bosch", tenKilobytes))), null, null),
                "claude"))
                .isInstanceOf(InvalidInputException.class)
                .hasMessage("Une valeur de filtre est trop longue : 100 caractères au plus. Utilise les valeurs "
                        + "renvoyées par list_category_filters.");
        assertThatThrownBy(() -> service.search(new SearchQuery(null, "washing-machine", null, null, null, null, null,
                null, List.of(new ProductFilter(tenKilobytes, 1.0, null, null)), null, null), "claude"))
                .hasMessageStartingWith("Une clé de filtre est trop longue");
        assertThatThrownBy(() -> service.search(query(null, tenKilobytes, null, null, null, null), "claude"))
                .hasMessage("categoryId est trop long : 64 caractères au plus. Utilise un identifiant renvoyé par "
                        + "list_categories.");
        assertThatThrownBy(() -> statsService.stats(tenKilobytes, null)).hasMessageStartingWith("categoryId est trop long");
        assertThatThrownBy(() -> filterService.describe(tenKilobytes)).hasMessageStartingWith("categoryId est trop long");
        assertThatThrownBy(() -> service.compare(java.util.Collections.nCopies(1_000, "4242005321452"), "claude"))
                .hasMessage("Donne entre 2 et 3 GTIN.");
        server.verify();
    }

    @Test
    void globalSearchSeparatesProductsOutsideTheCoveredCategories() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/search")))
                .andExpect(content().json("""
                        {"query":"lave-linge bosch","pageNumber":0,"pageSize":5,
                         "filters":{"filters":[{"field":"offersCount","operator":"range","min":1.0}]}}
                        """, true))
                .andRespond(withSuccess("""
                        {"verticalGroups":[{"verticalId":"washing-machine","results":[{"product":%s,"score":3.2}]}],
                         "missingVerticalResults":[{"product":%s}],
                         "accessoryResults":[]}
                        """.formatted(fixture("product-rated.json"), fixture("product-not-covered.json")),
                        MediaType.APPLICATION_JSON));

        SearchResult result = service.search(query("lave-linge bosch", null, null, null, null, null), "autre");

        assertThat(result.rankedBy()).isEqualTo("pertinence");
        assertThat(result.products()).extracting("gtin").containsExactly(String.valueOf(RATED));
        assertThat(result.notCovered()).extracting("gtin").containsExactly(String.valueOf(NOT_COVERED));
        // GOU-5513: the offer facts of the same call, never the link, even with includeLinks at its default.
        assertThat(result.notCovered().getFirst().offersCount()).isEqualTo(1);
        assertThat(result.notCovered().getFirst().bestOffer()).isEqualTo(new OfferView("amazon.fr", "neuf", 29.0, null));
        assertThat(result.note()).contains("ne sont classés dans aucune catégorie notée (pas encore classés, ou "
                + "accessoires)", "meilleur prix parmi les marchands suivis")
                .doesNotContain("hors des catégories notées");
        server.verify();
    }

    @Test
    void anEmptySiteWideSearchTellsTheAgentHowToSearchAgain() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/search")))
                .andRespond(withSuccess("""
                        {"verticalGroups":[],"missingVerticalResults":[],"accessoryResults":[]}
                        """, MediaType.APPLICATION_JSON));

        SearchResult result = service.search(query("dishwasher for two", null, null, null, null, null), "claude");

        assertThat(result.products()).isEmpty();
        assertThat(result.note()).isEqualTo(EcoProductService.NO_RESULT_NOTE);
        assertThat(result.note()).contains("en français").contains("get_product").contains("categoryId");
        assertThat(result.disclosure()).isNull();
    }

    @Test
    void anEmptySearchInACategoryWithAQuerySuggestsFilters() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/cards?verticalId=washing-machine")))
                .andRespond(withSuccess("{\"products\":{\"data\":[]}}", MediaType.APPLICATION_JSON));

        SearchResult result = service.search(query("compact", "washing-machine", null, null, null, null), "claude");

        assertThat(result.products()).isEmpty();
        assertThat(result.note()).startsWith("Aucun produit ne correspond à ces critères dans cette catégorie.")
                .contains("en français").contains("list_category_filters");
        server.verify();
    }

    @Test
    void searchNeedsAQueryOrACategory() {
        assertThatThrownBy(() -> service.search(query(" ", null, null, null, null, null), "claude"))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.search(query("x", null, null, "abimé", null, null), "claude"))
                .hasMessageContaining("neuf ou occasion");
        // The spellings the inputSchema publishes, and no other: the SDK refuses any other before the tool runs.
        assertThat(EcoProductService.CONDITION_VALUES).allSatisfy(value -> assertThat(
                EcoProductService.normalizeCondition(value)).isIn(ProductViewMapper.NEW, ProductViewMapper.OCCASION));
        assertThat(EcoProductService.normalizeCondition("refurbished")).isEqualTo(ProductViewMapper.OCCASION);
        assertThat(EcoProductService.SORT_VALUES).allSatisfy(value -> assertThat(
                EcoProductService.normalizeSort(value)).isIn("impact", "prix"));
        assertThatThrownBy(() -> EcoProductService.normalizeSort("écologie")).hasMessageContaining("impact ou prix");
        assertThatThrownBy(() -> service.search(new SearchQuery("x", null, null, null, null, null, null, 12.0, null,
                null, null), "claude")).hasMessageContaining("demandent une catégorie");
        assertThatThrownBy(() -> service.search(new SearchQuery(null, "washing-machine", null, null, null, null, null,
                21.0, null, null, null), "claude")).hasMessageContaining("entre 0 et 20");
    }

    @Test
    void theOfferListsOfASheetComeAfterItsBestOfferWithoutRepeatingIt() {
        long gtin = 4242005000003L;
        StringBuilder offers = new StringBuilder();
        for (int index = 0; index < 5; index++) {
            offers.append(index == 0 ? "" : ",").append("{\"datasourceName\":\"m").append(index)
                    .append(".fr\",\"condition\":\"NEW\",\"price\":").append(300 + index * 10)
                    .append(",\"affiliationToken\":\"t").append(index).append("\"}");
        }
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/" + gtin + "?")))
                .andRespond(withSuccess("{\"gtin\":" + gtin + ",\"base\":{\"vertical\":\"washing-machine\"},"
                        + "\"offers\":{\"offersCount\":5,\"offersByCondition\":{\"NEW\":[" + offers + "]}}}",
                        MediaType.APPLICATION_JSON));
        expectCategoryDetails();

        ProductSheet sheet = service.productSheet(String.valueOf(gtin), "claude");

        assertThat(sheet.product().bestOffer().merchant()).isEqualTo("m0.fr");
        // The best offer, then the next three.
        assertThat(sheet.newOffers()).extracting("merchant").containsExactly("m1.fr", "m2.fr", "m3.fr");
        assertThat(sheet.usedOffers()).isEmpty();
    }

    @Test
    void productSheetListsCriteriaOffersAndPrices() {
        expectProduct(RATED, "product-rated.json");
        expectCategoryDetails();

        ProductSheet sheet = service.productSheet(" 4242005321452 ", "claude");

        assertThat(sheet.energyClass()).isEqualTo("A");
        // The matrix of the category only: the composite ENERGY_CONSUMPTION is not a criterion, a virtual (imputed)
        // score counts as missing, and the weights are spread over the criteria filled in.
        assertThat(sheet.criteria()).extracting("id", "scoreOn20", "weightPercent").containsExactly(
                tuple("ENERGY_CONSUMPTION_100_CYCLES", 17.2, 55.0),
                tuple("CLASSE_ENERGY", 20.0, 45.0),
                tuple("WATER_CONSUMPTION", null, null),
                tuple("REPAIRABILITY_OR_DURABILITY_INDEX", null, null),
                tuple("WARRANTY", null, null),
                tuple("NOISE_LEVEL", null, null),
                tuple("WEIGHT", null, null),
                tuple("POWER_CONSUMPTION_OFF", null, null));
        assertThat(sheet.criteria().getFirst().name()).isEqualTo("Consommation d'énergie (100 cycles)");
        // Equal prices in merchant order; an offer with a raw merchant URL only is never shown, however cheap.
        assertThat(sheet.newOffers()).extracting("merchant", "price").containsExactly(tuple("darty.com", 549.0),
                tuple("fnac.com", 549.0), tuple("boulanger.com", 579.0));
        // The best offer of the product is the used one: the used list does not repeat it.
        assertThat(sheet.product().bestOffer().merchant()).isEqualTo("backmarket.fr");
        assertThat(sheet.usedOffers()).isEmpty();
        PriceTrendView prices = sheet.newPrices();
        assertThat(prices.trend()).isEqualTo("baisse");
        assertThat(prices.lowestPrice()).isEqualTo(529.0);
        // The history has no merchant: no usual price (GOU-3205), never front-api's mean of 715 EUR either.
        assertThat(prices.medianPrice()).isNull();
        assertThat(prices.historySince()).isEqualTo(LocalDate.of(2025, 12, 1));
        assertThat(sheet.note()).isNull();
        assertThat(jsonMapper.writeValueAsString(sheet)).doesNotContain("averagePrice")
                .doesNotContain("\"ENERGY_CONSUMPTION\"");
        assertNoRawMerchantData(sheet);
    }

    @Test
    void anImpactScoreIsTheWeightedMeanOfTheCriteriaOfItsSheet() {
        expectProduct(HISENSE, "product-hisense.json");
        expectCategoryDetails();

        ProductSheet sheet = service.productSheet(String.valueOf(HISENSE), "claude");

        // Beta, 28/11: 17.5/20 with 7 of the 8 criteria; the repairability index is missing. The fixture's relative
        // scores are not round, and its ImpactScore is the api's V2 formula on them: 17.5442...
        assertThat(sheet.product().impactScore().scoreOn20()).isEqualTo(17.5);
        assertThat(sheet.criteria()).extracting("id").doesNotContain("ENERGY_CONSUMPTION", "DURABILITY")
                .contains("REPAIRABILITY_OR_DURABILITY_INDEX");
        double weighted = sheet.criteria().stream()
                .filter(criterion -> criterion.scoreOn20() != null)
                .mapToDouble(criterion -> criterion.weightPercent() * criterion.scoreOn20() / 100)
                .sum();
        assertThat(weighted).isCloseTo(17.544226, org.assertj.core.data.Offset.offset(0.01));
        assertThat(sheet.criteria().stream().filter(criterion -> criterion.weightPercent() != null)
                .mapToDouble(criterion -> criterion.weightPercent()).sum())
                .isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.05));
        assertThat(sheet.criteria()).extracting("imputed").containsOnlyNulls();
        assertThat(sheet.product().capacity()).isEqualTo("8 kg");
        // Prices keep their cents: the lowest price is the current one, not 340.0 above 339.99.
        assertThat(sheet.newPrices().currentPrice()).isEqualTo(339.99);
        assertThat(sheet.newPrices().lowestPrice()).isEqualTo(339.99);
        assertThat(sheet.newPrices().medianPrice()).isNull();
        assertThat(sheet.newPrices().historySince()).isEqualTo(LocalDate.of(2025, 12, 5));
    }

    @Test
    void productSheetGivesTheConfiguredTechnicalAttributesWithTheirUnit() {
        expectProduct(RATED, "product-rated.json");
        expectCategoryDetails();

        ProductSheet sheet = service.productSheet(String.valueOf(RATED), "claude");

        // Category order; NOISE_LEVEL has no configuration, SPIN_SPEED no value.
        assertThat(sheet.attributes()).extracting("key", "name", "value", "unit").containsExactly(
                tuple("WASHING_CAPACITY", "Capacité de lavage", "9", "kg"),
                tuple("WIDTH", "Largeur", "59.8", "cm"),
                tuple("INSTALLATION_TYPE", "Type d'installation", "HUBLOT", null));
        assertThat(jsonMapper.writeValueAsString(sheet)).doesNotContain("sourcing").doesNotContain("icecat.biz")
                .doesNotContain("COULEUR");
    }

    @Test
    void aProductWithoutCategoryIsUnclassifiedNotOutsideTheCoveredCategories() {
        expectProduct(NOT_COVERED, "product-not-covered.json");

        ProductSheet sheet = service.productSheet(String.valueOf(NOT_COVERED), "claude");

        assertThat(sheet.product().impactScore().rated()).isFalse();
        // front-api has not matched it to a category yet: its category may well be rated (iPhone 15, 28/11).
        assertThat(sheet.product().impactScore().notRatedReason()).isEqualTo("UNCLASSIFIED");
        assertThat(sheet.product().categoryCovered()).isFalse();
        assertThat(sheet.criteria()).isEmpty();
        assertThat(sheet.note()).isEqualTo(EcoProductService.UNCLASSIFIED_NOTE)
                .contains("pas encore classé").doesNotContain("catégorie notée par Nudger :");
        // As front-api sends it today: no stored token, the tracked path in url.
        assertThat(sheet.product().bestOffer().link()).isEqualTo("https://nudger.fr/contrib/H4sI%2Bgp%3D?from=/mcp/claude");
    }

    @Test
    void aProductOfAKnownCategoryThatNudgerDoesNotRateIsNotCovered() {
        expectProduct(UNCOVERED_CATEGORY, "product-uncovered-category.json");

        ProductSheet sheet = service.productSheet(String.valueOf(UNCOVERED_CATEGORY), "claude");

        assertThat(sheet.product().impactScore().notRatedReason()).isEqualTo("CATEGORY_NOT_COVERED");
        assertThat(sheet.product().categoryId()).isEqualTo("wine-cooler");
        assertThat(sheet.note()).contains("catégorie que Nudger ne note pas");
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
        expectCategoryDetails();

        ComparisonResult result = service.compare(List.of(String.valueOf(NOT_RATED), String.valueOf(RATED)), "claude");

        assertThat(result.products()).hasSize(2);
        assertThat(result.bestImpactGtin()).isEqualTo(String.valueOf(RATED));
        assertThat(result.products().getFirst().product().impactScore().notRatedReason()).isEqualTo("LOW_COVERAGE");
        // EPREL writes A++ as APP; without the indexed attribute the label is restored.
        assertThat(result.products().getFirst().energyClass()).isEqualTo("A++");
        assertThat(result.products().getFirst().criteria()).isNull();
        // The ids of get_product and explain_impact_score, not their labels.
        assertThat(result.products().get(1).criteria()).extracting("id", "scoreOn20")
                .startsWith(tuple("ENERGY_CONSUMPTION_100_CYCLES", 17.2), tuple("CLASSE_ENERGY", 20.0));
        assertThatThrownBy(() -> service.compare(List.of(String.valueOf(RATED)), "claude"))
                .hasMessageContaining("entre 2 et 3");
    }

    @Test
    void usedAlternativesComputeTheSavingAgainstNew() {
        expectProduct(RATED, "product-rated.json");

        UsedAlternativesResult result = service.usedAlternatives(String.valueOf(RATED), "claude");

        assertThat(result.bestNewPrice()).isEqualTo(549.0);
        assertThat(result.product().bestOffer().price()).isEqualTo(389.0);
        // The only used offer is the best one, which the list does not repeat.
        assertThat(result.usedOffers()).isEmpty();
        assertThat(result.savingPercent()).isEqualTo(29.1);
        assertThat(result.usedPrices().trend()).isEqualTo("stable");
    }

    @Test
    void priceAdviceComparesTheCurrentPriceWithoutCommercialEvents() {
        expectProduct(RATED, "product-rated.json");
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/commercial-events")));

        PriceAdviceResult result = service.priceAdvice(String.valueOf(RATED), "claude");

        assertThat(result.signal()).isEqualTo("PRIX_BAS");
        assertThat(result.signalRule()).contains("médian").contains("historySince");
        // front-api's best new offer alternates between equal prices: the server picks by merchant name.
        assertThat(result.product().bestOffer().merchant()).isEqualTo("darty.com");
        // The owner removed the commercial calendar from the MCP contract (2026-11-28).
        assertThat(PriceAdviceResult.class.getRecordComponents()).extracting("name").doesNotContain("upcomingEvents");
        assertThat(jsonMapper.writeValueAsString(result)).doesNotContain("upcomingEvents").doesNotContain("Black Friday");
        server.verify();
    }

    /**
     * GOU-3000, Hisense WF3S8043BB3 before the history stored merchants: the prod history of nudger.fr since
     * 2026-05-11 (29 changes), e.leclerc at 339.99 EUR. The 900 to 1,279 EUR marketplace prices of the days e.leclerc
     * was missing make the median 943.73 EUR (902.45 on beta), and 339.99 EUR looks 64 % below it. Since GOU-3205,
     * no usual price: e.leclerc has no record of its own. The price is still the lowest one.
     */
    @Test
    void priceAdviceOfHisenseBeforeTheMerchantWasStored() {
        expectProduct(HISENSE, "product-hisense-history-before.json");

        PriceAdviceResult result = service.priceAdvice(String.valueOf(HISENSE), "claude");

        assertThat(result.newPrices()).extracting("currentPrice", "trend", "lastVariation", "lastVariationMerchant",
                "lowestPrice", "medianPrice", "medianMerchant", "highestPrice")
                .containsExactly(339.99, "baisse", -60.0, null, 339.99, null, null, 1278.99);
        assertThat(result.signal()).isEqualTo("PRIX_BAS");
    }

    /**
     * The same history once each record has its merchant (attribution reconstructed from the current offers and the
     * recurring prices): the usual price is e.leclerc's median, 429 EUR, and the marketplace prices no longer make
     * 339.99 EUR look aberrant. The lowest and highest prices stay those of any merchant.
     */
    @Test
    void priceAdviceOfHisenseOnceTheHistoryHasItsMerchants() {
        expectProduct(HISENSE, "product-hisense-history-after.json");

        PriceAdviceResult result = service.priceAdvice(String.valueOf(HISENSE), "claude");

        assertThat(result.newPrices()).extracting("currentPrice", "trend", "lastVariation", "lastVariationMerchant",
                "lowestPrice", "medianPrice", "medianMerchant", "highestPrice")
                .containsExactly(339.99, "baisse", -60.0, "e.leclerc", 339.99, 429.0, "e.leclerc", 1278.99);
        assertThat(result.signal()).isEqualTo("PRIX_BAS");
    }

    /**
     * GOU-3000, Realme GT 7 12/256 (6941764466838) before the history stored merchants: fnac.com at 1,000 EUR is the
     * only offer left; the trend compares it with darty.com's 399 EUR and reads "+601 EUR at Fnac". Since GOU-3205,
     * fnac.com has no record of its own: no usual price, and a price far from the lowest gets no signal.
     */
    @Test
    void priceAdviceOfRealmeBeforeTheMerchantWasStored() {
        expectProduct(REALME, "product-realme-history-before.json");

        PriceAdviceResult result = service.priceAdvice(String.valueOf(REALME), "claude");

        assertThat(result.product().bestOffer().merchant()).isEqualTo("fnac.com");
        assertThat(result.newPrices()).extracting("currentPrice", "trend", "lastVariation", "lastVariationMerchant",
                "lowestPrice", "medianPrice", "medianMerchant")
                .containsExactly(1000.0, "hausse", 601.0, null, 298.99, null, null);
        assertThat(result.signal()).isEqualTo("DONNEES_INSUFFISANTES");
    }

    /**
     * Once each record has its merchant: fnac.com is stable at its own 1,000 EUR (the variation names it). Its own
     * median, 1,000 EUR, is capped by the median of all records, 699.99 EUR, which stays the usual price: the price
     * is still flagged high, never called usual at fnac.com.
     */
    @Test
    void priceAdviceOfRealmeOnceTheHistoryHasItsMerchants() {
        expectProduct(REALME, "product-realme-history-after.json");

        PriceAdviceResult result = service.priceAdvice(String.valueOf(REALME), "claude");

        assertThat(result.newPrices()).extracting("currentPrice", "trend", "lastVariation", "lastVariationMerchant",
                "lowestPrice", "medianPrice", "medianMerchant")
                .containsExactly(1000.0, "stable", 0.0, "fnac.com", 298.99, 699.99, null);
        assertThat(result.signal()).isEqualTo("PRIX_ELEVE");
    }

    @Test
    void priceSignalFollowsItsPublishedRule() {
        PriceTrendView prices = new PriceTrendView(null, null, null, null, 100.0, null, 120.0, null, null, null);

        assertThat(EcoProductService.signal(104.0, prices)).isEqualTo("PRIX_BAS");
        assertThat(EcoProductService.signal(115.0, prices)).isEqualTo("PRIX_HABITUEL");
        assertThat(EcoProductService.signal(132.0, prices)).isEqualTo("PRIX_ELEVE");
        assertThat(EcoProductService.signal(132.0, new PriceTrendView(null, null, null, null, null, null, null, null, null, null)))
                .isEqualTo("DONNEES_INSUFFISANTES");
        // Without usual price (GOU-3205), only a price near the lowest one gets a signal.
        PriceTrendView noUsualPrice = new PriceTrendView(null, null, null, null, 100.0, null, null, null, null, null);
        assertThat(EcoProductService.signal(104.0, noUsualPrice)).isEqualTo("PRIX_BAS");
        assertThat(EcoProductService.signal(115.0, noUsualPrice)).isEqualTo("DONNEES_INSUFFISANTES");
        assertThat(EcoProductService.signal(300.0, noUsualPrice)).isEqualTo("DONNEES_INSUFFISANTES");
        assertThat(EcoProductService.signal(null, prices)).isEqualTo("DONNEES_INSUFFISANTES");
        assertThat(EcoProductService.signal(99.0, null)).isEqualTo("DONNEES_INSUFFISANTES");
    }

    /**
     * GOU-4438: with the brand criterion active, front-api's brandCriteria gives a "brand" entry with its source and
     * edition; the product criteria keep exactly their fields of before.
     */
    @Test
    void methodologyGivesTheBrandCriterionAsABrandEntryOutOfTheCoverage() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/category/washing-machine")))
                .andRespond(withSuccess(fixture("category-washing-machine-brand.json"), MediaType.APPLICATION_JSON));

        MethodologyResult result = service.methodology("washing-machine");

        assertThat(result.criteria()).extracting("id", "weightPercent", "type").contains(
                tuple("ENERGY_CONSUMPTION_100_CYCLES", 23.7, null), tuple("BRAND_RELIABILITY", 5.0, "brand"));
        CriterionWeightView brand = result.criteria().stream().filter(c -> "brand".equals(c.type())).findFirst()
                .orElseThrow();
        assertThat(brand.name()).isEqualTo("Fiabilité de la marque");
        assertThat(brand.source()).startsWith("Baromètre SAV Fnac Darty");
        assertThat(brand.edition()).isEqualTo("2026");
        assertThat(brand.sourceUrl()).isEqualTo("https://www.fnacdarty.com/barometre-sav");
        assertThat(brand.note()).startsWith("Donnée de marque, hors couverture");
        for (CriterionWeightView criterion : result.criteria()) {
            if (criterion != brand) {
                assertThat(jsonMapper.convertValue(criterion, Map.class).keySet()).as("a product criterion is unchanged")
                        .containsExactlyInAnyOrder("id", "name", "weightPercent");
            }
        }
    }

    /**
     * GOU-4451: get_product and compare_products give the active brand criterion as a "brand" entry with its source,
     * listed only for a product that has its value, never as a missing criterion; the ImpactScore is still the
     * weighted sum, and the product criteria keep exactly their fields of before.
     */
    @Test
    void productCriteriaGiveTheBrandCriterionAsABrandEntryOnlyWhenTheProductHasItsValue() {
        expectProduct(RATED, "product-rated.json");
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/" + HISENSE + "?")))
                .andRespond(withSuccess(hisenseWithBrandReliability(), MediaType.APPLICATION_JSON));
        server.expect(manyTimes(), requestTo(FRONT + "/category/washing-machine?domainLanguage=fr"))
                .andRespond(withSuccess(fixture("category-washing-machine-brand.json"), MediaType.APPLICATION_JSON));

        ComparisonResult result = service.compare(List.of(String.valueOf(RATED), String.valueOf(HISENSE)), "claude");

        // Without brand value, no entry: the weight is spread over the product's criteria (rule R1).
        List<CriterionView> rated = result.products().getFirst().criteria();
        assertThat(rated).extracting("id").doesNotContain("BRAND_RELIABILITY").contains("WATER_CONSUMPTION");
        assertThat(rated).extracting("type").containsOnlyNulls();

        List<CriterionView> hisense = result.products().get(1).criteria();
        CriterionView brand = hisense.stream().filter(c -> "brand".equals(c.type())).findFirst().orElseThrow();
        assertThat(brand.id()).isEqualTo("BRAND_RELIABILITY");
        assertThat(brand.name()).isEqualTo("Fiabilité de la marque");
        assertThat(brand.scoreOn20()).isEqualTo(12.0);
        assertThat(brand.source()).startsWith("Baromètre SAV Fnac Darty");
        assertThat(brand.edition()).isEqualTo("2026");
        assertThat(brand.sourceUrl()).isEqualTo("https://www.fnacdarty.com/barometre-sav");
        assertThat(brand.note()).startsWith("Donnée de marque, hors couverture");
        // The api's V2 formula with the brand criterion in the score: 4 x Σ weight x relative / Σ weight = 17.2258.
        assertThat(result.products().get(1).product().impactScore().scoreOn20()).isEqualTo(17.2);
        assertThat(hisense.stream().filter(c -> c.scoreOn20() != null)
                .mapToDouble(c -> c.weightPercent() * c.scoreOn20() / 100).sum())
                .isCloseTo(17.225758, org.assertj.core.data.Offset.offset(0.01));
        assertThat(hisense.stream().filter(c -> c.weightPercent() != null).mapToDouble(CriterionView::weightPercent)
                .sum()).isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.05));
        for (List<CriterionView> criteria : List.of(rated, hisense)) {
            for (CriterionView criterion : criteria) {
                if (criterion != brand) {
                    assertThat(jsonMapper.convertValue(criterion, Map.class).keySet())
                            .as("a product criterion is unchanged").isSubsetOf("id", "name", "scoreOn20",
                                    "weightPercent", "imputed")
                            .contains("id", "name");
                }
            }
        }
    }

    @Test
    void productSheetLeavesOutTheBrandCriterionOfAProductWithoutItsValue() {
        expectProduct(HISENSE, "product-hisense.json");
        server.expect(manyTimes(), requestTo(FRONT + "/category/washing-machine?domainLanguage=fr"))
                .andRespond(withSuccess(fixture("category-washing-machine-brand.json"), MediaType.APPLICATION_JSON));

        ProductSheet sheet = service.productSheet(String.valueOf(HISENSE), "claude");

        assertThat(sheet.criteria()).extracting("id").doesNotContain("BRAND_RELIABILITY");
        assertThat(sheet.criteria()).extracting("type").containsOnlyNulls();
        // The missing repairability index stays listed as missing: only the brand datum is never a missing measure.
        assertThat(sheet.criteria()).extracting("id", "scoreOn20")
                .contains(tuple("REPAIRABILITY_OR_DURABILITY_INDEX", null));
        assertThat(sheet.criteria().stream().filter(c -> c.scoreOn20() != null)
                .mapToDouble(c -> c.weightPercent() * c.scoreOn20() / 100).sum())
                .isCloseTo(17.544226, org.assertj.core.data.Offset.offset(0.01));
    }

    /** The Hisense fixture with a brand reliability of 3 out of 5 and the ImpactScore the api gives it then. */
    private String hisenseWithBrandReliability() {
        tools.jackson.databind.node.ObjectNode root = (tools.jackson.databind.node.ObjectNode) jsonMapper
                .readTree(fixture("product-hisense.json"));
        tools.jackson.databind.node.ObjectNode scores = (tools.jackson.databind.node.ObjectNode) root.get("scores")
                .get("scores");
        scores.set("BRAND_RELIABILITY", jsonMapper.readTree("{\"id\":\"BRAND_RELIABILITY\",\"virtual\":false,"
                + "\"value\":150.0,\"relativ\":{\"value\":3.0}}"));
        ((tools.jackson.databind.node.ObjectNode) scores.get("ECOSCORE")).put("value", 17.225758313488342);
        return jsonMapper.writeValueAsString(root);
    }

    @Test
    void methodologyExposesWeightsButNeverTheInternalPrompts() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/category/washing-machine")))
                .andRespond(withSuccess(fixture("category-washing-machine.json"), MediaType.APPLICATION_JSON));

        MethodologyResult result = service.methodology("washing-machine");

        assertThat(result.criteria()).extracting("id", "name", "weightPercent").containsExactly(
                tuple("ENERGY_CONSUMPTION_100_CYCLES", "Consommation d'énergie (100 cycles)", 25.0),
                tuple("CLASSE_ENERGY", "Classe énergétique", 20.5),
                tuple("WATER_CONSUMPTION", "Consommation d'eau", 20.5),
                tuple("REPAIRABILITY_OR_DURABILITY_INDEX", "Indice de réparabilité ou de durabilité", 13.6),
                tuple("WARRANTY", "Garantie", 11.4),
                tuple("NOISE_LEVEL", "NOISE_LEVEL", 3.4),
                tuple("WEIGHT", "Poids de l'objet", 3.4),
                tuple("POWER_CONSUMPTION_OFF", "Consommation électrique (arrêt)", 2.3));
        assertThat(result.principles()).contains("réparti sur les autres").doesNotContain("premières places");
        // GOU-5825: a washing machine is rated on an index relative to its capacity, a consumption is not always raw
        assertThat(result.principles()).contains("comptée telle quelle ou rapportée à la capacité ou à la taille")
                .doesNotContain("sans rapport à la capacité");
        assertThat(service.methodology(null).principles()).as("without category").isEqualTo(result.principles());
        assertThat(result.positionLevels()).extracting("minBetterThanPercent").containsExactly(90.0, 50.0);
        assertThat(result.methodologyUrl()).isEqualTo("https://nudger.fr/impact-score");
        assertThat(jsonMapper.writeValueAsString(result)).doesNotContain("INTERNAL");
        assertThatThrownBy(() -> service.methodology("wine-cooler")).hasMessageContaining("non couverte");
    }

    /**
     * GOU-5825: before methodology 3, the results carry none of the fields of version 3, and the principles are the
     * same with and without category.
     */
    @Test
    void beforeVersionThreeTheResultsCarryNoFieldOfVersionThree() {
        expectProduct(RATED, "product-rated.json");
        expectCategoryDetails();

        ProductSheet sheet = service.productSheet(String.valueOf(RATED), "claude");
        MethodologyResult methodology = service.methodology("washing-machine");

        assertThat(jsonMapper.convertValue(sheet.product().impactScore(), Map.class).keySet()).containsExactlyInAnyOrder(
                "rated", "scoreOn20", "position", "rankedAmong", "betterThanPercent", "positionLevel",
                "methodologyVersion");
        assertThat(sheet.criteria()).allSatisfy(criterion -> assertThat(jsonMapper.convertValue(criterion, Map.class)
                .keySet()).isSubsetOf("id", "name", "scoreOn20", "weightPercent", "imputed"));
        assertThat(jsonMapper.convertValue(methodology, Map.class).keySet()).containsExactlyInAnyOrder("categoryId",
                "categoryName", "methodologyVersion", "methodologyRevision", "criteria", "positionLevels", "principles",
                "categoryUrl", "methodologyUrl");
        assertThat(methodology.criteria()).allSatisfy(criterion -> assertThat(jsonMapper.convertValue(criterion,
                Map.class).keySet()).containsExactlyInAnyOrder("id", "name", "weightPercent"));
        assertThat(methodology.principles()).isEqualTo(EcoProductService.principles(false))
                .contains("En méthodologie 2").doesNotContain("méthodologie 3");
        // The text served before version 3 is the one of before the three constants, to the character
        assertThat(methodology.principles()).isEqualTo(PRINCIPLES_BEFORE_VERSION_THREE);
        assertThat(service.methodology(null).principles()).as("without category")
                .isEqualTo(PRINCIPLES_BEFORE_VERSION_THREE);
        // Version 3 changes the rule alone: what comes before and after it is the same text
        String[] around = PRINCIPLES_BEFORE_VERSION_THREE.split(java.util.regex.Pattern.quote(
                EcoProductService.VERSION_TWO_RULE), -1);
        assertThat(around).hasSize(2);
        assertThat(EcoProductService.principles(true))
                .isEqualTo(around[0] + EcoProductService.VERSION_THREE_RULE + around[1]);
    }

    /**
     * The principles as {@code explain_impact_score} gave them before methodology 3 existed in the server (GOU-5825):
     * written out, so that assembling them from constants cannot change a character.
     */
    private static final String PRINCIPLES_BEFORE_VERSION_THREE = ""
            + "L'ImpactScore note sur 20 l'impact environnemental d'un produit par rapport aux autres produits de "
            + "sa catégorie. Il combine plusieurs critères pondérés (consommation d'énergie, réparabilité, "
            + "durabilité, etc., selon la catégorie), à partir de données ouvertes (EPREL, fabricants, indices "
            + "officiels). La méthodologie est publique et ne dépend d'aucun partenariat commercial. Un produit "
            + "sans assez de données réelles n'est pas noté. En méthodologie 2, l'ImpactScore est la moyenne des "
            + "notes sur 20 des critères que le produit renseigne, pondérée par leurs poids : le poids d'un "
            + "critère absent est réparti sur les autres (voir criteria de get_product). Selon la catégorie et le "
            + "critère, une consommation est comptée telle quelle ou rapportée à la capacité ou à la taille de "
            + "l'appareil : explain_impact_score donne les critères d'une catégorie. La note et la position d'un "
            + "produit valent pour toute sa catégorie, toutes capacités confondues ; capacity donne la capacité "
            + "d'un produit, dans les catégories qui en ont une.";

    /**
     * GOU-5825: for a category in methodology 3, explain_impact_score gives the reason of each weight, the frozen scale
     * of each criterion out of 20 and the rule of version 3; the level words are gone.
     */
    @Test
    void methodologyOfACategoryInVersionThreeGivesTheReasonAndTheScaleOfEachCriterion() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/category/tv")))
                .andRespond(withSuccess(fixture("category-tv-v3.json"), MediaType.APPLICATION_JSON));

        MethodologyResult result = service.methodology("tv");

        assertThat(result.methodologyVersion()).isEqualTo(3);
        assertThat(result.scaleRevision()).isEqualTo("3f9a1c2e");
        assertThat(result.scaleDate()).isEqualTo("2026-12-27");
        assertThat(result.lowValueRule()).startsWith("Valeur basse d'un critère : le premier quartile")
                .contains("la moyenne de leur quart le plus bas");
        assertThat(result.criteria()).extracting("id", "weightPercent", "scaleType", "unit", "worstValue", "bestValue",
                "lowScoreOn20").containsExactly(
                        tuple("CLASSE_ENERGY_SDR", 30.0, "grades", null, null, null, 3.32),
                        tuple("POWER_CONSUMPTION_SDR", 25.0, "bounds", "W", 180.0, 28.0, 4.8),
                        tuple("REPAIRABILITY_OR_DURABILITY_INDEX", 20.0, "bounds", null, 0.0, 10.0, 6.0),
                        tuple("WARRANTY", 15.0, "bounds", "an(s)", 0.0, 5.0, 8.0),
                        tuple("BRAND_RELIABILITY", 5.0, null, null, null, null, null),
                        tuple("POWER_CONSUMPTION_STANDBY_NETWORKD", 5.0, "bounds", "W", 2.0, 0.0, 10.0));
        CriterionWeightView energyClass = result.criteria().getFirst();
        assertThat(energyClass.reason()).isEqualTo("La consommation en usage pèse le plus sur la durée de vie d'un "
                + "téléviseur.");
        assertThat(energyClass.reasonSources()).containsExactly(new ToolResults.SourceView("Règlement (UE) 2019/2013",
                "https://eur-lex.europa.eu/eli/reg_del/2019/2013/oj"));
        assertThat(energyClass.grades()).extracting("grade", "scoreOn20").containsExactly(tuple("A", 20.0),
                tuple("B", 16.68), tuple("C", 13.32), tuple("D", 10.0), tuple("E", 6.68), tuple("F", 3.32),
                tuple("G", 0.0));
        CriterionWeightView power = result.criteria().get(1);
        assertThat(jsonMapper.convertValue(power, Map.class).keySet()).as("no reason written: absent")
                .containsExactlyInAnyOrder("id", "name", "weightPercent", "unit", "scaleType", "worstValue",
                        "bestValue", "lowScoreOn20");
        CriterionWeightView brand = result.criteria().get(4);
        assertThat(brand.type()).isEqualTo("brand");
        assertThat(brand.source()).startsWith("Baromètre SAV Fnac Darty");
        assertThat(brand.note()).contains("sans valeur le critère ne compte pas dans la note")
                .doesNotContain("réparti");

        assertThat(result.principles()).contains("En méthodologie 3, celle de cette catégorie", "somme des points",
                "valeur basse de la catégorie", "possibleMin et possibleMax", "betterThanPercent",
                "comptée telle quelle ou rapportée à la capacité ou à la taille")
                .doesNotContain("En méthodologie 2", "réparti sur les autres");
        assertThat(result.principles()).isEqualTo(EcoProductService.principles(true));
        assertThat(result.principles()).as("a brand criterion is the exception to the low value")
                .contains("une donnée de marque (type brand) ne compte que si la marque a une valeur");
        assertThat(result.positionLevels()).as("no level word in methodology 3").isNull();
        assertThat(jsonMapper.writeValueAsString(result)).doesNotContain("excellent", "\"good\"", "positionLevels",
                "INTERNAL");
    }

    /**
     * GOU-5825: a score of methodology 3 is explained as front-api explains it. Each criterion has its status, the
     * score counted out of 20, its applied weight and its points; the points add up to the ImpactScore, an unknown
     * criterion counts at the low value of the category, one that does not apply has no points.
     */
    @Test
    void productSheetOfAScoreOfVersionThreeGivesThePointsOfEachCriterion() {
        expectProduct(TV_V3, "product-tv-v3.json");
        server.expect(manyTimes(), requestTo(FRONT + "/category/tv?domainLanguage=fr"))
                .andRespond(withSuccess(fixture("category-tv-v3.json"), MediaType.APPLICATION_JSON));

        ProductSheet sheet = service.productSheet(String.valueOf(TV_V3), "claude");

        ImpactScoreView score = sheet.product().impactScore();
        assertThat(score).isEqualTo(new ImpactScoreView(true, 11.2, 40, 900, 95, null, null, null, 3, 3, 4, 9.9, 14.1));
        assertThat(jsonMapper.writeValueAsString(score)).doesNotContain("positionLevel", "excellent");
        assertThat(sheet.criteria()).extracting("id", "status", "scoreOn20", "weightPercent", "points", "maxPoints")
                .containsExactly(
                        tuple("CLASSE_ENERGY_SDR", "known", 12.0, 31.58, 3.79, 6.32),
                        tuple("POWER_CONSUMPTION_SDR", "known", 16.0, 26.32, 4.21, 5.26),
                        tuple("REPAIRABILITY_OR_DURABILITY_INDEX", "unknown", 6.0, 21.05, 1.26, 4.21),
                        tuple("WARRANTY", "known", 8.0, 15.79, 1.26, 3.16),
                        tuple("BRAND_RELIABILITY", "known", 12.0, 5.26, 0.63, 1.05),
                        tuple("POWER_CONSUMPTION_STANDBY_NETWORKD", "notApplicable", null, null, null, null));
        assertThat(sheet.criteria()).extracting("name").containsExactly("Classe énergétique SDR",
                "Consommation en marche (SDR)", "Indice de réparabilité ou de durabilité", "Garantie",
                "Fiabilité de la marque", "Consommation en veille connectée");
        assertThat(sheet.criteria().stream().filter(criterion -> criterion.points() != null)
                .mapToDouble(CriterionView::points).sum()).as("the points add up to the ImpactScore")
                .isCloseTo(11.157895, org.assertj.core.data.Offset.offset(0.03));
        assertThat(sheet.criteria().stream().filter(criterion -> criterion.maxPoints() != null)
                .mapToDouble(CriterionView::maxPoints).sum()).isCloseTo(20.0, org.assertj.core.data.Offset.offset(0.03));
        // The low value counted for the unknown criterion is the one explain_impact_score gives for the category
        assertThat(sheet.criteria().get(2).scoreOn20()).isEqualTo(service.methodology("tv").criteria().get(2)
                .lowScoreOn20());
        CriterionView brand = sheet.criteria().get(4);
        assertThat(brand.type()).isEqualTo("brand");
        assertThat(brand.source()).startsWith("Baromètre SAV Fnac Darty");
        assertThat(brand.note()).contains("sans valeur le critère ne compte pas dans la note");
        assertThat(sheet.criteria()).extracting("imputed").containsOnlyNulls();
    }

    /**
     * GOU-5825: between the deployment of version 3 and its batch, front-api still shows the score of version 2 of a
     * product. The tools give that score with its own version and without criteria: the weights of the category are
     * those of version 3, which did not make it. The same holds for a score of version 3 front-api does not explain.
     */
    @Test
    void aScoreWithoutDetailInACategoryOfVersionThreeIsGivenAloneWithItsOwnVersion() {
        tools.jackson.databind.node.ObjectNode versionTwo = (tools.jackson.databind.node.ObjectNode) jsonMapper
                .readTree(fixture("product-tv-v3.json"));
        tools.jackson.databind.node.ObjectNode status = (tools.jackson.databind.node.ObjectNode) versionTwo.get("scores")
                .get("impactScore");
        status.put("methodologyVersion", 2);
        status.remove(List.of("criteria", "possibleMin", "possibleMax", "scaleRevision"));
        tools.jackson.databind.node.ObjectNode unexplained = (tools.jackson.databind.node.ObjectNode) jsonMapper
                .readTree(fixture("product-tv-v3.json"));
        ((tools.jackson.databind.node.ObjectNode) unexplained.get("scores").get("impactScore"))
                .remove(List.of("criteria", "possibleMin", "possibleMax"));
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/" + TV_V3 + "?")))
                .andRespond(withSuccess(jsonMapper.writeValueAsString(versionTwo), MediaType.APPLICATION_JSON));
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/" + TV_V3 + "?")))
                .andRespond(withSuccess(jsonMapper.writeValueAsString(unexplained), MediaType.APPLICATION_JSON));
        server.expect(manyTimes(), requestTo(FRONT + "/category/tv?domainLanguage=fr"))
                .andRespond(withSuccess(fixture("category-tv-v3.json"), MediaType.APPLICATION_JSON));

        ProductSheet ofVersionTwo = service.productSheet(String.valueOf(TV_V3), "claude");
        assertThat(ofVersionTwo.product().impactScore()).as("its own version, and the level of a score of version 2")
                .isEqualTo(new ImpactScoreView(true, 11.2, 40, 900, 95, "excellent", null, null, 2));
        assertThat(ofVersionTwo.criteria()).as("never explained with the weights of version 3").isEmpty();

        ProductSheet withoutDetail = service.productSheet(String.valueOf(TV_V3), "claude");
        assertThat(withoutDetail.product().impactScore())
                .isEqualTo(new ImpactScoreView(true, 11.2, 40, 900, 95, null, null, null, 3, 3, 4, null, null));
        assertThat(withoutDetail.criteria()).isEmpty();
    }

    @Test
    void methodologySaysThatTheFirstPlacesAreReserved() {
        // GOU-5744
        server.reset();
        String rule = "\"reservedPlaces\": {\"places\": 10, \"minRealWeightCoverage\": 0.8}, \"id\"";
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/category?"))).andRespond(
                withSuccess(fixture("categories.json").replace("\"id\"", rule), MediaType.APPLICATION_JSON));
        server.expect(requestTo(Matchers.startsWith(FRONT + "/category/washing-machine")))
                .andRespond(withSuccess(fixture("category-washing-machine.json"), MediaType.APPLICATION_JSON));

        assertThat(service.methodology("washing-machine").principles()).endsWith(" Un classement par ImpactScore donne "
                + "d'abord les 10 premières places de la catégorie, réservées aux produits dont au moins 80 % du poids des "
                + "critères est renseigné : un produit mieux noté peut suivre.");
    }

    @Test
    void searchAppliesTheSubcategoryTheTechnicalFiltersAndTheMinimumImpactScore() {
        expectMeasuredFilters();
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/cards?verticalId=washing-machine")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]},
                         "filters":{"filters":[
                           {"field":"offersCount","operator":"range","min":1.0},
                           {"field":"attributes.indexed.INSTALLATION_TYPE.value","operator":"term","terms":["HUBLOT"]},
                           {"field":"attributes.indexed.WASHING_CAPACITY.numericValue","operator":"range","min":9.0},
                           {"field":"attributes.indexed.WIDTH.numericValue","operator":"range","max":61.0,"maxExclusive":true},
                           {"field":"attributes.indexed.WIDTH.numericValue","operator":"range","max":60.0},
                           {"field":"attributes.referentielAttributes.BRAND","operator":"term","terms":["BOSCH","SIEMENS"]},
                           {"field":"scores.ECOSCORE.value","operator":"range","min":10.0}]}}
                        """, true))
                .andRespond(withSuccess(page("product-rated.json"), MediaType.APPLICATION_JSON));

        SearchResult result = service.search(new SearchQuery(null, "washing-machine", " washing_machine_front_9kg ", null,
                null, null, null, 10.0, List.of(new ProductFilter("width", null, 60.0, null),
                        new ProductFilter("BRAND", null, null, List.of("Bosch", "Siemens"))),
                null, false), "claude");

        assertThat(result.subcategoryId()).isEqualTo("washing_machine_front_9kg");
        assertThat(result.products()).singleElement().satisfies(product -> {
            assertThat(product.gtin()).isEqualTo(String.valueOf(RATED));
            assertThat(product.productUrl()).isEqualTo("https://nudger.fr/lave-linge/lave-linge-bosch-wgg244a9fr?utm_source=mcp&utm_medium=mcp");
            assertThat(product.bestOffer().price()).isEqualTo(389.0);
            assertThat(product.bestOffer().link()).isNull();
        });
        assertThat(result.disclosure()).isNull();
        assertThat(jsonMapper.writeValueAsString(result)).doesNotContain("/contrib/").doesNotContain("\"link\"");
        server.verify();
    }

    @Test
    void searchRejectsAFilterKeyThatTheCategoryDoesNotOfferNamingItBounded() {
        expectMeasuredFilters();
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/products/cards?")));

        // The key never reaches front-api; the error names it so that the agent can fix it, with the keys
        // list_category_filters gives and no other.
        assertThatThrownBy(() -> service.search(new SearchQuery(null, "washing-machine", null, null, null, null, null,
                null, List.of(new ProductFilter("excludedCauses", null, null, List.of("X"))), null, null), "claude"))
                .hasMessage("Filtre inconnu pour cette catégorie : « excludedCauses ». Filtres possibles : "
                        + "CLASSE_ENERGY, WIDTH, WASHING_CAPACITY, INSTALLATION_TYPE, HAS_WIFI, SPIN_SPEED, BRAND "
                        + "(voir list_category_filters).");
        // A typed attribute that no product fills in is not listed by list_category_filters: it is refused as well.
        assertThatThrownBy(() -> service.search(new SearchQuery(null, "washing-machine", null, null, null, null, null,
                null, List.of(new ProductFilter("USAGE_COST_YEAR", null, 100.0, null)), null, null), "claude"))
                .hasMessageStartingWith("Filtre inconnu pour cette catégorie : « USAGE_COST_YEAR ». Filtres possibles : "
                        + "CLASSE_ENERGY,");
        assertThat(filterService.describe("washing-machine").filters()).extracting("key")
                .doesNotContain("USAGE_COST_YEAR");
        assertThatThrownBy(() -> service.search(new SearchQuery(null, "washing-machine", null, null, null, null, null,
                null, List.of(new ProductFilter("A_KEY_OF_SIXTY_CHARACTERS_THAT_IS_REPEATED_TO_THE_AGENT_ONLY_CUT",
                        null, null, List.of("X"))), null, null), "claude"))
                .hasMessageStartingWith("Filtre inconnu pour cette catégorie : « A_KEY_OF_SIXTY_CHARACTERS_THAT_IS_REPEAT… ».");
        assertThatThrownBy(() -> service.search(new SearchQuery(null, "washing-machine", null, null, null, null, null,
                null, List.of(new ProductFilter("WIDTH", null, null, List.of("60"))), null, null), "claude"))
                .hasMessageContaining("WIDTH est numérique");
        assertThatThrownBy(() -> service.search(new SearchQuery(null, "washing-machine", "inconnue", null, null, null,
                null, null, null, null, null), "claude"))
                .hasMessageContaining("Sous-catégories : washing_machine_front_9kg");
    }

    @Test
    void searchWithoutTheActiveOfferFilterSaysFrontApiStillListsProductsOnSale() {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/cards?verticalId=washing-machine")))
                .andExpect(queryParam("pageSize", "40"))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]}}
                        """, true))
                .andRespond(withSuccess(page("product-rated.json"), MediaType.APPLICATION_JSON));

        SearchResult result = service.search(new SearchQuery(null, "washing-machine", null, null, null, null, 50, null,
                null, false, null), "claude");

        assertThat(result.note()).contains("offre active")
                .endsWith("limit ramené à 20 produit(s) (maximum).");
        assertThat(result.products().getFirst().bestOffer().link()).startsWith("https://nudger.fr/contrib/");
        assertThat(result.disclosure()).isEqualTo(EcoProductService.DISCLOSURE);
    }

    @Test
    void categoryFiltersKeepTheIndexedAttributesWithTheirObservedBoundsAndValues() {
        expectFilterFields();
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products?verticalId=washing-machine")))
                .andExpect(queryParam("include", FrontApiClient.COUNT_INCLUDE))
                .andExpect(queryParam("pageSize", "1"))
                .andExpect(content().json("""
                        {"aggs":{"aggs":[
                          {"name":"USAGE_COST_YEAR","field":"attributes.indexed.USAGE_COST_YEAR.numericValue","type":"range","step":1.0E9},
                          {"name":"CLASSE_ENERGY","field":"attributes.indexed.CLASSE_ENERGY.value","type":"terms","buckets":25},
                          {"name":"WIDTH","field":"attributes.indexed.WIDTH.numericValue","type":"range","step":1.0E9},
                          {"name":"WASHING_CAPACITY","field":"attributes.indexed.WASHING_CAPACITY.numericValue","type":"range","step":1.0E9},
                          {"name":"INSTALLATION_TYPE","field":"attributes.indexed.INSTALLATION_TYPE.value","type":"terms","buckets":25},
                          {"name":"HAS_WIFI","field":"attributes.indexed.HAS_WIFI.value","type":"terms","buckets":25},
                          {"name":"SPIN_SPEED","field":"attributes.indexed.SPIN_SPEED.numericValue","type":"range","step":1.0E9},
                          {"name":"BRAND","field":"attributes.referentielAttributes.BRAND","type":"terms","buckets":25}]}}
                        """, true))
                .andRespond(withSuccess(searchPage(612, "", MEASURED_FILTERS), MediaType.APPLICATION_JSON));

        CategoryFiltersResult result = filterService.describe("washing-machine");

        // Panel fields first, then the other typed attributes of the category (no DATA_QUALITY).
        assertThat(result.filters()).extracting("key").containsExactly("CLASSE_ENERGY", "WIDTH", "WASHING_CAPACITY",
                "INSTALLATION_TYPE", "HAS_WIFI", "SPIN_SPEED", "BRAND");
        // A boolean attribute is a keyword filter on its value, which holds TRUE (GOU-3030).
        assertThat(result.filters().get(4)).satisfies(wifi -> {
            assertThat(wifi.type()).isEqualTo("keyword");
            assertThat(wifi.values()).containsExactly("TRUE");
        });
        assertThat(result.filters().get(5).unit()).isEqualTo("tr/min");
        assertThat(result.filters().get(1)).satisfies(width -> {
            assertThat(width.name()).isEqualTo("Largeur");
            assertThat(width.type()).isEqualTo("numeric");
            assertThat(width.unit()).isEqualTo("cm");
            assertThat(width.min()).isEqualTo(44.8);
            assertThat(width.max()).isEqualTo(70.0);
            assertThat(width.values()).isNull();
        });
        // MAPPED: the order of the attribute's tokenMatch (A+++ to G), a value outside it last.
        assertThat(result.filters().getFirst().values()).containsExactly("A+++", "A", "B", "C", "INCONNUE");
        assertThat(result.filters().get(3).values()).containsExactly("HUBLOT", "TOP");
        // The label of a code goes with it, a value without label has none (ADR 0025 section 10)
        assertThat(result.filters().get(3).valueLabels()).containsExactly(Map.entry("HUBLOT", "Hublot"));
        assertThat(result.filters().getFirst().valueLabels()).isNull();
        assertThat(result.filters().getFirst().type()).isEqualTo("keyword");
        assertThat(jsonMapper.writeValueAsString(result)).doesNotContain("attributes.indexed").doesNotContain("ES-UNKNOWN");
        server.verify();
    }

    @Test
    void categoryStatsCombineFrontApiCountsTheImpactScoreFiguresAndNewPricesAtTheirRank() {
        server.expect(requestTo(FRONT + "/stats/categories?domainLanguage=fr"))
                .andRespond(withSuccess(fixture("stats-categories.json"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(FRONT + "/category/washing-machine/impact-score-stats?domainLanguage=fr"))
                .andRespond(withSuccess(fixture("impact-score-stats-washing-machine.json"), MediaType.APPLICATION_JSON));
        expectSearch(FrontApiClient.COUNT_INCLUDE, 0, CONDITIONS_AGG + "}", searchPage(612, "", CONDITIONS_BUCKETS));
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 0, """
                {"sort":{"sorts":[{"field":"price.minPrice.price","order":"asc"}]},
                 "aggs":{"aggs":[{"name":"newPrice","field":"price.minPrice.price","type":"range","step":1.0E9}]},
                 "filters":{"filters":[{"field":"price.minPrice.productState","operator":"term","terms":["NEW"]}]}}
                """, searchPage(9, newOffer(229.0), """
                {"name":"newPrice","type":"range","buckets":[{"key":"0.0","to":1.0E9,"count":9}],"min":229.0,"max":1899.0}
                """));
        String byPrice = """
                {"sort":{"sorts":[{"field":"price.minPrice.price","order":"asc"}]},
                 "filters":{"filters":[{"field":"price.minPrice.productState","operator":"term","terms":["NEW"]}]}}
                """;
        // Nearest rank over 9 products: ranks 2, 4 and 6.
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 2, byPrice, searchPage(9, newOffer(389.0), ""));
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 4, byPrice, searchPage(9, newOffer(479.0), ""));
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 6, byPrice, searchPage(9, newOffer(649.0), ""));

        CategoryStatsResult stats = statsService.stats("washing-machine", null);

        assertThat(stats.asOf()).isEqualTo(LocalDate.of(2026, 11, 28));
        assertThat(stats.productsCount()).isEqualTo(1840);
        assertThat(stats.withActiveOffersCount()).isEqualTo(612);
        assertThat(stats.ratedCount()).isEqualTo(540);
        assertThat(stats.newPrice()).isEqualTo(new NewPriceStats(229.0, 389.0, 479.0, 649.0, 1899.0, false, 9L, 580L));
        assertThat(stats.impactScore().median()).isEqualTo(12.4);
        assertThat(stats.impactScore().buckets()).hasSize(10);
        assertThat(stats.impactScore().buckets().getFirst()).isEqualTo(
                new ScoreBucket(0, 2, 3));
        assertThat(stats.impactScore().buckets().getLast()).isEqualTo(
                new ScoreBucket(18, 20, 5));
        assertThat(stats.categoryUrl()).isEqualTo("https://nudger.fr/lave-linge?utm_source=mcp&utm_medium=mcp");
        assertThat(stats.subcategoryId()).isNull();
        String json = jsonMapper.writeValueAsString(stats);
        assertThat(json).contains("\"asOf\":\"2026-11-28\"").doesNotContain("cologique");
        server.verify();
    }

    /**
     * GOU-5825: the rated products of a sub-category are those front-api shows as rated. The filter on the ImpactScore
     * makes front-api add its own rule ({@code ImpactScoreConfig.isCurrentMethodology}); the methodology version of the
     * category is neither read (no call to the category) nor sent, so a category in version 3 whose scores are still
     * of version 2, between a deployment and its batch, keeps its rated products.
     */
    @Test
    void subcategoryStatsApplyItsFiltersAndMeasureTheRatedProductsThemselves() {
        String subcategory = """
                {"field":"attributes.indexed.INSTALLATION_TYPE.value","operator":"term","terms":["HUBLOT"]},
                {"field":"attributes.indexed.WASHING_CAPACITY.numericValue","operator":"range","min":9.0},
                {"field":"attributes.indexed.WIDTH.numericValue","operator":"range","max":61.0,"maxExclusive":true}
                """;
        String rated = subcategory + """
                ,{"field":"impactScoreMeta.status","operator":"term","terms":["RATED"]},
                {"field":"scores.ECOSCORE.value","operator":"range","min":0.0}
                """;
        assertThat(rated).doesNotContain("methodologyVersion");
        String newOnly = subcategory + """
                ,{"field":"price.minPrice.productState","operator":"term","terms":["NEW"]}
                """;
        expectSearch(FrontApiClient.COUNT_INCLUDE, 0, CONDITIONS_AGG + ",\"filters\":{\"filters\":[" + subcategory + "]}}",
                searchPage(120, "", CONDITIONS_BUCKETS));
        expectSearch(FrontApiClient.COUNT_INCLUDE, 0, """
                {"aggs":{"aggs":[{"name":"impactScore","field":"scores.ECOSCORE.value","type":"range","min":0.0,"max":20.0,"step":2.0}]},
                 "filters":{"filters":[""" + rated + "]}}", searchPage(5, "", """
                {"name":"impactScore","type":"range","buckets":[{"key":"10.0","to":12.0,"count":2},
                  {"key":"14.0","to":16.0,"count":2},{"key":"20.0","to":22.0,"count":1},
                  {"key":"ES-UNKNOWN","count":3,"missing":true}],"min":10.4,"max":20.0}
                """));
        expectSearch(FrontApiClient.SCORES_INCLUDE, 2, """
                {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"asc"}]},"filters":{"filters":[""" + rated + "]}}",
                searchPage(5, "{\"gtin\":1,\"scores\":{\"scores\":{\"ECOSCORE\":{\"value\":14.36}}}}", ""));
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 0, """
                {"sort":{"sorts":[{"field":"price.minPrice.price","order":"asc"}]},
                 "aggs":{"aggs":[{"name":"newPrice","field":"price.minPrice.price","type":"range","step":1.0E9}]},
                 "filters":{"filters":[""" + newOnly + "]}}", searchPage(3, newOffer(499.0), """
                {"name":"newPrice","type":"range","buckets":[{"key":"0.0","to":1.0E9,"count":3}],"min":499.0,"max":899.0}
                """));
        String byPrice = "{\"sort\":{\"sorts\":[{\"field\":\"price.minPrice.price\",\"order\":\"asc\"}]},"
                + "\"filters\":{\"filters\":[" + newOnly + "]}}";
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 0, byPrice, searchPage(3, newOffer(499.0), ""));
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 1, byPrice, searchPage(3, newOffer(599.0), ""));
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 2, byPrice, searchPage(3, newOffer(899.0), ""));

        CategoryStatsResult stats = statsService.stats("washing-machine", "washing_machine_front_9kg");

        assertThat(stats.subcategoryId()).isEqualTo("washing_machine_front_9kg");
        assertThat(stats.subcategoryUrl()).isEqualTo("https://nudger.fr/lave-linge/lave-linge-hublot-9-kg?utm_source=mcp&utm_medium=mcp");
        assertThat(stats.productsCount()).isNull();
        assertThat(stats.withActiveOffersCount()).isEqualTo(120);
        assertThat(stats.ratedCount()).isEqualTo(5);
        assertThat(stats.impactScore().median()).isEqualTo(14.4);
        assertThat(stats.impactScore().buckets()).extracting("count")
                .containsExactly(0L, 0L, 0L, 0L, 0L, 2L, 0L, 2L, 0L, 1L);
        assertThat(stats.newPrice().median()).isEqualTo(599.0);
        assertThat(stats.newPrice().p25()).isEqualTo(499.0);
        assertThat(stats.newPrice().p75()).isEqualTo(899.0);
        server.verify();
    }

    @Test
    void ranksBeyondTheFrontApiWindowAreReadFromTheEnd() {
        server.expect(requestTo(FRONT + "/stats/categories?domainLanguage=fr"))
                .andRespond(withSuccess(fixture("stats-categories.json"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(FRONT + "/category/washing-machine/impact-score-stats?domainLanguage=fr"))
                .andRespond(withSuccess(fixture("impact-score-stats-washing-machine.json"), MediaType.APPLICATION_JSON));
        expectSearch(FrontApiClient.COUNT_INCLUDE, 0, CONDITIONS_AGG + "}", searchPage(16000, "", CONDITIONS_BUCKETS));
        String filters = "\"filters\":{\"filters\":[{\"field\":\"price.minPrice.productState\",\"operator\":\"term\",\"terms\":[\"NEW\"]}]}";
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 0, "{\"sort\":{\"sorts\":[{\"field\":\"price.minPrice.price\",\"order\":\"asc\"}]},"
                + "\"aggs\":{\"aggs\":[{\"name\":\"newPrice\",\"field\":\"price.minPrice.price\",\"type\":\"range\",\"step\":1.0E9}]},"
                + filters + "}", searchPage(15000, newOffer(99.0), """
                {"name":"newPrice","type":"range","buckets":[],"min":99.0,"max":3999.0}
                """));
        String ascending = "{\"sort\":{\"sorts\":[{\"field\":\"price.minPrice.price\",\"order\":\"asc\"}]}," + filters + "}";
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 3749, ascending, searchPage(15000, newOffer(299.0), ""));
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 7499, ascending, searchPage(15000, newOffer(449.0), ""));
        // Rank 11249 of 15000 is rank 3750 from the end.
        expectSearch(FrontApiClient.OFFERS_INCLUDE, 3750,
                "{\"sort\":{\"sorts\":[{\"field\":\"price.minPrice.price\",\"order\":\"desc\"}]}," + filters + "}",
                searchPage(15000, newOffer(699.0), ""));

        CategoryStatsResult stats = statsService.stats("washing-machine", null);

        assertThat(stats.newPrice().p75()).isEqualTo(699.0);
        assertThat(stats.newPrice().approximate()).isFalse();
        server.verify();
    }

    @Test
    void nearestRankAndHistogramInterpolationFollowTheirDefinition() {
        assertThat(CategoryStatsService.nearestRank(0.5, 1)).isZero();
        assertThat(CategoryStatsService.nearestRank(0.5, 4)).isEqualTo(1);
        assertThat(CategoryStatsService.nearestRank(0.25, 9)).isEqualTo(2);
        assertThat(CategoryStatsService.nearestRank(0.75, 9)).isEqualTo(6);
        List<AggregationBucket> buckets = List.of(
                new AggregationBucket("100.0", 200.0, 50L, false),
                new AggregationBucket("200.0", 300.0, 50L, false));
        assertThat(CategoryStatsService.interpolate(buckets, 0.5)).isEqualTo(200.0);
        assertThat(CategoryStatsService.interpolate(buckets, 0.75)).isEqualTo(250.0);
        assertThat(CategoryStatsService.interpolate(List.of(), 0.5)).isNull();
    }

    @Test
    void categoryStatsOfAnUncoveredCategoryOrAnUnknownSubcategoryAreToolErrors() {
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/products")));

        assertThatThrownBy(() -> statsService.stats("wine-cooler", null)).hasMessageContaining("non couverte");
        assertThatThrownBy(() -> statsService.stats("tv", "tv_55")).hasMessageContaining("pas de sous-catégorie");
    }

    private void expectProduct(long gtin, String fixture) {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products/" + gtin + "?")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(fixture(fixture), MediaType.APPLICATION_JSON));
    }

    private void expectCategoryDetails() {
        server.expect(manyTimes(), requestTo(FRONT + "/category/washing-machine?domainLanguage=fr"))
                .andRespond(withSuccess(fixture("category-washing-machine.json"), MediaType.APPLICATION_JSON));
    }

    private void expectFilterFields() {
        expectCategoryDetails();
        server.expect(manyTimes(), requestTo(FRONT + "/products/fields/filters/washing-machine?domainLanguage=fr"))
                .andRespond(withSuccess(fixture("fields-washing-machine.json"), MediaType.APPLICATION_JSON));
    }

    /**
     * The filter fields of washing-machine and their aggregations, as list_category_filters reads them.
     */
    private void expectMeasuredFilters() {
        expectFilterFields();
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/products?verticalId=washing-machine")))
                .andExpect(queryParam("include", FrontApiClient.COUNT_INCLUDE))
                .andRespond(withSuccess(searchPage(612, "", MEASURED_FILTERS), MediaType.APPLICATION_JSON));
    }

    private void expectSearch(String include, int pageNumber, String body, String response) {
        server.expect(requestTo(Matchers.startsWith(FRONT + "/products?verticalId=washing-machine")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(queryParam("include", include))
                .andExpect(queryParam("pageNumber", String.valueOf(pageNumber)))
                .andExpect(queryParam("pageSize", "1"))
                .andExpect(content().json(body, true))
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));
    }

    private static SearchQuery query(String query, String categoryId, Double maxPrice, String condition, String sortBy,
            Integer limit) {
        return new SearchQuery(query, categoryId, null, maxPrice, condition, sortBy, limit, null, null, null, null);
    }

    private static String newOffer(double price) {
        return "{\"gtin\":1,\"offers\":{\"offersCount\":2,\"bestNewOffer\":{\"condition\":\"NEW\",\"price\":" + price
                + ",\"url\":\"/contrib/x\"},\"bestPrice\":{\"condition\":\"NEW\",\"price\":" + price + "}}}";
    }

    /** {@code POST /products} response with its total, optional products and aggregations (JSON fragments). */
    private static String searchPage(long total, String products, String aggregations) {
        return "{\"products\":{\"page\":{\"number\":0,\"size\":1,\"totalElements\":" + total
                + ",\"totalPages\":" + total + "},\"data\":[" + products + "]},\"aggregations\":[" + aggregations + "]}";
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
