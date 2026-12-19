package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.FactualSummaryProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductFactualSummaryDto;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Unit tests for {@link ProductFactualSummaryService} on the shipped TV and lot 1 templates: determinism, length, fact
 * threshold, dropped sentences and French formats.
 */
class ProductFactualSummaryServiceTest {

    /** A fresh offer: one hour old. */
    private static final long PRICE_TIME = System.currentTimeMillis() - 3_600_000L;

    /** Lot 1 of the factual summary (GOU-4571): turned on by the owner decision of 19/12 (GOU-4548). */
    private static final Set<String> LOT_ONE = Set.of("refrigerator", "freezer", "wine-cooler", "dishwasher");

    /** The verticals whose YAML flag is on: TV (GOU-2946) and lot 1. */
    private static final Set<String> ENABLED_VERTICALS = Set.of("tv", "refrigerator", "freezer", "wine-cooler",
            "dishwasher");

    /**
     * A pronoun standing for the product (il, elle, it, -le, -la): each sentence picks its wording on its own, so
     * after the first one it could follow a sentence about the warranty or the price and read as standing for it.
     */
    private static final Pattern PRODUCT_PRONOUN = Pattern.compile(
            "(?<!\\p{L})(il|elle|it)(?!\\p{L})|\\p{L}-(la|le)(?!\\p{L})", Pattern.CASE_INSENSITIVE);

    private static VerticalsConfigService verticals;

    private VerticalConfig tv;
    private ProductRepository repository;
    private ProductFactualSummaryService service;

    @BeforeAll
    static void loadVerticals() {
        verticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
    }

    @BeforeEach
    void setUp() {
        tv = verticals.getConfigById("tv");
        tv.getFactualSummary().setEnabled(true);
        repository = mock(ProductRepository.class);
        when(repository.verticalMedianBestPrice(anyString())).thenReturn(870.0);
        service = new ProductFactualSummaryService(new OfferFreshnessService(new OfferFreshnessProperties()),
                repository, new FactualSummaryProperties());
    }

    @Test
    void flagIsOnOnlyInTvAndLotOneVerticals() {
        VerticalsConfigService fresh = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());

