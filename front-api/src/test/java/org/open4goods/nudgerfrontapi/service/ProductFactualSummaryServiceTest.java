package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.TwinOffers;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.FactualSummaryTemplates;
import org.open4goods.model.vertical.RankingSituation;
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
 * Unit tests for {@link ProductFactualSummaryService} on the shipped templates: the 12 cases of GOU-5104 on frozen
 * data, ranking situations, prices, determinism, length, fact threshold, dropped sentences and formats.
 */
class ProductFactualSummaryServiceTest {

    /** A fresh offer: one hour old. */
    private static final long PRICE_TIME = System.currentTimeMillis() - 3_600_000L;

    /** Verticals turned on by the owner decision of 19/12 (GOU-4548): lot 1 (GOU-4571) and lot 2 (GOU-4572). */
    private static final Set<String> EXTENDED = Set.of("refrigerator", "freezer", "wine-cooler", "dishwasher", "oven",
            "air-conditioner", "smartphones", "laptop");

    /** The verticals whose YAML flag is on: TV (GOU-2946) and the extended ones. */
    private static final Set<String> ENABLED_VERTICALS = Set.of("tv", "refrigerator", "freezer", "wine-cooler",
            "dishwasher", "oven", "air-conditioner", "smartphones", "laptop");

    /** Extended verticals that cite a repairability index, in neutral words (GOU-4670 for laptops). */
    private static final Set<String> CITING_INDEX = Set.of("dishwasher", "laptop");

    /** Facts of the rich product: 4, plus strengths, the index and the durations each vertical cites. */
    private static final Map<String, Integer> RICH_FACTS = Map.of("refrigerator", 4, "freezer", 4, "wine-cooler", 4,
            "dishwasher", 7, "oven", 4, "air-conditioner", 4, "smartphones", 6, "laptop", 7);

    /**
     * Verbs a template could put after an object pronoun (le, la, l', les): "le situe", "l'attribue". Those that are
     * also feminine nouns ("la classe", "la place", "la garde") only count after "le", see {@link #PRODUCT_PRONOUN}.
     */
    private static final String OBJECT_VERBS = "attribue|couvre|démarque|devance|distingue|éteindre|éteint|faire"
            + "|garder|laisse|laisser|met|mettre|protège|rend|remplace|remplacer|répare|réparer|situe|utilise|utiliser";

    /**
     * A pronoun standing for the product: subject (il, elle, it), object after an imperative (-le, -la, -lui), object
     * before a verb (le, la, l', les after "ne", "vous", "nous" or "on", or before one of {@link #OBJECT_VERBS}) and
     * lui. Each sentence picks its wording on its own, so it could follow a sentence about the
     * warranty or the price and read as standing for it. Articles ("le bruit", "la note", "l'indice") do not match:
     * {@link #productPronounPatternMatchesPronounsButNotArticles()}.
     */
    private static final Pattern PRODUCT_PRONOUN = Pattern.compile("(?<!\\p{L})(il|elle|it|lui)(?!\\p{L})"
            + "|\\p{L}-(la|le|lui)(?!\\p{L})"
            + "|(?<!\\p{L})(ne|vous|nous|on)\\s+(le|la|les|l'|l’)"
            + "|(?<!\\p{L})(le\\s+|la\\s+|les\\s+|l'|l’)(" + OBJECT_VERBS + ")(?!\\p{L})"
            + "|(?<!\\p{L})le\\s+(classe|place|garde)(?!\\p{L})",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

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
        when(repository.verticalMedianBestPrice(anyString(), any())).thenReturn(870.0);
        service = new ProductFactualSummaryService(new OfferFreshnessService(new OfferFreshnessProperties()),
                repository, new FactualSummaryProperties());
    }

    /** On the offers of the page alone. */
    private ProductFactualSummaryDto build(Product product, VerticalConfig vertical, Edition edition) {
        return service.build(product, vertical, edition, false);
    }

    @Test
    void flagIsOnOnlyInTvAndExtendedVerticals() {
        VerticalsConfigService fresh = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());

