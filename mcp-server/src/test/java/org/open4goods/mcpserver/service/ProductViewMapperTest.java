package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;
import static org.assertj.core.groups.Tuple.tuple;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Attributes;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Base;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Cardinality;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.BrandCriterionSource;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CategoryDetails;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CriterionDetail;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ImpactScoreConfig;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Eprel;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ImpactScoreStatus;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.IndexedAttribute;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Offers;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Price;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.PriceHistoryEntry;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Score;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Scores;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.dto.ToolResults.CriterionView;
import org.open4goods.mcpserver.dto.ToolResults.CriterionWeightView;
import org.open4goods.mcpserver.dto.ToolResults.ImpactScoreView;
import org.open4goods.mcpserver.dto.ToolResults.PriceTrendView;

/**
 * Rules of the product views that the fixtures of {@link EcoProductServiceTest} do not reach.
 */
class ProductViewMapperTest {

    private final ProductViewMapper mapper = new ProductViewMapper(new LinkService(new McpServerProperties()), new McpServerProperties());

    @Test
    void aRatedProductWithoutPositionSaysWhy() {
        // Air conditioners still use methodology 1: the server shows no rank for it.
        ImpactScoreView v1 = mapper.impactScore(product("air-conditioner",
                new ImpactScoreStatus("RATED", null, 1, 1, 12, 81, 85, null)), true);
        assertThat(v1.rated()).isTrue();
        assertThat(v1.position()).isNull();
        assertThat(v1.rankedAmong()).isNull();
        assertThat(v1.noPositionReason()).isEqualTo("METHODOLOGY_V1");

        // No offer at the last scoring run: the product keeps its score, not its rank.
        ImpactScoreView unranked = mapper.impactScore(product("dishwasher",
                new ImpactScoreStatus("RATED", null, 2, 2, null, null, null, null)), true);
        assertThat(unranked.rated()).isTrue();
        assertThat(unranked.noPositionReason()).isEqualTo("NOT_IN_LAST_RANKING");

        ImpactScoreView ranked = mapper.impactScore(product("dishwasher",
                new ImpactScoreStatus("RATED", null, 2, 2, 17, 949, 98, "excellent")), true);
        assertThat(ranked.position()).isEqualTo(17);
        assertThat(ranked.rankedAmong()).isEqualTo(949);
        assertThat(ranked.noPositionReason()).isNull();
    }

    /**
     * GOU-5825: in methodology 3 a product without offer is rated and not ranked. It comes out rated, with the reason of
     * its missing position, and never with "0 out of 0", whether front-api leaves the position out or gives zeros.
     */
    @Test
    void aProductOfVersionThreeWithoutOfferIsRatedWithoutPositionNorCount() throws Exception {
        for (Integer none : Arrays.asList(null, 0)) {
            Product product = product("tv", new ImpactScoreStatus("RATED", null, 3, 3, none, none, none, null, 3, 4,
                    9.9, 14.1, null));

            ImpactScoreView view = mapper.impactScore(product, true);

            assertThat(view).as("position %s", none).isEqualTo(new ImpactScoreView(true, 14.0, null, null, null, null,
                    null, "NOT_IN_LAST_RANKING", 3, 3, 4, 9.9, 14.1));
            assertThat(JsonMapper.builder().build().writeValueAsString(view)).doesNotContain("position\"",
                    "rankedAmong", "betterThanPercent", "notRatedReason").contains("\"rated\":true",
                            "\"noPositionReason\":\"NOT_IN_LAST_RANKING\"");
            assertThat(ProductViewMapper.amongTheBestInVersionThree(product)).isFalse();
        }
    }

    /**
     * A rated score front-api gives without any methodology version (neither the one of the score nor the one of the
     * category): it is shown alone, and nothing reads the missing version as a number.
     */
    @Test
    void aScoreWithoutAnyMethodologyVersionIsShownAlone() {
        Product product = product("tv", new ImpactScoreStatus("RATED", null, null, null, 17, 949, 98, "excellent"));

        assertThat(mapper.impactScore(product, true))
                .isEqualTo(new ImpactScoreView(true, 14.0, null, null, null, null, null, null, null));
        assertThat(ProductViewMapper.amongTheBestInVersionThree(product)).isFalse();
        assertThat(mapper.criteria(product, Optional.empty())).isEmpty();
        assertThat(mapper.impactScore(product("tv", null), true).rated()).as("no status at all").isTrue();
    }

