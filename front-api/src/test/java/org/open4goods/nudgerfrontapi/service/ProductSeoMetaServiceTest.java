package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.TwinOffers;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Unit tests for {@link ProductSeoMetaService}: SERP-safe lengths, manufacturer
 * reference removal and fallbacks without score, category or offers.
 */
class ProductSeoMetaServiceTest {

    private final ProductSeoMetaService service = new ProductSeoMetaService(
            new OfferFreshnessService(new OfferFreshnessProperties()),
            new ProductCommercialNameService(new CommercialNameProperties()));

    /** Commercial name from the offers in the smartphones vertical, colour suffix of the shared titles (GOU-4033). */
    private final ProductTitleCollisionService collisions = mock(ProductTitleCollisionService.class);
    private final ProductSeoMetaService smartphoneService = new ProductSeoMetaService(
            new OfferFreshnessService(new OfferFreshnessProperties()),
            new ProductCommercialNameService(smartphoneCommercialNames()), collisions);

    @Test
    void regulatoryCommercialLabelOnlyForRegulatoryModelWithCommercialName() {
        Product iphone = product("APPLE", "A3094");
        iphone.setOfferNames(Set.of("Apple iPhone 15 Plus 128 Go Jaune"));
        Product unnamed = product("APPLE", "A3094");
        unnamed.setOfferNames(Set.of("Smartphone Apple jaune"));
        Product reference = product("APPLE", "MU123SX/A");
        reference.setOfferNames(Set.of("Apple iPhone 15 Plus 128 Go Jaune"));
        Product crosscall = product("CROSSCALL", "SPX1.BO.NN000");
        crosscall.setOfferNames(Set.of("Crosscall Spider-X1"));

        assertThat(service.regulatoryCommercialLabel(iphone, "APPLE A3094", Edition.FR_FR))
                .isEqualTo("Apple iPhone 15 Plus");
        assertThat(service.regulatoryCommercialLabel(unnamed, "APPLE A3094", Edition.FR_FR)).isNull();
        assertThat(service.regulatoryCommercialLabel(reference, "APPLE MU123SX/A", Edition.FR_FR)).isNull();
        assertThat(service.regulatoryCommercialLabel(crosscall, "CROSSCALL SPX1.BO.NN000", Edition.FR_FR)).isNull();
        assertThat(service.regulatoryCommercialLabel(product(null, "A3094"), "iPhone 15", Edition.FR_FR)).isNull();
    }

    @Test
    void appleRegulatoryModelIsReplacedByCommercialNameAndCapacity() {
        Product product = product("Apple", "A3090");
        index(product, "STORAGE_CAPACITY", "128");
        product.getAttributes().getIndexed().get("STORAGE_CAPACITY").setNumericValue(128.0);

        String label = service.resolveProductLabel(product, "Apple iPhone 15 Pro 128 Go noir");

        assertThat(label).isEqualTo("Apple iPhone 15 Pro 128 Go");
        assertThat(label).doesNotContain("A3090");
    }

    @Test
    void appleLabelsOfDifferentCapacitiesAreDistinct() {
        Product small = product("Apple", "A3090");
        small.getAttributes().getIndexed().put("STORAGE_CAPACITY", new IndexedAttribute("STORAGE_CAPACITY", "128"));
        small.getAttributes().getIndexed().get("STORAGE_CAPACITY").setNumericValue(128.0);
        Product large = product("Apple", "A3090");
        large.getAttributes().getIndexed().put("STORAGE_CAPACITY", new IndexedAttribute("STORAGE_CAPACITY", "256"));
        large.getAttributes().getIndexed().get("STORAGE_CAPACITY").setNumericValue(256.0);

        assertThat(service.resolveProductLabel(small, "iPhone 15")).isEqualTo("Apple iPhone 15 128 Go");
        assertThat(service.resolveProductLabel(large, "iPhone 15")).isEqualTo("Apple iPhone 15 256 Go");
        assertThat(service.buildMetaTitle(small, "iPhone 15", null, Edition.FR_FR))
                .startsWith("Apple iPhone 15 128 Go");
    }

    @Test
    void factualDescriptionListsGovernedFactsOnly() {
        Product product = product("BOSCH", "SMS4HVW33E");
        number(product, "PLACE_SETTINGS", 14);
        number(product, "NOISE_LEVEL", 44.5);
        index(product, "INSTALLATION_TYPE", "FREE_STANDING");
        offers(product, 499);
        VerticalConfig config = factualConfig();

        assertThat(ProductSeoMetaService.buildFactualDescription(product, "Bosch SMS4HVW33E", config,
                Edition.FR_FR)).isEqualTo("Lave-vaisselle Bosch SMS4HVW33E. Nombre de couverts : 14. "
                        + "Niveau sonore : 44,5 dB. Type de pose : Pose libre.");
        // This configuration has no German label: the facts are left out, never written in French
        assertThat(ProductSeoMetaService.buildFactualDescription(product, "Bosch SMS4HVW33E", config,
                Edition.DE_AT)).isEqualTo("Bosch SMS4HVW33E.");
    }

    @Test
    void factualDescriptionDropsRawTextAndWarranty() {
        Product product = product("BOSCH", "SMS4HVW33E");
        // Not a code of the catalogue: raw text of a merchant
        index(product, "INSTALLATION_TYPE", "PROMO -20% POSE OFFERTE");
        index(product, "PLACE_SETTINGS", "14 couverts");
        number(product, "WARRANTY", 5);
        VerticalConfig config = factualConfig();
        config.setEcoFilters(List.of("WARRANTY", "PLACE_SETTINGS"));

        assertThat(ProductSeoMetaService.buildFactualDescription(product, "Bosch SMS4HVW33E", config,
                Edition.FR_FR)).isEqualTo("Lave-vaisselle Bosch SMS4HVW33E.");
    }

    @Test
    void factualDescriptionDoesNotRepeatATypeAlreadyInTheName() {
        Product product = product("BOSCH", "SMS4HVW33E");
        assertThat(ProductSeoMetaService.buildFactualDescription(product, "Bosch LAVE-VAISSELLE SMS4HVW33E",
                factualConfig(), Edition.FR_FR)).isEqualTo("Bosch LAVE-VAISSELLE SMS4HVW33E.");
    }

    @Test
    void factualDescriptionWithoutVerticalIsTheNameAndWithoutNameIsNull() {
        Product product = product("BOSCH", "SMS4HVW33E");
        assertThat(ProductSeoMetaService.buildFactualDescription(product, "Bosch SMS4HVW33E", null, Edition.FR_FR))
                .isEqualTo("Bosch SMS4HVW33E.");
        assertThat(ProductSeoMetaService.buildFactualDescription(product, " ", factualConfig(), Edition.FR_FR))
                .isNull();
    }

