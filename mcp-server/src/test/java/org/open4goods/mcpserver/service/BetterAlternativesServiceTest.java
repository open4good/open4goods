package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.IndexedAttribute;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SubCategory;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SubsetCriteria;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolResults.BetterAlternativesResult;
import org.open4goods.mcpserver.exception.InvalidInputException;
import org.open4goods.mcpserver.exception.NotFoundException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import tools.jackson.databind.json.JsonMapper;

/**
 * {@code find_better_alternatives} against front-api payloads: the comparison reaches front-api as filters, the
 * order stays front-api's ImpactScore order, and each case without alternative says why. The dishwasher fixtures are
 * hand-written from the front-api contract with the values read on beta on 2026-11-29 (BEKO LVV1347S, 13 place
 * settings, 6.0, 249 EUR new).
 */
class BetterAlternativesServiceTest {

    private static final String FRONT = "http://front";
    private static final long BEKO = 8690842680175L;
    private static final long LINARIE = 684910432559L;
    private static final long NARROW = 4242005999451L;
    private static final long HISENSE = 6901101830371L;
    private static final String EMPTY_PAGE = "{\"products\":{\"page\":{\"totalElements\":0},\"data\":[]},"
            + "\"aggregations\":[]}";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private MockRestServiceServer server;
    private BetterAlternativesService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(FRONT);
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        McpServerProperties properties = new McpServerProperties();
        properties.setSiteBaseUrl("https://nudger.fr/");
        FrontApiClient client = new FrontApiClient(builder.build(), properties);
        LinkService links = new LinkService(properties);
        service = new BetterAlternativesService(client, new CategoryCatalogService(client, links),
                new ProductViewMapper(links), links, properties);
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/category?")))
                .andRespond(withSuccess(fixture("categories-alternatives.json"), MediaType.APPLICATION_JSON));
        // Never a category detail nor a filter list: two front-api calls at most, the product and one search.
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/category/")));
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/products/fields")));
    }

    @Test
    void theSizeBandThePriceCeilingAndTheStrictScoreReachFrontApi() {
        expectProduct(BEKO, fixture("product-dishwasher-beko.json"));
        server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/cards?verticalId=dishwasher")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(queryParam("pageSize", "15"))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]},
                         "filters":{"filters":[
                           {"field":"price.minPrice.price","operator":"range","max":298.8},
                           {"field":"offersCount","operator":"range","min":1.0},
                           {"field":"scores.ECOSCORE.value","operator":"range","min":6.02,"minExclusive":true},
                           {"field":"attributes.indexed.PLACE_SETTINGS.numericValue","operator":"range",
                            "min":12.0,"max":14.0}]}}
                        """, true))
                .andRespond(withSuccess(fixture("cards-dishwasher-alternatives.json"), MediaType.APPLICATION_JSON));

        BetterAlternativesResult result = service.find(String.valueOf(BEKO), null, null, null, "claude");

        assertThat(result.reference().gtin()).isEqualTo("8690842680175");
        assertThat(result.reference().bestOffer().price()).isEqualTo(249.0);
        assertThat(result.reference().bestOffer().condition()).isEqualTo("neuf");
        assertThat(result.categoryId()).isEqualTo("dishwasher");
        assertThat(result.appliedFilters().impactScoreAbove()).isEqualTo(6.0);
        assertThat(result.appliedFilters().capacity()).satisfies(band -> {
            assertThat(band.attribute()).isEqualTo("PLACE_SETTINGS");
            assertThat(band.unit()).isEqualTo("couverts");
            assertThat(List.of(band.reference(), band.min(), band.max())).containsExactly(13.0, 12.0, 14.0);
        });
        assertThat(result.appliedFilters().subcategoryId()).isNull();
        assertThat(result.appliedFilters().maxPrice()).isEqualTo(298.8);
        assertThat(result.appliedFilters().referenceNewPrice()).isEqualTo(249.0);
        assertThat(result.appliedFilters().priceRule()).isEqualTo("Meilleure offre neuve au plus 298.8 €, soit 120 % "
                + "du meilleur prix neuf de la référence (249 €).");
        assertThat(result.rankedBy()).isEqualTo("ImpactScore décroissant (https://nudger.fr/impact-score)");
        assertThat(result.disclosure()).isEqualTo(EcoProductService.DISCLOSURE);
        assertThat(result.note()).startsWith("3 alternative(s) au meilleur ImpactScore, du plus élevé au plus bas")
                .contains("Capacité comparée : de 12 à 14 couverts ; les produits qui ne la renseignent pas sont écartés.");
        server.verify();
    }

    @Test
    void alternativesKeepTheImpactScoreOrderAndMustBeStrictlyBetterAndUnderTheCeiling() {
        expectProduct(BEKO, fixture("product-dishwasher-beko.json"));
        expectCards(fixture("cards-dishwasher-alternatives.json"));

        BetterAlternativesResult result = service.find(String.valueOf(BEKO), null, null, null, "claude");

        // THOMSON passed the index filter on its used price (271.99) but its best new offer is 329.99, above 298.8;
        // the unrated product and the 6.04 one, shown 6.0 like the reference, are not better.
        assertThat(result.alternatives()).extracting(item -> item.product().gtin(), item -> item.impactScoreGain(),
                item -> item.product().impactScore().scoreOn20(), item -> item.product().capacity(),
                item -> item.product().bestOffer().price()).containsExactly(
                        tuple("3701542106164", 6.1, 12.1, "14 couverts", 279.99),
                        tuple("3615993780838", 3.7, 9.7, "12 couverts", 279.99),
                        tuple("8690842683602", 1.3, 7.3, "14 couverts", 269.0));
        assertThat(result.alternatives()).allSatisfy(item -> {
            assertThat(item.product().bestOffer().condition()).isEqualTo("neuf");
            assertThat(item.product().bestOffer().link()).startsWith("https://nudger.fr/contrib/fake-token-")
                    .endsWith("?from=/mcp/claude");
        });
        assertThat(jsonMapper.writeValueAsString(result)).doesNotContain("compensation").doesNotContain("boulanger");
    }

    @Test
    void anAgentMaxPriceReplacesTheDefaultCeilingAndTheLimitIsBounded() {
        expectProduct(BEKO, fixture("product-dishwasher-beko.json"));
        server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/cards?verticalId=dishwasher")))
                .andExpect(queryParam("pageSize", "40"))
                .andExpect(content().string(Matchers.containsString(
                        "{\"field\":\"price.minPrice.price\",\"operator\":\"range\",\"max\":600.0}")))
                .andRespond(withSuccess(fixture("cards-dishwasher-alternatives.json"), MediaType.APPLICATION_JSON));

        BetterAlternativesResult result = service.find(String.valueOf(BEKO), 600.0, 50, false, "claude");

        assertThat(result.appliedFilters().maxPrice()).isEqualTo(600.0);
        assertThat(result.appliedFilters().priceRule()).isEqualTo("maxPrice donné : meilleure offre neuve au plus 600 €.");
        assertThat(result.alternatives()).extracting(item -> item.product().gtin()).containsExactly("3615993781163",
                "3701542106164", "3615993780838", "8690842683602");
        assertThat(result.note()).endsWith("limit ramené à 20 produit(s) (maximum).");
        // No link asked: offers keep merchant and price, and no disclosure is due.
        assertThat(result.alternatives()).allSatisfy(item -> assertThat(item.product().bestOffer().link()).isNull());
        assertThat(result.reference().bestOffer().link()).isNull();
        assertThat(result.disclosure()).isNull();
        server.verify();
    }

    @Test
    void aReferenceWithoutRatingGetsNoAlternativeAndNoSearch() {
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/products/cards")));
        expectProduct(4242005999999L, fixture("product-not-rated.json"));
        expectProduct(4242005777777L, fixture("product-uncovered-category.json"));
        expectProduct(3016661234567L, fixture("product-not-covered.json"));

        BetterAlternativesResult notRated = service.find("4242005999999", null, null, null, "claude");
        BetterAlternativesResult uncovered = service.find("4242005777777", null, null, null, "claude");
        BetterAlternativesResult unclassified = service.find("3016661234567", null, null, null, "claude");

        assertThat(List.of(notRated, uncovered, unclassified)).allSatisfy(result -> {
            assertThat(result.alternatives()).isEmpty();
            assertThat(result.appliedFilters()).isNull();
            assertThat(result.rankedBy()).isNull();
            assertThat(result.reference().impactScore().rated()).isFalse();
            assertThat(result.note()).startsWith("Aucune alternative : ")
                    .contains("Sans ImpactScore de référence, aucun produit ne peut être dit mieux noté.");
        });
        assertThat(notRated.reference().impactScore().notRatedReason()).isEqualTo("LOW_COVERAGE");
        assertThat(notRated.note()).contains("pas assez de données fiables").contains("search_products");
        assertThat(uncovered.reference().impactScore().notRatedReason()).isEqualTo("CATEGORY_NOT_COVERED");
        assertThat(uncovered.categoryId()).isEqualTo("wine-cooler");
        assertThat(uncovered.note()).contains("catégorie que Nudger ne note pas").doesNotContain("search_products");
        assertThat(unclassified.reference().impactScore().notRatedReason()).isEqualTo("UNCLASSIFIED");
        assertThat(unclassified.categoryId()).isNull();
        assertThat(unclassified.note()).contains("pas encore classé");
        // The reference keeps its offer link: the disclosure goes with it.
        assertThat(notRated.disclosure()).isEqualTo(EcoProductService.DISCLOSURE);
        server.verify();
    }

    @Test
    void withoutSizeTheReferenceIsComparedInItsSubcategoryAndWithoutPriceTheCeilingIsDropped() {
        expectProduct(NARROW, fixture("product-dishwasher-45-no-capacity.json"));
        // 44.8 cm wide and freestanding: dishwasher_45 (2 criteria) wins over dishwasher_freestanding (1).
        server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/cards?verticalId=dishwasher")))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]},
                         "filters":{"filters":[
                           {"field":"offersCount","operator":"range","min":1.0},
                           {"field":"scores.ECOSCORE.value","operator":"range","min":9.5,"minExclusive":true},
                           {"field":"attributes.indexed.WIDTH.numericValue","operator":"range","min":43.0},
                           {"field":"attributes.indexed.WIDTH.numericValue","operator":"range","max":47.0}]}}
                        """, true))
                .andRespond(withSuccess(fixture("cards-dishwasher-alternatives.json"), MediaType.APPLICATION_JSON));

        BetterAlternativesResult result = service.find(String.valueOf(NARROW), null, null, null, "claude");

        assertThat(result.appliedFilters().capacity()).isNull();
        assertThat(result.appliedFilters().subcategoryId()).isEqualTo("dishwasher_45");
        assertThat(result.appliedFilters().maxPrice()).isNull();
        assertThat(result.appliedFilters().referenceNewPrice()).isNull();
        assertThat(result.appliedFilters().priceRule())
                .isEqualTo("Prix non comparé : la référence n'a pas d'offre neuve suivie.");
        assertThat(result.note()).contains("Capacité non comparée (la référence ne renseigne pas sa capacité) : "
                + "alternatives prises dans la sous-catégorie dishwasher_45 de la référence.");
        // Without ceiling, the THOMSON is kept with its best new offer.
        assertThat(result.alternatives()).extracting(item -> item.product().gtin()).startsWith("3615993781163",
                "3701542106164");
        server.verify();
    }

    @Test
    void withoutSizeNorSubcategoryTheWholeCategoryIsSearchedAndSaidSo() {
        expectProduct(NARROW, "{\"gtin\":" + NARROW + ",\"base\":{\"vertical\":\"dishwasher\"},"
                + "\"scores\":{\"scores\":{\"ECOSCORE\":{\"value\":9.5}},\"impactScore\":{\"status\":\"RATED\","
                + "\"currentMethodologyVersion\":2,\"methodologyVersion\":2}}}");
        server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/cards?verticalId=dishwasher")))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]},
                         "filters":{"filters":[{"field":"offersCount","operator":"range","min":1.0},
                           {"field":"scores.ECOSCORE.value","operator":"range","min":9.5,"minExclusive":true}]}}
                        """, true))
                .andRespond(withSuccess(EMPTY_PAGE, MediaType.APPLICATION_JSON));

        BetterAlternativesResult result = service.find(String.valueOf(NARROW), null, null, null, "claude");

        assertThat(result.appliedFilters().capacity()).isNull();
        assertThat(result.appliedFilters().subcategoryId()).isNull();
        assertThat(result.note()).contains("Capacité non comparée (la référence ne renseigne pas sa capacité) : "
                + "alternatives prises dans toute la catégorie.");
        assertThat(result.disclosure()).isNull();
        server.verify();
    }

    @Test
    void aReferenceAlreadyAmongTheBestIsSaidSo() {
        expectProduct(LINARIE, fixture("product-dishwasher-linarie.json"));
        expectProduct(HISENSE, fixture("product-hisense.json"));
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/products/cards")))
                .andRespond(withSuccess(EMPTY_PAGE, MediaType.APPLICATION_JSON));

        // The compact of the dishwasher analysis: 3 place settings, compared with 2 to 4, up to 238.8 EUR.
        BetterAlternativesResult compact = service.find("0684910432559", null, null, null, "claude");
        BetterAlternativesResult best = service.find(String.valueOf(HISENSE), null, null, null, "claude");

        assertThat(compact.alternatives()).isEmpty();
        assertThat(List.of(compact.appliedFilters().capacity().min(), compact.appliedFilters().capacity().max()))
                .containsExactly(2.0, 4.0);
        assertThat(compact.appliedFilters().maxPrice()).isEqualTo(238.8);
        assertThat(compact.note()).startsWith("Aucun produit comparable n'a un meilleur ImpactScore : la référence est "
                + "déjà parmi les mieux notées de sa catégorie (niveau excellent, position 17 sur 949).");
        assertThat(best.note()).startsWith("Aucune alternative : la référence a le meilleur ImpactScore de sa "
                + "catégorie, position 1 sur 1271.");
    }

    @Test
    void noComparableAlternativeSaysHowToWiden() {
        expectProduct(BEKO, fixture("product-dishwasher-beko.json"));
        expectCards(EMPTY_PAGE);

        BetterAlternativesResult result = service.find(String.valueOf(BEKO), null, 3, null, "claude");

        assertThat(result.alternatives()).isEmpty();
        assertThat(result.appliedFilters()).isNotNull();
        assertThat(result.note()).startsWith("Aucun produit comparable n'a un meilleur ImpactScore avec ces filtres. "
                + "Un maxPrice plus élevé, ou search_products sur la catégorie, élargit la recherche.");
        // The reference's own offer link is still there.
        assertThat(result.disclosure()).isEqualTo(EcoProductService.DISCLOSURE);
    }

    @Test
    void invalidInputsFailBeforeAnyFrontApiCall() {
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/products")));

        assertThatThrownBy(() -> service.find("12AB", null, null, null, "claude"))
                .isInstanceOf(InvalidInputException.class);
        assertThatThrownBy(() -> service.find(String.valueOf(BEKO), 0.0, null, null, "claude"))
                .isInstanceOf(InvalidInputException.class).hasMessage("maxPrice doit être positif.");
        assertThatThrownBy(() -> service.find(String.valueOf(BEKO), Double.NaN, null, null, "claude"))
                .isInstanceOf(InvalidInputException.class);
    }

    @Test
    void anUnknownReferenceIsNotFound() {
        server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/4242005000002?")))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound());

        assertThatThrownBy(() -> service.find("4242005000002", null, null, null, "claude"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void aSubcategoryMatchesOnlyWhenEveryCriterionCanBeReadAndMet() {
        Map<String, IndexedAttribute> builtIn = Map.of(
                "WIDTH", new IndexedAttribute("Largeur", "59.8", 59.8),
                "INSTALLATION_TYPE", new IndexedAttribute("Type de pose", "ENCASTRABLE", null));
        SubCategory percentile = new SubCategory("dishwasher_top", "top", null,
                List.of(new SubsetCriteria("scores.ECOSCORE.value", null, null, 0, 10)));
        SubCategory builtIn60 = new SubCategory("dishwasher_builtin_60", "encastrable-60", null, List.of(
                new SubsetCriteria("attributes.indexed.INSTALLATION_TYPE.value", "EQUALS", "ENCASTRABLE", null, null),
                new SubsetCriteria("attributes.indexed.WIDTH.numericValue", "GREATER_THAN_OR_EQUAL", "58", null, null),
                new SubsetCriteria("attributes.indexed.WIDTH.numericValue", "LOWER_THAN_OR_EQUAL", "62", null, null)));
        SubCategory narrow = new SubCategory("dishwasher_45", "45", null, List.of(
                new SubsetCriteria("attributes.indexed.WIDTH.numericValue", "LOWER_THAN", "47", null, null)));
        SubCategory price = new SubCategory("dishwasher_cheap", "pas-cher", null, List.of(
                new SubsetCriteria("price.minPrice.price", "LOWER_THAN", "400", null, null)));
        Category category = new Category("dishwasher", true, 1, null, null, null,
                List.of(percentile, narrow, price, builtIn60));

        assertThat(BetterAlternativesService.matchingSubcategory(category, builtIn)).isSameAs(builtIn60);
        assertThat(BetterAlternativesService.matchingSubcategory(category, Map.of())).isNull();
        assertThat(BetterAlternativesService.matchingSubcategory(new Category("tv", true, 1, null, null, null, null),
                builtIn)).isNull();
    }

    private void expectProduct(long gtin, String body) {
        server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/" + gtin + "?")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private void expectCards(String body) {
        server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/cards?verticalId=dishwasher")))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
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
