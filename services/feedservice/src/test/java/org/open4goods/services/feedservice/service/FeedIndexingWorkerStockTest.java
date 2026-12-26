package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.config.yml.datasource.XmlFeedProperties;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tests stock parsing of Awin rows in {@link FeedIndexingWorker}.
 */
class FeedIndexingWorkerStockTest {

    private static final Logger LOGGER = LoggerFactory.getLogger(FeedIndexingWorkerStockTest.class);

    /**
     * Back Market publishes {@code search_price=1} on out-of-stock rows, with an
     * empty {@code in_stock} and a non-zero {@code stock_quantity}. The row must be
     * flagged out of stock so price aggregation ignores the placeholder price.
     *
     * @throws Exception when parsing fails
     */
    @Test
    void flagsBackMarketOutOfStockRow() throws Exception {
        DataFragment fragment = worker().parseCsvLine(awinConfig(), backMarketRow("out of stock"), "backmarket.fr",
                LOGGER, "https://example.com/feed.csv.gz");

        assertThat(fragment.getInStock()).isEqualTo(InStock.OUTOFSTOCK);
        assertThat(fragment.getQuantityInStock()).isEqualTo(10);
        assertThat(fragment.getProductState()).isEqualTo(ProductCondition.OCCASION);
        assertThat(fragment.getPrice().getPrice()).isEqualTo(1.0);
    }

    /**
     * Verifies an in-stock Back Market row stays in stock.
     *
     * @throws Exception when parsing fails
     */
    @Test
    void keepsBackMarketInStockRow() throws Exception {
        DataFragment fragment = worker().parseCsvLine(awinConfig(), backMarketRow("in stock"), "backmarket.fr",
                LOGGER, "https://example.com/feed.csv.gz");

        assertThat(fragment.getInStock()).isEqualTo(InStock.INSTOCK);
    }

    /**
     * GOU-4896: a row is in stock only when it says so, by its availability or, without a recognised one, by its
     * quantity. {@code null} is an absent column.
     *
     * @throws Exception when parsing fails
     */
    @ParameterizedTest(name = "availability {0}, quantity {1} -> {2}")
    @CsvSource(nullValues = "null", value = {
            "'', null, UNKNOWN",
            "null, null, UNKNOWN",
            "sur devis, null, UNKNOWN",
            "1, null, INSTOCK",
            "0, null, OUTOFSTOCK",
            "null, 3, INSTOCK",
            "'', 0, OUTOFSTOCK",
            "null, beaucoup, UNKNOWN",
            "'', -1, UNKNOWN",
            "null, -1, UNKNOWN",
            "in stock, -1, INSTOCK",
            "disponible, null, INSTOCK",
            // GOU-5306: a feed cannot announce the presumed stock itself
            "PRESUMED, null, UNKNOWN",
            "presumed, -1, UNKNOWN",
            "rupture, -1, OUTOFSTOCK",
            "backorder, 10, UNKNOWN",
            "https://schema.org/OutOfStock, 10, OUTOFSTOCK" })
    void readsTheStockOfARow(String availability, String quantity, InStock expected) throws Exception {
        DataFragment fragment = worker().parseCsvLine(awinConfig(), stockRow(availability, quantity), "backmarket.fr",
                LOGGER, "https://example.com/feed.csv.gz");

        assertThat(fragment.getInStock()).isEqualTo(expected);
        assertThat(new AggregatedPrice(fragment).getStockStatus()).isEqualTo(expected);
    }

    /**
     * GOU-4907: a quantity of -1 is no quantity, and does not become an attribute of the product either.
     *
     * @throws Exception when parsing fails
     */
    @Test
    void negativeQuantityIsNeitherAQuantityNorAnAttribute() throws Exception {
        DataFragment fragment = worker().parseCsvLine(awinConfig(), stockRow("", "-1"), "backmarket.fr", LOGGER,
                "https://example.com/feed.csv.gz");

        assertThat(fragment.getQuantityInStock()).isNull();
        assertThat(fragment.getAttributes()).extracting(Attribute::getName)
                .noneMatch(name -> name.toLowerCase().contains("quantity"));
    }

