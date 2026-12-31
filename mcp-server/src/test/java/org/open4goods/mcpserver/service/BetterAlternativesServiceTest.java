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
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.FrontApiClient;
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
 * order stays front-api's ImpactScore order, each case without alternative says why, and the pages stop at the limit,
 * at a short page or after three. The dishwasher fixtures are hand-written from the front-api contract with the values
 * read on beta on 2026-11-29 (BEKO LVV1347S, 13 place settings, 6.0, 249 EUR new).
 */
class BetterAlternativesServiceTest {

    private static final String FRONT = "http://front";
    private static final String CARDS = FRONT + "/products/cards?verticalId=";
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
                new ProductViewMapper(links, properties), links, properties);
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/category?")))
                .andRespond(withSuccess(fixture("categories-alternatives.json"), MediaType.APPLICATION_JSON));
        // Never a category detail nor a filter list: the product, then pages of cards.
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/category/")));
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/products/fields")));
    }

    @Test
    void theSizeBandThePriceCeilingAndTheStrictScoreReachFrontApi() {
        expectProduct(BEKO, fixture("product-dishwasher-beko.json"));
        server.expect(once(), requestTo(Matchers.startsWith(CARDS + "dishwasher")))
                .andExpect(method(HttpMethod.POST))
                .andExpect(queryParam("pageNumber", "0"))
                .andExpect(queryParam("pageSize", "15"))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]},
                         "filters":{"filters":[
                           {"field":"price.minPrice.price","operator":"range","max":298.8},
                           {"field":"price.conditions","operator":"term","terms":["NEW"]},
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
        assertThat(result.appliedFilters().maxPrice()).isEqualTo(298.8);
        assertThat(result.appliedFilters().referenceNewPrice()).isEqualTo(249.0);
        assertThat(result.appliedFilters().priceRule()).isEqualTo("Meilleure offre neuve au plus 298.8 €, soit 120 % "
                + "de la meilleure offre neuve de la référence (249 €).");
        assertThat(result.rankedBy()).isEqualTo("ImpactScore décroissant (https://nudger.fr/impact-score)");
        assertThat(result.disclosure()).isEqualTo(EcoProductService.DISCLOSURE);
        // Six candidates on a page of 15: front-api has no more, the list is complete.
        assertThat(result.note()).startsWith("3 alternative(s) au meilleur ImpactScore, du plus élevé au plus bas")
                .contains("Capacité comparée : de 12 à 14 couverts ; les produits qui ne la renseignent pas sont écartés.")
                .doesNotContain("partielle");
        server.verify();
    }

    @Test
    void alternativesKeepTheImpactScoreOrderAndMustBeStrictlyBetterAndUnderTheCeiling() {
        expectProduct(BEKO, fixture("product-dishwasher-beko.json"));
        expectCards("dishwasher", fixture("cards-dishwasher-alternatives.json"));

        BetterAlternativesResult result = service.find(String.valueOf(BEKO), null, null, null, "claude");

        // THOMSON's cheapest offer is used (271.99) but its best new offer is 329.99, above 298.8; the unrated
        // product and the 6.04 one, shown 6.0 like the reference, are not better.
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
        server.expect(once(), requestTo(Matchers.startsWith(CARDS + "dishwasher")))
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
    void pagesAreReadUntilTheLimitAShortPageOrThreePages() {
        // limit 2: pages of 6. Every candidate of the first three pages has its best new offer above 298.8.
        expectProduct(BEKO, fixture("product-dishwasher-beko.json"));
        for (int page = 0; page < 3; page++) {
            long first = 3000000000000L + page * 10L;
            expectPage("dishwasher", page, "6", page(LongStream.range(0, 6)
                    .mapToObj(index -> card(first + index, 12.0 - index, 350.0)).toList()));
        }
        server.expect(never(), requestTo(Matchers.containsString("pageNumber=3")));

        BetterAlternativesResult partial = service.find(String.valueOf(BEKO), null, 2, null, "claude");

        assertThat(partial.alternatives()).isEmpty();
        assertThat(partial.note()).startsWith("Aucune alternative parmi les 18 premiers produits mieux notés lus (non "
                + "notés, même note affichée, sans offre active ou offre neuve au-dessus du plafond) : liste partielle, "
                + "d'autres produits "
                + "comparables peuvent suivre.");
        server.verify();
    }

    @Test
    void aShortPageEndsTheListWhichIsThenComplete() {
        expectProduct(BEKO, fixture("product-dishwasher-beko.json"));
        // Page 0 full with one kept candidate, page 1 short: front-api has nothing more.
        expectPage("dishwasher", 0, "6", page(List.of(card(3000000000001L, 11.0, 280.0), card(3000000000002L, 10.0, 350.0),
                card(3000000000003L, 9.0, 350.0), card(3000000000004L, 8.0, 350.0), card(3000000000005L, 7.0, 350.0),
                card(3000000000006L, 6.5, 350.0))));
        expectPage("dishwasher", 1, "6", page(List.of(card(3000000000007L, 6.4, 350.0))));
        server.expect(never(), requestTo(Matchers.containsString("pageNumber=2")));

        BetterAlternativesResult result = service.find(String.valueOf(BEKO), null, 2, null, "claude");

        assertThat(result.alternatives()).extracting(item -> item.product().gtin()).containsExactly("3000000000001");
        assertThat(result.note()).startsWith("1 alternative(s)").doesNotContain("partielle");
        server.verify();
    }

    @Test
    void aReferenceWithoutRatingGetsNoAlternativeAndNoSearch() {
        server.expect(never(), requestTo(Matchers.startsWith(FRONT + "/products/cards")));
        expectProduct(4242005999999L, fixture("product-not-rated.json"));
        expectProduct(4242005777777L, fixture("product-uncovered-category.json"));
        expectProduct(3016661234567L, fixture("product-not-covered.json"));
        expectProduct(4242005999450L, "{\"gtin\":4242005999450,\"base\":{\"vertical\":\"dishwasher\"},\"scores\":"
                + "{\"scores\":{\"ECOSCORE\":{\"value\":11.0}},\"impactScore\":{\"status\":\"NOT_RATED\","
                + "\"notRatedReason\":\"OUTDATED_METHOD\",\"currentMethodologyVersion\":2}}}");

        BetterAlternativesResult notRated = service.find("4242005999999", null, null, null, "claude");
        BetterAlternativesResult uncovered = service.find("4242005777777", null, null, null, "claude");
        BetterAlternativesResult unclassified = service.find("3016661234567", null, null, null, "claude");
        BetterAlternativesResult outdated = service.find("4242005999450", null, null, null, "claude");

        assertThat(List.of(notRated, uncovered, unclassified, outdated)).allSatisfy(result -> {
            assertThat(result.alternatives()).isEmpty();
            assertThat(result.appliedFilters()).isNull();
            assertThat(result.rankedBy()).isNull();
            assertThat(result.reference().impactScore().rated()).isFalse();
            assertThat(result.note()).startsWith("Aucune alternative : sans ImpactScore de référence, aucun produit ne "
                    + "peut être dit mieux noté. ");
        });
        assertThat(notRated.reference().impactScore().notRatedReason()).isEqualTo("LOW_COVERAGE");
        assertThat(notRated.note()).contains("pas assez de données fiables");
        assertThat(uncovered.reference().impactScore().notRatedReason()).isEqualTo("CATEGORY_NOT_COVERED");
        assertThat(uncovered.categoryId()).isEqualTo("wine-cooler");
        assertThat(uncovered.note()).contains("catégorie que Nudger ne note pas");
        assertThat(unclassified.reference().impactScore().notRatedReason()).isEqualTo("UNCLASSIFIED");
        assertThat(unclassified.categoryId()).isNull();
        assertThat(unclassified.note()).contains("pas encore classé").contains("search_products");
        assertThat(outdated.reference().impactScore().notRatedReason()).isEqualTo("OUTDATED_METHOD");
        assertThat(outdated.note()).contains("date d'une autre version de la méthode")
                .doesNotContain("données fiables");
        // The reference keeps its offer link: the disclosure goes with it.
        assertThat(notRated.disclosure()).isEqualTo(EcoProductService.DISCLOSURE);
        server.verify();
    }

    @Test
    void withoutSizeTheWholeCategoryIsSearchedAndWithoutNewPriceTheCeilingIsDropped() {
        expectProduct(NARROW, fixture("product-dishwasher-45-no-capacity.json"));
        server.expect(once(), requestTo(Matchers.startsWith(CARDS + "dishwasher")))
                .andExpect(content().json("""
                        {"sort":{"sorts":[{"field":"scores.ECOSCORE.value","order":"desc"}]},
                         "filters":{"filters":[
                           {"field":"offersCount","operator":"range","min":1.0},
                           {"field":"scores.ECOSCORE.value","operator":"range","min":9.5,"minExclusive":true}]}}
                        """, true))
                .andRespond(withSuccess(fixture("cards-dishwasher-alternatives.json"), MediaType.APPLICATION_JSON));

        BetterAlternativesResult result = service.find(String.valueOf(NARROW), null, null, null, "claude");

        assertThat(result.appliedFilters().capacity()).isNull();
        assertThat(result.appliedFilters().maxPrice()).isNull();
        assertThat(result.appliedFilters().referenceNewPrice()).isNull();
        assertThat(result.appliedFilters().priceRule())
                .isEqualTo("Prix non comparé : la référence n'a pas d'offre neuve suivie.");
        assertThat(result.note()).contains("Capacité non comparée (capacité de la référence non renseignée ou "
                + "invalide) : alternatives prises dans toute la catégorie.");
        // Without ceiling, the THOMSON is kept with its best new offer.
        assertThat(result.alternatives()).extracting(item -> item.product().gtin()).startsWith("3615993781163",
                "3701542106164");
        server.verify();
    }

    @Test
    void withoutCeilingAnAlternativeStillNeedsAnActiveOfferShown() {
        // No new offer for the reference, hence no ceiling. The Medion is better rated, but front-api shows it without
        // offer: its indexed offers are all older than two days.
        expectProduct(NARROW, fixture("product-dishwasher-45-no-capacity.json"));
        expectCards("dishwasher", page(List.of(fixture("product-dishwasher-medion-no-fresh-offer.json"),
                card(4242005000011L, 12.0, 300.0))));

        BetterAlternativesResult result = service.find(String.valueOf(NARROW), null, null, null, "claude");

        assertThat(result.appliedFilters().maxPrice()).isNull();
        assertThat(result.alternatives()).extracting(item -> item.product().gtin()).containsExactly("4242005000011");
        assertThat(result.alternatives().getFirst().product().offersCount()).isPositive();
        server.verify();
    }

    @Test
    void aSizeOfZeroOrAnImplausibleOneCountsAsUnknown() {
        expectProduct(4242005999452L, dishwasherSized(4242005999452L, "0", 0.0));
        expectProduct(4242005999453L, dishwasherSized(4242005999453L, "999", 999.0));
        // Same request both times: the whole category, no size filter.
        server.expect(manyTimes(), requestTo(Matchers.startsWith(CARDS + "dishwasher")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("PLACE_SETTINGS"))))
                .andRespond(withSuccess(EMPTY_PAGE, MediaType.APPLICATION_JSON));

        BetterAlternativesResult zero = service.find("4242005999452", null, null, null, "claude");
        BetterAlternativesResult implausible = service.find("4242005999453", null, null, null, "claude");

        assertThat(List.of(zero, implausible)).allSatisfy(result -> {
            assertThat(result.appliedFilters().capacity()).isNull();
            assertThat(result.note()).contains("Capacité non comparée (capacité de la référence non renseignée ou "
                    + "invalide)");
        });
        server.verify();
    }

    @Test
    void litresAndInchesAreComparedWithinARelativeBand() {
        // A 262 L refrigerator at 499 EUR: 222.7 to 301.3 L, up to 598.8 EUR.
        expectProduct(4242005999460L, sized(4242005999460L, "refrigerator", "TOTAL_VOLUME", "262", 262.0, 2, 499.0));
        server.expect(once(), requestTo(Matchers.startsWith(CARDS + "refrigerator")))
                .andExpect(content().string(Matchers.containsString("{\"field\":\"attributes.indexed.TOTAL_VOLUME."
                        + "numericValue\",\"operator\":\"range\",\"min\":222.7,\"max\":301.3}")))
                .andExpect(content().string(Matchers.containsString("\"max\":598.8")))
                .andRespond(withSuccess(EMPTY_PAGE, MediaType.APPLICATION_JSON));

        BetterAlternativesResult fridge = service.find("4242005999460", null, null, null, "claude");

        assertThat(fridge.appliedFilters().capacity()).satisfies(band -> {
            assertThat(band.unit()).isEqualTo("L");
            assertThat(List.of(band.min(), band.max())).containsExactly(222.7, 301.3);
        });
        assertThat(fridge.note()).contains("Capacité comparée : de 222.7 à 301.3 L");
        server.verify();
    }

    @Test
    void smartphoneStorageIsComparedExactly() {
        expectProduct(4242005999480L, sized(4242005999480L, "smartphones", "STORAGE_CAPACITY", "128", 128.0, 2, 700.0));
        server.expect(once(), requestTo(Matchers.startsWith(CARDS + "smartphones")))
                .andExpect(content().string(Matchers.containsString("{\"field\":\"attributes.indexed.STORAGE_CAPACITY."
                        + "numericValue\",\"operator\":\"range\",\"min\":128.0,\"max\":128.0}")))
                .andRespond(withSuccess(EMPTY_PAGE, MediaType.APPLICATION_JSON));

        BetterAlternativesResult phone = service.find("4242005999480", null, null, null, "claude");

        assertThat(phone.appliedFilters().capacity().unit()).isEqualTo("Go");
        assertThat(phone.note()).contains("Capacité comparée : même capacité exactement que la référence (128 Go)");
        server.verify();
    }

    @Test
    void aMethodologyOneReferenceIsComparedWithoutRankingClaims() {
        // Prod still scores TVs in methodology 1: no position, no level. A 55 inch TV at 400 EUR: 49.5 to 60.5 inches.
        expectProduct(4242005999470L, sized(4242005999470L, "tv", "DIAGONALE_POUCES", "55", 55.0, 1, 400.0));
        server.expect(once(), requestTo(Matchers.startsWith(CARDS + "tv")))
                .andExpect(content().string(Matchers.containsString("{\"field\":\"attributes.indexed.DIAGONALE_POUCES."
                        + "numericValue\",\"operator\":\"range\",\"min\":49.5,\"max\":60.5}")))
                .andRespond(withSuccess(page(List.of(
                        sized(4242005999471L, "tv", "DIAGONALE_POUCES", "50", 50.0, 1, 450.0)
                                .replace("\"value\":10.0", "\"value\":12.0"))), MediaType.APPLICATION_JSON));

        BetterAlternativesResult tv = service.find("4242005999470", null, null, null, "claude");

        assertThat(tv.reference().impactScore().noPositionReason()).isEqualTo("METHODOLOGY_V1");
        assertThat(tv.appliedFilters().maxPrice()).isEqualTo(480.0);
        assertThat(tv.alternatives()).extracting(item -> item.product().gtin(), item -> item.impactScoreGain(),
                item -> item.product().capacity()).containsExactly(tuple("4242005999471", 2.0, "50 pouces"));
        assertThat(tv.note()).doesNotContain("excellent").doesNotContain("position");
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
                + "déjà parmi les mieux notées de sa catégorie (impactScore.positionLevel = excellent, position 17 sur 949).");
        assertThat(best.note()).startsWith("Aucune alternative : la référence a le meilleur ImpactScore de sa "
                + "catégorie (impactScore.positionLevel = excellent, position 1 sur 1271).");
    }

    /**
     * GOU-5825: a reference rated in methodology 3 has no level word. The note still says it is among the best, with
     * the share of the rated products it is ahead of.
     */
    @Test
    void aReferenceOfVersionThreeAmongTheBestIsSaidSoWithoutALevelWord() {
        String versionThree = fixture("product-dishwasher-linarie.json")
                .replace("\"methodologyVersion\": 2", "\"methodologyVersion\": 3")
                .replace("\"currentMethodologyVersion\": 2", "\"currentMethodologyVersion\": 3");
        assertThat(versionThree).contains("\"methodologyVersion\": 3", "\"currentMethodologyVersion\": 3");
        expectProduct(LINARIE, versionThree);
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/products/cards")))
                .andRespond(withSuccess(EMPTY_PAGE, MediaType.APPLICATION_JSON));

        BetterAlternativesResult compact = service.find("0684910432559", null, null, null, "claude");

        assertThat(compact.reference().impactScore().methodologyVersion()).isEqualTo(3);
        assertThat(compact.reference().impactScore().positionLevel()).isNull();
        assertThat(compact.note()).startsWith("Aucun produit comparable n'a un meilleur ImpactScore : la référence est "
                + "déjà parmi les mieux notées de sa catégorie (mieux classée que 98 % des produits notés de sa "
                + "catégorie, position 17 sur 949).");
        assertThat(jsonMapper.writeValueAsString(compact)).doesNotContain("excellent", "positionLevel");
    }

    @Test
    void aCategoryWithReservedPlacesNeverClaimsThatItsFirstProductHasTheBestScore() {
        // GOU-5744: the first place may go to a product with a lower score, and the list may start with one
        server.reset();
        String rule = "\"reservedPlaces\": {\"places\": 10, \"minRealWeightCoverage\": 0.8}, \"id\"";
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/category?"))).andRespond(withSuccess(
                fixture("categories-alternatives.json").replace("\"id\"", rule), MediaType.APPLICATION_JSON));
        expectProduct(HISENSE, fixture("product-hisense.json"));
        expectProduct(BEKO, fixture("product-dishwasher-beko.json"));
        server.expect(manyTimes(), requestTo(Matchers.startsWith(CARDS + "dishwasher"))).andRespond(
                withSuccess(fixture("cards-dishwasher-alternatives.json"), MediaType.APPLICATION_JSON));
        server.expect(manyTimes(), requestTo(Matchers.startsWith(FRONT + "/products/cards")))
                .andRespond(withSuccess(EMPTY_PAGE, MediaType.APPLICATION_JSON));

        BetterAlternativesResult first = service.find(String.valueOf(HISENSE), null, null, null, "claude");
        BetterAlternativesResult list = service.find(String.valueOf(BEKO), null, null, null, "claude");

        assertThat(first.note()).startsWith("Aucun produit comparable n'a un meilleur ImpactScore")
                .contains("position 1 sur 1271").doesNotContain("a le meilleur ImpactScore de sa catégorie");
        assertThat(list.note()).contains("alternative(s) au meilleur ImpactScore").doesNotContain("du plus élevé");
        assertThat(list.rankedBy()).startsWith("ImpactScore décroissant (https://nudger.fr/impact-score), après les 10 "
                + "premières places").contains("80 % du poids des critères");
    }

    @Test
    void noComparableAlternativeSaysHowToWiden() {
        expectProduct(BEKO, fixture("product-dishwasher-beko.json"));
        expectCards("dishwasher", EMPTY_PAGE);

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
                .andRespond(withResourceNotFound());

        assertThatThrownBy(() -> service.find("4242005000002", null, null, null, "claude"))
                .isInstanceOf(NotFoundException.class);
    }

    private void expectProduct(long gtin, String body) {
        server.expect(once(), requestTo(Matchers.startsWith(FRONT + "/products/" + gtin + "?")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private void expectCards(String category, String body) {
        expectPage(category, 0, null, body);
    }

    private void expectPage(String category, int page, String pageSize, String body) {
        var expectation = server.expect(once(), requestTo(Matchers.startsWith(CARDS + category)))
                .andExpect(method(HttpMethod.POST))
                .andExpect(queryParam("pageNumber", String.valueOf(page)));
        if (pageSize != null) {
            expectation.andExpect(queryParam("pageSize", pageSize));
        }
        expectation.andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    /** A rated dishwasher card of 13 place settings with one new offer, as {@code POST /products/cards} gives it. */
    private static String card(long gtin, double score, double newPrice) {
        return "{\"gtin\":" + gtin + ",\"fullSlug\":\"/lave-vaisselles/" + gtin + "\",\"base\":{\"gtin\":" + gtin
                + ",\"vertical\":\"dishwasher\"},\"attributes\":{\"indexedAttributes\":{\"PLACE_SETTINGS\":{\"name\":"
                + "\"Nombre de couverts\",\"value\":\"13\",\"numericValue\":13.0}}},\"scores\":{\"scores\":{\"ECOSCORE\":"
                + "{\"id\":\"ECOSCORE\",\"value\":" + score + "}},\"impactScore\":{\"status\":\"RATED\","
                + "\"methodologyVersion\":2,\"currentMethodologyVersion\":2}},\"offers\":" + newOffer(gtin, newPrice) + "}";
    }

    /**
     * A rated product of a sized category with one new offer: methodology 2 ranked fair, or methodology 1 without
     * position, as front-api gives them.
     */
    private static String sized(long gtin, String category, String key, String value, double numeric, int methodology,
            double newPrice) {
        String status = methodology >= 2
                ? "{\"status\":\"RATED\",\"methodologyVersion\":2,\"currentMethodologyVersion\":2,\"position\":400,"
                        + "\"ratedCount\":900,\"betterThanPercent\":55,\"level\":\"fair\"}"
                : "{\"status\":\"RATED\",\"methodologyVersion\":1,\"currentMethodologyVersion\":1}";
        return "{\"gtin\":" + gtin + ",\"fullSlug\":\"/" + category + "/" + gtin + "\",\"base\":{\"gtin\":" + gtin
                + ",\"vertical\":\"" + category + "\"},\"attributes\":{\"indexedAttributes\":{\"" + key + "\":{\"name\":\""
                + key + "\",\"value\":\"" + value + "\",\"numericValue\":" + numeric + "}}},\"scores\":{\"scores\":"
                + "{\"ECOSCORE\":{\"id\":\"ECOSCORE\",\"value\":10.0}},\"impactScore\":" + status + "},\"offers\":"
                + newOffer(gtin, newPrice) + "}";
    }

    private static String dishwasherSized(long gtin, String value, double numeric) {
        return sized(gtin, "dishwasher", "PLACE_SETTINGS", value, numeric, 2, 300.0);
    }

    private static String newOffer(long gtin, double price) {
        String offer = "{\"datasourceName\":\"cdiscount.com\",\"condition\":\"NEW\",\"affiliationToken\":\"fake-token-"
                + gtin + "\",\"url\":\"/contrib/fake-token-" + gtin + "\",\"price\":" + price + ",\"currency\":\"EUR\"}";
        return "{\"offersCount\":1,\"bestPrice\":" + offer + ",\"bestNewOffer\":" + offer
                + ",\"offersByCondition\":{\"NEW\":[" + offer + "]}}";
    }

    private static String page(List<String> products) {
        return "{\"products\":{\"page\":{\"totalElements\":" + products.size() + "},\"data\":["
                + products.stream().collect(Collectors.joining(",")) + "]},\"aggregations\":[]}";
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
