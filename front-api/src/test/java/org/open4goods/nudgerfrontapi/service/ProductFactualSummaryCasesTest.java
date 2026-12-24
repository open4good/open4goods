package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.nudgerfrontapi.config.properties.FactualSummaryProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductFactualSummaryDto;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The 12 cases of GOU-5104, on data frozen from production on 24/12/2026
 * ({@code fixtures/factual-summary/cases.json}: ranking, criteria, attributes, offers and median price of the
 * vertical), with the shipped templates. The assertions check the meaning, not the wording drawn for the GTIN: they
 * accept every alternative of the template.
 */
class ProductFactualSummaryCasesTest {

    private static final long DISHWASHER_FIRST = 8690842883750L;
    private static final long SMARTPHONE_TIED_FIRST = 6921815631408L;
    private static final long TV_SECOND = 3701542105884L;
    private static final long TV_LAST = 8806090640841L;
    private static final long SMARTPHONE_BOTTOM = 6221300311335L;
    private static final long REFRIGERATOR_LAST = 4060656233210L;
    private static final long WINE_COOLER_USED = 3595320108170L;
    private static final long SMARTPHONE_WRONG_OFFER = 6931548306894L;
    private static final long TV_SMALL = 8718863051535L;
    private static final long REFRIGERATOR_BUILT_IN = 4242004271932L;
    private static final long TV_UNRATED = 5025232952731L;
    private static final long TV_FIRST = 6976454834765L;

    /** A rank or a share of the ranking no buyer can use, whatever the space before the sign. */
    private static final Pattern EMPTY_PERCENT = Pattern.compile("(?<![\\d.,])(0|100)[\\s\\u00A0\\u202F]?%");
    /** Any mention of an amount, in French or in English. */
    private static final Pattern AMOUNT = Pattern.compile("€");
    private static final Pattern CENTS = Pattern.compile("\\d[.,]\\d\\d[\\s\\u00A0\\u202F]?€|€[\\d,]*\\.\\d");

    /** An amount of watts, given once in a text (GOU-5108). */
    private static final Pattern WATTS = Pattern.compile("[\\d.,]+\u00A0W(?!\\p{L})");

    private static VerticalsConfigService verticals;
    private static final Map<Long, JsonNode> CASES = new LinkedHashMap<>();

    @BeforeAll
    static void load() throws IOException {
        verticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
        try (InputStream input = ProductFactualSummaryCasesTest.class
                .getResourceAsStream("/fixtures/factual-summary/cases.json")) {
            new ObjectMapper().readTree(input).forEach(node -> CASES.put(node.get("gtin").asLong(), node));
        }
    }

    /** Case 1: alone at the top. */
    @Test
    void firstAloneIsTheFirst() {
        assertThat(paragraphs(DISHWASHER_FIRST).get(0)).contains("17,4/20", "1\u202F250")
                .containsAnyOf("est le premier", "arrive en tête").doesNotContain("1er", "ex æquo", "%");
        assertThat(paragraphs(DISHWASHER_FIRST).get(1)).contains("à l'arrêt").doesNotContain("0\u00A0W");
        assertThat(text(DISHWASHER_FIRST)).contains("599\u00A0€", "seul marchand", "9,4/10");
    }

    /** Case 2: three products share the best score. */
    @Test
    void tiedFirstSharesTheFirstPlace() {
        assertThat(paragraphs(SMARTPHONE_TIED_FIRST).get(0)).contains("18,7/20", "4\u202F359")
                .containsAnyOf("premier ex æquo", "partage la première place").doesNotContain("%");
        assertThat(text(SMARTPHONE_TIED_FIRST)).contains("505\u00A0€", "3 marchands");
    }

    /** Case 3: second. */
    @Test
    void secondIsWrittenInFull() {
        assertThat(paragraphs(TV_SECOND).get(0)).contains("14/20", "deuxième", "2\u202F112")
                .doesNotContain("2e", "%");
        assertThat(text(TV_SECOND)).contains("105\u00A0€").doesNotContain("104,99");
    }

    /** Case 4: last, its weak point first, no strong point. */
    @Test
    void lastSaysItAndGivesItsWeakPoint() {
        assertThat(paragraphs(TV_LAST).get(0)).contains("1,1/20", "2\u202F112", "153\u00A0W", "182\u00A0kWh", "G")
                .containsAnyOf("dernier", "dernière place").doesNotContain("%", "moyenne", "atout");
    }