    @Test
    void factualDescriptionOfEveryShippedVerticalStartsWithItsTypeAndHoldsNoPrice() {
        VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        assertThat(verticals.getConfigsWithoutDefault()).isNotEmpty().allSatisfy(vertical -> {
            Product product = product("ACME", "X100");
            vertical.getAttributesConfig().getConfigs().forEach(config -> {
                boolean labelled = config.getValues() != null && !config.getValues().isEmpty();
                index(product, config.getKey(), labelled ? config.getValues().keySet().iterator().next() : "12");
                product.getAttributes().getIndexed().get(config.getKey()).setNumericValue(labelled ? null : 12.0);
            });
            String description = ProductSeoMetaService.buildFactualDescription(product, "Acme X100", vertical,
                    Edition.FR_FR);
            assertThat(description).as(vertical.getId()).contains(" Acme X100. ", " : ").endsWith(".")
                    .doesNotStartWith("Acme").doesNotContainIgnoringCase("nudger").doesNotContain("€", "null")
                    .hasSizeLessThan(1000);
        });
    }

    /** GOU-4566: the CSS product details are the facts of the description, as name and value. */
    @Test
    void governedAttributeFactsAreTheFactsOfTheDescription() {
        Product product = product("BOSCH", "SMS4HVW33E");
        number(product, "PLACE_SETTINGS", 14);
        number(product, "NOISE_LEVEL", 44.5);
        index(product, "INSTALLATION_TYPE", "PROMO -20% POSE OFFERTE");

        assertThat(ProductSeoMetaService.governedAttributeFacts(product, factualConfig(), Edition.FR_FR))
                .containsExactly(new ProductSeoMetaService.AttributeFact("Nombre de couverts", "14"),
                        new ProductSeoMetaService.AttributeFact("Niveau sonore", "44,5 dB"));
        assertThat(ProductSeoMetaService.governedAttributeFacts(product, null, Edition.FR_FR)).isEmpty();
    }

    /** GOU-4566: product type, display brand and model, never capitals of emphasis; model codes keep their case. */
    @Test
    void channelTitleIsTypeBrandAndModelWithoutCapitalsOfEmphasis() {
        assertThat(service.channelTitle(product("BOSCH", "SMS4HVW33E"), "BOSCH SMS4HVW33E", factualConfig(),
                Edition.FR_FR)).isEqualTo("Lave-vaisselle Bosch SMS4HVW33E");
        assertThat(service.channelTitle(product("SONY", "BRAVIA KD-55X85L"), null, factualConfig(),
                Edition.FR_FR)).isEqualTo("Lave-vaisselle Sony Bravia KD-55X85L");
        // Fallback name already holding the type: not repeated; short acronyms kept
        assertThat(service.channelTitle(product("BOSCH", null), "BOSCH LAVE-VAISSELLE SERIE 4 SILENCE OLED",
                factualConfig(), Edition.FR_FR)).isEqualTo("Bosch Lave-vaisselle Serie 4 Silence OLED");
        assertThat(service.channelTitle(product(null, null), null, factualConfig(), Edition.FR_FR)).isNull();
    }

    private static void number(Product product, String key, double value) {
        index(product, key, String.valueOf(value));
        product.getAttributes().getIndexed().get(key).setNumericValue(value);
    }

    private static VerticalConfig factualConfig() {
        AttributeConfig places = named(attribute("PLACE_SETTINGS", "couverts", "place settings"), "Nombre de couverts",
                "Place settings", AttributeType.NUMERIC);
        AttributeConfig noise = named(attribute("NOISE_LEVEL", "dB", "dB"), "Niveau sonore (en dB)", "Noise level",
                AttributeType.NUMERIC);
        AttributeConfig installation = named(attribute("INSTALLATION_TYPE", null, null), "Type de pose",
                "Installation type", AttributeType.TEXT);
        Localisable<String, String> freeStanding = new Localisable<>();
        freeStanding.put("fr", "Pose libre");
        freeStanding.put("en", "Free-standing");
        installation.setValues(Map.of("FREE_STANDING", freeStanding));
        AttributeConfig warranty = named(attribute("WARRANTY", "an(s)", "year(s)"), "Durée de garantie",
                "Warranty duration", AttributeType.NUMERIC);
        return verticalConfig("|| lave-vaisselle | lave-vaisselles ||", "|| dishwasher | dishwashers ||",
                List.of("PLACE_SETTINGS", "NOISE_LEVEL", "INSTALLATION_TYPE"),
                List.of(places, noise, installation, warranty));
    }

    private static AttributeConfig named(AttributeConfig config, String fr, String en, AttributeType type) {
        Localisable<String, String> name = new Localisable<>();
        name.put("fr", fr);
        name.put("en", en);
        config.setName(name);
        config.setFilteringType(type);
        return config;
    }

