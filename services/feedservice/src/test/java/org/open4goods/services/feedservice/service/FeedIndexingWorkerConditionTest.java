package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tests the product condition and currency rules of {@link FeedIndexingWorker#parseCsvLine}.
 */
class FeedIndexingWorkerConditionTest {

    private static final Logger LOGGER = LoggerFactory.getLogger(FeedIndexingWorkerConditionTest.class);

    private final DataFragmentCompletionService completionService = mock(DataFragmentCompletionService.class);

    /**
     * A genuine but unknown condition label skips the offer: it is not given the datasource default, and it never
     * reaches the completion service which would apply that default.
     */
    @Test
    void skipsAnOfferWhoseConditionIsPresentButUnknown() {
        for (String label : List.of("ZORGLUB", "Grade A+", "A")) {
            assertThatThrownBy(() -> parse(config(ProductCondition.NEW), row("condition", label)))
                    .as(label)
                    .isInstanceOf(FeedIndexingWorker.UnknownConditionException.class);
        }
        verifyNoInteractions(completionService);
    }

    /**
     * An absent condition, or a value from another column, keeps the datasource default.
     */
    @Test
    void absentConditionKeepsTheDatasourceDefault() throws Exception {
        assertThat(parse(config(ProductCondition.NEW), row()).getProductState()).isEqualTo(ProductCondition.NEW);
        assertThat(parse(config(ProductCondition.OCCASION), row()).getProductState()).isEqualTo(ProductCondition.OCCASION);
        assertThat(parse(config(ProductCondition.OCCASION), row("condition", "")).getProductState()).isEqualTo(ProductCondition.OCCASION);
        assertThat(parse(config(ProductCondition.OCCASION), row("condition", "2500")).getProductState()).isEqualTo(ProductCondition.OCCASION);
        assertThat(parse(config(ProductCondition.OCCASION), row("condition", "OUI")).getProductState()).isEqualTo(ProductCondition.OCCASION);
    }

    /**
     * A recognised label wins over the default, and over an unknown label of another candidate column.
     */
    @Test
    void recognisedConditionWins() throws Exception {
        assertThat(parse(config(ProductCondition.NEW), row("condition", "Occasion")).getProductState()).isEqualTo(ProductCondition.OCCASION);
        assertThat(parse(config(ProductCondition.OCCASION), row("condition", "neuf")).getProductState()).isEqualTo(ProductCondition.NEW);
        Map<String, String> mixed = row("condition", "ZORGLUB");
        mixed.put("etat", "reconditionné");
        assertThat(parse(config(ProductCondition.NEW), mixed).getProductState()).isEqualTo(ProductCondition.REFURBISHED);
        // "comme neuf" is a used grade
        assertThat(parse(config(ProductCondition.NEW), row("condition", "Comme neuf")).getProductState()).isEqualTo(ProductCondition.OCCASION);
    }

    /**
     * TradeTracker gives its extra fields in a pipe-separated {@code key:value} column: a condition found there is read.
     */
    @Test
    void readsTheConditionFromTheAdditionalAttributes() throws Exception {
        DataSourceProperties config = config(ProductCondition.NEW);
        config.getCsvDatasource().setAttrs("additional");
        config.getCsvDatasource().setAttributesSplitChar("\\|");
        config.getCsvDatasource().setAttributesKeyValSplitChar(":");

        assertThat(parse(config, row("additional", "Color:Black|Condition:Used")).getProductState()).isEqualTo(ProductCondition.OCCASION);
        assertThat(parse(config, row("additional", "Color:Black")).getProductState()).isEqualTo(ProductCondition.NEW);
        assertThatThrownBy(() -> parse(config, row("additional", "Etat:Zorglub")))
                .isInstanceOf(FeedIndexingWorker.UnknownConditionException.class);
    }

    /**
     * A price in another valid ISO currency than the datasource one skips the offer (no conversion exists), whereas
     * a blank, same or garbage currency value keeps the configured currency.
     */
    @Test
    void skipsOffersPricedInAForeignCurrency() throws Exception {
        DataSourceProperties config = config(ProductCondition.NEW);
        for (String foreign : List.of("USD", "gbp", " GBP ")) {
            assertThatThrownBy(() -> parse(config, row("currency", foreign))).as(foreign)
                    .isInstanceOf(FeedIndexingWorker.ForeignCurrencyException.class);
        }
        assertThat(parse(config, row("currency", "eur")).getPrice().getCurrency()).isEqualTo(Currency.EUR);
        assertThat(parse(config, row("currency", "\u20ac")).getPrice().getCurrency()).isEqualTo(Currency.EUR);
        assertThat(parse(config, row("currency", "Euros")).getPrice().getCurrency()).isEqualTo(Currency.EUR);
        assertThat(parse(config, row("currency", "")).getPrice().getCurrency()).isEqualTo(Currency.EUR);
        assertThat(parse(config, row("currency", "not a currency")).getPrice().getCurrency()).isEqualTo(Currency.EUR);
        assertThat(parse(config, row()).getPrice().getCurrency()).isEqualTo(Currency.EUR);
    }

    /**
     * Without a condition and with a NEW default, the utm_campaign of a TradeTracker url marks used goods (mobile24
     * case): raw merchant url, and tracking link whose u= target is encoded once, twice or not at all.
     */
    @Test
    void utmCampaignMarksUsedOffersWhenNoConditionIsGiven() throws Exception {
        String mobile24 = "https://www.mobile24.fr/p/galaxy?utm_source=tt&utm_campaign=T%C3%A9l%C3%A9phones_d%27occasion&utm_medium=cpc";
        assertThat(parse(tradeTracker(), urlRow(mobile24)).getProductState()).isEqualTo(ProductCondition.OCCASION);
        assertThat(parse(tradeTracker(), urlRow("https://x.fr/p?utm_campaign=T%C3%A9l%C3%A9phones+reconditionn%C3%A9s"))
                .getProductState()).isEqualTo(ProductCondition.OCCASION);
        // tracking link: u= not encoded, encoded once, encoded twice
        String tracking = "https://tc.tradetracker.net/?c=1&m=2&a=3&u=";
        assertThat(parse(tradeTracker(), urlRow(tracking + mobile24)).getProductState()).isEqualTo(ProductCondition.OCCASION);
        String once = URLEncoder.encode(mobile24, StandardCharsets.UTF_8);
        assertThat(parse(tradeTracker(), urlRow(tracking + once)).getProductState()).isEqualTo(ProductCondition.OCCASION);
        String twice = URLEncoder.encode(once, StandardCharsets.UTF_8);
        assertThat(parse(tradeTracker(), urlRow(tracking + twice)).getProductState()).isEqualTo(ProductCondition.OCCASION);
        // negatives: other campaign (also behind a tracking link), no campaign, campaign param of another name
        assertThat(parse(tradeTracker(), urlRow("https://x.fr/p?utm_campaign=soldes_ete")).getProductState())
                .isEqualTo(ProductCondition.NEW);
        assertThat(parse(tradeTracker(), urlRow(tracking + URLEncoder.encode("https://x.fr/p?utm_campaign=soldes_ete",
                StandardCharsets.UTF_8))).getProductState()).isEqualTo(ProductCondition.NEW);
        assertThat(parse(tradeTracker(), urlRow("https://x.fr/p")).getProductState()).isEqualTo(ProductCondition.NEW);
        assertThat(parse(tradeTracker(), urlRow("https://x.fr/p?my_utm_campaign=occasion")).getProductState())
                .isEqualTo(ProductCondition.NEW);
        // a condition given by the line wins
        Map<String, String> withNew = urlRow(mobile24);
        withNew.put("condition", "neuf");
        assertThat(parse(tradeTracker(), withNew).getProductState()).isEqualTo(ProductCondition.NEW);
    }

    /**
     * GOU-4580: without any condition on the line, a name that announces a refurbished item gives REFURBISHED, whatever
     * the default of the datasource. "Comme neuf" alone, or a battery reconditioner, keeps that default.
     */
    @Test
    void refurbishedNameMarksTheOfferWhenNoConditionIsGiven() throws Exception {
        String name = "TV Tcl 65P635 165 cm Reconditionné";
        assertThat(parse(config(ProductCondition.NEW), nameRow(name)).getProductState()).isEqualTo(ProductCondition.REFURBISHED);
        assertThat(parse(config(ProductCondition.OCCASION), nameRow(name)).getProductState())
                .isEqualTo(ProductCondition.REFURBISHED);
        // a value of another column is no condition
        assertThat(parse(config(ProductCondition.NEW), nameRow(name, "condition", "N/A")).getProductState())
                .isEqualTo(ProductCondition.REFURBISHED);
        for (String other : List.of("iPhone 12 64 Go comme neuf", "Reconditionneur de batterie 12V", "iPhone 12 non reconditionné")) {
            assertThat(parse(config(ProductCondition.NEW), nameRow(other)).getProductState()).as(other)
                    .isEqualTo(ProductCondition.NEW);
            assertThat(parse(config(ProductCondition.OCCASION), nameRow(other)).getProductState()).as(other)
                    .isEqualTo(ProductCondition.OCCASION);
        }
    }

    /**
     * GOU-4580: a used condition given by the line, in a column or a key:value attribute, wins over the name (a NEW one
     * does not: see {@link #refurbishedNameWinsOverANewConditionOfTheLine}), and a condition
     * present but unknown still skips the offer.
     */
    @Test
    void conditionOfTheLineWinsOverTheName() throws Exception {
        String name = "TV Tcl 65P635 165 cm Reconditionné";
        assertThat(parse(config(ProductCondition.NEW), nameRow(name, "condition", "occasion")).getProductState())
                .isEqualTo(ProductCondition.OCCASION);
        DataSourceProperties withAttributes = config(ProductCondition.NEW);
        withAttributes.getCsvDatasource().setAttrs("additional");
        withAttributes.getCsvDatasource().setAttributesSplitChar("\\|");
        withAttributes.getCsvDatasource().setAttributesKeyValSplitChar(":");
        assertThat(parse(withAttributes, nameRow(name, "additional", "Color:Black|Condition:Used")).getProductState())
                .isEqualTo(ProductCondition.OCCASION);
        assertThatThrownBy(() -> parse(config(ProductCondition.NEW), nameRow(name, "condition", "ZORGLUB")))
                .isInstanceOf(FeedIndexingWorker.UnknownConditionException.class);
    }

    /**
     * GOU-4804: a name that announces a refurbished item wins over a NEW condition read on the line (fnac.com, darty.com),
     * unless it says "neuf ou reconditionné" or denies it; an OCCASION or REFURBISHED condition is left as it is.
     */
    @Test
    void refurbishedNameWinsOverANewConditionOfTheLine() throws Exception {
        for (String name : List.of("TV LED Tcl 55C636 139 cm 4K UHD Reconditionné",
                "Réfrigérateur combiné Beko B5RCNE405LXP Inox Reconditionné")) {
            for (ProductCondition defaultCondition : List.of(ProductCondition.NEW, ProductCondition.OCCASION)) {
                assertThat(parse(config(defaultCondition), nameRow(name, "condition", "neuf")).getProductState()).as(name)
                        .isEqualTo(ProductCondition.REFURBISHED);
            }
        }
        // the name does not choose, or is denied: the line stays NEW
        for (String name : List.of("Smartphone Samsung Galaxy S21 Neuf ou reconditionné", "iPhone 12 non reconditionné")) {
            assertThat(parse(config(ProductCondition.NEW), nameRow(name, "condition", "neuf")).getProductState()).as(name)
                    .isEqualTo(ProductCondition.NEW);
        }
        // a used condition on the line does not change
        assertThat(parse(config(ProductCondition.NEW), nameRow("TV LED Tcl 55C636 Reconditionné", "condition", "occasion"))
                .getProductState()).isEqualTo(ProductCondition.OCCASION);
        assertThat(parse(config(ProductCondition.NEW), nameRow("TV LED Tcl 55C636 Reconditionné", "condition", "reconditionné"))
                .getProductState()).isEqualTo(ProductCondition.REFURBISHED);
        // no indicator in the name
        assertThat(parse(config(ProductCondition.NEW), nameRow("TV LED Tcl 55C636 139 cm 4K UHD", "condition", "neuf"))
                .getProductState()).isEqualTo(ProductCondition.NEW);
        // a NEW read from a key:value attribute is a NEW read too
        DataSourceProperties withAttributes = config(ProductCondition.NEW);
        withAttributes.getCsvDatasource().setAttrs("additional");
        withAttributes.getCsvDatasource().setAttributesSplitChar("\\|");
        withAttributes.getCsvDatasource().setAttributesKeyValSplitChar(":");
        assertThat(parse(withAttributes, nameRow("TV LED Tcl 55C636 Reconditionné", "additional", "Condition:New"))
                .getProductState()).isEqualTo(ProductCondition.REFURBISHED);
    }

    /**
     * GOU-4804: the refurbished_over_new_state counter is distinct from refurbished_from_name, counts valid offers only,
     * and ignores a line that keeps its NEW condition.
     */
    @Test
    void overNewStateCounterIsDistinctAndCountsValidOffersOnly() throws Exception {
        FeedIndexingWorker worker = worker();
        String name = "TV LED Tcl 55C636 139 cm 4K UHD Reconditionné";
        worker.parseCsvLine(config(ProductCondition.NEW), nameRow(name, "condition", "neuf"), "shop.fr", LOGGER, "feed");
        assertThat(counter(worker, "refurbishedOverNewStateItems")).isEqualTo(1);
        assertThat(nameCount(worker)).isZero();

        worker.parseCsvLine(config(ProductCondition.NEW), nameRow("TV LED Tcl 55C636", "condition", "neuf"), "shop.fr", LOGGER, "feed");
        worker.parseCsvLine(config(ProductCondition.NEW), nameRow(name, "condition", "occasion"), "shop.fr", LOGGER, "feed");
        assertThat(counter(worker, "refurbishedOverNewStateItems")).isEqualTo(1);

        // no condition on the line: the name counter, not this one
        worker.parseCsvLine(config(ProductCondition.NEW), nameRow(name), "shop.fr", LOGGER, "feed");
        assertThat(counter(worker, "refurbishedOverNewStateItems")).isEqualTo(1);
        assertThat(nameCount(worker)).isEqualTo(1);

        DataSourceProperties strict = config(ProductCondition.NEW);
        strict.setValidationFields(new java.util.HashSet<>());
        assertThatThrownBy(() -> worker.parseCsvLine(strict, nameRow(name, "condition", "neuf"), "shop.fr", LOGGER, "feed"))
                .isInstanceOf(ValidationException.class);
        assertThat(counter(worker, "refurbishedOverNewStateItems")).isEqualTo(1);
    }

    /**
     * GOU-4580: the name is more precise than the utm_campaign of a TradeTracker url, and the offer is counted once.
     */
    @Test
    void refurbishedNameComesBeforeTheUtmCampaign() throws Exception {
        FeedIndexingWorker worker = worker();
        Map<String, String> row = urlRow("https://x.fr/p?utm_campaign=occasion");
        row.put("name", "iPhone 12 64 Go reconditionné");

        DataFragment fragment = worker.parseCsvLine(tradeTracker(), row, "shop.fr", LOGGER, "feed");

        assertThat(fragment.getProductState()).isEqualTo(ProductCondition.REFURBISHED);
        assertThat(nameCount(worker)).isEqualTo(1);
        assertThat(utmCount(worker)).isZero();
    }

    /**
     * GOU-4580: the refurbished_from_name counter ignores a line rejected by validation, and a datasource whose default
     * already is REFURBISHED.
     */
    @Test
    void nameCounterOnlyCountsValidOffersWhoseConditionCameFromTheName() throws Exception {
        FeedIndexingWorker worker = worker();
        worker.parseCsvLine(config(ProductCondition.NEW), nameRow("iPhone 12 reconditionné"), "shop.fr", LOGGER, "feed");
        assertThat(nameCount(worker)).isEqualTo(1);

        // validated, and the mocked completion gives no seller to the fragment
        DataSourceProperties strict = config(ProductCondition.NEW);
        strict.setValidationFields(new java.util.HashSet<>());
        assertThatThrownBy(() -> worker.parseCsvLine(strict, nameRow("iPhone 12 reconditionné"), "shop.fr", LOGGER, "feed"))
                .isInstanceOf(ValidationException.class);
        assertThat(nameCount(worker)).isEqualTo(1);

        DataFragment fragment = worker.parseCsvLine(config(ProductCondition.REFURBISHED), nameRow("iPhone 12 reconditionné"),
                "shop.fr", LOGGER, "feed");
        assertThat(fragment.getProductState()).isEqualTo(ProductCondition.REFURBISHED);
        assertThat(nameCount(worker)).isEqualTo(1);
    }

    /**
     * The utm_campaign hint is limited to TradeTracker feeds: another network with the same url stays NEW.
     */
    @Test
    void utmCampaignHintIgnoresNonTradeTrackerFeeds() throws Exception {
        String url = "https://www.mobile24.fr/p/galaxy?utm_campaign=T%C3%A9l%C3%A9phones_d%27occasion";
        assertThat(parse(config(ProductCondition.NEW), urlRow(url)).getProductState()).isEqualTo(ProductCondition.NEW);
        assertThat(parse(config(ProductCondition.NEW), urlRow("https://x.fr/p?utm_campaign=occasion")).getProductState())
                .isEqualTo(ProductCondition.NEW);
    }

    /**
     * Currency codes without meaning (X*, codes replaced by the euro) do not skip the offer: the configured one applies.
     */
    @Test
    void meaninglessCurrencyCodesKeepTheConfiguredCurrency() throws Exception {
        for (String filler : List.of("XXX", "XTS", "XAU", "FRF", "DEM", "ITL", "ESP", "BEF", "NLG", "ATS", "PTE", "FIM", "IEP",
                "GRD", "LUF")) {
            assertThat(parse(config(ProductCondition.NEW), row("currency", filler)).getPrice().getCurrency()).as(filler)
                    .isEqualTo(Currency.EUR);
        }
    }

    /**
     * Currency codes are excluded by fraction digits: XXX and metals are filler, XPF/XOF/XAF/XCD are real foreign currencies.
     */
    @Test
    void realXCurrenciesAreForeign() {
        for (String code : List.of("XPF", "XOF", "XAF", "XCD")) {
            assertThatThrownBy(() -> parse(config(ProductCondition.NEW), row("currency", code))).as(code)
                    .isInstanceOf(FeedIndexingWorker.ForeignCurrencyException.class);
        }
    }

    /**
     * Every utm_campaign occurrence is read, and a stray % does not abort the decoding.
     */
    @Test
    void utmCampaignEdgeCases() throws Exception {
        assertThat(parse(tradeTracker(), urlRow("https://x.fr/p?my_utm_campaign=x&utm_campaign=occasion")).getProductState())
                .isEqualTo(ProductCondition.OCCASION);
        assertThat(parse(tradeTracker(), urlRow("https://x.fr/p?utm_campaign=soldes&utm_campaign=occasion")).getProductState())
                .isEqualTo(ProductCondition.OCCASION);
        assertThat(parse(tradeTracker(), urlRow("https://x.fr/p?utm_campaign=Promo_50%_occasion")).getProductState())
                .isEqualTo(ProductCondition.OCCASION);
        String tracking = "https://tc.tradetracker.net/?c=1&m=2&a=3&u=";
        assertThat(parse(tradeTracker(), urlRow(tracking + "https%3A%2F%2Fx.fr%2Fp%3Futm_campaign%3DPromo_50%25_occasion"))
                .getProductState()).isEqualTo(ProductCondition.OCCASION);
        assertThat(parse(tradeTracker(), urlRow(tracking + "https%3A%2F%2Fx.fr%2Fp%3Futm_campaign%3Dsoldes%252050%25"))
                .getProductState()).isEqualTo(ProductCondition.NEW);
    }

    /**
     * The occasion_from_utm_campaign counter ignores a line rejected by validation.
     */
    @Test
    void utmCounterIgnoresInvalidLines() throws Exception {
        FeedIndexingWorker worker = worker();
        String url = "https://x.fr/p?utm_campaign=occasion";
        worker.parseCsvLine(tradeTracker(), urlRow(url), "shop.fr", LOGGER, "feed");
        assertThat(utmCount(worker)).isEqualTo(1);
        DataSourceProperties strict = tradeTracker();
        strict.setValidationFields(new java.util.HashSet<>());
        try {
            worker.parseCsvLine(strict, urlRow(url), "shop.fr", LOGGER, "feed");
        } catch (Exception expected) {
            // validation failure
        }
        assertThat(utmCount(worker)).isEqualTo(1);
    }

    private static int utmCount(FeedIndexingWorker worker) throws Exception {
        return counter(worker, "occasionFromUtmItems");
    }

    private static int nameCount(FeedIndexingWorker worker) throws Exception {
        return counter(worker, "refurbishedFromNameItems");
    }

    private static int counter(FeedIndexingWorker worker, String name) throws Exception {
        java.lang.reflect.Field field = FeedIndexingWorker.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.getInt(worker);
    }

    private static DataSourceProperties tradeTracker() {
        DataSourceProperties config = config(ProductCondition.NEW);
        config.setUsedFromUtmCampaign(true);
        return config;
    }

    /**
     * Attribute names are compared like CSV headers: PRODUCT_CONDITION matches, a bare "state" does not.
     */
    @Test
    void attributeFallbackComparesNamesLikeCsvHeaders() throws Exception {
        DataSourceProperties config = config(ProductCondition.NEW);
        config.getCsvDatasource().setAttrs("additional");
        config.getCsvDatasource().setAttributesSplitChar("\\|");
        config.getCsvDatasource().setAttributesKeyValSplitChar(":");
        assertThat(parse(config, row("additional", "PRODUCT_CONDITION:Occasion")).getProductState()).isEqualTo(ProductCondition.OCCASION);
        assertThat(parse(config, row("additional", "Item condition:Refurbished")).getProductState()).isEqualTo(ProductCondition.REFURBISHED);
        assertThat(parse(config, row("additional", "State:Gebraucht")).getProductState()).isEqualTo(ProductCondition.NEW);
    }

    private static Map<String, String> urlRow(String url) {
        Map<String, String> row = row();
        row.put("productURL", url);
        return row;
    }

    private static Map<String, String> nameRow(String name, String... extra) {
        Map<String, String> row = row(extra);
        row.put("name", name);
        return row;
    }

    private FeedIndexingWorker worker() {
        return new FeedIndexingWorker(mock(FeedIndexingService.class), completionService,
                mock(DataFragmentIndexer.class), 0, "target/logs", mock(RemoteFileCachingService.class));
    }

    private DataFragment parse(DataSourceProperties config, Map<String, String> row) throws Exception {
        return worker().parseCsvLine(config, row, "shop.fr", LOGGER, "https://example.com/feed.csv");
    }

    private static DataSourceProperties config(ProductCondition defaultCondition) {
        CsvDataSourceProperties csv = new CsvDataSourceProperties();
        csv.setPrice(new LinkedHashSet<>(List.of("price")));
        csv.setCurrency(Currency.EUR);
        DataSourceProperties config = new DataSourceProperties();
        config.setCsvDatasource(csv);
        config.setDefaultItemCondition(defaultCondition);
        config.setLanguage("fr");
        return config;
    }

    private static Map<String, String> row(String... extra) {
        Map<String, String> row = new HashMap<>();
        row.put("productURL", "https://shop.example/p/1");
        row.put("name", "Galaxy A70 128 Go");
        row.put("price", "199.9");
        for (int i = 0; i + 1 < extra.length; i += 2) {
            row.put(extra[i], extra[i + 1]);
        }
        return row;
    }
}