    /**
     * GOU-5825: a criterion read in a value table carries the value read for the product, as front-api names it: the
     * panel family of an OLED TV is said "OLED", not 0.
     */
    @Test
    void aValueReadInAValueTableIsNamed() throws Exception {
        List<CriterionDetail> detail = JsonMapper.builder().build().readValue("""
                [{"criterion": "DISPLAY_PANEL_FAMILY", "status": "known", "value": 0.0, "valueLabel": "OLED",
                  "relativeValue": 0.0, "weight": 0.5, "points": 0.0, "maxPoints": 10.0},
                 {"criterion": "WARRANTY", "status": "known", "value": 2.0, "valueLabel": " ", "relativeValue": 2.0,
                  "weight": 0.5, "points": 4.0, "maxPoints": 10.0}]
                """, new tools.jackson.core.type.TypeReference<List<CriterionDetail>>() { });
        Product product = product("tv", new ImpactScoreStatus("RATED", null, 3, 3, 17, 949, 98, "good", 2, 2, 4.0, 4.0,
                detail));

        List<CriterionView> criteria = mapper.criteria(product, Optional.empty());

        assertThat(criteria).extracting("id", "valueLabel", "scoreOn20").containsExactly(
                tuple("DISPLAY_PANEL_FAMILY", "OLED", 0.0), tuple("WARRANTY", null, 8.0));
        assertThat(JsonMapper.builder().build().writeValueAsString(criteria)).containsOnlyOnce("valueLabel");
    }

    @Test
    void criteriaFollowTheWeightingOfTheirMethodology() {
        Map<String, Score> scores = Map.of(
                "ECOSCORE", new Score("ECOSCORE", null, null, 11.8, null, null),
                "ENERGY", new Score("ENERGY", "Énergie", false, null, 16.0, new Cardinality(4.0)),
                "WATER", new Score("WATER", "Eau", true, null, 10.0, new Cardinality(2.5)),
                "NOISE", new Score("NOISE", "Bruit", false, null, 4.0, new Cardinality(1.0)));
        Map<String, Double> matrix = Map.of("ENERGY", 0.4, "WATER", 0.3, "NOISE", 0.2, "WEIGHT", 0.1);

        // Methodology 1 (generateEcoScore): the imputed WATER counts, but no weight is given. The api gives the missing
        // WEIGHT the fallback of its missing-value policy, which front-api does not expose: on beta the matrix weights
        // gave 11.67 or 12.71 for an air conditioner shown at 12.5, so an agent would explain a sum that does not add up.
        List<CriterionView> v1 = mapper.criteria(scored(scores), category(matrix, 1));
        assertThat(v1).extracting("id", "scoreOn20", "weightPercent", "imputed").containsExactly(
                tuple("ENERGY", 16.0, null, null), tuple("WATER", 10.0, null, true), tuple("NOISE", 4.0, null, null),
                tuple("WEIGHT", null, null, null));
        assertThat(mapper.criteriaWeights(category(matrix, 1))).extracting("id", "weightPercent").containsExactly(
                tuple("ENERGY", null), tuple("WATER", null), tuple("NOISE", null), tuple("WEIGHT", null));
        assertThat(mapper.criteriaWeights(category(matrix, 2))).extracting("id", "weightPercent").containsExactly(
                tuple("ENERGY", 40.0), tuple("WATER", 30.0), tuple("NOISE", 20.0), tuple("WEIGHT", 10.0));
        assertThat(mapper.criteriaWeights(category(matrix, 2))).extracting("type", "source", "note")
                .as("no brand criterion: the entries are unchanged").containsOnly(tuple(null, null, null));

        // Methodology 2 (generateV2EcoScore): the imputed WATER and the missing WEIGHT do not count, the weights are
        // spread over ENERGY and NOISE: 4 x (0.4 x 4 + 0.2 x 1) / 0.6 = 12.0.
        List<CriterionView> v2 = mapper.criteria(scored(scores), category(matrix, 2));
        assertThat(v2).extracting("id", "scoreOn20", "weightPercent").containsExactly(
                tuple("ENERGY", 16.0, 66.67), tuple("NOISE", 4.0, 33.33), tuple("WATER", null, null),
                tuple("WEIGHT", null, null));
        assertThat(weightedSum(v2)).isCloseTo(12.0, offset(0.01));
    }

    @Test
    void theEnergyClassIsTheLabelTheSiteShows() {
        assertThat(ProductViewMapper.energyClass(energy(null, "AP"))).isEqualTo("A+");
        assertThat(ProductViewMapper.energyClass(energy(null, "APPP"))).isEqualTo("A+++");
        assertThat(ProductViewMapper.energyClass(energy(null, "d"))).isEqualTo("D");
        assertThat(ProductViewMapper.energyClass(energy("A+", "AP"))).isEqualTo("A+");
        assertThat(ProductViewMapper.energyClass(energy(null, null))).isNull();
    }