    /**
     * GOU-4896: a quantity of 0 marks the offer out of stock although its row says in stock; the fragment stays in
     * stock, so the offer is kept as before.
     *
     * @throws Exception when parsing fails
     */
    @Test
    void quantityOfZeroMarksTheOfferOutOfStockWithoutRemovingIt() throws Exception {
        DataFragment fragment = worker().parseCsvLine(awinConfig(), stockRow("in stock", "0"), "backmarket.fr",
                LOGGER, "https://example.com/feed.csv.gz");

        assertThat(fragment.getInStock()).isEqualTo(InStock.INSTOCK);
        assertThat(new AggregatedPrice(fragment).getStockStatus()).isEqualTo(InStock.OUTOFSTOCK);
    }

    /**
     * GOU-4950: a row on pre-order, by its {@code pre_order} column or by its delay, is kept with an unknown stock; an
     * announced shortage stays one. {@code null} is an absent column.
     *
     * @throws Exception when parsing fails
     */
    @ParameterizedTest(name = "in_stock {0}, pre_order {1}, delay {2}, quantity {3} -> {4}")
    @CsvSource(nullValues = "null", value = {
            "1, 1, null, null, UNKNOWN",
            "1, true, null, null, UNKNOWN",
            "1, YES, null, null, UNKNOWN",
            "0, 1, null, null, OUTOFSTOCK",
            "1, '', null, null, INSTOCK",
            "1, 0, null, null, INSTOCK",
            "1, no, null, null, INSTOCK",
            "1, null, null, null, INSTOCK",
            "0, '', null, null, OUTOFSTOCK",
            "null, 1, null, null, UNKNOWN",
            // The quantity settles the stock of a row without availability: a pre-order does not become in stock
            "null, 1, null, 3, UNKNOWN",
            "null, 1, null, 0, OUTOFSTOCK",
            "null, 0, null, 3, INSTOCK",
            "1, 1, null, 10, UNKNOWN",
            "1, null, En pré-commande, null, UNKNOWN",
            "1, '', Précommande : 3 semaines, null, UNKNOWN",
            "null, null, En pré-commande, 3, UNKNOWN",
            "0, null, En pré-commande, null, OUTOFSTOCK",
            "1, null, Expédié sous 24h, null, INSTOCK",
            // Availability PREORDER is unchanged
            "PREORDER, 1, null, null, OUTOFSTOCK" })
    void readsAPreOrderAsUnknownStock(String inStock, String preOrder, String delay, String quantity, InStock expected)
            throws Exception {
        Map<String, String> row = stockRow(inStock, quantity);
        row.put("pre_order", preOrder);
        row.put("delivery_time", delay);
        row.values().removeIf(Objects::isNull);

        DataFragment fragment = worker().parseCsvLine(awinConfig(), row, "shop.example", LOGGER,
                "https://example.com/feed.csv.gz");

        assertThat(fragment.getInStock()).isEqualTo(expected);
        assertThat(new AggregatedPrice(fragment).getStockStatus()).isEqualTo(expected);
    }

