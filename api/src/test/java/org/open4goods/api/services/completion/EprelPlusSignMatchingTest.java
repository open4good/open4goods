package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.matching;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.product;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.service;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.vertical;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.EprelMatchMetrics;
import org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.FrozenEprelSearchService;
import org.open4goods.api.services.completion.PlusSignMatcher.Reading;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.eprelservice.config.EprelServiceProperties;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Two EPREL models that only a final "+" tells apart (GOU-5914): {@code Tab A9} and {@code Tab A9+}. Records and
 * titles of the Doogee tablets: prod (connector, 01/01/2027).
 */
class EprelPlusSignMatchingTest {

    private static final String TABLETS = "smartphonestablets20231669";

    private static final List<EprelProduct> RECORDS = List.of(
            record("2389210", "DOOGEE", "Tab E3"), record("2391842", "DOOGEE", "Tab E3+"),
            record("2389229", "DOOGEE", "Tab A9"), record("2391869", "DOOGEE", "Tab A9+"),
            record("2391862", "DOOGEE", "Tab A9 Pro"), record("2391875", "DOOGEE", "Tab A9 Pro+"),
            // Same names at another supplier.
            record("2724850", "Anyreal", "Tab A9"), record("2725125", "Anyreal", "Tab A9+"),
            // One of the two models only.
            record("2402045", "DOOGEE", "Tab E3 Max"), record("900001", "DOOGEE", "Tab T9+"),
            // Synthetic: Redmi registers codes, never these names.
            record("900002", "Redmi", "Note 15 Pro"), record("900003", "Redmi", "Note 15 Pro+"));

    private static final String DISHWASHERS = "dishwashers2019";

    private static final String FRIDGES = "refrigeratingappliances2019";