    @Test
    void offersOfEqualPriceAlwaysComeInTheSameOrder() {
        List<Price> offers = new ArrayList<>(List.of(
                price("fnac.com", "NEW", 549.0), price("darty.com", "NEW", 549.0), price("Cdiscount.com", "NEW", 549.0),
                price("backmarket.fr", "OCCASION", 549.0), price("but.fr", "NEW", 499.0), price("amazon.fr", "NEW", null)));
        List<String> first = null;
        for (int round = 0; round < 20; round++) {
            Collections.shuffle(offers);
            List<String> order = offers.stream().sorted(ProductViewMapper.OFFER_ORDER).map(Price::datasourceName).toList();
            if (first == null) {
                first = order;
            }
            assertThat(order).isEqualTo(first);
        }
        assertThat(first).containsExactly("but.fr", "backmarket.fr", "Cdiscount.com", "darty.com", "fnac.com", "amazon.fr");
    }

    @Test
    void theBestOfferNoLongerDependsOnFrontApiOrder() {
        Price fnac = price("fnac.com", "NEW", 549.0);
        Price darty = price("darty.com", "NEW", 549.0);
        Offers frontApiSaysFnac = new Offers(2, false, fnac, fnac, null, Map.of("NEW", List.of(fnac, darty)), null, null,
                null, null, null, null);
        Offers frontApiSaysDarty = new Offers(2, false, darty, darty, null, Map.of("NEW", List.of(darty, fnac)), null,
                null, null, null, null, null);

        assertThat(mapper.summary(withOffers(frontApiSaysFnac), true, null, "claude").bestOffer().merchant())
                .isEqualTo("darty.com");
        assertThat(mapper.summary(withOffers(frontApiSaysDarty), true, null, "claude").bestOffer().merchant())
                .isEqualTo("darty.com");
    }

    /** GOU-4578: front-api sends REFURBISHED offers under their own key; they are second-hand offers. */
    @Test
    void aRefurbishedOfferIsASecondHandOffer() throws Exception {
        Product product = new JsonMapper().readValue("""
                {"gtin":1,"base":{"vertical":"dishwasher"},"offers":{"offersCount":2,"hasOccasions":true,
                "bestNewOffer":{"datasourceName":"fnac.com","condition":"NEW","affiliationToken":"t1","price":500.0},
                "bestOccasionOffer":{"datasourceName":"backmarket.fr","condition":"REFURBISHED","affiliationToken":"t2","price":300.0},
                "offersByCondition":{
                  "NEW":[{"datasourceName":"fnac.com","condition":"NEW","affiliationToken":"t1","price":500.0}],
                  "REFURBISHED":[{"datasourceName":"backmarket.fr","condition":"REFURBISHED","affiliationToken":"t2","price":300.0}]}}}
                """, Product.class);

        assertThat(mapper.offers(product, ProductViewMapper.OCCASION, 5, "claude"))
                .extracting(offer -> offer.merchant() + "/" + offer.condition())
                .containsExactly("backmarket.fr/occasion");
        assertThat(mapper.offers(product, ProductViewMapper.NEW, 5, "claude"))
                .extracting(offer -> offer.merchant() + "/" + offer.condition())
                .containsExactly("fnac.com/neuf");
        assertThat(mapper.summary(product, true, ProductViewMapper.OCCASION, "claude").bestOffer().merchant())
                .isEqualTo("backmarket.fr");
        // equal price: new before second-hand, refurbished included
        assertThat(java.util.stream.Stream.of(price("b", "REFURBISHED", 10.0), price("b", "NEW", 10.0))
                .sorted(ProductViewMapper.OFFER_ORDER).map(Price::condition)).containsExactly("NEW", "REFURBISHED");
    }

    @Test
    void theMedianNeedsThreeRecordsAndIgnoresASpike() {
        assertThat(ProductViewMapper.median(List.of(549.0, 599.0))).isNull();
        assertThat(ProductViewMapper.median(List.of(340.0, 1278.99, 399.99))).isEqualTo(399.99);
        assertThat(ProductViewMapper.median(List.of(340.0, 400.0, 1031.34, 399.0))).isEqualTo(399.5);
    }