        assertThat(fresh.getConfigsWithoutDefault()).isNotEmpty()
                .allSatisfy(config -> assertThat(config.getFactualSummary().isEnabled())
                        .as(config.getId()).isEqualTo(ENABLED_VERTICALS.contains(config.getId())));
        assertThat(fresh.getDefaultConfig().getFactualSummary().isEnabled()).isFalse();
        Product product = fullTv(8806097120667L);
        assertThat(build(product, fresh.getConfigById("tv"), Edition.FR_FR)).isNotNull();
        for (String id : EXTENDED) {
            assertThat(build(appliance(3_500_000_000_000L, id, false), fresh.getConfigById(id),
                    Edition.FR_FR)).as(id).isNotNull();
        }
    }

    /**
     * Lots 1 and 2 (GOU-4571, GOU-4572): with the 4 facts most rated products of the vertical have (rank, one weak
     * criterion, warranty, price) and a single fresh offer, and with every fact the vertical can cite, the text keeps
     * within the word bounds and all its facts, on 60 GTINs (so 60 draws of the wordings), and no
     * sentence refers to the product by a pronoun. A repairability index is cited in dishwashers and laptops
     * only ({@link #CITING_INDEX}): the other verticals have no legal index of their own.
     */
    @ParameterizedTest
    @ValueSource(strings = {"refrigerator", "freezer", "wine-cooler", "dishwasher", "oven", "air-conditioner",
            "smartphones", "laptop"})
    void extendedVerticalKeepsItsFactsWithinTheWordBounds(String verticalId) {
        VerticalConfig vertical = verticals.getConfigById(verticalId);
        for (boolean rich : new boolean[] {false, true}) {
            for (long gtin = 3_500_000_000_000L; gtin < 3_500_000_000_060L; gtin++) {
                Product product = appliance(gtin, verticalId, rich);
                ProductFactualSummaryDto summary = build(product, vertical, Edition.FR_FR);

                assertThat(summary).as("%s %s %s rich=%s", verticalId, gtin, Edition.FR_FR, rich).isNotNull();
                assertThat(ProductFactualSummaryService.countWords(text(summary))).as(text(summary))
                        .isBetween(ProductFactualSummaryService.MIN_WORDS, ProductFactualSummaryService.MAX_WORDS);
                assertThat(summary.factsCount()).as(text(summary))
                        .isEqualTo(rich ? RICH_FACTS.get(verticalId) : 4);
                assertThat(text(summary)).doesNotContain("{", "}", "||", "[[", "null", "NaN", "Liebherr", "KGN39");
                if (rich && CITING_INDEX.contains(verticalId)) {
                    assertThat(text(summary)).containsAnyOf("9,4/10", "9.4/10");
                } else if ("smartphones".equals(verticalId)) { // the EU index (out of 5) is a criterion
                    assertThat(text(summary)).doesNotContain("/10");
                } else {
                    assertThat(text(summary)).doesNotContain("indice", "index");
                }
                assertNoProductPronoun(text(summary));
            }
        }
    }

    /** The German wordings, shorter in words, keep the same facts within the same bounds (GOU-4381). */
    @ParameterizedTest
    @ValueSource(strings = {"refrigerator", "freezer", "wine-cooler", "dishwasher", "oven", "air-conditioner",
            "smartphones", "laptop"})
    void germanTextOfAnExtendedVerticalKeepsItsFactsWithinTheWordBounds(String verticalId) {
        VerticalConfig vertical = verticals.getConfigById(verticalId);
        for (boolean rich : new boolean[] {false, true}) {
            for (long gtin = 3_500_000_000_000L; gtin < 3_500_000_000_060L; gtin++) {
                ProductFactualSummaryDto summary = build(offeredInAustria(appliance(gtin, verticalId, rich)),
                        vertical, Edition.DE_AT);

                assertThat(summary).as("%s %s rich=%s", verticalId, gtin, rich).isNotNull();
                assertThat(ProductFactualSummaryService.countWords(text(summary))).as(text(summary))
                        .isBetween(ProductFactualSummaryService.MIN_WORDS, ProductFactualSummaryService.MAX_WORDS);
                assertThat(summary.factsCount()).as(text(summary)).isEqualTo(rich ? RICH_FACTS.get(verticalId) : 4);
                assertThat(text(summary)).doesNotContain("{", "}", "||", "[[", "null", "NaN", "(e)")
                        .doesNotContainPattern("gilt: \\p{Ll}");
            }
        }
    }

    /**
     * Floor of lots 1 and 2 (GOU-4571, GOU-4572): rank, repairability index, warranty and a single fresh offer,
     * without any criterion: 3 facts, 4 where the index is cited. A few wordings may fall under the minimum number of
     * words, and that product gets no text, never a text out of bounds.
     */
    @ParameterizedTest
    @ValueSource(strings = {"refrigerator", "freezer", "wine-cooler", "dishwasher", "oven", "air-conditioner",
            "smartphones", "laptop"})
    void extendedFloorGivesNoTextOrATextWithinTheWordBounds(String verticalId) {
        VerticalConfig vertical = verticals.getConfigById(verticalId);
        int texts = 0;
        for (long gtin = 3_500_000_000_000L; gtin < 3_500_000_000_060L; gtin++) {
            Product product = appliance(gtin, verticalId, false);
            product.getScores().remove(weakCriterion(product, verticalId)); // its score gone: no criterion
            index(product, "REPAIRABILITY_INDEX", 9.4);
            ProductFactualSummaryDto summary = build(product, vertical, Edition.FR_FR);
            if (summary != null) {
                texts++;
                assertThat(ProductFactualSummaryService.countWords(text(summary))).as(text(summary))
                        .isBetween(ProductFactualSummaryService.MIN_WORDS, ProductFactualSummaryService.MAX_WORDS);
                assertThat(summary.factsCount()).as(text(summary))
                        .isEqualTo(CITING_INDEX.contains(verticalId) ? 4 : 3);
                assertNoProductPronoun(text(summary));
            }
        }
        assertThat(texts).isPositive();
    }

    /**
     * Every wording of every sentence, in both languages and in every vertical whose flag is on, TV included
     * (GOU-4670): no pronoun for the product. The 60 draws above do not reach every wording.
     */
    @Test
    void noWordingOfTheEnabledVerticalsUsesAProductPronoun() {
        for (String id : ENABLED_VERTICALS) {
            for (String lang : List.of("fr", "en")) {
                FactualSummaryTemplates templates = verticals.getConfigById(id).getI18n().get(lang).getFactualSummary();
                templates.asMap().forEach((name, template) -> {
                    if (template != null) {
                        for (String wording : wordings(template)) {
                            assertThat(PRODUCT_PRONOUN.matcher(wording).find())
                                    .as("%s %s %s: %s", id, lang, name, wording).isFalse();
                        }
                    }
                });
            }
        }
    }

    /** The pronoun check itself: pronouns for the product match, articles and possessive-free nouns do not. */
    @Test
    void productPronounPatternMatchesPronounsButNotArticles() {
        assertThat(List.of("Il consomme moins que la moyenne", "il consomme environ 90 kWh", "Conseil : éteignez-le",
                "gardez-le longtemps et faites-le réparer", "plutôt que de le laisser en veille",
                "l'indice officiel lui attribue 7/10", "Son ImpactScore le place au 3e rang", "ce prix le situe", "ne la remplacez pas",
                "vous l'utilisez", "On the plus side, it stands out", "switch it fully off", "Elle reste en retrait"))
                .allSatisfy(sentence -> assertThat(PRODUCT_PRONOUN.matcher(sentence).find()).as(sentence).isTrue());
        assertThat(List.of("Ce téléviseur consomme moins que la moyenne : 12 contre 15",
                "la note de 7,9/10", "L'indice de réparabilité affiché pour ce modèle atteint 6/10",
                "La garantie de ce modèle atteint 2 ans", "Le logiciel de ce téléviseur reste mis à jour",
                "baissez la luminosité et activez le mode éco", "réglez le rétroéclairage selon la lumière de la pièce",
                "la classe énergétique G", "la place au salon", "le fait que", "pour la garde", "Les pièces détachées restent disponibles", "le meilleur prix relevé",
                "This TV's official durability index is 6/10", "Its strong points", "Usage tip: lower the brightness"))
                .allSatisfy(sentence -> assertThat(PRODUCT_PRONOUN.matcher(sentence).find()).as(sentence).isFalse());
    }

    /** The alternatives of each {@code ||...||} group of a template, and its text outside the groups. */
    private static List<String> wordings(String template) {
        List<String> wordings = new ArrayList<>();
        String[] parts = template.split("\\|\\|", -1);
        for (int i = 0; i < parts.length; i++) {
            wordings.addAll(i % 2 == 1 ? List.of(parts[i].split("\\|")) : List.of(parts[i]));
        }
        return wordings;
    }

    /** TV has both index templates: with both indexes, it still cites the durability one (GOU-4572 guard). */
    @Test
    void tvWithBothIndexesCitesTheDurabilityIndex() {
        Product product = fullTv(8806097120667L);
        index(product, "DURABILITY_INDEX", 6.8);
        index(product, "REPAIRABILITY_INDEX", 7.9);

        ProductFactualSummaryDto summary = build(product, tv, Edition.FR_FR);

        assertThat(summary).isNotNull();
        assertThat(text(summary)).contains("6,8/10").doesNotContain("7,9/10");
    }

    /**
     * Without durability template (dishwasher: its legal index is the repairability one), a merchant
     * {@code DURABILITY_INDEX} no longer hides the repairability index (GOU-4572).
     */
    @Test
    void verticalWithoutDurabilityTemplateCitesTheRepairabilityIndex() {
        VerticalConfig dishwasher = verticals.getConfigById("dishwasher");
        Product product = appliance(3_500_000_000_000L, "dishwasher", false);
        index(product, "DURABILITY_INDEX", 6.8);
        index(product, "REPAIRABILITY_INDEX", 9.4);

        ProductFactualSummaryDto summary = build(product, dishwasher, Edition.FR_FR);

        assertThat(dishwasher.getI18n().get("fr").getFactualSummary().getDurability()).isNull();
        assertThat(summary).isNotNull();
        assertThat(summary.factsCount()).isEqualTo(5);
        assertThat(text(summary)).contains("réparabilité", "9,4/10").doesNotContain("6,8/10");
    }

    private static void assertNoProductPronoun(String text) {
        assertThat(PRODUCT_PRONOUN.matcher(text).find()).as(text).isFalse();
    }

    /** The whole text, its paragraphs joined by a space. */
    private static String text(ProductFactualSummaryDto summary) {
        return String.join(" ", summary.paragraphs());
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
        assertThat(betaService.build(fullTv(8806097120667L), shipped, Edition.FR_FR, false)).isNotNull();
    }

    @Test
    void sameProductGivesSameText() {
        ProductFactualSummaryDto first = build(fullTv(8806097120667L), tv, Edition.FR_FR);
        ProductFactualSummaryDto second = build(fullTv(8806097120667L), tv, Edition.FR_FR);

        assertThat(first).isNotNull();
        assertThat(second).isEqualTo(first);
        assertThat(first.templateVersion()).matches("fs-[0-9a-f]{8}");
    }

    @Test
    void wordingVariesAcrossGtins() {
        Set<String> texts = new LinkedHashSet<>();
        for (long gtin = 8806097120660L; gtin < 8806097120680L; gtin++) {
            texts.add(text(build(fullTv(gtin), tv, Edition.FR_FR)));
        }

        assertThat(texts).hasSizeGreaterThan(10);
    }

    @Test
    void textKeepsWithinTheWordBoundsWithoutPlaceholderOrName() {
        for (long gtin = 8806097120660L; gtin < 8806097120760L; gtin++) {
            ProductFactualSummaryDto summary = build(fullTv(gtin), tv, Edition.FR_FR);

            assertThat(summary).as("%s %s", gtin, Edition.FR_FR).isNotNull();
            assertThat(ProductFactualSummaryService.countWords(text(summary)))
                    .as(text(summary))
                    .isBetween(ProductFactualSummaryService.MIN_WORDS, ProductFactualSummaryService.MAX_WORDS);
            assertThat(summary.factsCount()).isGreaterThanOrEqualTo(ProductFactualSummaryService.MIN_FACTS);
            assertThat(text(summary)).doesNotContain("{", "}", "||", "null", "NaN", "Samsung", "QE55");
            assertNoProductPronoun(text(summary));
        }
    }

    @Test
    void frenchTextStatesTheFactsWithFrenchFormats() {
        String text = text(build(fullTv(8806097120667L), tv, Edition.FR_FR));

        assertThat(text)
                .contains("13,3/20")
                .contains("2\u202F133")
                // 1426 of the 2132 other rated products, 66.9 %: rounded down as the score block
                .contains("66\u00A0%")
                .contains("64\u00A0W")
                .contains("78\u00A0kWh")
                .contains("15\u00A0€")
                .contains("0,6\u00A0W")
                .contains("0,31\u00A0W") // the average below 1 shows two decimals, as the value
                .contains("7\u00A0ans")
                .contains("3\u00A0ans")
                .contains("768\u00A0€")
                .doesNotContain("15,19", "707", "870", "médian", "an(s)", "Year", "Power consumption");
    }

    /** ADR 0025: the German edition has its own templates and formats, never the French ones (GOU-4381). */
    @Test
    void germanTextStatesTheFactsWithGermanFormats() {
        for (long gtin = 8806097120667L; gtin < 8806097120707L; gtin++) {
            ProductFactualSummaryDto summary = build(offeredInAustria(fullTv(gtin)), tv, Edition.DE_AT);
            assertThat(summary).isNotNull();
            assertThat(text(summary))
                    // The cost at the Austrian electricity price, 0.326 EUR per kWh (GOU-4380), never at the French one
                    .contains("768\u00A0€", "3\u00A0Jahre", "78\u00A0kWh", "26\u00A0€")
                    .doesNotContain("15\u00A0€")
                    .doesNotContain("{", "}", "[[", "||", "Jahr(e)", "null", " ans", "téléviseur", "médian");
        }
    }

    /** GOU-5238: the cost and the price of the Belgian edition are the Belgian ones, 0.3575 EUR per kWh. */
    @Test
    void belgianTextStatesTheCostAtTheBelgianElectricityPrice() {
        for (long gtin = 8806097120667L; gtin < 8806097120707L; gtin++) {
            assertThat(text(build(fullTv(gtin), tv, Edition.FR_BE)))
                    .contains("78\u00A0kWh", "28\u00A0€").doesNotContain("15\u00A0€", "0,19");
        }
    }

    @Test
    void sentenceIsDroppedWhenItsFactIsMissing() {
        Product product = fullTv(8806097120667L);
        product.getAttributes().getIndexed().remove(ProductFactualSummaryService.WARRANTY_ATTRIBUTE);

        ProductFactualSummaryDto full = build(fullTv(8806097120667L), tv, Edition.FR_FR);
        ProductFactualSummaryDto withoutWarranty = build(product, tv, Edition.FR_FR);

        assertThat(withoutWarranty).isNotNull();
        assertThat(withoutWarranty.factsCount()).isEqualTo(full.factsCount() - 1);
        assertThat(text(full)).contains("3\u00A0ans");
        assertThat(text(withoutWarranty)).doesNotContain("3\u00A0ans");
    }

    @Test
    void priceSentenceIsDroppedWithoutVerticalMedian() {
        when(repository.verticalMedianBestPrice(anyString(), any())).thenReturn(null);

        String text = text(build(fullTv(8806097120667L), tv, Edition.FR_FR));

        assertThat(text).doesNotContain("768").doesNotContain("marchand");
    }

    @Test
    void noTextBelowThreeFacts() {
        Product product = new Product(8806097120667L);
        product.setVertical("tv");
        index(product, "WARRANTY", 2.0);
        index(product, "MINAVAILABILITYSPAREPARTSYEARS", 7.0);

        assertThat(build(product, tv, Edition.FR_FR)).isNull();
    }

    @Test
    void scoreOfAnotherMethodologyIsNotCited() {
        // The configuration is shared by the tests: restore it. The fixture is rated in V2: roll TVs back to V1.
        tv.getImpactScoreConfig().setMethodologyVersionOverride(1);
        try {
            ProductFactualSummaryDto summary = build(fullTv(8806097120667L), tv, Edition.FR_FR);

            assertThat(summary == null ? "" : text(summary)).doesNotContain("/20");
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

        String text = text(build(product, tv, Edition.FR_FR));

        assertThat(text).doesNotContain("182\u00A0W").doesNotContain("en veille");
        assertThat(text).contains("64\u00A0W");
    }

    /**
     * Below 1, value and average show two decimals: 0.04 W no longer reads "0 W", nor 0.25 kg "0,3 kg". A value that
     * is not 0 but would still read 0 is not cited (GOU-4572).
     */
    @Test
    void criterionBelowOneShowsTwoDecimals() {
        ProductFactualSummaryService.Formats fr = new ProductFactualSummaryService.Formats(Edition.FR_FR);
        VerticalConfig smartphones = verticals.getConfigById("smartphones");
        Product television = fullTv(8806097120667L);
        criterion(television, "POWER_CONSUMPTION_OFF", 0.04, 4.9, 0.31);
        Product smartphone = appliance(3_500_000_000_000L, "smartphones", false);
        criterion(smartphone, "WEIGHT", 0.25, 1.3, 0.21);

        assertThat(service.criteria(television, tv, Edition.FR_FR, fr)).filteredOn(c -> "POWER_CONSUMPTION_OFF".equals(c.key()))
                .extracting(c -> c.value() + " / " + c.average()).containsExactly("0,04\u00A0W / 0,31\u00A0W");
        assertThat(service.criteria(smartphone, smartphones, Edition.FR_FR, fr)).filteredOn(c -> "WEIGHT".equals(c.key()))
                .extracting(c -> c.value() + " / " + c.average()).containsExactly("0,25\u00A0kg / 0,21\u00A0kg");
        assertThat(text(build(appliance(3_500_000_000_000L, "smartphones", true), smartphones,
                Edition.FR_FR))).contains("0,14\u00A0kg", "0,21\u00A0kg");
        criterion(television, "POWER_CONSUMPTION_OFF", 0.004, 4.9, 0.31);
        assertThat(service.criteria(television, tv, Edition.FR_FR, fr)).extracting(ProductFactualSummaryService.Criterion::key)
                .doesNotContain("POWER_CONSUMPTION_OFF");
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
        ProductFactualSummaryService.Formats formats = new ProductFactualSummaryService.Formats(Edition.FR_FR);

        assertThat(formats.withUnit(formats.number(60.0, 1), "cm", 60.0)).isEqualTo("60\u00A0cm");
        assertThat(formats.number(0.6, 1)).isEqualTo("0,6");
        assertThat(formats.withUnit("1", "an(s)", 1.0)).isEqualTo("1\u00A0an");
        assertThat(formats.withUnit("1,5", "an(s)", 1.5)).isEqualTo("1,5\u00A0an");
        assertThat(formats.withUnit("2", "an(s)", 2.0)).isEqualTo("2\u00A0ans");
        assertThat(formats.withUnit("55", "\"", 55.0)).isEqualTo("55\"");
        assertThat(formats.podium(2)).isEqualTo("deuxième");
        assertThat(formats.podium(3)).isEqualTo("troisième");
        assertThat(formats.euros(new java.math.BigDecimal("1299.90"))).isEqualTo("1\u202F300\u00A0€");
    }

    /** The optional plural ending of a unit follows the language: "2 ans", "2 Jahre" (GOU-5217). */
    @ParameterizedTest
    @CsvSource({ "FR_FR, an(s), 0, an", "FR_FR, an(s), 1, an", "FR_FR, an(s), 1.5, an", "FR_FR, an(s), 2, ans",
            "FR_FR, cycle(s), 800, cycles", "FR_FR, kWh/an, 2, kWh/an",
            "DE_AT, Jahr(e), 0, Jahre", "DE_AT, Jahr(e), 1, Jahr", "DE_AT, Jahr(e), 1.5, Jahre",
            "DE_AT, Jahr(e), 2, Jahre", "DE_AT, Zyklus, 2, Zyklus" })
    void unitPluralFollowsTheLanguage(Edition edition, String unit, double value, String expected) {
        assertThat(ProductFactualSummaryService.Formats.resolvePlural(edition, unit, value)).isEqualTo(expected);
    }

    /** Decimal numbers group thousands like integers: "1 058,3 W" (U+202F) in French (GOU-4671). */
    @Test
    void numberGroupsThousands() {
        ProductFactualSummaryService.Formats fr = new ProductFactualSummaryService.Formats(Edition.FR_FR);

        assertThat(fr.number(1058.3, 1)).isEqualTo("1\u202F058,3");
        assertThat(fr.number(1234567, 0)).isEqualTo("1\u202F234\u202F567");
        assertThat(fr.number(999, 1)).isEqualTo("999");
        assertThat(fr.number(0, 2)).isEqualTo("0");
        assertThat(fr.number(-1058.3, 1)).isEqualTo("-1\u202F058,3");
        assertThat(fr.withUnit(fr.number(1058.3, 1), "W", 1058.3)).isEqualTo("1\u202F058,3\u00A0W")
                .doesNotContain("  ");
        assertThat(fr.integer(1058)).isEqualTo("1\u202F058");
    }

    /**
     * GOU-4669: a vertical without usage power cites its energy label, class and declared consumption with the unit
     * of the attribute, as one more fact.
     */
    @Test
    void energyLabelCitesTheClassAndTheConsumption() {
        VerticalConfig refrigerator = verticals.getConfigById("refrigerator");
        Product product = appliance(3_500_000_000_001L, "refrigerator", false);
        energyClass(product, "E");
        index(product, "ENERGY_CONSUMPTION_ANNUAL", 150.0);

        ProductFactualSummaryDto fr = build(product, refrigerator, Edition.FR_FR);

        assertThat(fr.factsCount()).isEqualTo(5);
        assertThat(text(fr)).contains("150\u00A0kWh/an").containsPattern("(classe|classé|affichée :) E");
    }

    /** GOU-4669: without a consumption attribute (air conditioners), the class alone, A+ to A+++ included. */
    @Test
    void energyLabelCitesTheClassAloneWithoutConsumption() {
        Product product = appliance(3_500_000_000_001L, "air-conditioner", false);
        energyClass(product, "A+++");

        ProductFactualSummaryDto summary = build(product, verticals.getConfigById("air-conditioner"),
                Edition.FR_FR);

        assertThat(summary.factsCount()).isEqualTo(5);
        assertThat(text(summary)).contains("A+++").doesNotContain("kWh");
    }

    /** GOU-4669: no sentence without a class, or with a class outside A to G and A+ to A+++. */
    @ParameterizedTest
    @ValueSource(strings = {"", "H", "A++++", "B+", "classe A"})
    void energyLabelIsDroppedWithoutAValidClass(String value) {
        Product product = appliance(3_500_000_000_001L, "refrigerator", false);
        index(product, "ENERGY_CONSUMPTION_ANNUAL", 150.0);
        if (!value.isEmpty()) {
            energyClass(product, value);
        }

        ProductFactualSummaryDto summary = build(product, verticals.getConfigById("refrigerator"),
                Edition.FR_FR);

        assertThat(summary.factsCount()).isEqualTo(4);
        assertThat(text(summary)).doesNotContain("kWh");
    }

    /** GOU-5104: a consumption has its own sentence, so it is never cited as a strong or weak criterion too. */
    @Test
    void energyConsumptionIsNeverCitedAsACriterion() {
        VerticalConfig refrigerator = verticals.getConfigById("refrigerator");
        Product product = appliance(3_500_000_000_001L, "refrigerator", false);
        criterion(product, "ENERGY_CONSUMPTION_ANNUAL", 82.0, 5.0, 201.3);
        energyClass(product, "A");
        ProductFactualSummaryService.Formats formats = new ProductFactualSummaryService.Formats(Edition.FR_FR);

        assertThat(service.criteria(product, refrigerator, Edition.FR_FR, formats))
                .extracting(ProductFactualSummaryService.Criterion::key).containsExactly("NOISE_LEVEL");
        assertThat(service.energyLabelVariables(product, refrigerator, Edition.FR_FR, formats))
                .containsEntry("energyClass", "A").containsEntry("consumption", "82\u00A0kWh/an");
        assertThat(text(build(product, refrigerator, Edition.FR_FR))).containsOnlyOnce("82\u00A0kWh/an");
    }

    /**
     * GOU-4669: never both energy sentences. A TV, whose energy sentence is produced, keeps its text; the label
     * comes only when the energy sentence cannot be built.
     */
    @Test
    void energyLabelIsDroppedWhenTheEnergySentenceIsProduced() {
        FactualSummaryTemplates templates = tv.getI18n().get("fr").getFactualSummary();
        String usagePower = tv.getUsagePowerAttribute();
        Product product = fullTv(8806097120667L);
        energyClass(product, "B");
        String before = text(build(product, tv, Edition.FR_FR));
        try {
            templates.setEnergyLabel("Étiquette témoin {energyClass}.");

            assertThat(text(build(product, tv, Edition.FR_FR))).isEqualTo(before)
                    .doesNotContain("témoin");
            tv.setUsagePowerAttribute(null);
            assertThat(text(build(product, tv, Edition.FR_FR))).contains("Étiquette témoin B.")
                    .doesNotContain("kWh par an");
        } finally {
            templates.setEnergyLabel(null);
            tv.setUsagePowerAttribute(usagePower);
        }
    }

    /**
     * GOU-4669: the floor of the verticals that cite no index (rank, warranty, a single fresh offer: 3 facts) gets a
     * fourth fact with its energy label; each text stays within the word bounds.
     */
    @ParameterizedTest
    @ValueSource(strings = {"refrigerator", "oven", "air-conditioner"})
    void energyLabelLiftsTheFloorToFourFacts(String verticalId) {
        VerticalConfig vertical = verticals.getConfigById(verticalId);
        int texts = 0;
        for (long gtin = 3_500_000_000_000L; gtin < 3_500_000_000_060L; gtin++) {
            Product product = appliance(gtin, verticalId, false);
            product.getScores().remove(weakCriterion(product, verticalId));
            energyClass(product, "A");
            index(product, "ENERGY_CONSUMPTION_ANNUAL", 150.0);
            index(product, "OVEN_ENERGY_CONSUMPTION_CYCLE", 0.79);
            ProductFactualSummaryDto summary = build(product, vertical, Edition.FR_FR);
            if (summary != null) {
                texts++;
                assertThat(ProductFactualSummaryService.countWords(text(summary))).as(text(summary))
                        .isBetween(ProductFactualSummaryService.MIN_WORDS, ProductFactualSummaryService.MAX_WORDS);
                assertThat(summary.factsCount()).as(text(summary)).isEqualTo(4);
                assertNoProductPronoun(text(summary));
            }
        }
        assertThat(texts).as(verticalId).isPositive();
    }

    /** The rank of a tied group ("position"), the number of worse rated products, and what the text says of it. */
    @ParameterizedTest
    @CsvSource({
            "1, 999, 1000, FIRST", "1, 990, 1000, TIED_FIRST", "2, 998, 1000, PODIUM", "3, 997, 1000, PODIUM",
            "3, 990, 1000, PODIUM", "4, 996, 1000, HIGH", "320, 680, 1000, HIGH", "340, 660, 1000, MIDDLE",
            "660, 340, 1000, MIDDLE", "700, 300, 1000, LOW", "940, 60, 1000, LOW", "955, 45, 1000, BOTTOM",
            "1000, 0, 1000, LAST", "990, 0, 1000, LAST", "2, 0, 2, LAST",
            // An air conditioner shares its score with 171 others out of 257: neither high nor low
            "37, 49, 257, SHARED" })
    void rankingSituationFollowsTheRankAndTheTies(long position, int worse, long count, RankingSituation expected) {
        Product product = ranked(fullTv(8806097120667L), position, worse, count);

        ProductFactualSummaryService.Ranking ranking = service.ranking(product, tv,
                new ProductFactualSummaryService.Formats(Edition.FR_FR));

        assertThat(ranking.situation()).isEqualTo(expected);
        assertThat(ranking.variables().getOrDefault("percent", "50")).isNotIn("0\u00A0%", "100\u00A0%");
    }

    /** Reserved places (GOU-5744): the place gives "first" or "third", the score what the others do. */
    @ParameterizedTest
    @CsvSource({
            // position, placed after, position by the score, lower scores, reserved places: situation, percent
            "1, 999, 40, 960, 10, FIRST,", "3, 997, 900, 90, 10, PODIUM,", "7, 993, 100, 900, 10, HIGH, 90",
            // Held back: never "better than 100 %"
            "11, 989, 1, 999, 10, HIGH, 98", "705, 295, 700, 300, 10, LOW, 69" })
    void rankingSituationWithReservedPlaces(long position, int after, long scorePosition, long scoreWorse, long reserved,
            RankingSituation expected, String percent) {
        Product product = ranked(fullTv(8806097120667L), position, after, 1000);
        product.getRanking().setScorePosition(scorePosition);
        product.getRanking().setScoreWorse(scoreWorse);
        product.getRanking().setReservedCount(reserved);

        ProductFactualSummaryService.Ranking ranking = service.ranking(product, tv,
                new ProductFactualSummaryService.Formats(Edition.FR_FR));

        assertThat(ranking.situation()).isEqualTo(expected);
        assertThat(ranking.variables().get("percent")).isEqualTo(percent == null ? null : percent + "\u00A0%");
    }

    /** Seventh with a middling score: neither the top nor the middle of the ranking is true of it. */
    @Test
    void aReservedPlaceWithAMiddlingScoreHasNoRankingSentence() {
        Product product = ranked(fullTv(8806097120667L), 7, 993, 1000);
        product.getRanking().setScorePosition(700L);
        product.getRanking().setScoreWorse(300L);
        product.getRanking().setReservedCount(10L);

        assertThat(service.ranking(product, tv, new ProductFactualSummaryService.Formats(Edition.FR_FR))).isNull();
    }

    /**
     * GOU-5776: the score block next to the text says "lower half" or "upper half". On both sides of the median, the
     * sentence of the middle third gives the share of worse products without any judgement, in both its wordings, and
     * the text stays within the word bounds with the fewest facts. No edition is in English: its wordings are read
     * from the template.
     */
    @ParameterizedTest
    @ValueSource(strings = {"tv", "refrigerator", "freezer", "wine-cooler", "dishwasher", "oven", "air-conditioner",
            "smartphones", "laptop"})
    void middleOfTheRankingIsSaidWithoutJudgement(String verticalId) {
        String[] judgements = {"au milieu du classement", "résultat moyen", "mittelfeld",
                "durchschnittliches ergebnis", "middle of the ranking", "average result"};
        VerticalConfig vertical = verticals.getConfigById(verticalId);
        for (String lang : List.of("fr", "de", "en")) {
            assertThat(middleWordings(vertical, lang)).as("%s %s", verticalId, lang).hasSize(2)
                    .allSatisfy(wording -> assertThat(wording).contains("{score}", "{percent}", "{count}")
                            .doesNotContain(judgements));
        }
        for (Edition edition : List.of(Edition.FR_FR, Edition.DE_AT)) {
            List<String> wordings = middleWordings(vertical, edition == Edition.FR_FR ? "fr" : "de");
            for (int percent : new int[] {33, 60}) {
                Set<String> seen = new LinkedHashSet<>();
                for (long gtin = 3_500_000_000_000L; gtin < 3_500_000_000_060L; gtin++) {
                    Product product = ranked("tv".equals(verticalId) ? fullTv(gtin) : appliance(gtin, verticalId, false),
                            3000 - 30 * percent, 30 * percent, 3000);
                    if (edition == Edition.DE_AT) {
                        offeredInAustria(product);
                    }
                    ProductFactualSummaryService.Ranking ranking = service.ranking(product, vertical,
                            new ProductFactualSummaryService.Formats(edition));
                    assertThat(ranking.situation()).isEqualTo(RankingSituation.MIDDLE);

                    ProductFactualSummaryDto summary = build(product, vertical, edition);

                    assertThat(summary).as("%s %s %s %s", verticalId, gtin, edition, percent).isNotNull();
                    String text = text(summary).toLowerCase(Locale.ROOT);
                    assertThat(text).containsPattern(percent + "\\h%").doesNotContain(judgements);
                    List<String> said = wordings.stream().filter(wording -> {
                        String sentence = wording;
                        for (Map.Entry<String, String> variable : ranking.variables().entrySet()) {
                            sentence = sentence.replace("{" + variable.getKey() + "}", variable.getValue());
                        }
                        return text.contains(sentence);
                    }).toList();
                    assertThat(said).as(text).hasSize(1);
                    seen.addAll(said);
                }
                assertThat(seen).as("%s %s %s", verticalId, edition, percent).hasSize(2);
            }
        }
    }

    /** The two wordings of the middle third, in lower case: a contrast may come before them. */
    private static List<String> middleWordings(VerticalConfig vertical, String lang) {
        return wordings(vertical.getI18n().get(lang).getFactualSummary().getPosition().get(RankingSituation.MIDDLE))
                .stream().map(wording -> wording.strip().toLowerCase(Locale.ROOT))
                .filter(wording -> wording.length() > 1).toList();
    }

    @Test
    void sharedScoreGivesTheNumberOfOthers() {
        String text = text(build(ranked(fullTv(8806097120667L), 37, 49, 257), tv, Edition.FR_FR));

        assertThat(text).contains("171 autres modèles", "257");
    }

    /** Every product has the same score, or the figures contradict each other: no ranking sentence. */
    @ParameterizedTest
    @CsvSource({ "1, 0, 1000", "1, 0, 1", "0, 10, 1000", "900, 200, 1000", "5, -1, 1000" })
    void rankingWithoutMeaningIsLeftOut(long position, int worse, long count) {
        assertThat(service.ranking(ranked(fullTv(8806097120667L), position, worse, count), tv,
                new ProductFactualSummaryService.Formats(Edition.FR_FR))).isNull();
    }

    @Test
    void worstRatedGroupIsARoundNumber() {
        assertThat(ProductFactualSummaryService.bottomGroup(2)).isEqualTo(10);
        assertThat(ProductFactualSummaryService.bottomGroup(48)).isEqualTo(50);
        assertThat(ProductFactualSummaryService.bottomGroup(50)).isEqualTo(50);
        assertThat(ProductFactualSummaryService.bottomGroup(51)).isEqualTo(100);
    }

    /** A badly ranked product gives its weak point before its strong one, and no strong point without a weak one. */
    @Test
    void badlyRankedProductGivesItsWeakPointFirst() {
        VerticalConfig dishwasher = verticals.getConfigById("dishwasher");
        Product product = ranked(appliance(3_500_000_000_000L, "dishwasher", true), 460, 9, 469);

        assertThat(build(product, dishwasher, Edition.FR_FR).paragraphs().get(0))
                .containsSubsequence("moins bien notés", "41\u00A0dB", "6,5\u00A0L/cycle");

        product.getScores().remove("NOISE_LEVEL");
        assertThat(build(product, dishwasher, Edition.FR_FR).paragraphs().get(0))
                .contains("moins bien notés").doesNotContain("6,5\u00A0L/cycle");
    }

    /** Every enabled vertical has every sentence the service can ask for, in both languages. */
    @Test
    void enabledVerticalsHaveEveryTemplate() {
        for (String id : ENABLED_VERTICALS) {
            for (String lang : List.of("fr", "en")) {
                FactualSummaryTemplates templates = verticals.getConfigById(id).getI18n().get(lang).getFactualSummary();
                assertThat(templates.getPosition()).as("%s %s", id, lang).containsOnlyKeys(RankingSituation.values())
                        .allSatisfy((situation, template) -> assertThat(template).isNotBlank());
                assertThat(List.of(templates.getContrast(), templates.getWarranty(), templates.getPrice(),
                        templates.getPriceSingle(), templates.getPriceUsed())).as("%s %s", id, lang)
                        .allSatisfy(template -> assertThat(template).isNotBlank());
                // One advice at least suits every product
                assertThat(templates.getAdvice()).as("%s %s", id, lang).anyMatch(advice -> advice.attribute() == null)
                        .allSatisfy(advice -> assertThat(advice.text()).isNotBlank());
            }
        }
    }

    /** The advice of a pyrolytic oven only goes to these ovens; an unknown cleaning mode does not lose the text. */
    @Test
    void adviceSuitsTheProduct() {
        VerticalConfig oven = verticals.getConfigById("oven");
        Set<String> pyrolytic = new LinkedHashSet<>();
        for (long gtin = 3_500_000_000_000L; gtin < 3_500_000_000_060L; gtin++) {
            Product product = appliance(gtin, "oven", false);
            assertThat(text(build(product, oven, Edition.FR_FR))).doesNotContain("pyrolyse");
            product.getAttributes().getIndexed().put("OVEN_CLEANING_MODE",
                    new IndexedAttribute("OVEN_CLEANING_MODE", "PYROLYSIS"));
            pyrolytic.add(text(build(product, oven, Edition.FR_FR)));
        }
        assertThat(pyrolytic).anyMatch(text -> text.contains("pyrolyse"));
    }

    /** The condition is said when the best offer is not new; the new price comes along when there is one. */
    @ParameterizedTest
    @EnumSource(names = { "OCCASION", "REFURBISHED" })
    void priceOfAUsedOfferSaysItsCondition(ProductCondition condition) {
        Product product = appliance(3_500_000_000_000L, "refrigerator", false);
        offers(product, offer("a", 400.4, condition));
        VerticalConfig refrigerator = verticals.getConfigById("refrigerator");

        assertThat(lastParagraph(build(product, refrigerator, Edition.FR_FR)))
                .containsIgnoringCase("d'occasion").contains("400\u00A0€").doesNotContain("neuf");
        offers(product, offer("a", 400.4, condition), offer("b", 599.5, ProductCondition.NEW));
        assertThat(lastParagraph(build(product, refrigerator, Edition.FR_FR)))
                .contains("400\u00A0€", "neuf", "600\u00A0€");
    }

    /** Merchants are counted once, on new offers only. */
    @Test
    void merchantsOfTheNewOffersAreCountedOnce() {
        Product product = appliance(3_500_000_000_000L, "refrigerator", false);
        VerticalConfig refrigerator = verticals.getConfigById("refrigerator");

        offers(product, offer("a", 500.0, ProductCondition.NEW), offer("a", 510.0, ProductCondition.NEW),
                offer("b", 600.0, ProductCondition.OCCASION));
        assertThat(lastParagraph(build(product, refrigerator, Edition.FR_FR)))
                .containsIgnoringCase("un seul marchand").contains("500\u00A0€");

        offers(product, offer("a", 500.0, ProductCondition.NEW), offer("b", 510.0, null));
        assertThat(lastParagraph(build(product, refrigerator, Edition.FR_FR)))
                .contains("2 marchands", "à partir de 500\u00A0€");
    }

    /** Under a tenth of the vertical median (870 €), an offer is another product. */
    /** GOU-5504: the price sentence gives the best price of the joined page. */
    @Test
    void priceOfATwinIsSaidInTheJoinedViewOnly() {
        Product product = appliance(3_500_000_000_000L, "refrigerator", false);
        Product twin = appliance(3_500_000_000_001L, "refrigerator", false);
        twin.getPrice().getOffers().forEach(offer -> offer.setPrice(701.0));
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical(product.getVertical());
        group.setTwins(TwinOffers.of(product, List.of(product, twin), System.currentTimeMillis(),
                new OfferFreshnessProperties().getMaxAge()));
        product.setModelGroup(group);
        VerticalConfig refrigerator = verticals.getConfigById("refrigerator");

        assertThat(text(build(product, refrigerator, Edition.FR_FR))).contains("768\u00A0€");
        assertThat(text(service.build(product, refrigerator, Edition.FR_FR, true))).contains("701\u00A0€")
                .doesNotContain("768");
    }

    @Test
    void priceUnderATenthOfTheMedianIsLeftOut() {
        Product product = fullTv(8806097120667L);

        offers(product, offer("a", 86.9, ProductCondition.NEW));
        assertThat(text(build(product, tv, Edition.FR_FR))).doesNotContain("marchand");
        offers(product, offer("a", 87.0, ProductCondition.NEW));
        assertThat(lastParagraph(build(product, tv, Edition.FR_FR))).contains("87\u00A0€");
    }

    /** What follows the size of the product (watts of a screen, weight) is not compared with all sizes. */
    @Test
    void sizeDependentCriteriaAreNotCited() {
        ProductFactualSummaryService.Formats formats = new ProductFactualSummaryService.Formats(Edition.FR_FR);

        assertThat(service.criteria(fullTv(8806097120667L), tv, Edition.FR_FR, formats))
                .extracting(ProductFactualSummaryService.Criterion::key).doesNotContain("POWER_CONSUMPTION_SDR");
        assertThat(service.criteria(appliance(3_500_000_000_000L, "dishwasher", true),
                verticals.getConfigById("dishwasher"), Edition.FR_FR, formats))
                .extracting(ProductFactualSummaryService.Criterion::key).contains("WATER_CONSUMPTION")
                .doesNotContain("WEIGHT");
    }

    /** Ranking and strong points; consumption and lifespan; price and advice. */
    @Test
    void paragraphsFollowTheirSubject() {
        List<String> paragraphs = build(fullTv(8806097120667L), tv, Edition.FR_FR).paragraphs();

        assertThat(paragraphs).hasSize(3);
        assertThat(paragraphs.get(0)).contains("/20").doesNotContain("kWh", "€");
        assertThat(paragraphs.get(1)).contains("kWh", "3\u00A0ans").doesNotContain("/20", "768");
        assertThat(paragraphs.get(2)).contains("768\u00A0€", "Conseil d'usage");
    }

    /** The 2-year warranty most products have says nothing about this one: only used when no text is possible without. */
    @Test
    void usualWarrantyIsOnlyALastResort() {
        Product television = fullTv(8806097120667L);
        index(television, "WARRANTY", 2.0);
        assertThat(text(build(television, tv, Edition.FR_FR))).doesNotContain("garanti", "2\u00A0ans");

        VerticalConfig refrigerator = verticals.getConfigById("refrigerator");
        Product poor = appliance(3_500_000_000_000L, "refrigerator", false);
        index(poor, "WARRANTY", 2.0);
        poor.setRanking(null); // noise and price are left
        ProductFactualSummaryDto summary = build(poor, refrigerator, Edition.FR_FR);

        assertThat(summary).isNotNull();
        assertThat(summary.factsCount()).isEqualTo(3);
        assertThat(text(summary)).contains("2\u00A0ans", "41\u00A0dB", "768\u00A0€");
    }

    /** The furthest fact from the average, in standard deviations, opens the text; same data, same opening. */
    @Test
    void textOpensWithTheMostStrikingFact() {
        Product product = ranked(appliance(3_500_000_000_000L, "dishwasher", true), 200, 269, 469);
        statistics(product, Product.ECOSCORE_NAME, 11.8, 11.0, 2.0);
        statistics(product, "WATER_CONSUMPTION", 6.5, 9.6, 1.0);
        statistics(product, "NOISE_LEVEL", 41.0, 37.5, 3.0);
        VerticalConfig dishwasher = verticals.getConfigById("dishwasher");

        assertThat(opening(build(product, dishwasher, Edition.FR_FR))).contains("eau", "6,5");
        assertThat(build(product, dishwasher, Edition.FR_FR))
                .isEqualTo(build(product, dishwasher, Edition.FR_FR));

        statistics(product, "NOISE_LEVEL", 41.0, 37.5, 0.5);
        assertThat(opening(build(product, dishwasher, Edition.FR_FR))).contains("41\u00A0dB");

        statistics(product, Product.ECOSCORE_NAME, 11.8, 11.0, 0.1);
        assertThat(opening(build(product, dishwasher, Edition.FR_FR))).contains("ImpactScore");
    }

    /** The ranking opens at both ends of the ranking, whatever the other facts. */
    @ParameterizedTest
    @CsvSource({"1, 468", "1, 460", "3, 466", "460, 9", "469, 0"})
    void endsOfTheRankingOpenTheText(long position, int worse) {
        Product product = ranked(appliance(3_500_000_000_000L, "dishwasher", true), position, worse, 469);
        statistics(product, Product.ECOSCORE_NAME, 11.8, 11.0, 2.0);
        statistics(product, "WATER_CONSUMPTION", 6.5, 9.6, 0.1);
        statistics(product, "NOISE_LEVEL", 41.0, 37.5, 0.1);

        assertThat(opening(build(product, verticals.getConfigById("dishwasher"), Edition.FR_FR)))
                .contains("ImpactScore");
    }

    /** No strong point before a bad rank, no weak point before a good one. */
    @Test
    void openingAgreesWithTheRanking() {
        VerticalConfig dishwasher = verticals.getConfigById("dishwasher");
        Product good = appliance(3_500_000_000_000L, "dishwasher", true);
        Product bad = ranked(appliance(3_500_000_000_000L, "dishwasher", true), 400, 69, 469);
        for (Product product : List.of(good, bad)) {
            statistics(product, Product.ECOSCORE_NAME, 11.8, 11.0, 2.0);
            statistics(product, "WATER_CONSUMPTION", 6.5, 9.6, 1.0);
            statistics(product, "NOISE_LEVEL", 41.0, 37.5, 0.5);
        }

        assertThat(opening(build(good, dishwasher, Edition.FR_FR))).contains("6,5");
        statistics(bad, "WATER_CONSUMPTION", 6.5, 9.6, 0.1);
        assertThat(opening(build(bad, dishwasher, Edition.FR_FR))).contains("41\u00A0dB");
    }

    /** A weak point after a good rank is introduced as such, not after a figure given without judgement. */
    @Test
    void oppositeFactsAreContrasted() {
        String[] contrasts = {"En revanche, ", "À l'inverse, "};
        VerticalConfig refrigerator = verticals.getConfigById("refrigerator");

        assertThat(text(build(appliance(3_500_000_000_000L, "refrigerator", false), refrigerator,
                Edition.FR_FR))).containsAnyOf(contrasts);
        assertThat(text(build(ranked(appliance(3_500_000_000_000L, "refrigerator", false), 400, 69, 469),
                refrigerator, Edition.FR_FR))).doesNotContain(contrasts);
        Product unranked = appliance(3_500_000_000_000L, "refrigerator", false);
        unranked.setRanking(null);
        criterion(unranked, "WARRANTY", 5.0, 4.9, 2.0);
        statistics(unranked, "WARRANTY", 5.0, 2.0, 0.5);
        String text = text(build(unranked, refrigerator, Edition.FR_FR));
        assertThat(text).doesNotContain(contrasts);
        assertThat(text.indexOf("5\u00A0ans")).isPositive().isLessThan(text.indexOf("41\u00A0dB"));
    }

    /** 0 W on standby is said in words, never compared as "0 W contre 1,92 W" (GOU-5108). */
    @Test
    void zeroOnStandbyIsSaidInWords() {
        for (long gtin = 8806097120660L; gtin < 8806097120680L; gtin++) {
            Product product = fullTv(gtin);
            criterion(product, "POWER_CONSUMPTION_STANDBY_NETWORKD", 0.0, 5.0, 1.92);

            assertThat(text(build(product, tv, Edition.FR_FR))).contains("ne consomme rien")
                    .doesNotContain("0\u00A0W contre").doesNotContainPattern("(?<![\\d,])0\u00A0W");
        }
    }

    /** 0.3 W switched off and 0.3 W on standby: the figure is given once. */
    @Test
    void sameFigureIsNotCitedTwice() {
        ProductFactualSummaryService.Criterion off = new ProductFactualSummaryService.Criterion("OFF", "0,3 W",
                "0,44 W", false, 2.0, 0.1);
        ProductFactualSummaryService.Criterion standby = new ProductFactualSummaryService.Criterion("STANDBY", "0,3 W",
                "0,57 W", false, 1.5, 0.1);
        ProductFactualSummaryService.Criterion noise = new ProductFactualSummaryService.Criterion("NOISE", "41 dB",
                "44 dB", false, 1.0, 0.1);

        assertThat(ProductFactualSummaryService.pick(List.of(standby, noise, off), true, 2, Set.of()))
                .containsExactly(off, noise);
        assertThat(ProductFactualSummaryService.pick(List.of(standby, noise, off), true, 2, Set.of("0,3 W")))
                .containsExactly(noise);
    }

    /**
     * Every criterion the service can cite in an enabled vertical has its sentences in both languages, and no sentence
     * is written for another one. Without them the criterion would silently leave the text (GOU-5108).
     */
    @Test
    void everyCitableCriterionHasItsSentences() {
        for (String id : ENABLED_VERTICALS) {
            VerticalConfig vertical = verticals.getConfigById(id);
            Set<String> citable = new LinkedHashSet<>();
            for (double value : new double[] {10, 30}) { // better than the average of 20 in either direction
                Product product = new Product(3_500_000_000_000L);
                vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet()
                        .forEach(key -> criterion(product, key, value, 4.9, 20.0));
                service.criteria(product, vertical, Edition.FR_FR,
                        new ProductFactualSummaryService.Formats(Edition.FR_FR))
                        .forEach(criterion -> citable.add(criterion.key()));
            }
            for (String lang : List.of("fr", "en")) {
                FactualSummaryTemplates templates = vertical.getI18n().get(lang).getFactualSummary();
                assertThat(templates.getCriteria().keySet()).as("%s %s", id, lang)
                        .containsExactlyInAnyOrderElementsOf(citable);
                templates.getCriteria().forEach((key, sentences) -> {
                    assertThat(List.of(sentences.strong(), sentences.weak())).as("%s %s %s", id, lang, key)
                            .allSatisfy(sentence -> assertThat(sentence).contains("{value}", "{average}"));
                    if (key.contains("STANDBY")) {
                        assertThat(sentences.zero()).as("%s %s %s", id, lang, key).isNotBlank();
                    }
                });
            }
        }
    }

    /** Everyday words (GOU-5108): no wording quotes a criterion, and each one names the product (GOU-4670). */
    @Test
    void everyWordingNamesTheProductInEverydayWords() {
        for (String id : ENABLED_VERTICALS) {
            for (String lang : List.of("fr", "en")) {
                verticals.getConfigById(id).getI18n().get(lang).getFactualSummary().asMap().forEach((name, template) -> {
                    if (template == null || "contrast".equals(name)) {
                        return;
                    }
                    for (String wording : wordings(template)) {
                        assertThat(wording).as("%s %s %s", id, lang, name)
                                .doesNotContainIgnoringCase("critère", "criterion", "\"", "«", "“");
                        if (!name.startsWith("advice") && wording.contains(" ")) {
                            assertThat(wording).as("%s %s %s", id, lang, name)
                                    .containsPattern("(?i)(?<!\\p{L})(ce|cet|cette|this)(?!\\p{L})");
                        }
                    }
                });
            }
        }
    }

    /** First sentence of the text. */
    private static String opening(ProductFactualSummaryDto summary) {
        return summary.paragraphs().get(0).split("(?<=\\.) (?=\\p{Lu})")[0];
    }

    /** Give a score its value, average and standard deviation in the vertical. */
    private static void statistics(Product product, String key, double value, double average, double deviation) {
        Cardinality absolute = new Cardinality();
        absolute.setValue(value);
        absolute.setAvg(average);
        absolute.setCount(2);
        absolute.setSum(2 * average);
        absolute.setSumOfSquares(2 * (average * average + deviation * deviation));
        product.getScores().get(key).setAbsolute(absolute);
    }

    private static String lastParagraph(ProductFactualSummaryDto summary) {
        return summary.paragraphs().get(summary.paragraphs().size() - 1);
    }

    private static Product ranked(Product product, long position, int worse, long count) {
        product.ecoscore().setRanking(worse);
        product.getRanking().setGlobalPosition(position);
        product.getRanking().setGlobalCount(count);
        return product;
    }

    /**
     * A rated TV with every fact: rank 707 of 2133, two strong and one weak criterion, energy, spare parts,
     * warranty and a fresh best price of 768 EUR seen an hour ago (median 870 EUR). Rated in V2, the TV methodology
     * since wave 3 (GOU-3799).
     */
    /** Moves the offers and the history of a product to the Austrian market. */
    private static Product offeredInAustria(Product product) {
        AggregatedPrices french = product.getPrice();
        french.getOffers().forEach(offer -> offer.setMarket(Market.AT));
        AggregatedPrices prices = new AggregatedPrices();
        french.getOffers().forEach(prices::addOffer);
        prices.forMarketToUpdate(Market.AT).setNewPricehistory(french.getNewPricehistory());
        product.setPrice(prices);
        return product;
    }

    /** GOU-4375: each edition gives the price of its own market (D16), never the French one instead. */
    @Test
    void theTextGivesThePriceOfTheMarketOfTheEditionOnly() {
        assertThat(text(build(fullTv(8806097120667L), tv, Edition.DE_AT))).doesNotContain("768");
        assertThat(text(build(offeredInAustria(fullTv(8806097120667L)), tv, Edition.FR_FR)))
                .doesNotContain("768");
    }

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
        criterion(product, "WARRANTY", 3.0, 2.5, 2.0);
        criterion(product, "MINAVAILABILITYSPAREPARTSYEARS", 7.0, 4.9, 6.0);
        index(product, "POWER_CONSUMPTION_STANDBY", 0.5);
        index(product, "USAGE_COST_YEAR", 15.19);
        freshOffer(product);
        return product;
    }

    /**
     * A product of an extended vertical, rated in V2, rank 120 of 469, with one criterion worse than the average,
     * a 3-year warranty and a single fresh offer of 768 EUR (4 facts). Rich: also criteria better than the average,
     * each vertical citing those of its matrix (none left in laptops), a repairability index and software update and
     * spare part durations, each cited only by the verticals that have the template ({@link #RICH_FACTS}).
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
        weakCriterion(product, vertical);
        criterion(product, "WARRANTY", 3.0, 2.5, 2.0);
        if (rich) {
            criterion(product, "ENERGY_CONSUMPTION_ANNUAL", 82.0, 5.0, 201.3);
            criterion(product, "WATER_CONSUMPTION", 6.5, 5.0, 9.6);
            criterion(product, "POWER_CONSUMPTION_STANDBY", 0.3, 3.5, 0.6);
            criterion(product, "POWER_CONSUMPTION_OFF", 0.3, 3.5, 0.6);
            if ("smartphones".equals(vertical)) {
                criterion(product, "WEIGHT", 0.14, 4.3, 0.21); // kg: below 1, two decimals ("0,14 kg")
            } else if (!"laptop".equals(vertical)) {
                criterion(product, "WEIGHT", 26.0, 4.3, 52.9);
            }
            index(product, "REPAIRABILITY_INDEX", 9.4);
            index(product, "MINAVAILABILITYSOFTWAREUPDATESYEARS", 7.0);
            index(product, "MINAVAILABILITYSPAREPARTSYEARS", 10.0);
        }
        freshOffer(product);
        return product;
    }

    /** Add a criterion of the vertical matrix worse than its average (the weak point) and return its key. */
    private static String weakCriterion(Product product, String vertical) {
        return switch (vertical) {
            case "oven" -> criterion(product, "OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT", 1.1, 1.3, 0.8);
            case "air-conditioner" -> criterion(product, "POWER_CONSUMPTION_OFF", 0.6, 1.3, 0.3);
            case "smartphones" -> criterion(product, "EU_REPAIRABILITY_INDEX", 2.1, 1.3, 3.0);
            case "laptop" -> criterion(product, "WEIGHT", 2.4, 1.3, 1.8);
            default -> criterion(product, "NOISE_LEVEL", 41.0, 1.3, 37.5);
        };
    }

    /** A fresh best offer of 768 EUR, seen an hour ago. */
    private static void freshOffer(Product product) {
        offers(product, offer("fnac.com", 768.0, ProductCondition.NEW));
    }

    private static AggregatedPrice offer(String merchant, double price, ProductCondition condition) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setPrice(price);
        offer.setCurrency(Currency.EUR);
        offer.setDatasourceName(merchant);
        offer.setProductState(condition);
        offer.setTimeStamp(PRICE_TIME);
        return offer;
    }

    /** Replace the offers of a product, the first one being the best. */
    private static void offers(Product product, AggregatedPrice... offers) {
        AggregatedPrices prices = new AggregatedPrices();
        prices.setOffers(new LinkedHashSet<>(List.of(offers)));
        prices.setMinPrice(offers[0]);
        product.setPrice(prices);
        product.setOffersCount(offers.length);
    }

    private static String criterion(Product product, String key, double value, double relative, double average) {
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
        return key;
    }

    private static void energyClass(Product product, String value) {
        product.getAttributes().getIndexed().put("CLASSE_ENERGY", new IndexedAttribute("CLASSE_ENERGY", value));
    }

    private static void index(Product product, String key, double value) {
        IndexedAttribute attribute = new IndexedAttribute(key, String.valueOf(value));
        attribute.setNumericValue(value);
        product.getAttributes().getIndexed().put(key, attribute);
    }
}