    /** Case 5: not last, but among the last ones: a group, not "0 %". */
    @Test
    void nearlyLastBelongsToTheWorstRated() {
        assertThat(paragraphs(SMARTPHONE_BOTTOM).get(0)).contains("8,2/20", "50", "moins bien notés", "4\u202F359")
                .doesNotContain("%", "dernier");
        assertThat(text(SMARTPHONE_BOTTOM)).contains("205\u00A0€", "2 marchands");
    }

    /** Case 6: last with one strong point: the weak point comes first. */
    @Test
    void lastWithAnAssetGivesItsWeakPointFirst() {
        String ranking = paragraphs(REFRIGERATOR_LAST).get(0);

        assertThat(ranking).contains("3/20", "2\u202F522").containsAnyOf("dernier", "dernière place")
                .containsSubsequence("193\u00A0kWh/an", "ce réfrigérateur", "23\u00A0dB")
                .containsAnyOf("plus silencieux", "peu de bruit");
        assertThat(ranking).containsPattern("(classe|classé|affichée :) G");
        assertThat(text(REFRIGERATOR_LAST)).contains("216\u00A0€", "4 marchands").containsOnlyOnce("kWh");
    }

    /** Case 7: the best offer is used: said, with the best new price. */
    @Test
    void usedOfferIsSaidUsed() {
        assertThat(lastParagraph(WINE_COOLER_USED, DomainLanguage.fr))
                .containsSubsequence("occasion", "340\u00A0€", "neuve", "499\u00A0€");
        assertThat(lastParagraph(WINE_COOLER_USED, DomainLanguage.en))
                .containsSubsequence("€340", "new", "€499").containsIgnoringCase("second-hand");
    }

    /** Case 8: 19.99 € for a smartphone is another product: no price. */
    @Test
    void implausiblePriceIsLeftOut() {
        assertThat(AMOUNT.matcher(text(SMARTPHONE_WRONG_OFFER)).find()).isFalse();
        assertThat(paragraphs(SMARTPHONE_WRONG_OFFER).get(0)).contains("84\u00A0%", "font mieux");
    }

    /** Case 9: a 24-inch TV is not compared with the median price or watts of all sizes. */
    @Test
    void priceAndWattsOfASmallTvAreNotComparedWithAllSizes() {
        assertThat(lastParagraph(TV_SMALL, DomainLanguage.fr)).contains("177\u00A0€", "9 marchands")
                .doesNotContain("médian", "722");
        assertThat(text(TV_SMALL)).contains("17\u00A0W").doesNotContain("77\u00A0W", "moyenne de");
    }

    /** Case 10: built-in refrigerator, whose installation type is unknown: only an advice valid for all. */
    @Test
    void builtInRefrigeratorGetsAnAdviceThatSuitsIt() {
        assertThat(lastParagraph(REFRIGERATOR_BUILT_IN, DomainLanguage.fr)).contains("Conseil d'usage", "931\u00A0€")
                .doesNotContain("mur", "éloigne", "déplace");
    }

    /** Case 11: no rank, no offer: neither is mentioned; nothing used when off, the watts in use once. */
    @Test
    void unratedProductWithoutOfferMentionsNeither() {
        assertThat(paragraphs(TV_UNRATED)).hasSize(2);
        assertThat(paragraphs(TV_UNRATED).get(0)).containsOnlyOnce("51\u00A0W").contains("63\u00A0kWh", "4,1/10")
                .containsAnyOf("ne consomme rien à l'arrêt", "ne consomme pas d'électricité");
        assertThat(text(TV_UNRATED)).doesNotContain("/20", "ImpactScore", "marchand", "0\u00A0W");
    }

    /** Case 12: first TV. */
    @Test
    void firstTvIsTheFirst() {
        assertThat(paragraphs(TV_FIRST).get(0)).contains("14,2/20", "2\u202F112")
                .containsAnyOf("est le premier", "arrive en tête").doesNotContain("%");
        assertThat(text(TV_FIRST)).contains("769\u00A0€");
    }

