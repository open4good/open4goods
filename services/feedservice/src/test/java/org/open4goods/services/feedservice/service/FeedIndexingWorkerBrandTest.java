package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.price.Currency;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tests the brand and category mapping of Awin rows in {@link FeedIndexingWorker} (GOU-2991).
 */
class FeedIndexingWorkerBrandTest {

    private static final Logger LOGGER = LoggerFactory.getLogger(FeedIndexingWorkerBrandTest.class);

    /**
     * A ManoMano row with an empty {@code brand_name} must not take the advertiser name ({@code merchant_name}) as
     * brand: the brand stays absent.
     *
     * @throws Exception when parsing fails
     */
    @Test
    void doesNotUseMerchantNameAsBrand() throws Exception {
        DataFragment fragment = worker().parseCsvLine(awinConfig(), manoManoRow("", ""), "ManoMano FR", LOGGER,
                "https://example.com/feed.csv.gz");

        assertThat(fragment.getReferentielAttributes()).doesNotContainKey(ReferentielKey.BRAND);
        assertThat(fragment.getReferentielAttributes()).containsEntry(ReferentielKey.GTIN, "4242005346158");
        assertThat(fragment.getCategory()).isNull();
    }

    /**
     * A ManoMano row with a brand and a category keeps both.
     *
     * @throws Exception when parsing fails
     */
    @Test
    void keepsBrandAndCategoryOfTheRow() throws Exception {
        DataFragment fragment = worker().parseCsvLine(awinConfig(),
                manoManoRow("Bosch", "Electroménager > Gros électroménager > Lave-linge"), "ManoMano FR", LOGGER,
                "https://example.com/feed.csv.gz");

        assertThat(fragment.getReferentielAttributes()).containsEntry(ReferentielKey.BRAND, "Bosch");
        assertThat(fragment.getCategory()).contains("LAVE-LINGE");
    }

    private static FeedIndexingWorker worker() {
        return new FeedIndexingWorker(mock(FeedIndexingService.class), mock(DataFragmentCompletionService.class),
                mock(DataFragmentIndexer.class), 0, "target/logs", mock(RemoteFileCachingService.class));
    }

    /**
     * Mirrors the referentiel and price mapping of the Awin {@code defaultCsvProperties}.
     */
    private static DataSourceProperties awinConfig() {
        CsvDataSourceProperties csv = new CsvDataSourceProperties();
        csv.getReferentiel().put(ReferentielKey.BRAND, new LinkedHashSet<>(List.of("brand_name", "brand")));
        csv.getReferentiel().put(ReferentielKey.MODEL, new LinkedHashSet<>(List.of("mpn")));
        csv.getReferentiel().put(ReferentielKey.GTIN, new LinkedHashSet<>(List.of("ean", "gtin", "product_GTIN")));
        csv.setPrice(new LinkedHashSet<>(List.of("search_price")));
        csv.setCurrency(Currency.EUR);
        DataSourceProperties config = new DataSourceProperties();
        config.setCsvDatasource(csv);
        return config;
    }

    /**
     * Anonymised ManoMano FR Awin row, shaped as the indexed fragments of GOU-2991.
     */
    private static Map<String, String> manoManoRow(String brand, String category) {
        Map<String, String> row = new HashMap<>();
        row.put("aw_deep_link", "https://www.awin1.com/pclick.php?p=1&a=1&m=1");
        row.put("aw_product_id", "45546932629");
        row.put("merchant_product_id", "233957180");
        row.put("merchant_name", "ManoMano FR");
        row.put("product_name", "Lave-linge hublot 9 kg");
        row.put("brand_name", brand);
        row.put("merchant_category", category);
        row.put("category_name", "");
        row.put("ean", "4242005346158");
        row.put("colour", "Blanc");
        row.put("currency", "EUR");
        row.put("search_price", "499.99");
        return row;
    }
}