    @Test
    void dishwasherTitleDropsReferenceAndFitsSixtyCharacters() {
        Product product = product("ELECTROLUX", "E62LB200S 911572124");
        index(product, "PLACE_SETTINGS", "14");
        index(product, "NOISE_LEVEL", "44");
        index(product, "INSTALLATION_TYPE", "ENCASTRABLE");

        String title = service.buildMetaTitle(product, null, dishwasherConfig(), Edition.FR_FR);

        assertThat(title).isEqualTo("Electrolux E62LB200S : lave-vaisselle – avis, prix et impact");
        assertThat(title).hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_TITLE_LENGTH);
        assertThat(title).doesNotContain("911572124").doesNotContain("…");
    }

    @Test
    void titleDropsTheFeaturesBeforeTheLongSuffix() {
        Product product = product("HISENSE", "WD3I8043BBF2");
        index(product, "WASHING_CAPACITY", "8");
        index(product, "SPIN_SPEED", "1400");

        String title = service.buildMetaTitle(product, null, washingMachineConfig(), Edition.FR_FR);

        // GOU-4775: "… lave-linge 8 kg – avis, prix et impact" would need 64 characters
        assertThat(title).isEqualTo("Hisense WD3I8043BBF2 : lave-linge – avis, prix et impact");
    }

    @Test
    void titleUsesTwoFeaturesAndLongSuffixWhenTheyFit() {
        Product product = product("AEG", "FS6");
        index(product, "PLACE_SETTINGS", "13");
        index(product, "NOISE_LEVEL", "44");

        String title = service.buildMetaTitle(product, null, dishwasherConfig(), Edition.FR_FR);

        // Two features would need 66 characters: the second one is dropped first.
        assertThat(title).isEqualTo("AEG FS6 : lave-vaisselle 13 couverts – avis, prix et impact");
        assertThat(title).hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_TITLE_LENGTH);
    }

    @Test
    void titleStaysWithinLimitForVeryLongNames() {
        Product product = product("THOMSON", "THBI1444BFULL INTEGRABLE SILENCE PLUS EDITION LIMITEE 2026 NOIRE");
        index(product, "PLACE_SETTINGS", "14");

        String title = service.buildMetaTitle(product, null, dishwasherConfig(), Edition.FR_FR);

        assertThat(title).hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_TITLE_LENGTH);
        assertThat(title).startsWith("Thomson THBI1444BFULL").doesNotContain("…");
    }

    @Test
    void titleFallsBackWithoutCategory() {
        Product product = product("LG", "OLED55C4 1234567");

        String title = service.buildMetaTitle(product, null, null, Edition.FR_FR);

        assertThat(title).isEqualTo("LG OLED55C4 – avis, prix et impact");
    }

    /** ADR 0025: the German edition writes its own title and description, never the French copy (GOU-4381). */
    @Test
    void germanEditionGetsAGermanTitleAndDescription() {
        Product product = product("ELECTROLUX", "E62LB200S");
        product.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", 13.04)));
        offers(product, 454.99, 699.99);

        assertThat(service.buildMetaTitle(product, "Electrolux E62LB200S", dishwasherConfig(), Edition.DE_AT))
                .contains("Electrolux E62LB200S").doesNotContain("avis", "prix");
        assertThat(service.buildMetaDescription(product, null, dishwasherConfig(), Edition.DE_AT))
                .contains("ImpactScore 13/20", "Nudger").doesNotContain("prix", "Comparez", "avis");
    }

    /**
     * On the shipped verticals: the German title names the product as it is written, never as its URL (GOU-5356), and
     * the French one is unchanged.
     */
    @ParameterizedTest
    @CsvSource({ "air-conditioner, Klimagerät, climatiseur", "dishwasher, Geschirrspüler, lave-vaisselle",
            "freezer, Gefriergerät, congélateur", "laptop, Laptop, ordinateur portable", "oven, Backofen, four",
            "refrigerator, Kühlschrank, réfrigérateur", "smartphones, Smartphone, smartphone",
            "tv, Fernseher, TV", "washing-machine, Waschmaschine, lave-linge",
            "wine-cooler, Weinkühlschrank, cave à vin" })
    void titleOfAShippedVerticalNamesTheProductAsItIsWritten(String verticalId, String german, String french) {
        VerticalConfig config = shippedVerticals().getConfigById(verticalId);
        Product product = product("BOSCH", "XY12");

        assertThat(service.buildMetaTitle(product, null, config, Edition.DE_AT)).startsWith("Bosch XY12: " + german + " –");
        for (Edition edition : List.of(Edition.FR_FR, Edition.FR_BE)) {
            assertThat(service.buildMetaTitle(product, null, config, edition))
                    .startsWith("Bosch XY12 : " + french + " –");
        }
        assertThat(config.i18n("de").getUrl().getPrefix()).matches("[a-z| -]+");
    }

    /** A vertical added without its name in another language than French shows none, not its URL. */
    @Test
    void everyShippedVerticalHasItsNameInEachLanguageOtherThanFrench() {
        for (VerticalConfig config : shippedVerticals().getConfigsWithoutDefault()) {
            for (Edition edition : Edition.values()) {
                if (!edition.isInCatalogueLanguage()) {
                    assertThat(ProductSeoMetaService.resolveProductType(config, edition))
                            .as("%s in %s", config.getId(), edition).isNotBlank();
                }
            }
        }
        VerticalConfig unnamed = dishwasherConfig();
        ProductI18nElements german = new ProductI18nElements();
        german.getUrl().setPrefix("|| geschirrspueler ||");
        unnamed.getI18n().put("de", german);
        assertThat(ProductSeoMetaService.resolveProductType(unnamed, Edition.DE_AT)).isNull();
    }

    private static VerticalsConfigService shippedVerticals() {
        return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
    }

    @Test
    void titleUsesFallbackNameWhenBrandOrModelIsMissing() {
        Product product = new Product(1L);

        assertThat(service.buildMetaTitle(product, "Rouleau couvre livre", null, Edition.FR_FR))
                .isEqualTo("Rouleau couvre livre – avis, prix et impact");
        assertThat(service.buildMetaTitle(product, null, null, Edition.FR_FR)).isNull();
    }

    /** GOU-4775, Thomson CTH337NFWH in production: the feature goes before « impact ». */
    @Test
    void fridgeTitleDropsItsFeatureToKeepTheLongSuffix() {
        Product product = product("THOMSON", "CTH337NFWH");
        number(product, "TOTAL_VOLUME", 337);

        // "… réfrigérateur 337 L – avis, prix et impact" would need 63 characters
        assertThat(service.buildMetaTitle(product, null, fridgeConfig(), Edition.FR_FR))
                .isEqualTo("Thomson CTH337NFWH : réfrigérateur – avis, prix et impact");
    }

    /** GOU-4775, Samsung Galaxy A57 in production: the capacity of the label is not repeated. */
    @Test
    void smartphoneTitleNeverRepeatsTheCapacityOfItsLabel() {
        Product product = product("SAMSUNG", "SM-A576B/DS");
        number(product, "STORAGE_CAPACITY", 128);
        product.setOfferNames(new LinkedHashSet<>(List.of("Samsung Galaxy A57 - 128 Go - Bleu marine",
                "Smartphone Samsung Galaxy A57 128 Go Bleu Marine naval", "Samsung Galaxy A57 Noir 128 Go")));

        String fr = smartphoneService.buildMetaTitle(product, null, smartphoneConfig(), Edition.FR_FR);

        // "… smartphone – avis, prix et impact" would need 61 characters
        assertThat(fr).isEqualTo("Samsung Galaxy A57 128 Go : smartphone – prix et impact");
    }

    @Test
    void featureAlreadyInTheLabelGivesWayToTheNextOne() {
        Product product = product("FAIRPHONE", null);
        number(product, "STORAGE_CAPACITY", 128);
        number(product, "RAM_CAPACITY", 8);

        // "8 Go" is not the end of "128 Go"
        assertThat(service.buildMetaTitle(product, "Fairphone 5 128 Go", smartphoneConfig(), Edition.FR_FR))
                .isEqualTo("Fairphone 5 128 Go : smartphone 8 Go – avis, prix et impact");
    }

    /** GOU-4775, Motorola Edge 50 Neo in production: the colour goes first, then the features, never the suffix. */
    @Test
    void sharedTitleDropsItsColourFirst() {
        VerticalConfig smartphones = smartphoneConfig();
        Product motorola = coloured(product("MOTOROLA", null), "BLEU", smartphones);
        number(motorola, "STORAGE_CAPACITY", 256);
        number(motorola, "RAM_CAPACITY", 8);
        Product redmi = coloured(product("XIAOMI", null), "NOIR", smartphones);
        number(redmi, "STORAGE_CAPACITY", 128);
        Product xiaomi = coloured(product("XIAOMI", null), "NOIR", smartphones);

        assertThat(smartphoneService.withColorSuffix(motorola, smartphones, Edition.FR_FR,
                "Motorola Edge 50 Neo 5G 256 Go")).isEqualTo("Motorola Edge 50 Neo 5G 256 Go Bleu");
        assertThat(smartphoneService.buildMetaTitle(motorola, "MOTOROLA Edge 50 Neo 5G 256 Go", smartphones,
                Edition.FR_FR)).isEqualTo("Motorola Edge 50 Neo 5G 256 Go : smartphone – prix et impact")
                .hasSize(ProductSeoMetaService.MAX_TITLE_LENGTH);
        // "Xiaomi Redmi 15C Noir : smartphone 128 Go – avis, prix et impact" would need 64 characters
        assertThat(smartphoneService.buildMetaTitle(redmi, "Xiaomi Redmi 15C", smartphones, Edition.FR_FR))
                .isEqualTo("Xiaomi Redmi 15C : smartphone 128 Go – avis, prix et impact");
        assertThat(smartphoneService.buildMetaTitle(xiaomi, "Xiaomi 15", smartphones, Edition.FR_FR))
                .isEqualTo("Xiaomi 15 Noir : smartphone – avis, prix et impact");
    }

    /** GOU-4775 review: when no suffix fits, the colour comes back and still tells the variants apart. */
    @Test
    void titleWithoutSuffixKeepsTheColourOfTheVariant() {
        VerticalConfig smartphones = smartphoneConfig();
        Product black = coloured(product("XIAOMI", null), "NOIR", smartphones);
        number(black, "STORAGE_CAPACITY", 256);
        Product blue = coloured(product("XIAOMI", null), "BLEU", smartphones);
        number(blue, "STORAGE_CAPACITY", 256);
        String name = "Xiaomi Redmi Note 15 Pro 5G 256 Go";

        String blackTitle = smartphoneService.buildMetaTitle(black, name, smartphones, Edition.FR_FR);
        String blueTitle = smartphoneService.buildMetaTitle(blue, name, smartphones, Edition.FR_FR);

        // "… 256 Go : smartphone – prix et impact" would need 65 characters
        assertThat(blackTitle).isEqualTo("Xiaomi Redmi Note 15 Pro 5G 256 Go Noir : smartphone")
                .hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_TITLE_LENGTH);
        assertThat(blueTitle).isEqualTo("Xiaomi Redmi Note 15 Pro 5G 256 Go Bleu : smartphone")
                .isNotEqualTo(blackTitle);
    }

    /** GOU-4775 review: non-breaking spaces between number and unit, never the end of a decimal number. */
    @Test
    void featureInTheLabelIsFoundAcrossNonBreakingSpacesButNotInADecimalNumber() {
        for (String space : List.of("\u00A0", "\u202F")) {
            Product product = product("FAIRPHONE", null);
            number(product, "STORAGE_CAPACITY", 128);
            number(product, "RAM_CAPACITY", 8);
            String name = "Fairphone 5 128" + space + "Go";

            assertThat(service.buildMetaTitle(product, name, smartphoneConfig(), Edition.FR_FR))
                    .isEqualTo(name + " : smartphone 8 Go – avis, prix et impact");
        }

        Product washer = product("BEKO", null);
        number(washer, "WASHING_CAPACITY", 5);
        assertThat(service.buildMetaTitle(washer, "Beko B3WFU 7,5 kg", washingMachineConfig(), Edition.FR_FR))
                .isEqualTo("Beko B3WFU 7,5 kg : lave-linge 5 kg – avis, prix et impact");
        Product phone = product("ACME", null);
        number(phone, "RAM_CAPACITY", 8);
        assertThat(service.buildMetaTitle(phone, "Acme Phone 0.8 Go", smartphoneConfig(), Edition.FR_FR))
                .isEqualTo("Acme Phone 0.8 Go : smartphone 8 Go – avis, prix et impact");
    }

    /**
     * GOU-4775: at most 60 characters whatever the length of the name, never « avis et prix », and a suffix whenever
     * « <label> : <type> – prix et impact » fits.
     */
    @Test
    void titleKeepsASuffixWheneverTheShortOneFits() {
        for (int length = 1; length <= 70; length++) {
            String model = "X".repeat(length);
            Product product = product("LG", model);
            number(product, "WASHING_CAPACITY", 8);
            number(product, "SPIN_SPEED", 1400);
            String typed = "LG " + model + " : lave-linge";

            String title = service.buildMetaTitle(product, null, washingMachineConfig(), Edition.FR_FR);

            assertThat(title).as(title).hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_TITLE_LENGTH)
                    .doesNotContain("avis et prix");
            if ((typed + " – prix et impact").length() <= ProductSeoMetaService.MAX_TITLE_LENGTH) {
                assertThat(title).as(title).startsWith(typed).endsWith(" impact");
            }
        }
    }

    /** GOU-4775, Electrolux E62LB200S in production: the range of the JSON-LD AggregateOffer, not of every offer. */
    @Test
    void descriptionPriceRangeIsTheRangeOfTheHeadlineConditionBucket() {
        Product product = product("ELECTROLUX", "E62LB200S 911572124");
        // Every offer: 412,99 to 723,69 €. The headline offer is second-hand: its bucket goes from 412,99 to 479 €.
        withOffers(product, offer(412.99, ProductCondition.OCCASION), offer(479, ProductCondition.REFURBISHED),
                offer(454.99, ProductCondition.NEW), offer(723.69, ProductCondition.NEW));

        assertThat(service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR))
                .isEqualTo("Electrolux E62LB200S, lave-vaisselle : prix de 412,99 à 479 €. Comparez les offres sur Nudger.");

        // Without second-hand offer, the headline offer is new: the new offers only
        withOffers(product, offer(454.99, ProductCondition.NEW), offer(723.69, ProductCondition.NEW));
        assertThat(service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR))
                .contains("prix de 454,99 à 723,69 €");
    }

    /** GOU-5504: the description gives the prices that the joined page shows. */
    @Test
    void descriptionPriceRangeCoversTheOffersOfTheTwinsInTheJoinedView() {
        Product product = product("ELECTROLUX", "E62LB200S");
        withOffers(product, offer(454.99, ProductCondition.NEW));
        joinTwin(product, offer(399, ProductCondition.NEW));

        assertThat(service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR))
                .contains("454,99").doesNotContain("399");
        assertThat(service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR, true))
                .contains("prix de 399 à 454,99 €");

        // Without offer of its own, the page no longer says that the product has none
        product.setPrice(new AggregatedPrices());
        assertThat(service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR, true))
                .contains("399").contains("Comparez les offres");
    }

    private static void joinTwin(Product product, AggregatedPrice offer) {
        Product twin = new Product(product.getId() + 1);
        withOffers(twin, offer);
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical(product.getVertical());
        group.setTwins(TwinOffers.of(product, List.of(product, twin), System.currentTimeMillis(),
                new OfferFreshnessProperties().getMaxAge()));
        product.setModelGroup(group);
    }

    @Test
    void descriptionPriceRangeLeavesOutTheOffersTheJsonLdLeavesOut() {
        Product product = product("ELECTROLUX", "E62LB200S");
        AggregatedPrice outOfStock = offer(399, ProductCondition.OCCASION);
        outOfStock.setQuantityInStock(0);
        AggregatedPrice withoutUrl = offer(405, ProductCondition.OCCASION);
        withoutUrl.setUrl(null);
        withOffers(product, outOfStock, withoutUrl, offer(412.99, ProductCondition.OCCASION),
                offer(479, ProductCondition.REFURBISHED), offer(723.69, ProductCondition.NEW));

        assertThat(service.buildMetaDescription(product, null, null, Edition.FR_FR))
                .isEqualTo("Electrolux E62LB200S : prix de 412,99 à 479 €. Comparez les offres sur Nudger.");

        // The page lists no offer without condition: no price, as no AggregateOffer
        withOffers(product, offer(499, null));
        assertThat(service.buildMetaDescription(product, null, null, Edition.FR_FR))
                .isEqualTo("Electrolux E62LB200S : avis, prix et caractéristiques. Comparez les offres sur Nudger.");
    }

    /** GOU-4775: « 13,8/20 » in French. */
    @Test
    void descriptionScoreUsesTheDecimalSeparatorOfTheLanguage() {
        Product product = product("ELECTROLUX", "E62LB200S");
        product.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", 13.8)));
        offers(product, 499);

        assertThat(service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR))
                .isEqualTo("Electrolux E62LB200S, lave-vaisselle : score impact 13,8/20, prix : 499 €. "
                        + "Comparez les offres sur Nudger.");
    }

    @Test
    void descriptionCarriesScoreFeaturesAndPriceRange() {
        Product product = product("ELECTROLUX", "E62LB200S 911572124");
        index(product, "PLACE_SETTINGS", "14");
        index(product, "NOISE_LEVEL", "44");
        index(product, "INSTALLATION_TYPE", "ENCASTRABLE");
        product.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", 13.04)));
        offers(product, 699.99, 454.99, 524.99);

        String description = service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR);

        // GOU-4672: no longer capped at two features, the third one fits in 160 characters
        assertThat(description).isEqualTo("Electrolux E62LB200S, lave-vaisselle : score impact 13/20, 14 couverts, "
                + "44 dB, encastrable, prix de 454,99 à 699,99 €. Comparez les offres sur Nudger.");
        assertThat(description).hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_DESCRIPTION_LENGTH);
    }

    @Test
    void descriptionShowsTheLabelOfACodeInTheLanguageOfTheEdition() {
        // ADR 0025 section 10: a code of the catalogue reads its label
        Product product = product("ELECTROLUX", "E62LB200S");
        index(product, "INSTALLATION_TYPE", "FREE_STANDING");
        VerticalConfig config = dishwasherConfig();
        Localisable<String, String> labels = new Localisable<>();
        labels.put("fr", "Pose libre");
        labels.put("de", "Freistehend");
        config.getAttributesConfig().getAttributeConfigByKey("INSTALLATION_TYPE")
                .setValues(Map.of("FREE_STANDING", labels));

        assertThat(service.buildMetaDescription(product, null, config, Edition.FR_FR))
                .isEqualTo("Electrolux E62LB200S, lave-vaisselle : Pose libre.");
        labels.remove("fr");
        assertThat(service.buildMetaDescription(product, null, config, Edition.FR_FR))
                .isEqualTo(service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR))
                .doesNotContain("Freistehend");
    }

    @Test
    void descriptionNeverInventsAPriceOrAScore() {
        Product product = product("HISENSE", "WD3I8043BBF2");
        index(product, "WASHING_CAPACITY", "8");

        String description = service.buildMetaDescription(product, null, washingMachineConfig(), Edition.FR_FR);

        assertThat(description).isEqualTo("Hisense WD3I8043BBF2, lave-linge : 8 kg.");
        assertThat(description).doesNotContain("prix de").doesNotContain("€").doesNotContain("/20");
    }

    @Test
    void descriptionWithoutOfferButWithScorePromisesPriceHistoryAndImpactScore() {
        Product product = product("ELECTROLUX", "E62LB200S");
        index(product, "PLACE_SETTINGS", "14");
        product.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", 13.04)));
        offers(product);
        product.getPrice().getOffers().add(staleOffer(299.0));
        // without offers, only a score of the current revision of the matrix is shown (GOU-4734)
        product.setVertical("dishwasher");
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyRevision(dishwasherConfig().getImpactScoreConfig().getMethodologyRevision());
        product.setImpactScoreMeta(meta);

        String description = service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR);

        assertThat(description).isEqualTo("Electrolux E62LB200S, lave-vaisselle : score impact 13/20, 14 couverts. "
                + "Historique de prix et Impact Score sur Nudger.");
        assertThat(description).doesNotContain("Comparez les offres");
    }

    @Test
    void descriptionWithoutOfferNeverInvitesToCompareOffers() {
        Product product = product("ELECTROLUX", "E62LB200S");
        offers(product);
        product.getPrice().getOffers().add(staleOffer(299.0));

        String description = service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR);

        assertThat(description).doesNotContain("Comparez les offres").doesNotContain("Impact Score");
    }

    @Test
    void descriptionIgnoresStaleOffers() {
        Product product = product("ELECTROLUX", "E62LB200S");
        offers(product, 700.0);
        product.getPrice().getOffers().add(staleOffer(299.0));

        String description = service.buildMetaDescription(product, null, null, Edition.FR_FR);

        assertThat(description).isEqualTo("Electrolux E62LB200S : prix : 700 €. Comparez les offres sur Nudger.");
    }

    @Test
    void descriptionWithOnlyStaleOffersHasNoPrice() {
        Product product = product("ELECTROLUX", "E62LB200S");
        offers(product);
        product.getPrice().getOffers().add(staleOffer(299.0));

        String description = service.buildMetaDescription(product, null, null, Edition.FR_FR);

        assertThat(description).doesNotContain("prix :").doesNotContain("prix de").doesNotContain("€")
                .doesNotContain("299");
    }

    @Test
    void descriptionWithSingleOfferAndNoCategory() {
        Product product = product("ELECTROLUX", "E62LB200S");
        offers(product, 700.0);

        String description = service.buildMetaDescription(product, null, null, Edition.FR_FR);

        assertThat(description).isEqualTo("Electrolux E62LB200S : prix : 700 €. Comparez les offres sur Nudger.");
    }

    @Test
    void descriptionHidesAScoreOfAnotherRevisionButNotUnderTheDefaultConfiguration() {
        Product product = product("ELECTROLUX", "E62LB200S");
        product.setVertical("dishwasher");
        product.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", 13.04)));
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyRevision("0123abcd");
        product.setImpactScoreMeta(meta);

        assertThat(service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR))
                .doesNotContain("/20");
        // GOU-4666: the _default fallback of a vertical without configuration decides no methodology
        VerticalConfig defaultConfig = dishwasherConfig();
        defaultConfig.setId(null);
        assertThat(service.buildMetaDescription(product, null, defaultConfig, Edition.FR_FR))
                .contains("score impact 13/20");
    }

    @Test
    void descriptionStaysWithinLimitForLongNames() {
        Product product = product("ELECTROLUX",
                "E62LB200S TOUT INTEGRABLE 60 CM SILENCE PLUS EDITION LIMITEE AVEC PANIER COUVERTS SUPPLEMENTAIRE");
        index(product, "PLACE_SETTINGS", "14");
        index(product, "NOISE_LEVEL", "44");
        product.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", 13.04)));
        offers(product, 454.99, 699.99);

        String description = service.buildMetaDescription(product, null, dishwasherConfig(), Edition.FR_FR);

        assertThat(description).hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_DESCRIPTION_LENGTH);
        assertThat(description).contains("score impact 13/20");
    }

    @Test
    void wineCoolerDescriptionNeverWritesABareYesAndKeepsMoreThanTwoFeatures() {
        // GOU-4629: "465 L, Oui, prix : …" on 18 wine coolers out of 20
        Product product = product("LIEBHERR", "WKT 4552");
        index(product, "WINE_STORAGE", "YES");
        number(product, "TOTAL_VOLUME", 465);
        index(product, "LED_LIGHTING", "YES");
        index(product, "CLASSE_ENERGY", "G");
        offers(product, 899.0);

        String description = service.buildMetaDescription(product, null, wineCoolerConfig(), Edition.FR_FR);

        assertThat(description)
                .startsWith("Liebherr WKT 4552, cave à vin : 465 L, Éclairage LED : Oui, Classe énergétique : G, prix : 899")
                .endsWith(". Comparez les offres sur Nudger.")
                .hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_DESCRIPTION_LENGTH);
        assertNoBareBoolean(description);
    }

    @Test
    void booleanFeatureIsNamedWhenTrueAndLeftOutWhenFalseOrRepeatingTheType() {
        Product product = product("LIEBHERR", "WKT 4552");
        index(product, "WINE_STORAGE", "YES");
        number(product, "TOTAL_VOLUME", 465);
        index(product, "LED_LIGHTING", "TRUE");
        index(product, "CLASSE_ENERGY", "G");
        index(product, "CHILD_LOCK", "NO");

        List<String> features = service.resolveFeatures(product, wineCoolerConfig(), Edition.FR_FR, false, 10);

        assertThat(features).containsExactly("465 L", "Éclairage LED : Oui", "Classe énergétique : G");
        assertThat(service.resolveFeatures(product, wineCoolerConfig(), Edition.FR_FR, true, 10))
                .containsExactly("465 L");
        assertNoBareBoolean(service.buildMetaDescription(product, null, wineCoolerConfig(), Edition.FR_FR));
    }

    @Test
    void booleanLookingValueWithoutAttributeConfigIsLeftOut() {
        Product product = product("LIEBHERR", "WKT 4552");
        number(product, "TOTAL_VOLUME", 465);
        index(product, "UNKNOWN_FLAG", "oui");
        index(product, "OTHER_FLAG", "False");
        index(product, "FINISH", "inox");
        VerticalConfig config = wineCoolerConfig();
        config.setPopularAttributes(List.of("UNKNOWN_FLAG", "TOTAL_VOLUME", "OTHER_FLAG", "FINISH"));

        assertThat(service.resolveFeatures(product, config, Edition.FR_FR, false, 10))
                .containsExactly("465 L", "inox");
    }

    @Test
    void shortCodeIsNamedAndLongValueStaysBare() {
        // GOU-4754: "200 L, G, prix : 949,90 €" on beta wine coolers
        Product product = product("LIEBHERR", "WKT 4552");
        number(product, "TOTAL_VOLUME", 200);
        index(product, "CLASSE_ENERGY", "G");
        index(product, "FINISH", "Froid statique");
        index(product, "UNNAMED", "E");
        VerticalConfig config = wineCoolerConfig();
        config.setPopularAttributes(List.of("TOTAL_VOLUME", "CLASSE_ENERGY", "FINISH", "UNNAMED"));
        List<AttributeConfig> attributes = new java.util.ArrayList<>(config.getAttributesConfig().getConfigs());
        attributes.add(attribute("UNNAMED", null, null));
        config.getAttributesConfig().setConfigs(attributes);

        assertThat(service.resolveFeatures(product, config, Edition.FR_FR, false, 10))
                .containsExactly("200 L", "Classe énergétique : G", "Froid statique");
        offers(product, 949.90);
        assertThat(service.buildMetaDescription(product, null, config, Edition.FR_FR))
                .doesNotContainPattern(", [A-Z],|, [A-Z]\\.")
                .hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_DESCRIPTION_LENGTH);
    }

    @Test
    void factualDescriptionNeverWritesABareBoolean() {
        Product product = product("LIEBHERR", "WKT 4552");
        index(product, "WINE_STORAGE", "YES");
        index(product, "LED_LIGHTING", "YES");
        number(product, "TOTAL_VOLUME", 465);

        String description = ProductSeoMetaService.buildFactualDescription(product, "Liebherr WKT 4552",
                wineCoolerConfig(), Edition.FR_FR);

        assertThat(description).contains("Éclairage LED : Oui").doesNotContain("Cave à vin : Oui");
        assertNoBareBoolean(description);
    }

    @Test
    void descriptionWithManyLongFeaturesNeverExceedsTheLimit() {
        List<String> keys = new java.util.ArrayList<>();
        List<AttributeConfig> attributes = new java.util.ArrayList<>();
        for (int i = 0; i < 12; i++) {
            keys.add("LONG_" + i);
            attributes.add(attribute("LONG_" + i, null, null));
        }
        VerticalConfig config = verticalConfig("|| cave à vin ||", "|| wine cooler ||", keys, attributes);
        for (int brandLength = 3; brandLength < 60; brandLength += 7) {
            for (int valueLength = 4; valueLength < 50; valueLength += 5) {
                Product product = product("B".repeat(brandLength), "MODEL " + valueLength);
                for (int i = 0; i < 12; i++) {
                    index(product, "LONG_" + i, "valeur" + i + " " + "x".repeat(valueLength));
                }
                product.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", 13.04)));
                offers(product, 454.99, 699.99);
                assertThat(service.buildMetaDescription(product, null, config, Edition.FR_FR))
                        .hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_DESCRIPTION_LENGTH);
            }
        }
    }

    private static void assertNoBareBoolean(String description) {
        // A fact never starts with a bare yes/no: neither after a comma nor right after the head of the text
        assertThat(description).doesNotContain(", Oui,").doesNotContain(", Non,")
                .doesNotMatch("(?s)(?:.*, |[^:]*: |.*\\. )(?:Oui|Non)\\b.*");
    }

    private static VerticalConfig wineCoolerConfig() {
        Localisable<String, String> yes = new Localisable<>();
        yes.put("fr", "Oui");
        Localisable<String, String> no = new Localisable<>();
        no.put("fr", "Non");
        Map<String, String> mappings = Map.of("TRUE", "YES", "FALSE", "NO", "OUI", "YES", "NON", "NO");
        AttributeConfig storage = named(attribute("WINE_STORAGE", null, null), "Cave à vin", "Wine storage",
                AttributeType.BOOLEAN);
        AttributeConfig led = named(attribute("LED_LIGHTING", null, null), "Éclairage LED", "LED lighting",
                AttributeType.BOOLEAN);
        AttributeConfig lock = named(attribute("CHILD_LOCK", null, null), "Sécurité enfants", "Child lock",
                AttributeType.BOOLEAN);
        for (AttributeConfig flag : List.of(storage, led, lock)) {
            flag.setValues(Map.of("YES", yes, "NO", no));
            flag.setMappings(mappings);
        }
        AttributeConfig volume = named(attribute("TOTAL_VOLUME", null, null), "Volume total", "Total volume",
                AttributeType.NUMERIC);
        Localisable<String, String> litres = new Localisable<>();
        litres.put("fr", "L");
        litres.put("en", "L");
        volume.setUnit(litres);
        AttributeConfig energy = named(attribute("CLASSE_ENERGY", null, null), "Classe énergétique", "Energy class",
                AttributeType.TEXT);
        return verticalConfig("|| cave à vin | caves à vin ||", "|| wine cooler | wine coolers ||",
                List.of("WINE_STORAGE", "TOTAL_VOLUME", "LED_LIGHTING", "CLASSE_ENERGY", "CHILD_LOCK"),
                List.of(storage, volume, led, energy, lock));
    }

    @Test
    void stripManufacturerReferenceOnlyRemovesTheModelReference() {
        Product product = product("ELECTROLUX", "E62LB200S 911572124");

        assertThat(service.stripManufacturerReference("ELECTROLUX E62LB200S 911572124", product))
                .isEqualTo("ELECTROLUX E62LB200S");
        assertThat(service.stripManufacturerReference("Lave-vaisselle 911572124 ELECTROLUX E62LB200S", product))
                .isEqualTo("Lave-vaisselle ELECTROLUX E62LB200S");
        assertThat(service.stripManufacturerReference("ELECTROLUX E62LB200S", product(null, "E62LB200S")))
                .isEqualTo("ELECTROLUX E62LB200S");
    }

    @Test
    void cleanModelHandlesUnderscoreAndKeepsShortNumbers() {
        assertThat(ProductSeoMetaService.cleanModel("EFMH65N1_8011281")).isEqualTo("EFMH65N1");
        assertThat(ProductSeoMetaService.cleanModel("QE55Q60D 2024")).isEqualTo("QE55Q60D 2024");
        assertThat(ProductSeoMetaService.cleanModel("911572124")).isEqualTo("911572124");
    }

    /** GOU-4753: the trailing reference of washing machines, dishwashers and fridges is still removed. */
    @ParameterizedTest
    @CsvSource({
            "E62LB200S 911572124, E62LB200S",
            // Beta sample of 21/12/2026: washing machines, then fridges
            "EW7FI4814DG 914495003, EW7FI4814DG",
            "EW5F8512AB 914917725, EW5F8512AB",
            "EW7FI494AD 914565001, EW7FI494AD",
            "KNA7CD18S 925555066, KNA7CD18S",
            "RBSFD 5221_994984251, RBSFD 5221",
            // Narrowest rule: a space is always cut, an underscore after five characters too
            "EU01 109604, EU01",
            "ABCDE_109604, ABCDE" })
    void cleanModelStillRemovesTheTrailingReference(String model, String expected) {
        assertThat(ProductSeoMetaService.cleanModel(model)).isEqualTo(expected);
    }

    /** GOU-4753: the model of six Cecotec wine coolers was cut to the range code {@code EU01}. */
    @ParameterizedTest
    @ValueSource(strings = { "EU01_100098", "EU01_100099", "EU01_100135", "EU01_109604", "EU01_109605",
            "EU01_109980", "EU01__109604" })
    void cleanModelKeepsTheNumberAfterAShortRangeCode(String model) {
        assertThat(ProductSeoMetaService.cleanModel(model)).isEqualTo(model);
        assertThat(service.stripManufacturerReference("CECOTEC " + model, product("CECOTEC", model)))
                .isEqualTo("CECOTEC " + model);
    }

    @Test
    void cecotecWineCoolersGetDistinctMetaTitlesAndDescriptions() {
        // GOU-4753: beta EAN 8435771903250, 8435771903267, 8435771906794, 8447420006489, 8447420006496, 8447420021109
        Map<String, Integer> volumes = new java.util.LinkedHashMap<>();
        volumes.put("EU01_100098", 34);
        volumes.put("EU01_100099", 34);
        volumes.put("EU01_100135", 39);
        volumes.put("EU01_109604", 23);
        volumes.put("EU01_109605", 31);
        volumes.put("EU01_109980", 31);
        Set<String> titles = new LinkedHashSet<>();
        Set<String> descriptions = new LinkedHashSet<>();
        volumes.forEach((model, volume) -> {
            Product product = product("CECOTEC", model);
            number(product, "TOTAL_VOLUME", volume);
            index(product, "CLASSE_ENERGY", "E");
            offers(product, 209.0);
            String title = service.buildMetaTitle(product, null, wineCoolerConfig(), Edition.FR_FR);
            String description = service.buildMetaDescription(product, null, wineCoolerConfig(), Edition.FR_FR);

            assertThat(title).startsWith("Cecotec " + model + " : cave à vin");
            assertThat(description).startsWith("Cecotec " + model + ", cave à vin : " + volume + " L");
            titles.add(title);
            descriptions.add(description);
        });

        assertThat(titles).hasSize(6).noneMatch(title -> title.startsWith("Cecotec EU01 "));
        assertThat(descriptions).hasSize(6).noneMatch(description -> description.startsWith("Cecotec EU01,"));
    }

    @Test
    void displayBrandTitleCasesCapitalsButKeepsAcronyms() {
        assertThat(ProductSeoMetaService.displayBrand("ELECTROLUX")).isEqualTo("Electrolux");
        assertThat(ProductSeoMetaService.displayBrand("DE DIETRICH")).isEqualTo("De Dietrich");
        assertThat(ProductSeoMetaService.displayBrand("ESSENTIEL B")).isEqualTo("Essentiel B");
        assertThat(ProductSeoMetaService.displayBrand("LG")).isEqualTo("LG");
        assertThat(ProductSeoMetaService.displayBrand("AEG")).isEqualTo("AEG");
        assertThat(ProductSeoMetaService.displayBrand("Fairphone")).isEqualTo("Fairphone");
    }

    private static Product product(String brand, String model) {
        Product product = new Product(7333394145372L);
        if (brand != null) {
            product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
        }
        if (model != null) {
            product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
        }
        return product;
    }

    private static void index(Product product, String key, String value) {
        product.getAttributes().getIndexed().put(key, new IndexedAttribute(key, value));
    }

    /** New offers, listed by the page: with a condition and a URL. */
    private static void offers(Product product, double... prices) {
        AggregatedPrice[] offers = new AggregatedPrice[prices.length];
        for (int i = 0; i < prices.length; i++) {
            offers[i] = offer(prices[i], ProductCondition.NEW);
        }
        withOffers(product, offers);
    }

    private static void withOffers(Product product, AggregatedPrice... offers) {
        AggregatedPrices aggregatedPrices = new AggregatedPrices();
        aggregatedPrices.setOffers(new LinkedHashSet<>(List.of(offers)));
        product.setPrice(aggregatedPrices);
        product.setOffersCount(offers.length);
    }

    private static AggregatedPrice offer(double price, ProductCondition condition) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setPrice(price);
        offer.setCurrency(Currency.EUR);
        offer.setProductState(condition);
        offer.setDatasourceName("shop-" + price);
        offer.setUrl("https://shop-" + price + ".example/offer");
        offer.setTimeStamp(System.currentTimeMillis());
        return offer;
    }

    private static AggregatedPrice staleOffer(double price) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setPrice(price);
        offer.setCurrency(Currency.EUR);
        offer.setDatasourceName("stale-shop");
        offer.setTimeStamp(System.currentTimeMillis() - Duration.ofDays(28).toMillis());
        return offer;
    }

    private static VerticalConfig dishwasherConfig() {
        VerticalConfig config = verticalConfig("|| lave-vaisselle | lave-vaisselles ||", "|| dishwasher | dishwashers ||",
                List.of("PLACE_SETTINGS", "NOISE_LEVEL", "INSTALLATION_TYPE"),
                List.of(attribute("PLACE_SETTINGS", "couverts", "place settings"), attribute("NOISE_LEVEL", "dB", "dB"),
                        attribute("INSTALLATION_TYPE", null, null)));
        config.setId("dishwasher");
        return config;
    }

    private static VerticalConfig fridgeConfig() {
        VerticalConfig config = verticalConfig("|| réfrigérateur | refrigerateur | frigo ||",
                "|| refrigerator | fridge ||", List.of("TOTAL_VOLUME", "COOLING_SYSTEM", "DOOR_COUNT"),
                List.of(attribute("TOTAL_VOLUME", "L", "L"), attribute("COOLING_SYSTEM", null, null),
                        attribute("DOOR_COUNT", null, null)));
        config.setId("refrigerator");
        return config;
    }

    private static VerticalConfig smartphoneConfig() {
        VerticalConfig config = verticalConfig("|| smartphone | telephone-mobile | telephone-portable ||",
                "|| smartphone | mobile-phone ||",
                List.of("STORAGE_CAPACITY", "RAM_CAPACITY", "MOBILE_NETWORK_GENERATION"),
                List.of(attribute("STORAGE_CAPACITY", "Go", "GB"), attribute("RAM_CAPACITY", "Go", "GB"),
                        attribute("MOBILE_NETWORK_GENERATION", null, null)));
        config.setId("smartphones");
        return config;
    }

    private static CommercialNameProperties smartphoneCommercialNames() {
        CommercialNameProperties properties = new CommercialNameProperties();
        properties.getEnabledVerticals().add("smartphones");
        return properties;
    }

    /** A colour variant whose page title is shared by another product of the vertical (GOU-4033). */
    private Product coloured(Product product, String colour, VerticalConfig vConfig) {
        index(product, "COLOR", colour);
        when(collisions.isSharedTitle(product, vConfig)).thenReturn(true);
        return product;
    }

    private static VerticalConfig washingMachineConfig() {
        return verticalConfig("|| lave-linge | machine-a-laver ||", "|| washing machine | washer ||",
                List.of("WASHING_CAPACITY", "LOADING_TYPE", "SPIN_SPEED"),
                List.of(attribute("WASHING_CAPACITY", "kg", "kg"), attribute("LOADING_TYPE", null, null),
                        attribute("SPIN_SPEED", "tr/min", "rpm")));
    }

    private static VerticalConfig verticalConfig(String frPrefix, String enPrefix, List<String> popular,
            List<AttributeConfig> attributes) {
        VerticalConfig config = new VerticalConfig();
        ProductI18nElements fr = new ProductI18nElements();
        fr.getUrl().setPrefix(frPrefix);
        ProductI18nElements en = new ProductI18nElements();
        en.getUrl().setPrefix(enPrefix);
        config.getI18n().put("fr", fr);
        config.getI18n().put("en", en);
        config.setPopularAttributes(popular);
        config.setAttributesConfig(new AttributesConfig(attributes));
        return config;
    }

    private static AttributeConfig attribute(String key, String frSuffix, String enSuffix) {
        AttributeConfig config = new AttributeConfig();
        config.setKey(key);
        if (frSuffix != null) {
            Localisable<String, String> suffix = new Localisable<>();
            suffix.put("fr", frSuffix);
            suffix.put("en", enSuffix);
            config.setSuffix(suffix);
        }
        return config;
    }
}