    /**
     * GOU-3205, Hisense WF3S8043BB3 on beta (30/11): records without merchant (before GOU-3000), whose median is the
     * marketplace's 902.45 EUR. No usual price rather than 339.99 EUR called 62 % below it; with
     * {@code mcp.usual-price-merchant-only} off, the median of all records as before.
     */
    @Test
    void aHistoryWithoutMerchantGivesNoUsualPrice() {
        List<PriceHistoryEntry> entries = List.of(entry(339.99, null), entry(1031.34, null), entry(902.45, null),
                entry(1031.34, null), entry(399.99, null));

        assertThat(ProductViewMapper.bestPriceUsualPrice(entries, "e.leclerc", true))
                .isEqualTo(new ProductViewMapper.UsualPrice(null, null));
        assertThat(ProductViewMapper.bestPriceUsualPrice(entries, null, true)).isEqualTo(new ProductViewMapper.UsualPrice(null, null));
        assertThat(ProductViewMapper.bestPriceUsualPrice(entries, "e.leclerc", false))
                .isEqualTo(new ProductViewMapper.UsualPrice(902.45, null));
        assertThat(ProductViewMapper.bestPriceUsualPrice(List.of(), "e.leclerc", true))
                .isEqualTo(new ProductViewMapper.UsualPrice(null, null));
        assertThat(ProductViewMapper.bestPriceUsualPrice(List.of(entry(339.99, "e.leclerc"), entry(399.0, "e.leclerc")),
                "e.leclerc", false)).isEqualTo(new ProductViewMapper.UsualPrice(null, null));
    }

    /**
     * The shown merchant's median: a marketplace seller at 1,031.34 EUR on the days e.leclerc is missing no longer
     * pulls e.leclerc's usual price up. A merchant with fewer than 3 records gets no usual price (GOU-3205), or the
     * median of all records with {@code mcp.usual-price-merchant-only} off.
     */
    @Test
    void usualPriceIsTheMedianOfTheShownMerchant() {
        List<PriceHistoryEntry> entries = List.of(entry(1031.34, "rueducommerce.fr"), entry(429.0, "e.leclerc"),
                entry(1031.34, "rueducommerce.fr"), entry(399.0, "e.leclerc"), entry(1031.34, "rueducommerce.fr"),
                entry(399.99, "e.leclerc"), entry(1278.99, "alternate.fr"), entry(1031.34, "rueducommerce.fr"),
                entry(1278.99, "alternate.fr"), entry(339.99, "e.leclerc"));

        assertThat(ProductViewMapper.bestPriceUsualPrice(entries, "e.leclerc", true))
                .isEqualTo(new ProductViewMapper.UsualPrice(399.495, "e.leclerc"));
        assertThat(ProductViewMapper.bestPriceUsualPrice(entries, "e.leclerc", false))
                .isEqualTo(new ProductViewMapper.UsualPrice(399.495, "e.leclerc"));
        assertThat(ProductViewMapper.bestPriceUsualPrice(entries, "alternate.fr", true))
                .isEqualTo(new ProductViewMapper.UsualPrice(null, null));
        assertThat(ProductViewMapper.bestPriceUsualPrice(entries, "alternate.fr", false))
                .isEqualTo(new ProductViewMapper.UsualPrice(1031.34, null));
    }

    /**
     * An always expensive merchant (fnac.com at 1,000 EUR) does not make its own price usual: its median is capped
     * by the median of all records, which then gives the usual price, without merchant.
     */
    @Test
    void usualPriceNeverExceedsTheMedianOfAllRecords() {
        List<PriceHistoryEntry> entries = List.of(entry(399.0, "darty.com"), entry(1000.0, "fnac.com"),
                entry(429.99, "cdiscount.com"), entry(1000.0, "fnac.com"), entry(429.99, "cdiscount.com"),
                entry(1000.0, "fnac.com"), entry(399.0, "darty.com"), entry(1000.0, "fnac.com"));

        assertThat(ProductViewMapper.bestPriceUsualPrice(entries, "fnac.com", true))
                .isEqualTo(new ProductViewMapper.UsualPrice(714.995, null));
    }

    /**
     * A merchant records a price only when it holds the best one, so amazon.fr's records here are its promotions.
     * boulanger.com shown at its regular 499 EUR, then 479 EUR, is a usual price, not a high one: the usual price is
     * never another merchant's median.
     */
    @Test
    void anotherMerchantsPromotionsNeverBecomeTheUsualPrice() {
        List<PriceHistoryEntry> entries = List.of(entry(499.0, "boulanger.com"), entry(429.0, "amazon.fr"),
                entry(499.0, "boulanger.com"), entry(439.0, "amazon.fr"), entry(499.0, "boulanger.com"),
                entry(419.0, "amazon.fr"));

        ProductViewMapper.UsualPrice usual = ProductViewMapper.bestPriceUsualPrice(entries, "boulanger.com", true);

        assertThat(usual).isEqualTo(new ProductViewMapper.UsualPrice(469.0, null));
        PriceTrendView prices = new PriceTrendView(null, null, null, null, 419.0, null, usual.price(), usual.merchant(),
                null, null);
        assertThat(EcoProductService.signal(499.0, prices)).isEqualTo("PRIX_HABITUEL");
        assertThat(EcoProductService.signal(479.0, prices)).isEqualTo("PRIX_HABITUEL");
    }

