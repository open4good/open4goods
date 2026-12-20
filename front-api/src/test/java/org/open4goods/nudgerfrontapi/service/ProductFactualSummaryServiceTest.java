package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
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
import org.open4goods.model.vertical.FactualSummaryTemplates;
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
 * Unit tests for {@link ProductFactualSummaryService} on the shipped TV, lot 1 and lot 2 templates: determinism,
 * length, fact threshold, dropped sentences and French formats.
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
    private static final Map<String, Integer> RICH_FACTS = Map.of("refrigerator", 5, "freezer", 5, "wine-cooler", 5,
            "dishwasher", 6, "oven", 5, "air-conditioner", 5, "smartphones", 6, "laptop", 7);

    /**
     * Verbs a template could put after an object pronoun (le, la, l', les): "le situe", "l'attribue". Those that are
     * also feminine nouns ("la classe", "la place", "la garde") only count after "le", see {@link #PRODUCT_PRONOUN}.
     */
    private static final String OBJECT_VERBS = "attribue|couvre|démarque|devance|distingue|éteindre|éteint|faire"
            + "|garder|laisse|laisser|met|mettre|protège|rend|remplace|remplacer|répare|réparer|situe|utilise|utiliser";

    /**
     * A pronoun standing for the product: subject (il, elle, it), object after an imperative (-le, -la, -lui), object
     * before a verb (le, la, l', les after "ne", "vous", "nous" or "on", or before one of {@link #OBJECT_VERBS}) and
     * lui. Each sentence picks its wording on its own, so after the first one it could follow a sentence about the
     * warranty or the price and read as standing for it. Articles ("le critère", "la note", "l'indice") do not match:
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
        when(repository.verticalMedianBestPrice(anyString())).thenReturn(870.0);
        service = new ProductFactualSummaryService(new OfferFreshnessService(new OfferFreshnessProperties()),
                repository, new FactualSummaryProperties());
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
        assertThat(service.build(product, fresh.getConfigById("tv"), DomainLanguage.fr)).isNotNull();
        for (String id : EXTENDED) {
            assertThat(service.build(appliance(3_500_000_000_000L, id, false), fresh.getConfigById(id),
                    DomainLanguage.fr)).as(id).isNotNull();
        }
    }

    /**
     * Lots 1 and 2 (GOU-4571, GOU-4572): with the 4 facts most rated products of the vertical have (rank, one weak
     * criterion, warranty, price) and a single fresh offer, and with every fact the vertical can cite, the text keeps
     * 80 to 150 words in both languages and all its facts, on 60 GTINs (so 60 draws of the wordings), and no sentence
     * but the first refers to the product by a pronoun. A repairability index is cited in dishwashers and laptops
     * only ({@link #CITING_INDEX}): the other verticals have no legal index of their own.
     */
    @ParameterizedTest
    @ValueSource(strings = {"refrigerator", "freezer", "wine-cooler", "dishwasher", "oven", "air-conditioner",
            "smartphones", "laptop"})
    void extendedVerticalGivesEightyToOneHundredFiftyWords(String verticalId) {
        VerticalConfig vertical = verticals.getConfigById(verticalId);
        for (boolean rich : new boolean[] {false, true}) {
            for (long gtin = 3_500_000_000_000L; gtin < 3_500_000_000_060L; gtin++) {
                for (DomainLanguage language : DomainLanguage.values()) {
                    Product product = appliance(gtin, verticalId, rich);
                    ProductFactualSummaryDto summary = service.build(product, vertical, language);

                    assertThat(summary).as("%s %s %s rich=%s", verticalId, gtin, language, rich).isNotNull();
                    assertThat(ProductFactualSummaryService.countWords(summary.text())).as(summary.text())
                            .isBetween(ProductFactualSummaryService.MIN_WORDS, ProductFactualSummaryService.MAX_WORDS);
                    assertThat(summary.factsCount()).as(summary.text())
                            .isEqualTo(rich ? RICH_FACTS.get(verticalId) : 4);
                    assertThat(summary.text()).doesNotContain("{", "}", "||", "[[", "null", "NaN", "Liebherr", "KGN39");
                    if (rich && CITING_INDEX.contains(verticalId)) {
                        assertThat(summary.text()).containsAnyOf("9,4/10", "9.4/10");
                    } else if ("smartphones".equals(verticalId)) { // the EU index (out of 5) is a criterion
                        assertThat(summary.text()).doesNotContain("/10");
                    } else {
                        assertThat(summary.text()).doesNotContain("indice", "index");
                    }
                    assertNoProductPronounAfterFirstSentence(summary.text());
                }
            }
        }
    }

    /**
     * Floor of lots 1 and 2 (GOU-4571, GOU-4572): rank, repairability index, warranty and a single fresh offer,
     * without any criterion. The verticals that cite no index get 3 facts and no text. Dishwashers and laptops get
     * 4 facts: a few wordings may fall under 80 words, and that product gets no text, never a text out of bounds.
     */
    @ParameterizedTest
    @ValueSource(strings = {"refrigerator", "freezer", "wine-cooler", "dishwasher", "oven", "air-conditioner",
            "smartphones", "laptop"})
    void extendedFloorGivesNoTextOrEightyToOneHundredFiftyWords(String verticalId) {
        VerticalConfig vertical = verticals.getConfigById(verticalId);
        int texts = 0;
        for (long gtin = 3_500_000_000_000L; gtin < 3_500_000_000_060L; gtin++) {
            for (DomainLanguage language : DomainLanguage.values()) {
                Product product = appliance(gtin, verticalId, false);
                product.getScores().remove(weakCriterion(product, verticalId)); // its score gone: no criterion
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
        if (CITING_INDEX.contains(verticalId)) {
            assertThat(texts).isPositive();
        } else {
            assertThat(texts).isZero();
        }
    }

    /**
     * Every wording of every sentence but the first (position), in both languages and in every vertical whose flag
     * is on, TV included (GOU-4670): no pronoun for the product. The 60 draws above do not reach every wording.
     */
    @Test
    void noWordingOfTheEnabledVerticalsUsesAProductPronoun() {
        for (String id : ENABLED_VERTICALS) {
            for (String lang : List.of("fr", "en")) {
                FactualSummaryTemplates templates = verticals.getConfigById(id).getI18n().get(lang).getFactualSummary();
                templates.asMap().forEach((name, template) -> {
                    if (template != null && !"position".equals(name)) {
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
        assertThat(List.of("Il se distingue sur le critère", "il consomme environ 90 kWh", "Conseil : éteignez-le",
                "gardez-le longtemps et faites-le réparer", "plutôt que de le laisser en veille",
                "l'indice officiel lui attribue 7/10", "Son ImpactScore le place au 3e rang", "ce prix le situe", "ne la remplacez pas",
                "vous l'utilisez", "On the plus side, it stands out", "switch it fully off", "Elle reste en retrait"))
                .allSatisfy(sentence -> assertThat(PRODUCT_PRONOUN.matcher(sentence).find()).as(sentence).isTrue());
        assertThat(List.of("Ce téléviseur se distingue sur le critère « Consommation », à 12 contre 15 en moyenne",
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

        ProductFactualSummaryDto summary = service.build(product, tv, DomainLanguage.fr);

        assertThat(summary).isNotNull();
        assertThat(summary.text()).contains("6,8/10").doesNotContain("7,9/10");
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

        ProductFactualSummaryDto summary = service.build(product, dishwasher, DomainLanguage.fr);

        assertThat(dishwasher.getI18n().get("fr").getFactualSummary().getDurability()).isNull();
        assertThat(summary).isNotNull();
        assertThat(summary.factsCount()).isEqualTo(5);
        assertThat(summary.text()).contains("réparabilité", "9,4/10").doesNotContain("6,8/10");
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
                assertNoProductPronounAfterFirstSentence(summary.text());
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
                .contains("0,31\u00A0W") // the average below 1 shows two decimals, as the value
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

    /**
     * Below 1, value and average show two decimals: 0.04 W no longer reads "0 W", nor 0.25 kg "0,3 kg". A value that
     * is not 0 but would still read 0 is not cited (GOU-4572).
     */
    @Test
    void criterionBelowOneShowsTwoDecimals() {
        ProductFactualSummaryService.Formats fr = new ProductFactualSummaryService.Formats("fr");
        VerticalConfig smartphones = verticals.getConfigById("smartphones");
        Product television = fullTv(8806097120667L);
        criterion(television, "POWER_CONSUMPTION_OFF", 0.04, 4.9, 0.31);
        Product smartphone = appliance(3_500_000_000_000L, "smartphones", false);
        criterion(smartphone, "WEIGHT", 0.25, 1.3, 0.21);

        assertThat(service.criteria(television, tv, "fr", fr)).filteredOn(c -> "POWER_CONSUMPTION_OFF".equals(c.key()))
                .extracting(c -> c.value() + " / " + c.average()).containsExactly("0,04\u00A0W / 0,31\u00A0W");
        assertThat(service.criteria(smartphone, smartphones, "fr", fr)).filteredOn(c -> "WEIGHT".equals(c.key()))
                .extracting(c -> c.value() + " / " + c.average()).containsExactly("0,25\u00A0kg / 0,21\u00A0kg");
        assertThat(service.build(appliance(3_500_000_000_000L, "smartphones", true), smartphones, DomainLanguage.fr)
                .text()).contains("0,14\u00A0kg", "0,21\u00A0kg");
        criterion(television, "POWER_CONSUMPTION_OFF", 0.004, 4.9, 0.31);
        assertThat(service.criteria(television, tv, "fr", fr)).extracting(ProductFactualSummaryService.Criterion::key)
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

    /** Decimal numbers group thousands like integers: "1 058,3 W" (U+202F) in French, "1,058.3" in English (GOU-4671). */
    @Test
    void numberGroupsThousands() {
        ProductFactualSummaryService.Formats fr = new ProductFactualSummaryService.Formats("fr");
        ProductFactualSummaryService.Formats en = new ProductFactualSummaryService.Formats("en");

        assertThat(fr.number(1058.3, 1)).isEqualTo("1\u202F058,3");
        assertThat(en.number(1058.3, 1)).isEqualTo("1,058.3");
        assertThat(fr.number(1234567, 0)).isEqualTo("1\u202F234\u202F567");
        assertThat(en.number(1234567, 0)).isEqualTo("1,234,567");
        assertThat(fr.number(999, 1)).isEqualTo("999");
        assertThat(en.number(999.5, 1)).isEqualTo("999.5");
        assertThat(fr.number(0, 2)).isEqualTo("0");
        assertThat(en.number(0, 0)).isEqualTo("0");
        assertThat(fr.number(-1058.3, 1)).isEqualTo("-1\u202F058,3");
        assertThat(en.number(-1058.3, 1)).isEqualTo("-1,058.3");
        assertThat(fr.withUnit(fr.number(1058.3, 1), "W", 1058.3)).isEqualTo("1\u202F058,3\u00A0W")
                .doesNotContain("  ");
        assertThat(fr.ordinal(1058)).isEqualTo(fr.integer(1058) + "e").isEqualTo("1\u202F058e");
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

        ProductFactualSummaryDto fr = service.build(product, refrigerator, DomainLanguage.fr);
        ProductFactualSummaryDto en = service.build(product, refrigerator, DomainLanguage.en);

        assertThat(fr.factsCount()).isEqualTo(5);
        assertThat(fr.text()).contains("150\u00A0kWh/an").containsPattern("(classe|classé|affichée :) E");
        assertThat(en.factsCount()).isEqualTo(5);
        assertThat(en.text()).contains("150\u00A0kWh/year");
    }

    /** GOU-4669: without a consumption attribute (air conditioners), the class alone, A+ to A+++ included. */
    @Test
    void energyLabelCitesTheClassAloneWithoutConsumption() {
        Product product = appliance(3_500_000_000_001L, "air-conditioner", false);
        energyClass(product, "A+++");

        ProductFactualSummaryDto summary = service.build(product, verticals.getConfigById("air-conditioner"),
                DomainLanguage.fr);

        assertThat(summary.factsCount()).isEqualTo(5);
        assertThat(summary.text()).contains("A+++").doesNotContain("kWh");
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

        ProductFactualSummaryDto summary = service.build(product, verticals.getConfigById("refrigerator"),
                DomainLanguage.fr);

        assertThat(summary.factsCount()).isEqualTo(4);
        assertThat(summary.text()).doesNotContain("kWh");
    }

    /** GOU-4669: the consumption is left out when it is already cited as a strong or weak criterion. */
    @Test
    void energyLabelLeavesOutAConsumptionAlreadyCited() {
        VerticalConfig oven = verticals.getConfigById("oven");
        Product product = appliance(3_500_000_000_001L, "oven", false);
        energyClass(product, "A+");
        index(product, "OVEN_ENERGY_CONSUMPTION_CYCLE", 0.79);
        ProductFactualSummaryService.Formats formats = new ProductFactualSummaryService.Formats("fr");

        assertThat(service.energyLabelVariables(product, oven, "fr", formats, Set.of()))
                .containsEntry("energyClass", "A+").containsEntry("consumption", "0,79\u00A0kWh/cycle");
        assertThat(service.energyLabelVariables(product, oven, "fr", formats,
                Set.of("OVEN_ENERGY_CONSUMPTION_CYCLE"))).containsOnlyKeys("energyClass");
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
        String before = service.build(product, tv, DomainLanguage.fr).text();
        try {
            templates.setEnergyLabel("Étiquette témoin {energyClass}.");

            assertThat(service.build(product, tv, DomainLanguage.fr).text()).isEqualTo(before)
                    .doesNotContain("témoin");
            tv.setUsagePowerAttribute(null);
            assertThat(service.build(product, tv, DomainLanguage.fr).text()).contains("Étiquette témoin B.")
                    .doesNotContain("kWh par an");
        } finally {
            templates.setEnergyLabel(null);
            tv.setUsagePowerAttribute(usagePower);
        }
    }

    /**
     * GOU-4669: the floor of the verticals that cite no index (rank, warranty, a single fresh offer: 3 facts, no
     * text before) gets a fourth fact with its energy label; each text then holds 80 to 150 words.
     */
    @ParameterizedTest
    @ValueSource(strings = {"refrigerator", "oven", "air-conditioner"})
    void energyLabelLiftsTheFloorToFourFacts(String verticalId) {
        VerticalConfig vertical = verticals.getConfigById(verticalId);
        int texts = 0;
        for (long gtin = 3_500_000_000_000L; gtin < 3_500_000_000_060L; gtin++) {
            for (DomainLanguage language : DomainLanguage.values()) {
                Product product = appliance(gtin, verticalId, false);
                product.getScores().remove(weakCriterion(product, verticalId));
                energyClass(product, "A");
                index(product, "ENERGY_CONSUMPTION_ANNUAL", 150.0);
                index(product, "OVEN_ENERGY_CONSUMPTION_CYCLE", 0.79);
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
        assertThat(texts).as(verticalId).isPositive();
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
     * A product of an extended vertical, rated in V2, rank 120 of 469, with one criterion worse than the average,
     * a 2-year warranty and a single fresh offer of 768 EUR (4 facts). Rich: also criteria better than the average,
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
        criterion(product, "WARRANTY", 2.0, 2.5, 2.0);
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
            case "air-conditioner" -> criterion(product, "POWER_CONSUMPTION_TYPICAL", 1100.0, 1.3, 850.0);
            case "smartphones" -> criterion(product, "EU_REPAIRABILITY_INDEX", 2.1, 1.3, 3.0);
            case "laptop" -> criterion(product, "WEIGHT", 2.4, 1.3, 1.8);
            default -> criterion(product, "NOISE_LEVEL", 41.0, 1.3, 37.5);
        };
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
        product.setOffersCount(offers.size());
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