    /** What no text may say, in both languages: "0 %", "100 %", cents, a median, a quoted criterion, and paragraphs out of bounds. */
    @ParameterizedTest
    @EnumSource(DomainLanguage.class)
    void everyCaseKeepsTheRules(DomainLanguage language) {
        assertThat(CASES).hasSize(12);
        CASES.keySet().forEach(gtin -> {
            ProductFactualSummaryDto summary = build(gtin, language);
            assertThat(summary).as("%s %s", gtin, language).isNotNull();
            String text = String.join(" ", summary.paragraphs());

            assertThat(summary.paragraphs()).as(text).hasSizeBetween(2, 3).allSatisfy(
                    paragraph -> assertThat(paragraph).isNotBlank().endsWith("."));
            assertThat(EMPTY_PERCENT.matcher(text).find()).as(text).isFalse();
            assertThat(CENTS.matcher(text).find()).as(text).isFalse();
            assertThat(text).doesNotContain("médian", "median", "{", "[[", "||", "null", "critère", "criterion", "\"");
            assertThat(WATTS.matcher(text).results().map(MatchResult::group)).as(text).doesNotHaveDuplicates();
            assertThat(ProductFactualSummaryService.countWords(text)).as(text)
                    .isBetween(ProductFactualSummaryService.MIN_WORDS, ProductFactualSummaryService.MAX_WORDS);
        });
    }

    private static List<String> paragraphs(long gtin) {
        return build(gtin, DomainLanguage.fr).paragraphs();
    }

    private static String text(long gtin) {
        return String.join(" ", paragraphs(gtin));
    }

    private static String lastParagraph(long gtin, DomainLanguage language) {
        List<String> paragraphs = build(gtin, language).paragraphs();
        return paragraphs.get(paragraphs.size() - 1);
    }

    private static ProductFactualSummaryDto build(long gtin, DomainLanguage language) {
        JsonNode data = CASES.get(gtin);
        ProductRepository repository = mock(ProductRepository.class);
        when(repository.verticalMedianBestPrice(anyString())).thenReturn(data.get("medianPrice").asDouble());
        ProductFactualSummaryService service = new ProductFactualSummaryService(
                new OfferFreshnessService(new OfferFreshnessProperties()), repository, new FactualSummaryProperties());
        return service.build(product(data), verticals.getConfigById(data.get("vertical").asString()), language);
    }

    private static Product product(JsonNode data) {
        Product product = new Product(data.get("gtin").asLong());
        product.setVertical(data.get("vertical").asString());
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(2);
        product.setImpactScoreMeta(meta);
        JsonNode ranking = data.get("ranking");
        if (ranking != null) {
            Score ecoscore = new Score(Product.ECOSCORE_NAME, ranking.get("score").asDouble());
            ecoscore.setRanking(ranking.get("worse").asInt());
            product.getScores().put(Product.ECOSCORE_NAME, ecoscore);
            EcoScoreRanking position = new EcoScoreRanking();
            position.setGlobalPosition(ranking.get("position").asLong());
            position.setGlobalCount(ranking.get("count").asLong());
            ecoscore.setAbsolute(statistics(ranking));
            product.setRanking(position);
        }
        data.get("attributes").properties().forEach(entry -> {
            JsonNode value = entry.getValue();
            IndexedAttribute attribute = new IndexedAttribute(entry.getKey(), value.asString());
            attribute.setNumericValue(value.isNumber() ? value.asDouble() : null);
            product.getAttributes().getIndexed().put(entry.getKey(), attribute);
        });
        data.get("criteria").properties().forEach(entry -> {
            Score score = new Score(entry.getKey(), entry.getValue().get("relative").asDouble());
            Cardinality relative = new Cardinality();
            relative.setValue(entry.getValue().get("relative").asDouble());
            score.setRelativ(relative);
            score.setAbsolute(statistics(entry.getValue()));
            product.getScores().put(entry.getKey(), score);
        });
        Set<AggregatedPrice> offers = new LinkedHashSet<>();
        data.get("offers").forEach(node -> {
            AggregatedPrice offer = new AggregatedPrice();
            offer.setPrice(node.get("price").asDouble());
            offer.setCurrency(Currency.EUR);
            offer.setDatasourceName(node.get("merchant").asString());
            offer.setProductState(ProductCondition.valueOf(node.get("condition").asString()));
            offer.setTimeStamp(System.currentTimeMillis() - 3_600_000L);
            offers.add(offer);
        });
        if (!offers.isEmpty()) {
            AggregatedPrices prices = new AggregatedPrices();
            prices.setOffers(offers);
            prices.setMinPrice(offers.iterator().next());
            product.setPrice(prices);
            product.setOffersCount(offers.size());
        }
        return product;
    }

    /** Value, average and standard deviation of a score in the vertical. */
    private static Cardinality statistics(JsonNode node) {
        double average = node.get("average").asDouble();
        double deviation = node.get("stdDev").asDouble();
        Cardinality statistics = new Cardinality();
        statistics.setValue(node.get("absolute").asDouble());
        statistics.setAvg(average);
        statistics.setCount(2);
        statistics.setSum(2 * average);
        statistics.setSumOfSquares(2 * (average * average + deviation * deviation));
        return statistics;
    }
}