    /**
     * GOU-3215: the site ({@code calculateUsualPrice}) and the MCP server give the same usual price on the same
     * data, the cases of {@code frontend/app/utils/_usual-price-cases.json}, also read by
     * {@code _product-verdict.spec.ts}.
     */
    @Test
    void usualPriceMatchesTheSiteOnTheSharedCases() {
        JsonNode cases = JsonMapper.builder().build()
                .readTree(Path.of("..", "frontend", "app", "utils", "_usual-price-cases.json").toFile())
                .get("cases");

        assertThat(cases.size()).isGreaterThanOrEqualTo(5);
        for (JsonNode useCase : cases) {
            String name = useCase.get("name").asString();
            ProductViewMapper.UsualPrice usual = ProductViewMapper.usualPrice(entries(useCase.get("merchantHistory")),
                    entries(useCase.get("history")), text(useCase.get("merchant")),
                    useCase.get("merchantOnly").asBoolean());

            if (useCase.get("usualPrice").isNull()) {
                assertThat(usual.price()).as(name).isNull();
            } else {
                assertThat(usual.price()).as(name).isCloseTo(useCase.get("usualPrice").asDouble(), offset(1e-9));
            }
            assertThat(usual.merchant()).as(name).isEqualTo(text(useCase.get("usualMerchant")));
        }
    }

    /**
     * GOU-3215: boulanger.com is shown because the cheaper amazon.fr offer has no tracked link. Its usual price comes
     * from its own records in front-api's {@code newMerchantHistory}, though it never held the best price.
     */
    @Test
    void aMerchantShownWithoutBeingTheCheapestGetsItsUsualPrice() {
        Offers offers = JsonMapper.builder().build().readValue("""
                {"offersByCondition": {"NEW": [
                   {"datasourceName": "amazon.fr", "condition": "NEW", "price": 399.0, "currency": "EUR"},
                   {"datasourceName": "boulanger.com", "condition": "NEW", "affiliationToken": "token",
                    "price": 449.0, "currency": "EUR"}]},
                 "newHistory": {"entries": [
                   {"timestamp": 1795000000000, "price": 399.0, "datasourceName": "amazon.fr"},
                   {"timestamp": 1795100000000, "price": 389.0, "datasourceName": "amazon.fr"},
                   {"timestamp": 1795200000000, "price": 399.0, "datasourceName": "amazon.fr"}],
                   "lowest": {"timestamp": 1795100000000, "price": 389.0, "datasourceName": "amazon.fr"}},
                 "newMerchantHistory": [
                   {"timestamp": 1795000000000, "price": 399.0, "datasourceName": "amazon.fr"},
                   {"timestamp": 1795000000000, "price": 479.0, "datasourceName": "boulanger.com"},
                   {"timestamp": 1795100000000, "price": 389.0, "datasourceName": "amazon.fr"},
                   {"timestamp": 1795100000000, "price": 469.0, "datasourceName": "boulanger.com"},
                   {"timestamp": 1795200000000, "price": 399.0, "datasourceName": "amazon.fr"},
                   {"timestamp": 1795604800000, "price": 469.0, "datasourceName": "boulanger.com"}]}
                """, Offers.class);

        PriceTrendView prices = mapper.prices(offers, ProductViewMapper.NEW);

        assertThat(prices.medianPrice()).isEqualTo(469.0);
        assertThat(prices.medianMerchant()).isEqualTo("boulanger.com");
        assertThat(prices.lowestPrice()).isEqualTo(389.0);
        assertThat(EcoProductService.signal(449.0, prices)).isEqualTo("PRIX_HABITUEL");
    }

    private static List<PriceHistoryEntry> entries(JsonNode records) {
        List<PriceHistoryEntry> entries = new ArrayList<>();
        records.forEach(record -> entries.add(new PriceHistoryEntry(1795000000000L, record.get(0).asDouble(),
                text(record.get(1)))));
        return entries;
    }

    private static String text(JsonNode node) {
        return node == null || node.isNull() ? null : node.asString();
    }

    private static PriceHistoryEntry entry(double price, String merchant) {
        return new PriceHistoryEntry(1795000000000L, price, merchant);
    }

    @Test
    void capacityKeepsItsUnitAndDropsUselessDecimals() {
        assertThat(mapper.capacity(sized("dishwasher", "PLACE_SETTINGS", "3", 3.0))).isEqualTo("3 couverts");
        assertThat(mapper.capacity(sized("washing-machine", "WASHING_CAPACITY", "8.5", 8.5))).isEqualTo("8.5 kg");
        assertThat(mapper.capacity(sized("tv", "DIAGONALE_POUCES", "65", 65.0))).isEqualTo("65 pouces");
        assertThat(mapper.capacity(sized("smartphones", "STORAGE_CAPACITY", "128", 128.0))).isEqualTo("128 Go");
        assertThat(mapper.capacity(sized("smartphones", "WIDTH", "60", 60.0))).isNull();
        assertThat(mapper.capacity(sized("refrigerator", "WIDTH", "60", 60.0))).isNull();
    }