        assertThat(fresh.getConfigsWithoutDefault()).isNotEmpty()
                .allSatisfy(config -> assertThat(config.getFactualSummary().isEnabled())
                        .as(config.getId()).isEqualTo(ENABLED_VERTICALS.contains(config.getId())));
        Product product = fullTv(8806097120667L);
        assertThat(service.build(product, fresh.getConfigById("tv"), DomainLanguage.fr)).isNotNull();
        for (String id : LOT_ONE) {
            assertThat(service.build(appliance(3_500_000_000_000L, id, false), fresh.getConfigById(id),
                    DomainLanguage.fr)).as(id).isNotNull();
        }
    }

    /**
     * Lot 1 (GOU-4571): with the 4 facts most rated products of the vertical have (rank, one weak criterion,
     * warranty, price) and a single fresh offer, and with every fact the vertical can cite, the text keeps 80 to 150
     * words in both languages and all its facts, on 60 GTINs (so 60 draws of the wordings), and no sentence but the
     * first refers to the product by a pronoun. A repairability index is cited in dishwashers only: the 3 cold
     * verticals have no legal index, so a merchant value must not be called official.
     */
    @ParameterizedTest
    @ValueSource(strings = {"refrigerator", "freezer", "wine-cooler", "dishwasher"})
    void lotOneVerticalGivesEightyToOneHundredFiftyWords(String verticalId) {
        VerticalConfig vertical = verticals.getConfigById(verticalId);
        for (boolean rich : new boolean[] {false, true}) {
            for (long gtin = 3_500_000_000_000L; gtin < 3_500_000_000_060L; gtin++) {
                for (DomainLanguage language : DomainLanguage.values()) {
                    Product product = appliance(gtin, verticalId, rich);
                    ProductFactualSummaryDto summary = service.build(product, vertical, language);

                    assertThat(summary).as("%s %s %s rich=%s", verticalId, gtin, language, rich).isNotNull();
                    assertThat(ProductFactualSummaryService.countWords(summary.text())).as(summary.text())
                            .isBetween(ProductFactualSummaryService.MIN_WORDS, ProductFactualSummaryService.MAX_WORDS);
                    boolean dishwasher = "dishwasher".equals(verticalId);
                    assertThat(summary.factsCount()).as(summary.text()).isEqualTo(rich ? (dishwasher ? 6 : 5) : 4);
                    assertThat(summary.text()).doesNotContain("{", "}", "||", "[[", "null", "NaN", "Liebherr", "KGN39");
                    if (rich && dishwasher) {
                        assertThat(summary.text()).containsAnyOf("indice", "index");
                    } else {
                        assertThat(summary.text()).doesNotContain("indice", "index");
                    }
                    assertNoProductPronounAfterFirstSentence(summary.text());
                }
            }
        }
    }

    /**
     * Lot 1 floor (GOU-4571): rank, repairability index, warranty and a single fresh offer, without any criterion.
     * The cold verticals cite no index, so 3 facts and no text. Dishwashers get 4 facts: a few wordings fall under 80
     * words, and that product gets no text, never a text out of bounds.
     */
    @ParameterizedTest
    @ValueSource(strings = {"refrigerator", "freezer", "wine-cooler", "dishwasher"})
    void lotOneFloorGivesNoTextOrEightyToOneHundredFiftyWords(String verticalId) {
        VerticalConfig vertical = verticals.getConfigById(verticalId);
        int texts = 0;
        for (long gtin = 3_500_000_000_000L; gtin < 3_500_000_000_060L; gtin++) {
            for (DomainLanguage language : DomainLanguage.values()) {
                Product product = appliance(gtin, verticalId, false);
                product.getScores().remove("NOISE_LEVEL"); // no criterion
                index(product, "REPAIRABILITY_INDEX", 9.4);
                ProductFactualSummaryDto summary = service.build(product, vertical, language);
                if (summary != null) {
                    texts++;
                    assertThat(ProductFactualSummaryService.countWords(summary.text())).as(summary.text())
                            .isBetween(ProductFactualSummaryService.MIN_WORDS, ProductFactualSummaryService.MAX_WORDS);
                    assertThat(summary.factsCount()).as(summary.text()).isEqualTo(4);
                    assertNoProductPronounAfterFirstSentence(summary.text());
                }
            }
        }
        if ("dishwasher".equals(verticalId)) {
            assertThat(texts).isPositive();
        } else {
            assertThat(texts).isZero();
        }
    }

    private static void assertNoProductPronounAfterFirstSentence(String text) {
        String[] sentences = text.split("(?<=\\.) ");
        for (int i = 1; i < sentences.length; i++) {
            assertThat(PRODUCT_PRONOUN.matcher(sentences[i]).find()).as(text).isFalse();
        }
    }

    @Test
    void environmentListTurnsOnAVerticalWhoseFlagIsOff() {
        VerticalConfig shipped = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver()).getConfigById("tv");
        shipped.getFactualSummary().setEnabled(false);
        FactualSummaryProperties beta = new FactualSummaryProperties();
        beta.setEnabledVerticals(Set.of("tv"));
        ProductFactualSummaryService betaService = new ProductFactualSummaryService(
                new OfferFreshnessService(new OfferFreshnessProperties()), repository, beta);

        assertThat(shipped.getFactualSummary().isEnabled()).isFalse();
        assertThat(betaService.build(fullTv(8806097120667L), shipped, DomainLanguage.fr)).isNotNull();
    }

    @Test
    void sameProductGivesSameText() {
        ProductFactualSummaryDto first = service.build(fullTv(8806097120667L), tv, DomainLanguage.fr);
        ProductFactualSummaryDto second = service.build(fullTv(8806097120667L), tv, DomainLanguage.fr);

        assertThat(first).isNotNull();
        assertThat(second).isEqualTo(first);
        assertThat(first.templateVersion()).matches("fs-[0-9a-f]{8}");
    }

    @Test
    void wordingVariesAcrossGtins() {
        Set<String> texts = new LinkedHashSet<>();
        for (long gtin = 8806097120660L; gtin < 8806097120680L; gtin++) {
            texts.add(service.build(fullTv(gtin), tv, DomainLanguage.fr).text());
        }

        assertThat(texts).hasSizeGreaterThan(10);
    }

    @Test
    void textHasEightyToOneHundredFiftyWordsWithoutPlaceholderOrName() {
        for (long gtin = 8806097120660L; gtin < 8806097120760L; gtin++) {
            for (DomainLanguage language : DomainLanguage.values()) {
                ProductFactualSummaryDto summary = service.build(fullTv(gtin), tv, language);

                assertThat(summary).as("%s %s", gtin, language).isNotNull();
                assertThat(ProductFactualSummaryService.countWords(summary.text()))
                        .as(summary.text())
                        .isBetween(ProductFactualSummaryService.MIN_WORDS, ProductFactualSummaryService.MAX_WORDS);
                assertThat(summary.factsCount()).isGreaterThanOrEqualTo(ProductFactualSummaryService.MIN_FACTS);
                assertThat(summary.text()).doesNotContain("{", "}", "||", "null", "NaN", "Samsung", "QE55");
            }
        }
    }

    @Test
    void frenchTextStatesTheFactsWithFrenchFormats() {
        String text = service.build(fullTv(8806097120667L), tv, DomainLanguage.fr).text();

        assertThat(text)
                .contains("13,3/20")
                .contains("707e")
                .contains("2\u202F133")
                // 1426 of the 2132 other rated products, 66.9 %: rounded down as the score block
                .contains("devance 66\u00A0%")
                .contains("64\u00A0W")
                .contains("78\u00A0kWh")
                .contains("15,19\u00A0€")
                .contains("0,6\u00A0W")
                .contains("7\u00A0ans")
                .contains("2\u00A0ans")
                .contains("768\u00A0€")
                .contains("870\u00A0€")
                .contains("12\u00A0%")
                .contains(new ProductFactualSummaryService.Formats("fr").date(PRICE_TIME))
                .doesNotContain("an(s)", "Year", "Power consumption");
    }

    @Test
    void englishTextUsesEnglishFormats() {
        String text = service.build(fullTv(8806097120667L), tv, DomainLanguage.en).text();

        assertThat(text).contains("13.3/20").contains("707th").contains("2,133").contains("€768")
                .contains("7\u00A0years").contains(new ProductFactualSummaryService.Formats("en").date(PRICE_TIME))
                .doesNotContain("téléviseur", "an(s)");
    }

    @Test
    void sentenceIsDroppedWhenItsFactIsMissing() {
        Product product = fullTv(8806097120667L);
        product.getAttributes().getIndexed().remove(ProductFactualSummaryService.WARRANTY_ATTRIBUTE);

        ProductFactualSummaryDto full = service.build(fullTv(8806097120667L), tv, DomainLanguage.fr);
        ProductFactualSummaryDto withoutWarranty = service.build(product, tv, DomainLanguage.fr);

        assertThat(withoutWarranty).isNotNull();
        assertThat(withoutWarranty.factsCount()).isEqualTo(full.factsCount() - 1);
        assertThat(full.text()).contains("2\u00A0ans");
        assertThat(withoutWarranty.text()).doesNotContain("2\u00A0ans");
    }

    @Test
    void priceSentenceIsDroppedWithoutVerticalMedian() {
        when(repository.verticalMedianBestPrice(anyString())).thenReturn(null);

        String text = service.build(fullTv(8806097120667L), tv, DomainLanguage.fr).text();

        assertThat(text).doesNotContain("médian").doesNotContain("768");
    }

    @Test
    void noTextBelowFourFacts() {
        Product product = new Product(8806097120667L);
        product.setVertical("tv");
        index(product, "WARRANTY", 2.0);
        index(product, "MINAVAILABILITYSPAREPARTSYEARS", 7.0);
        index(product, "POWER_CONSUMPTION_SDR", 64.0);

        assertThat(service.build(product, tv, DomainLanguage.fr)).isNull();
    }

    @Test
    void scoreOfAnotherMethodologyIsNotCited() {
        // The configuration is shared by the tests: restore it. The fixture is rated in V2: roll TVs back to V1.
        tv.getImpactScoreConfig().setMethodologyVersionOverride(1);
        try {
            ProductFactualSummaryDto summary = service.build(fullTv(8806097120667L), tv, DomainLanguage.fr);

            assertThat(summary == null ? "" : summary.text()).doesNotContain("/20").doesNotContain("707e");
        } finally {
            tv.getImpactScoreConfig().setMethodologyVersionOverride(null);
        }
    }

    @Test
    void strengthWorseThanTheAverageIsNotCited() {
        Product product = fullTv(8806097120667L);
        // High relative score on a min-max scale, but more watts than the average.
        criterion(product, "POWER_CONSUMPTION_HDR", 182.0, 4.9, 152.24);
        criterion(product, "POWER_CONSUMPTION_STANDBY_NETWORKD", 0.5, 4.8, 0.52);

        String text = service.build(product, tv, DomainLanguage.fr).text();

        assertThat(text).doesNotContain("182\u00A0W").doesNotContain("(HDR)").doesNotContain("veille réseau");
        assertThat(text).contains("64\u00A0W");
    }

    @Test
    void fastOrKeepsOneAlternativeDeterministically() {
        String template = "||a | b | c|| fixe ||option||";

        String first = ProductFactualSummaryService.fastOr(template, new SplittableRandom(42));
        String second = ProductFactualSummaryService.fastOr(template, new SplittableRandom(42));

        assertThat(first).isEqualTo(second).containsAnyOf("a fixe", "b fixe", "c fixe");
        assertThat(first).doesNotContain("|");
    }

    @Test
    void sentenceWithAMissingPlaceholderIsDropped() {
        assertThat(ProductFactualSummaryService.render("Prix de {price}", Map.of(), new SplittableRandom(1)))
                .isNull();
        assertThat(ProductFactualSummaryService.render("prix de {price}", Map.of("price", "768\u00A0€"),
                new SplittableRandom(1))).isEqualTo("Prix de 768\u00A0€.");
    }

    @Test
    void frenchFormatsUseDecimalCommaAndNoBreakSpace() {
        ProductFactualSummaryService.Formats formats = new ProductFactualSummaryService.Formats("fr");

        assertThat(formats.withUnit(formats.number(60.0, 1), "cm", 60.0)).isEqualTo("60\u00A0cm");
        assertThat(formats.number(0.6, 1)).isEqualTo("0,6");
        assertThat(formats.withUnit("1", "an(s)", 1.0)).isEqualTo("1\u00A0an");
        assertThat(formats.withUnit("1,5", "an(s)", 1.5)).isEqualTo("1,5\u00A0an");
        assertThat(formats.withUnit("55", "\"", 55.0)).isEqualTo("55\"");
        assertThat(formats.ordinal(1)).isEqualTo("1er");
        assertThat(formats.money(new java.math.BigDecimal("1299.90"), Currency.EUR)).isEqualTo("1\u202F299,90\u00A0€");
        ProductFactualSummaryService.Formats en = new ProductFactualSummaryService.Formats("en");
        assertThat(en.ordinal(22)).isEqualTo("22nd");
        assertThat(en.ordinal(13)).isEqualTo("13th");
        assertThat(en.withUnit("1", "Year(s)", 1.0)).isEqualTo("1\u00A0year");
    }

    /**
     * A rated TV with every fact: rank 707 of 2133, two strong and one weak criterion, energy, spare parts,
     * warranty and a fresh best price of 768 EUR seen an hour ago (median 870 EUR). Rated in V2, the TV methodology
     * since wave 3 (GOU-3799).
     */
    private static Product fullTv(long gtin) {
        Product product = new Product(gtin);
        product.setVertical("tv");
        product.getAttributes().addReferentielAttribute(org.open4goods.model.attribute.ReferentielKey.BRAND, "Samsung");
        product.getAttributes().addReferentielAttribute(org.open4goods.model.attribute.ReferentielKey.MODEL, "QE55Q8F");

        Score ecoscore = new Score(Product.ECOSCORE_NAME, 13.2868);
        ecoscore.setRanking(1426);
        product.getScores().put(Product.ECOSCORE_NAME, ecoscore);
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(2);
        product.setImpactScoreMeta(meta);
        EcoScoreRanking ranking = new EcoScoreRanking();
        ranking.setGlobalPosition(707);
        ranking.setGlobalCount(2133);
        product.setRanking(ranking);

        // Strong: power use and software updates; weak: power when off.
        criterion(product, "POWER_CONSUMPTION_SDR", 64.0, 4.1, 78.24);
        criterion(product, "MINAVAILABILITYSOFTWAREUPDATESYEARS", 7.0, 3.6, 5.12);
        criterion(product, "POWER_CONSUMPTION_OFF", 0.6, 1.2, 0.31);
        criterion(product, "WARRANTY", 2.0, 2.5, 2.0);
        criterion(product, "MINAVAILABILITYSPAREPARTSYEARS", 7.0, 4.9, 6.0);
        index(product, "POWER_CONSUMPTION_STANDBY", 0.5);
        index(product, "USAGE_COST_YEAR", 15.19);
        freshOffer(product);
        return product;
    }

    /**
     * An appliance of a lot 1 vertical, rated in V2, rank 120 of 469, with a noise level worse than the average,
     * a 2-year warranty and a single fresh offer of 768 EUR (4 facts). Rich: also criteria better than the average,
     * each vertical citing those of its matrix (energy, weight, water, standby), and a repairability index, cited by
     * dishwashers only (5 or 6 facts).
     */
    private static Product appliance(long gtin, String vertical, boolean rich) {
        Product product = new Product(gtin);
        product.setVertical(vertical);
        product.getAttributes().addReferentielAttribute(org.open4goods.model.attribute.ReferentielKey.BRAND, "Liebherr");
        product.getAttributes().addReferentielAttribute(org.open4goods.model.attribute.ReferentielKey.MODEL, "KGN392");
        Score ecoscore = new Score(Product.ECOSCORE_NAME, 11.8);
        ecoscore.setRanking(349);
        product.getScores().put(Product.ECOSCORE_NAME, ecoscore);
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(2);
        product.setImpactScoreMeta(meta);
        EcoScoreRanking ranking = new EcoScoreRanking();
        ranking.setGlobalPosition(120);
        ranking.setGlobalCount(469);
        product.setRanking(ranking);
        criterion(product, "NOISE_LEVEL", 41.0, 1.3, 37.5);
        criterion(product, "WARRANTY", 2.0, 2.5, 2.0);
        if (rich) {
            criterion(product, "ENERGY_CONSUMPTION_ANNUAL", 82.0, 5.0, 201.3);
            criterion(product, "WATER_CONSUMPTION", 6.5, 5.0, 9.6);
            criterion(product, "WEIGHT", 26.0, 4.3, 52.9);
            criterion(product, "POWER_CONSUMPTION_STANDBY", 0.3, 3.5, 0.6);
            index(product, "REPAIRABILITY_INDEX", 9.4);
        }
        freshOffer(product);
        return product;
    }

    /** A fresh best offer of 768 EUR, seen an hour ago. */
    private static void freshOffer(Product product) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setPrice(768.0);
        offer.setCurrency(Currency.EUR);
        offer.setDatasourceName("fnac.com");
        offer.setTimeStamp(PRICE_TIME);
        Set<AggregatedPrice> offers = new LinkedHashSet<>();
        offers.add(offer);
        AggregatedPrices prices = new AggregatedPrices();
        prices.setOffers(offers);
        prices.setMinPrice(offer);
        product.setPrice(prices);
    }

    private static void criterion(Product product, String key, double value, double relative, double average) {
        index(product, key, value);
        Score score = new Score(key, relative);
        Cardinality relativ = new Cardinality();
        relativ.setValue(relative);
        score.setRelativ(relativ);
        Cardinality absolute = new Cardinality();
        absolute.setValue(value);
        absolute.setAvg(average);
        score.setAbsolute(absolute);
        product.getScores().put(key, score);
    }

    private static void index(Product product, String key, double value) {
        IndexedAttribute attribute = new IndexedAttribute(key, String.valueOf(value));
        attribute.setNumericValue(value);
        product.getAttributes().getIndexed().put(key, attribute);
    }
}
