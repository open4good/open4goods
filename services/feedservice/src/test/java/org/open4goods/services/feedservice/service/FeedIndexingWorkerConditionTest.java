package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.model.datafragment.DataFragment;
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
        for (String label : List.of("GEBRAUCHT", "LIKE NEW", "A")) {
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
        Map<String, String> mixed = row("condition", "GEBRAUCHT");
        mixed.put("etat", "reconditionné");
        assertThat(parse(config(ProductCondition.NEW), mixed).getProductState()).isEqualTo(ProductCondition.OCCASION);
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
        assertThatThrownBy(() -> parse(config, row("additional", "Etat:Gebraucht")))
                .isInstanceOf(FeedIndexingWorker.UnknownConditionException.class);
    }

    /**
     * The currency column of the row is used when it is a supported currency, the configured one otherwise.
     */
    @Test
    void readsTheCurrencyColumnAndFallsBackToTheConfiguredCurrency() throws Exception {
        DataSourceProperties config = config(ProductCondition.NEW);
        assertThat(parse(config, row("currency", "USD")).getPrice().getCurrency()).isEqualTo(Currency.USD);
        assertThat(parse(config, row("currency", "eur")).getPrice().getCurrency()).isEqualTo(Currency.EUR);
        // GBP is not a supported currency: no conversion, the configured currency stays
        assertThat(parse(config, row("currency", "GBP")).getPrice().getCurrency()).isEqualTo(Currency.EUR);
        assertThat(parse(config, row()).getPrice().getCurrency()).isEqualTo(Currency.EUR);
    }

    private DataFragment parse(DataSourceProperties config, Map<String, String> row) throws Exception {
        FeedIndexingWorker worker = new FeedIndexingWorker(mock(FeedIndexingService.class), completionService,
                mock(DataFragmentIndexer.class), 0, "target/logs", mock(RemoteFileCachingService.class));
        return worker.parseCsvLine(config, row, "shop.fr", LOGGER, "https://example.com/feed.csv");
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