    @Test
    void everySizedCategoryHasAComparisonBand() {
        // Whole place settings and kilograms one apart; litres and inches relative to the reference.
        assertThat(ProductViewMapper.CAPACITIES).allSatisfy((category, capacity) -> {
            assertThat(capacity.tolerance()).as("band of %s", category).isNotNegative();
            assertThat(capacity.typicalMax()).as("typical maximum of %s", category).isPositive();
        });
        ProductViewMapper.Capacity dishwasher = ProductViewMapper.capacityOf("dishwasher");
        assertThat(dishwasher.field()).isEqualTo("attributes.indexed.PLACE_SETTINGS.numericValue");
        assertThat(List.of(dishwasher.min(13), dishwasher.max(13))).containsExactly(12.0, 14.0);
        ProductViewMapper.Capacity washing = ProductViewMapper.capacityOf("washing-machine");
        assertThat(List.of(washing.min(8), washing.max(8))).containsExactly(7.0, 9.0);
        ProductViewMapper.Capacity refrigerator = ProductViewMapper.capacityOf("refrigerator");
        assertThat(List.of(refrigerator.min(262), refrigerator.max(262))).containsExactly(222.7, 301.3);
        ProductViewMapper.Capacity tv = ProductViewMapper.capacityOf("tv");
        assertThat(List.of(tv.min(55), tv.max(55))).containsExactly(49.5, 60.5);
        ProductViewMapper.Capacity phone = ProductViewMapper.capacityOf("smartphones");
        assertThat(phone.field()).isEqualTo("attributes.indexed.STORAGE_CAPACITY.numericValue");
        assertThat(List.of(phone.min(128), phone.max(128))).containsExactly(128.0, 128.0);
        assertThat(ProductViewMapper.capacityOf(null)).isNull();
    }

    @Test
    void theNumericSizeComesFromTheIndexedValueElseItsText() {
        assertThat(ProductViewMapper.capacityValue(sized("dishwasher", "PLACE_SETTINGS", "13", 13.0))).isEqualTo(13.0);
        assertThat(ProductViewMapper.capacityValue(sized("washing-machine", "WASHING_CAPACITY", "8.5", null)))
                .isEqualTo(8.5);
        assertThat(ProductViewMapper.capacityValue(sized("washing-machine", "WASHING_CAPACITY", "8 kg", null))).isNull();
        assertThat(ProductViewMapper.capacityValue(sized("dishwasher", "PLACE_SETTINGS", "0", 0.0))).isNull();
        assertThat(ProductViewMapper.capacityValue(sized("dishwasher", "PLACE_SETTINGS", "-2", -2.0))).isNull();
        // Ten times the typical maximum (16 place settings, 900 L) is a data error, not a size.
        assertThat(ProductViewMapper.capacityValue(sized("dishwasher", "PLACE_SETTINGS", "161", 161.0))).isNull();
        assertThat(ProductViewMapper.capacityValue(sized("dishwasher", "PLACE_SETTINGS", "160", 160.0))).isEqualTo(160.0);
        assertThat(ProductViewMapper.capacityValue(sized("refrigerator", "TOTAL_VOLUME", "60000", 60000.0))).isNull();
        assertThat(ProductViewMapper.capacityValue(sized("smartphones", "STORAGE_CAPACITY", "128", 128.0))).isEqualTo(128.0);
        assertThat(ProductViewMapper.capacityValue(sized("smartphones", "STORAGE_CAPACITY", "307339056", 307339056.0))).isNull();
    }

    /** GOU-4438: an active brand criterion is a "brand" entry with its source and edition, out of the coverage. */
    @Test
    void criteriaWeights_brandCriterionIsABrandEntryWithItsSource() {
        Map<String, Double> matrix = Map.of("ENERGY", 0.57, "WATER", 0.38, "BRAND_RELIABILITY", 0.05);
        Optional<CategoryDetails> details = Optional.of(new CategoryDetails("washing-machine", true, null, null,
                new ImpactScoreConfig(matrix, 2, null, null, null, List.of(new BrandCriterionSource("BRAND_RELIABILITY",
                        "FNAC_DARTY_SERVICE_BAROMETER", "2026", "2026-03-12", "https://example.org/barometre-2026"))),
                null));

        List<CriterionWeightView> weights = mapper.criteriaWeights(details);

        assertThat(weights).extracting("id", "weightPercent", "type").containsExactly(tuple("ENERGY", 57.0, null),
                tuple("WATER", 38.0, null), tuple("BRAND_RELIABILITY", 5.0, "brand"));
        CriterionWeightView brand = weights.get(2);
        assertThat(brand.name()).isEqualTo("Fiabilité de la marque");
        assertThat(brand.source()).startsWith("Baromètre SAV Fnac Darty");
        assertThat(brand.edition()).isEqualTo("2026");
        assertThat(brand.sourceUrl()).isEqualTo("https://example.org/barometre-2026");
        assertThat(brand.note()).startsWith("Donnée de marque, hors couverture");
    }

