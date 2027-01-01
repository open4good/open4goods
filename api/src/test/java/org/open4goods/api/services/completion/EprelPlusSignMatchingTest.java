package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.matching;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.product;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.service;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.vertical;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.EprelMatchMetrics;
import org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.FrozenEprelSearchService;
import org.open4goods.api.services.completion.PlusSignMatcher.Reading;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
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
        assertThat(PlusSignMatcher.read("kg39", "Bosch", List.of(title), List.of())).isEqualTo(reading);
    }

    private static String eprelOf(Product product) {
        return eprelOf(product, matching(p -> {}));
    }

    private static String eprelOf(Product product, EprelMatchingProperties matching) {
        service(matching, new FrozenEprelSearchService(RECORDS)).processProduct(vertical(TABLETS), product);
        return product.getExternalIds().getEprel();
    }

    private static EprelProduct record(String number, String supplier, String model) {
        return EprelTitleReferenceMatchingTest.record(number, supplier, model, TABLETS, Long.valueOf(number));
    }
}