    /** EPREL records near the five appliances of GOU-5957 (connector, 01/01/2027). */
    private static final List<EprelProduct> APPLIANCES = List.of(
            record("2244456", "Miele", "G 5811 SCi Active Plus", DISHWASHERS),
            record("2244457", "Miele", "G 5811 Active Plus", DISHWASHERS),
            record("2244458", "Miele", "G 5811 SC Active Plus", DISHWASHERS),
            record("2244459", "Miele", "G 5811 SC Front Active Plus", DISHWASHERS),
            record("2244464", "Miele", "G 5811 i Active Plus", DISHWASHERS),
            record("2301762", "Miele", "G 5812 SCi Active Plus", DISHWASHERS),
            record("2301763", "Miele", "G 5812 SC Front Active Plus", DISHWASHERS),
            record("2301764", "Miele", "G 5812 SC Active Plus", DISHWASHERS),
            record("2238287", "Miele", "G 5851 SCVi Active Plus", DISHWASHERS),
            record("2238288", "Miele", "G 5851 Vi Active Plus", DISHWASHERS),
            record("2299300", "Miele", "G 5612 SCi Active", DISHWASHERS),
            record("375198", "FRIGELUX", "CUBECV40A++", FRIDGES), record("375199", "FRIGELUX", "CUBECV71A++", FRIDGES),
            record("2560329", "FRIGELUX", "CUBECV40BD", FRIDGES));

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            TABA9    | DOOGEE Tab A9 - Noir - Android 16 Tablettes 10 pouces 12 Go+ 64 Go TF 2To    | 2389229
            TABA9    | DOOGEE TABLETTE TACTILE TAB A9 + - GRIS                                      | 2391869
            TABA9    | Tablette DOOGEE Tab A9+ 11 pouces                                            | 2391869
            TABA9    | Tablette DOOGEE Tab A9 Plus 11 pouces                                        | 2391869
            TABE3    | Tablette tactile 11 pouces DOOGEE TAB E3 Android 15 32Go + 256Go ROM         | 2389210
            TABE3    | DOOGEE TABE3+ TABLETTE GRIS                                                  | 2391842
            TABA9PRO | DOOGEE Tablette Tab A9 Pro 10 Pouces Android 15 20Go+128Go Batterie 6580mAh  | 2391862
            TABA9PRO | DOOGEE TAB A9 PRO+ Tablette Android 16 36 Go+ 128 Go Tablette 11 Pouces      | 2391875
            TABA9PRO | DOOGEE TABA9PRO+ TABLETT NOIR                                                | 2391875
            TABA9    | DOOGEE Tab A9 8+256 Go Noir                                                  | 2389229
            TABA9    | Pack tablette DOOGEE Tab A9 + étui                                           | 2389229
            """)
    void theTitleTellsThePlusModel(String model, String title, String eprel) {
        assertThat(eprelOf(product("6923740279106", "DOOGEE", model, title))).isEqualTo(eprel);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Xiaomi Redmi Note 15 Pro+ 5G - 256 Go - Noir | 900003
            Redmi Note 15 Pro+5G 8+256 Go                | 900003
            Redmi Note 15 Pro 5G 8+256 Go                | 900002
            """)
    void redmiProPlus(String title, String eprel) {
        assertThat(eprelOf(product("6932554490133", "REDMI", "Note 15 Pro", title))).isEqualTo(eprel);
    }

    @Test
    void theSwitchBringsTheFormerMatchBack() {
        EprelMatchingProperties off = matching(p -> p.setPlusSignGuard(false));

        String plain = eprelOf(product("6923740268148", "DOOGEE", "TABA9", "Tablette Doogee Tab A9 64 Go"), off);
        String plus = eprelOf(product("6923740268155", "DOOGEE", "TABA9", "Tablette Doogee Tab A9+ 64 Go"), off);

        assertThat(plain).as("the titles change nothing").isEqualTo(plus);
    }

    /** GOU-5954: the logger of the guard, whose lines go to eprel-match.log, gives each decision and its vertical. */
    @Test
    void theDecisionsAreLoggedForTheEprelMatchLog() {
        VerticalConfig tablets = vertical(TABLETS);
        tablets.setId("tablets");
        Logger metricsLogger = (Logger) LoggerFactory.getLogger(EprelMatchMetrics.class);
        Logger plusSignLogger = (Logger) LoggerFactory.getLogger(EprelMatchMetrics.PLUS_SIGN_LOGGER);
        Level previous = metricsLogger.getLevel();
        metricsLogger.setLevel(Level.INFO);
        ListAppender<ILoggingEvent> events = new ListAppender<>();
        events.start();
        plusSignLogger.addAppender(events);
        try {
            EprelCompletionService service = service(matching(p -> {}), new FrozenEprelSearchService(RECORDS));
            service.processProduct(tablets,
                    product("6923740268148", "DOOGEE", "TABT9", "Tablette Doogee Tab T9 64 Go"));
            service.processProduct(tablets,
                    product("6923740268148", "Anyreal", "TABA9", "Tablette Anyreal Tab A9 64 Go"));

            assertThat(events.list).extracting(ILoggingEvent::getFormattedMessage).satisfiesExactly(
                    line -> assertThat(line).startsWith("EPREL 900001 (Tab T9+) not kept for ")
                            .endsWith(": its labels read PLAIN, no match, vertical tablets"),
                    line -> assertThat(line).startsWith("EPREL 2725125 (Tab A9+) not kept for ")
                            .endsWith(": its labels read PLAIN, replaced by 2724850, vertical tablets"));
        } finally {
            plusSignLogger.detachAppender(events);
            metricsLogger.setLevel(previous);
        }
    }

    @Test
    void nothingTellsTheTwoModelsApart() {
        assertThat(eprelOf(product("6923740268148", "DOOGEE", "TABA9", "Tablette tactile Doogee 10 pouces")))
                .as("no title names it").isNull();
        assertThat(eprelOf(product("6923740268148", "DOOGEE", "TABA9", "Doogee Tab A9 64 Go", "Doogee Tab A9+ 64 Go")))
                .as("the titles disagree").isNull();
        assertThat(eprelOf(product("6923740268148", "DOOGEE", "TABA9", "Tablette Doogee Tab A9 + 128 Go")))
                .as("a + before a quantity").isNull();
    }

    @Test
    void aReferenceWithThePlusSettlesSilentTitlesOnly() {
        Product silent = product("6923740279106", "DOOGEE", "TABA9PRO", "Tablette tactile Doogee 11 pouces");
        silent.getExternalIds().getMpn().add("TABA9PRO+");
        Product contradicted = product("6923740279106", "DOOGEE", "TABA9PRO", "Tablette Doogee Tab A9 Pro");
        contradicted.getExternalIds().getMpn().add("TABA9PRO+");

        assertThat(eprelOf(silent)).isEqualTo("2391875");
        assertThat(eprelOf(contradicted)).isNull();
    }

    @Test
    void oneRegisteredModelOnly() {
        assertThat(eprelOf(product("6923740268148", "DOOGEE", "TABE3MAX", "Tablette tactile Doogee")))
                .as("no + model to take it for").isEqualTo("2402045");
        assertThat(eprelOf(product("6923740268148", "DOOGEE", "TABE3MAX", "Tablette Doogee Tab E3 Max+")))
                .as("the + model is not registered").isNull();
        assertThat(eprelOf(product("6923740268148", "DOOGEE", "TABT9", "Tablette Doogee Tab T9 64 Go")))
                .as("the model without + is not registered").isNull();
        assertThat(eprelOf(product("6923740268148", "DOOGEE", "TABT9", "Tablette tactile Doogee")))
                .as("nothing says +").isNull();
    }

    @Test
    void theOtherModelIsTheOneOfTheSameSupplier() {
        assertThat(eprelOf(product("6923740268148", "Anyreal", "TABA9", "Tablette Anyreal Tab A9+ 64 Go")))
                .isEqualTo("2725125");
    }

    @Test
    void theGtinIsNotDiscussed() {
        EprelProduct byGtin = record("2391869", "DOOGEE", "Tab A9+");
        byGtin.setNumericGtin(6923740268148L);

        Product product = product("6923740268148", "DOOGEE", "TABA9", "Tablette Doogee Tab A9 64 Go");
        service(matching(p -> {}), new FrozenEprelSearchService(List.of(byGtin, RECORDS.get(2))))
                .processProduct(vertical(TABLETS), product);

        assertThat(product.getExternalIds().getEprel()).isEqualTo("2391869");
    }

    @Test
    void theUnitsOfASplitSystemAreNotANameWithAPlus() {
        EprelProduct split = EprelTitleReferenceMatchingTest.record("900010", "Mitsubishi", "MSZ-HR25VF",
                "airconditioners", 900010L);
        Product product = product("4902901926808", "Mitsubishi", "MSZ-HR25VF",
                "Climatiseur Mitsubishi MSZ-HR25VF+ MUZ-HR25VF");

        service(matching(p -> {}), new FrozenEprelSearchService(List.of(split)))
                .processProduct(vertical("airconditioners"), product);

        assertThat(product.getExternalIds().getEprel()).isEqualTo("900010");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "null", textBlock = """
            Tab A9+            | true  | taba9
            DOOGEE Tab A9      | false | taba9
            NEO +              | true  | neo
            C1Plus             | true  | c1
            Tab Plus (TB351FU) | false | tabplustb351fu
            KG39 A+            | false | kg39a
            KG39 A++           | false | kg39a
            Surplus            | false | surplus
            +                  | false | null
            """)
    void nameOfAModel(String model, boolean plus, String name) {
        assertThat(PlusSignMatcher.isPlus(model)).isEqualTo(plus);
        assertThat(PlusSignMatcher.name(model, "Doogee")).isEqualTo(name);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Réfrigérateur KG39 A+ inox                   | PLAIN
            Réfrigérateur KG39 plus économique           | PLAIN
            Réfrigérateur KG39 plus de 300 litres        | PLAIN
            Pack KG39+ plaque                            | UNKNOWN
            Pack KG39 + plaque                           | PLAIN
            KG39++ inox                                  | UNKNOWN
            KG39 Pro+                                    | UNKNOWN
            KG39 5G, KG39+ 5G                            | PLUS
            KG39plus                                     | PLUS
            XKG39+                                       | UNKNOWN
            """)
    void readingOfATitle(String title, Reading reading) {
        assertThat(PlusSignMatcher.read("kg39", "Bosch", List.of(title), List.of(), () -> false)).isEqualTo(reading);
    }

    /** The appliances that lost their right record in beta, titles and references of 01/01/2027 (GOU-5957). */
    static Stream<Arguments> appliances() {
        return Stream.of(
                arguments(DISHWASHERS, List.of("2244456"), appliance("4002516908432", "Miele", "G 5811 SCI ACTIVE PLUS",
                        List.of("G 5811 SCI ACTIVE P", "G5811SCIBB", "G5811SCIACTIVEPLUS", "G 5811 SCI ACTIVE"),
                        "Lave vaisselle encastrable MIELE G 5811 SCi BB", "G 5811 Sci Active Plus",
                        "Lave-vaisselle encastrable Mièle G 5811 Sci Active P",
                        "Lave-vaisselle intégré 60 cm MIELE G5811SCIBB", "G 5811 Sci Active P")),
                // No title says "Front": both records are right, the preference between equal records chooses.
                arguments(DISHWASHERS, List.of("2301763", "2301764"), appliance("4002516908456", "Miele",
                        "G 5812 ACTIVEP BLANC", List.of("G 5812 SC BLANC", "G 5812 SC"), "G 5812 ActiveP blanc",
                        "Lave-vaisselle pose libre MIELE G 5812 SC", "G 5812 SC Blanc")),
                arguments(DISHWASHERS, List.of("2301762"), appliance("4002516908470", "Miele", "G 5812 SCI ACTIVE PLUS",
                        List.of("G5812SCIACTIVEPLUS", "G5812SCINR", "G 5812 SCI ACTIVE P"), "G 5812 SCi Active Plus",
                        "Lave vaisselle encastrable MIELE G 5812 SCi NR", "G 5812 SCi Active P Noir",
                        "Lave-vaisselle encastrable Miele G 5812 SCi Active P Noir")),
                arguments(DISHWASHERS, List.of("2238287"), appliance("4002516908494", "Miele",
                        "G 5851 SCVI ACTIVE PLUS", List.of("G5851SCVI", "G5851SCVIACTIVEPLUS", "G 5851 SCVI ACTIVE P"),
                        "Lave vaisselle encastrable MIELE G 5851 SCVi", "G 5851 SCVi Active Plus",
                        "G 5851 SCVi Active P", "Lave-vaisselle encastrable Miele G 5851 SCVi Active P")),
                arguments(FRIDGES, List.of("375198"), appliance("3541361311123", "Frigelux", "CUBECV40A",
                        List.of("CUBECV40", "ZF1865419_4038507003749"), "Frigelux - Congélateur Armoire Cubecv40a+",
                        "Frigelux CUBECV40A++ - Blanc", "CUBE CV 40 A++ - Congélateur - vertical",
                        "Frigelux - Congélateur Armoire CUBECV40A+")));
    }

    @ParameterizedTest
    @MethodSource("appliances")
    void theRightRecordOfAnApplianceIsKept(String group, List<String> accepted, Product product) {
        assertThat(eprelOf(product, group, APPLIANCES)).isIn(accepted);
    }

    /** The titles hold the name without "Plus": not the case of a name that no label holds. */
    @Test
    void aNameWrittenWithoutThePlusStillRefusesThePlusRecord() {
        Product blackview = product("9331924330760", "BLACKVIEW", "BV6200 PLUS", "Blackview BV6200 6Go/128Go");
        blackview.getAkaModels().add("BV6200");

        assertThat(eprelOf(blackview, TABLETS, List.of(record("2378044", "Blackview", "BV6200 Plus")))).isNull();
    }

    @Test
    void aNameNoLabelHoldsKeepsThePlusRecordUnlessBothModelsAreRegistered() {
        EprelProduct plus = record("2301764", "Miele", "G 5812 SC Active Plus", DISHWASHERS);
        // Synthetic: Miele does not register it.
        EprelProduct plain = record("900020", "Miele", "G 5812 SC Active", DISHWASHERS);

        assertThat(eprelOf(product("4002516908456", "Miele", "G 5812 SC", "Miele G 5812 SC Blanc"), DISHWASHERS,
                List.of(plus))).isEqualTo("2301764");
        assertThat(eprelOf(product("4002516908456", "Miele", "G 5812 SC", "Miele G 5812 SC Blanc"), DISHWASHERS,
                List.of(plus, plain))).isNull();
    }

    @Test
    void aShortPlusIsReadOnlyForANameRegisteredWithTheWordPlus() {
        EprelProduct plain = record("2299300", "Miele", "G 5612 SCi Active", DISHWASHERS);
        EprelProduct plusWord = record("900021", "Miele", "G 5612 SCi Active Plus", DISHWASHERS);
        EprelProduct plusSign = record("900022", "Miele", "G 5612 SCi Active+", DISHWASHERS);

        assertThat(eprelOf(shortPlus(), DISHWASHERS, List.of(plain))).as("no Plus model").isEqualTo("2299300");
        assertThat(eprelOf(shortPlus(), DISHWASHERS, List.of(plain, plusSign))).as("a + model").isEqualTo("2299300");
        assertThat(eprelOf(shortPlus(), DISHWASHERS, List.of(plain, plusWord))).as("a Plus model").isEqualTo("900021");
    }

    private static Product shortPlus() {
        return product("4002516908326", "Miele", "G 5612 SCI ACTIVE", "Lave-vaisselle Miele G 5612 SCi Active P Noir");
    }

    /** A tablet label never had a class A+: there the same ending is a name. */
    @Test
    void aFinalEnergyClassIsNotAPlusButForTabletsAndSmartphones() {
        assertThat(eprelOf(product("3541361311123", "Frigelux", "CUBECV40A", "Congélateur Frigelux CUBECV40A"), FRIDGES,
                List.of(record("900030", "Frigelux", "CUBECV40A+", FRIDGES)))).isEqualTo("900030");
        assertThat(eprelOf(product("6923740268148", "DOOGEE", "TAB5A", "Tablette Doogee Tab 5A"), TABLETS,
                List.of(record("900031", "DOOGEE", "Tab 5A+")))).isNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            CUBECV40A++               | true
            CUBECV40A+                | true
            G 6000 SC Jubilee A+++    | true
            KG39 A +                  | true
            RF190A++VCM               | false
            CUBECV40A                 | false
            Tab Ultra+                | false
            G 5812 SCi Active Plus    | false
            """)
    void formerEnergyClassOfAModel(String model, boolean energyClass) {
        assertThat(PlusSignMatcher.endsWithFormerEnergyClass(model)).isEqualTo(energyClass);
    }

    private static Product appliance(String gtin, String brand, String model, List<String> akaModels,
            String... offerNames) {
        Product product = product(gtin, brand, model, offerNames);
        product.getAkaModels().addAll(akaModels);
        return product;
    }

    private static String eprelOf(Product product, String group, List<EprelProduct> records) {
        service(matching(p -> {}), new PrefixEprelSearchService(records)).processProduct(vertical(group), product);
        return product.getExternalIds().getEprel();
    }

    /** With the prefix step of the real search, which finds {@code G 5812 SC Active Plus} for {@code G 5812 SC}. */
    private static final class PrefixEprelSearchService extends FrozenEprelSearchService {

        PrefixEprelSearchService(List<EprelProduct> records) {
            super(records);
        }

        @Override
        public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
            List<EprelProduct> results = super.search(gtin, models, eprelCategories);
            if (!results.isEmpty()) {
                return results;
            }
            EprelServiceProperties properties = new EprelServiceProperties();
            return ProductModelCandidateHelper.sanitise(models, properties.getExcludeIfSpaces(),
                    properties.getMinAlnumLength()).stream()
                    .map(model -> searchByModelPrefix(model, eprelCategories)).filter(found -> !found.isEmpty())
                    .findFirst().orElseGet(ArrayList::new);
        }
    }

    private static String eprelOf(Product product) {
        return eprelOf(product, matching(p -> {}));
    }

    private static String eprelOf(Product product, EprelMatchingProperties matching) {
        service(matching, new FrozenEprelSearchService(RECORDS)).processProduct(vertical(TABLETS), product);
        return product.getExternalIds().getEprel();
    }

    private static EprelProduct record(String number, String supplier, String model) {
        return record(number, supplier, model, TABLETS);
    }

    private static EprelProduct record(String number, String supplier, String model, String group) {
        return EprelTitleReferenceMatchingTest.record(number, supplier, model, group, Long.valueOf(number));
    }
}