    /**
     * GOU-4451: a brand criterion of a product is a "brand" entry with its source, in the weighted sum; without value,
     * it is not a missing criterion and its weight is spread over the product's criteria.
     */
    @Test
    void criteria_brandCriterionIsABrandEntryAndNeverAMissingOne() {
        Map<String, Double> matrix = Map.of("ENERGY", 0.57, "WATER", 0.38, "BRAND_RELIABILITY", 0.05);
        Optional<CategoryDetails> details = Optional.of(new CategoryDetails("washing-machine", true, null, null,
                new ImpactScoreConfig(matrix, 2, null, null, null, List.of(new BrandCriterionSource("BRAND_RELIABILITY",
                        "FNAC_DARTY_SERVICE_BAROMETER", "2026", "2026-03-12", "https://example.org/barometre-2026"))),
                null));
        Score energy = new Score("ENERGY", "Énergie", false, null, 16.0, new Cardinality(4.0));
        Score water = new Score("WATER", "Eau", false, null, 10.0, new Cardinality(2.5));
        Score brandScore = new Score("BRAND_RELIABILITY", null, false, 150.0, null, new Cardinality(3.0));

        // The api's V2 formula, the brand criterion in the score: 4 x (0.57 x 4 + 0.38 x 2.5 + 0.05 x 3) / 1 = 13.52.
        List<CriterionView> withBrand = mapper.criteria(
                scored(Map.of("ENERGY", energy, "WATER", water, "BRAND_RELIABILITY", brandScore)), details);
        assertThat(withBrand).extracting("id", "scoreOn20", "weightPercent", "type").containsExactly(
                tuple("ENERGY", 16.0, 57.0, null), tuple("WATER", 10.0, 38.0, null),
                tuple("BRAND_RELIABILITY", 12.0, 5.0, "brand"));
        assertThat(weightedSum(withBrand)).isCloseTo(13.52, offset(0.01));
        CriterionView brand = withBrand.get(2);
        assertThat(brand.name()).isEqualTo("Fiabilité de la marque");
        assertThat(brand.source()).startsWith("Baromètre SAV Fnac Darty");
        assertThat(brand.edition()).isEqualTo("2026");
        assertThat(brand.sourceUrl()).isEqualTo("https://example.org/barometre-2026");
        assertThat(brand.note()).startsWith("Donnée de marque, hors couverture");
        assertThat(JsonMapper.builder().build().convertValue(withBrand.getFirst(), Map.class).keySet()).as("a product criterion is unchanged")
                .containsExactlyInAnyOrder("id", "name", "scoreOn20", "weightPercent");

        // Without brand value: 4 x (0.57 x 4 + 0.38 x 2.5) / 0.95 = 13.6, and no missing BRAND_RELIABILITY.
        List<CriterionView> withoutBrand = mapper.criteria(scored(Map.of("ENERGY", energy, "WATER", water)), details);
        assertThat(withoutBrand).extracting("id", "weightPercent", "type").containsExactly(
                tuple("ENERGY", 60.0, null), tuple("WATER", 40.0, null));
        assertThat(weightedSum(withoutBrand)).isCloseTo(13.6, offset(0.01));
    }