    /**
     * GOU-5189: a row in stock by its first stock column and out of stock by another one contradicts itself: its stock
     * is unknown, whatever its quantity, and the offer is kept. {@code null} is an absent column.
     *
     * @throws Exception when parsing fails
     */
    @ParameterizedTest(name = "availability {0}, in_stock {1}, quantity {2} -> {3}")
    @CsvSource(nullValues = "null", value = {
            "1, 0, null, UNKNOWN",
            "1, 0, 3, UNKNOWN",
            "1, 6, null, INSTOCK",
            "0, 6, null, OUTOFSTOCK",
            "1, null, null, INSTOCK",
            "1, '', null, INSTOCK",
            "1, sur devis, null, INSTOCK",
            "1, backorder, null, INSTOCK" })
    void readsAContradictedStockAsUnknown(String availability, String inStock, String quantity, InStock expected)
            throws Exception {
        DataSourceProperties config = awinConfig();
        config.getCsvDatasource().setInStock(new LinkedHashSet<>(List.of("availability", "in_stock")));
        Map<String, String> row = stockRow(null, quantity);
        row.put("availability", availability);
        row.put("in_stock", inStock);
        row.values().removeIf(Objects::isNull);

        DataFragment fragment = worker().parseCsvLine(config, row, "shop.example", LOGGER,
                "https://example.com/feed.csv.gz");

        assertThat(fragment.getInStock()).isEqualTo(expected);
        assertThat(new AggregatedPrice(fragment).getStockStatus()).isEqualTo(expected);
    }

    /**
     * GOU-5189: the Kwanko XML feed of Boulanger says available on every product, with the real stock in
     * {@code in_stock} (0, 6, then absent in the sample).
     *
     * @throws Exception when reading or parsing fails
     */
    @Test
    void readsTheContradictedStockOfTheBoulangerXmlFeed() throws Exception {
        DataSourceProperties config = new DataSourceProperties();
        config.setCsvDatasource(new CsvDataSourceProperties());
        KwankoFeedService.applyKwankoXmlDefaults(config);

        List<InStock> stocks = new ArrayList<>();
        try (InputStream input = getClass().getResourceAsStream("/kwanko/boulanger-sample.xml");
                XmlFeedReader reader = new XmlFeedReader(input, new XmlFeedProperties())) {
            while (reader.hasNext()) {
                stocks.add(worker().parseCsvLine(config, reader.next(), "Boulanger", LOGGER, "Boulanger").getInStock());
            }
        }

        assertThat(stocks).containsExactly(InStock.UNKNOWN, InStock.INSTOCK, InStock.INSTOCK);
    }

    private static FeedIndexingWorker worker() {
        return new FeedIndexingWorker(mock(FeedIndexingService.class), mock(DataFragmentCompletionService.class),
                mock(DataFragmentIndexer.class), 0, "target/logs", mock(RemoteFileCachingService.class));
    }

    /**
     * Mirrors the stock, price and condition mapping of the Awin {@code defaultCsvProperties}.
     */
    private static DataSourceProperties awinConfig() {
        CsvDataSourceProperties csv = new CsvDataSourceProperties();
        csv.setInStock(new LinkedHashSet<>(List.of("in_stock", "stock_status", "availability")));
        csv.setPrice(new LinkedHashSet<>(List.of("search_price")));
        csv.setProductState(new LinkedHashSet<>(List.of("condition")));
        csv.setCurrency(Currency.EUR);
        DataSourceProperties config = new DataSourceProperties();
        config.setCsvDatasource(csv);
        return config;
    }

    private static Map<String, String> backMarketRow(String stockStatus) {
        Map<String, String> row = new HashMap<>();
        row.put("aw_deep_link", "https://www.awin1.com/pclick.php?p=1&a=1&m=25197");
        row.put("product_name", "Galaxy A70 128 Go - Noir - Débloqué");
        row.put("brand_name", "Samsung");
        row.put("product_GTIN", "8801643871277");
        row.put("currency", "EUR");
        row.put("search_price", "1");
        row.put("rrp_price", "620");
        row.put("condition", "used");
        row.put("in_stock", "");
        row.put("stock_status", stockStatus);
        row.put("stock_quantity", "10");
        return row;
    }

    /** @return a row with the given availability and quantity, {@code null} for an absent column */
    private static Map<String, String> stockRow(String availability, String quantity) {
        Map<String, String> row = backMarketRow(availability);
        row.remove("in_stock");
        row.put("stock_quantity", quantity);
        row.values().removeIf(Objects::isNull);
        return row;
    }
}