    /**
     * GOU-5825: the criteria of a score of methodology 3 are front-api's detail, nothing is computed from the matrix.
     * Without the configuration of the category, a criterion keeps the name front-api gives its score, and a brand
     * criterion is still a brand entry.
     */
    @Test
    void criteriaOfVersionThreeAreFrontApiDetailEvenWithoutTheCategory() {
        List<CriterionDetail> detail = new ArrayList<>(List.of(
                new CriterionDetail("NOISE", "notApplicable", null, null, 0.2, null, null),
                new CriterionDetail("ENERGY", "known", null, 4.0, 0.5, 8.0, 10.0),
                new CriterionDetail("WATER", "unknown", null, 1.25, 0.4, 2.0, 8.0),
                new CriterionDetail("BRAND_RELIABILITY", "known", "brand", 3.0, 0.1, 1.2, 2.0),
                new CriterionDetail(null, "known", null, 5.0, 0.1, 2.0, 2.0)));
        detail.add(null);
        ImpactScoreStatus status = new ImpactScoreStatus("RATED", null, 3, 3, 17, 949, 98, "excellent", 1, 2, 9.2, 17.2,
                detail);
        Product product = new Product(1L, null, new Base("air-conditioner", null), null, null,
                new Scores(Map.of("ECOSCORE", new Score("ECOSCORE", null, null, 11.2, null, null),
                        "ENERGY", new Score("ENERGY", "Énergie", false, null, 16.0, new Cardinality(4.0))), status),
                null, null, null);

        List<CriterionView> criteria = mapper.criteria(product, Optional.empty());

        assertThat(criteria).extracting("id", "name", "status", "scoreOn20", "weightPercent", "points", "maxPoints",
                "type").containsExactly(
                        tuple("ENERGY", "Énergie", "known", 16.0, 50.0, 8.0, 10.0, null),
                        tuple("WATER", "WATER", "unknown", 5.0, 40.0, 2.0, 8.0, null),
                        tuple("BRAND_RELIABILITY", "Fiabilité de la marque", "known", 12.0, 10.0, 1.2, 2.0, "brand"),
                        tuple("NOISE", "NOISE", "notApplicable", null, null, null, null, null));
        assertThat(criteria.stream().filter(criterion -> criterion.points() != null).mapToDouble(CriterionView::points)
                .sum()).isCloseTo(11.2, offset(0.001));

        ImpactScoreView view = mapper.impactScore(product, true);
        assertThat(view).isEqualTo(new ImpactScoreView(true, 11.2, 17, 949, 98, null, null, null, 3, 1, 2, 9.2, 17.2));
        assertThat(ProductViewMapper.amongTheBestInVersionThree(product)).isTrue();
        assertThat(ProductViewMapper.amongTheBestInVersionThree(product("dishwasher",
                new ImpactScoreStatus("RATED", null, 2, 2, 17, 949, 98, "excellent")))).as("a score of version 2 keeps "
                        + "its level in the view").isFalse();

        // A category in version 3, no detail (the score of the version before, or one front-api does not explain):
        // the score alone, never the weights of the matrix.
        Map<String, Double> matrix = Map.of("ENERGY", 0.5, "WATER", 0.4, "NOISE", 0.1);
        Map<String, Score> scores = Map.of("ECOSCORE", new Score("ECOSCORE", null, null, 11.8, null, null),
                "ENERGY", new Score("ENERGY", "Énergie", false, null, 16.0, new Cardinality(4.0)));
        assertThat(mapper.criteria(scored(scores), category(matrix, 3))).isEmpty();
        assertThat(mapper.criteria(scored(scores), category(matrix, 2))).as("unchanged in version 2").hasSize(3);
    }

    private static double weightedSum(List<CriterionView> criteria) {
        return criteria.stream()
                .filter(criterion -> criterion.scoreOn20() != null)
                .mapToDouble(criterion -> criterion.weightPercent() * criterion.scoreOn20() / 100)
                .sum();
    }

    private static Optional<CategoryDetails> category(Map<String, Double> matrix, int methodology) {
        return Optional.of(new CategoryDetails("air-conditioner", true, null, null,
                new ImpactScoreConfig(matrix, methodology, null, null, null, null), null));
    }

    private static Product scored(Map<String, Score> scores) {
        return new Product(1L, null, new Base("air-conditioner", null), null, null, new Scores(scores, null), null,
                null, null);
    }

    private static Product product(String vertical, ImpactScoreStatus status) {
        return new Product(1L, null, new Base(vertical, null), null, null,
                new Scores(Map.of("ECOSCORE", new Score("ECOSCORE", null, null, 14.0, null, null)), status), null, null,
                null);
    }

    private static Product energy(String attribute, String eprel) {
        Attributes attributes = attribute == null ? null
                : new Attributes(Map.of("CLASSE_ENERGY", new IndexedAttribute("Classe énergétique", attribute, null)));
        return new Product(1L, null, new Base("dishwasher", null), null, null, null, new Eprel(eprel), null, attributes);
    }

    private static Product sized(String vertical, String key, String value, Double numeric) {
        return new Product(1L, null, new Base(vertical, null), null, null, null, null, null,
                new Attributes(Map.of(key, new IndexedAttribute(key, value, numeric))));
    }

    private static Product withOffers(Offers offers) {
        return new Product(1L, null, new Base("dishwasher", null), null, null, null, null, offers, null);
    }

    private static Price price(String merchant, String condition, Double price) {
        return new Price(merchant, condition, "token-" + merchant, null, price, "EUR");
    }
}
