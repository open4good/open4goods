package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.dataformat.csv.CsvSchema;

import com.sun.net.httpserver.HttpServer;

/**
 * Ensures {@link FeedIndexingWorker} never writes a feed URL, which can carry an API key as a path segment (Effinity
 * {@code apiv3/{key}/...}, Awin), in its logs, read journal or health details.
 */
class FeedIndexingWorkerTest {

    private static final String SECRET = "secret-key";

    private static final String FEED_PATH = "/apiv3/" + SECRET + "/feed.csv";

    @TempDir
    Path tempDir;

    private static final List<String> CAPTURED_LOGGERS = List.of("org.open4goods", "feed-indexing-worker-test");

    private HttpServer server;

    private FeedIndexingService csvService;

    private ListAppender<ILoggingEvent> appender;

    private final Map<Logger, Level> previousLevels = new LinkedHashMap<>();

    /** Download of {@code /slow/} requested. */
    private final CountDownLatch slowRequested = new CountDownLatch(1);

    /** Lets the download of {@code /slow/} answer. */
    private final CountDownLatch slowReleased = new CountDownLatch(1);

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            if (!FEED_PATH.equals(exchange.getRequestURI().getPath())) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            byte[] body = "name;price\nproduct without url;12.5\n".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        // A download that hangs until the test releases it, as a feed of 2 GB still downloading
        server.createContext("/slow/", exchange -> {
            slowRequested.countDown();
            try {
                slowReleased.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] body = "name;price\nproduct without url;12.5\n".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        // A feed with a recognised, an absent and two unknown conditions
        server.createContext("/cond/", exchange -> {
            byte[] body = ("name;price;productURL;condition\n"
                    + "a;10;https://shop.example/a;occasion\n"
                    + "b;11;https://shop.example/b;\n"
                    + "c;12;https://shop.example/c;ZORGLUB\n"
                    + "d;13;https://shop.example/d;zorglub\n"
                    + "e;14;https://shop.example/e;A\n").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        // A feed without condition column, two of its names announce a refurbished item
        server.createContext("/refurbished/", exchange -> {
            byte[] body = ("name;price;productURL\n"
                    + "TV Tcl 65P635 165 cm Reconditionné;10;https://shop.example/a\n"
                    + "TV Tcl 58P635 146 cm (Renewed);11;https://shop.example/b\n"
                    + "Reconditionneur de batterie;12;https://shop.example/c\n").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        // A Shopify product export: a priced row, a row without price holding a 10 kB cell, then a priced row whose
        // title_tag is empty while its multi-line neighbour is filled
        server.createContext("/shopify/", exchange -> {
            byte[] body = ("ID,Handle,URL,Variant SKU,Variant Barcode,Variant Price,Variant Compare At Price,Metafield: details.large [string],"
                    + "Metafield: title_tag [multi_line_text_field],Metafield: title_tag [string]\n"
                    + "1,parasol,https://shop.example/parasol,222722,3760313249233,1079.90,1299.90,Parasol,Texte voisin,Parasol déporté 3 x 4 m\n"
                    + "2,table,https://shop.example/table,222723,3701741538728,,," + "x".repeat(10_000) + ",,\n"
                    + "3,banc,https://shop.example/banc,222724,3701741507403,89.90,,Banc,Texte voisin,\n")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        // Stock, pre-order and delay columns of a feed read with the default column names
        server.createContext("/preorder/", exchange -> {
            byte[] body = ("name;price;productURL;in_stock;pre_order;delivery_time;colour\n"
                    + "a;10;https://shop.example/a;1;1;Expédié sous 5 j;red\n"
                    + "b;11;https://shop.example/b;1;0;En stock sous 3 à 6 semaines;red\n"
                    + "c;12;https://shop.example/c;1;;En pré-commande;red\n"
                    + "d;13;https://shop.example/d;0;1;Livré sous 3 sem.;red\n").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();

        csvService = mock(FeedIndexingService.class);
        Logger dedicatedLogger = (Logger) LoggerFactory.getLogger("feed-indexing-worker-test");
        when(csvService.createDatasourceLogger(anyString(), any(), anyString())).thenReturn(dedicatedLogger);

        appender = new ListAppender<>();
        appender.start();
        // Only the tested code's loggers: the root logger would also capture the JDK HTTP client traces (sun.*, jdk.*).
        for (String name : CAPTURED_LOGGERS) {
            Logger captured = (Logger) LoggerFactory.getLogger(name);
            previousLevels.put(captured, captured.getLevel());
            captured.setLevel(Level.ALL);
            captured.addAppender(appender);
        }
    }

    @AfterEach
    void tearDown() {
        previousLevels.forEach((captured, level) -> {
            captured.detachAppender(appender);
            captured.setLevel(level);
        });
        previousLevels.clear();
        slowReleased.countDown();
        server.stop(0);
    }

    /**
     * A feed whose download fails (HTTP 404, reported by the JDK with the URL as message) is logged by its label.
     */
    @Test
    void downloadFailureNeverLogsTheFeedUrl() {
        String url = baseUrl() + "/apiv3/" + SECRET + "/missing.csv";

        newWorker().fetch(datasource(url));

        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .contains("Exception while downloading feed")
                .contains(FeedIndexingWorker.loggableFeedUrl(url)));
        assertNoSecretLogged();
        assertNoSecretInFeedRead();
    }

    /**
     * A feed that cannot be parsed is logged, and reported in the health details, by its label.
     */
    @Test
    void parsingFailureNeverLogsTheFeedUrl() throws IOException {
        String url = baseUrl() + FEED_PATH;
        when(csvService.detectSchema(any(File.class), any(Charset.class))).thenThrow(new IOException("unreadable"));

        newWorker().fetch(datasource(url));

        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .contains("Critical exception while parsing CSV file"));
        ArgumentCaptor<String> broken = ArgumentCaptor.forClass(String.class);
        verify(csvService).brokenCsv(broken.capture());
        assertThat(broken.getValue()).isEqualTo(FeedIndexingWorker.loggableFeedUrl(url)).doesNotContain(SECRET);
        assertNoSecretLogged();
        assertNoSecretInFeedRead();
    }

    /**
     * Rows of a downloaded feed that fail validation are logged with the feed label.
     */
    @Test
    void rowFailuresNeverLogTheFeedUrl() throws IOException {
        String url = baseUrl() + FEED_PATH;
        when(csvService.detectSchema(any(File.class), any(Charset.class)))
                .thenReturn(CsvSchema.emptySchema().withHeader().withColumnSeparator(';'));

        newWorker().fetch(datasource(url));

        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .startsWith("STARTING FEED URL")
                .contains(FeedIndexingWorker.loggableFeedUrl(url)));
        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage()).startsWith("Done:"));
        assertNoSecretLogged();
        assertNoSecretInFeedRead();
    }

    /**
     * An {@link Error} during an import (here an {@link OutOfMemoryError} while reading the file) is logged in the feed
     * log, the run still ends with its {@code Done} line and the work file is deleted (GOU-3118).
     */
    @Test
    void errorDuringAnImportIsLoggedInTheFeedLog() throws IOException {
        String url = baseUrl() + FEED_PATH;
        when(csvService.detectSchema(any(File.class), any(Charset.class))).thenThrow(new OutOfMemoryError("test"));

        newWorker().fetch(datasource(url));

        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLoggerName()).isEqualTo("feed-indexing-worker-test");
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).contains("Critical exception while parsing CSV file");
            assertThat(event.getThrowableProxy().getClassName()).isEqualTo(OutOfMemoryError.class.getName());
        });
        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage()).startsWith("Done:"));
        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(), eq(FeedReadOutcome.FAILED), eq(0L),
                eq(0L), any());
        assertThat(tempDir.resolve("feeds")).isEmptyDirectory();
    }

    /**
     * An api shutdown during the download of a feed, the 29/11 Carrefour run (GOU-3118), is logged in the feed log
     * instead of leaving it without an error. Nothing is logged between imports.
     */
    @Test
    void shutdownDuringADownloadIsLoggedInTheFeedLog() throws Exception {
        String url = baseUrl() + "/slow/" + SECRET + "/feed.csv";
        FeedIndexingWorker worker = newWorker();
        worker.logImportInterruptedByShutdown();
        assertThat(appender.list).noneMatch(event -> event.getFormattedMessage().contains("interrupted by the api shutdown"));

        Thread fetch = new Thread(() -> worker.fetch(datasource(url)));
        fetch.start();
        assertThat(slowRequested.await(10, TimeUnit.SECONDS)).isTrue();

        worker.logImportInterruptedByShutdown();

        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLoggerName()).isEqualTo("feed-indexing-worker-test");
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage())
                    .startsWith("Feed import interrupted by the api shutdown: shop.yml - " + FeedIndexingWorker.loggableFeedUrl(url))
                    .contains("0 rows read, 0 indexed");
        });
        slowReleased.countDown();
        fetch.join(10_000);
        assertNoSecretLogged();
    }

    /**
     * The label keeps the scheme, host and port only, and stays distinct for two feeds of the same host.
     */
    @Test
    void loggableFeedUrlDropsPathAndQuery() {
        String feed = "https://api.effinity.fr/apiv3/" + SECRET + "/publisher/feed.csv?token=" + SECRET;
        String other = "https://api.effinity.fr/apiv3/" + SECRET + "/publisher/other.csv";

        assertThat(FeedIndexingWorker.loggableFeedUrl(feed))
                .startsWith("https://api.effinity.fr/<redacted> #")
                .doesNotContain(SECRET)
                .isNotEqualTo(FeedIndexingWorker.loggableFeedUrl(other));
        assertThat(FeedIndexingWorker.loggableFeedUrl(null)).isNull();
    }

    /**
     * No attribute of an indexed fragment carries the feed URL: {@code feed_url} holds the label.
     */
    @Test
    void indexedFragmentsNeverCarryTheFeedUrl() throws Exception {
        String url = baseUrl() + FEED_PATH;
        when(csvService.detectSchema(any(File.class), any(Charset.class)))
                .thenReturn(CsvSchema.emptySchema().withHeader().withColumnSeparator(';'));
        DataFragmentIndexer indexer = mock(DataFragmentIndexer.class);
        DataSourceProperties ds = datasource(url);

        newWorker(indexer).fetch(ds);

        ArgumentCaptor<DataFragment> fragments = ArgumentCaptor.forClass(DataFragment.class);
        verify(indexer).index(fragments.capture(), anyString());
        assertThat(fragments.getValue().getAttributes()).isNotEmpty().allSatisfy(attribute -> {
            assertThat(String.valueOf(attribute.getName())).doesNotContain(SECRET);
            assertThat(String.valueOf(attribute.getValue())).doesNotContain(SECRET).doesNotContain(url);
        });
        assertThat(fragments.getValue().getAttributes()).anySatisfy(attribute -> {
            assertThat(attribute.getName()).isEqualToIgnoringCase("feed_url");
            assertThat(attribute.getValue()).isEqualTo(FeedIndexingWorker.loggableFeedUrl(url));
            assertThat(attribute.getLanguage()).isEqualTo("fr");
        });
        assertThat(fragments.getValue().getMarket()).isEqualTo(Market.FR);
    }

    /**
     * GOU-4802: each indexed fragment carries the key of its feed, the configuration name and the label of its URL,
     * never the URL nor its API key; two URLs of one datasource give two keys.
     */
    @Test
    void indexedFragmentsCarryTheKeyOfTheirFeedWithoutTheUrl() throws Exception {
        String first = baseUrl() + FEED_PATH;
        String second = baseUrl() + "/cond/" + SECRET + "/feed.csv?token=" + SECRET;
        when(csvService.detectSchema(any(File.class), any(Charset.class)))
                .thenReturn(CsvSchema.emptySchema().withHeader().withColumnSeparator(';'));
        DataFragmentIndexer indexer = mock(DataFragmentIndexer.class);
        DataSourceProperties ds = datasource(first);
        ds.getCsvDatasource().setDatasourceUrls(new java.util.LinkedHashSet<>(List.of(first, second)));

        newWorker(indexer).fetch(ds);

        ArgumentCaptor<DataFragment> fragments = ArgumentCaptor.forClass(DataFragment.class);
        verify(indexer, org.mockito.Mockito.times(3)).index(fragments.capture(), anyString());
        assertThat(fragments.getAllValues()).extracting(DataFragment::getFeedKey).containsExactly(
                FeedKeys.of("shop.yml", first), FeedKeys.of("shop.yml", second), FeedKeys.of("shop.yml", second));
        assertThat(FeedKeys.of("shop.yml", first)).isNotEqualTo(FeedKeys.of("shop.yml", second))
                .startsWith("shop.yml | http://127.0.0.1:");
        assertThat(fragments.getAllValues()).extracting(DataFragment::getFeedKey).allSatisfy(key -> assertThat(key)
                .doesNotContain(SECRET).doesNotContain("/apiv3").doesNotContain("/cond").doesNotContain("token"));
    }

    /**
     * Offers with a present but unknown condition are not indexed: they are counted and summarized in one warning
     * per feed, and the others (recognised or absent condition) are indexed.
     */
    @Test
    void unknownConditionOffersAreSkippedAndSummarizedOnce() throws Exception {
        String url = baseUrl() + "/cond/" + SECRET + "/feed.csv";
        when(csvService.detectSchema(any(File.class), any(Charset.class)))
                .thenReturn(CsvSchema.emptySchema().withHeader().withColumnSeparator(';'));
        DataFragmentIndexer indexer = mock(DataFragmentIndexer.class);

        newWorker(indexer).fetch(datasource(url));

        ArgumentCaptor<DataFragment> fragments = ArgumentCaptor.forClass(DataFragment.class);
        verify(indexer, org.mockito.Mockito.times(2)).index(fragments.capture(), anyString());
        assertThat(fragments.getAllValues()).extracting(DataFragment::getUrl)
                .containsExactly("https://shop.example/a", "https://shop.example/b");
        assertThat(appender.list).filteredOn(event -> event.getFormattedMessage().contains("condition present but not recognised"))
                .anySatisfy(event -> assertThat(event.getFormattedMessage()).contains("3 offers skipped").contains("ZORGLUB", "A"))
                .allSatisfy(event -> assertThat(event.getLevel()).isEqualTo(Level.WARN));
        assertThat(appender.list).noneMatch(event -> event.getFormattedMessage().contains("Unknown product condition"));
        assertNoSecretLogged();
    }

    /**
     * GOU-4580: the offers given REFURBISHED from their name are counted in the "Done" line of their feed url, and the
     * count starts again at zero on the next url.
     */
    @Test
    void refurbishedNamesAreCountedInTheDoneLineOfTheirFeed() throws Exception {
        when(csvService.detectSchema(any(File.class), any(Charset.class)))
                .thenReturn(CsvSchema.emptySchema().withHeader().withColumnSeparator(';'));
        DataFragmentIndexer indexer = mock(DataFragmentIndexer.class);
        DataSourceProperties ds = datasource(baseUrl() + "/refurbished/feed.csv");
        ds.getCsvDatasource().setDatasourceUrls(new java.util.LinkedHashSet<>(
                List.of(baseUrl() + "/refurbished/feed.csv", baseUrl() + "/cond/feed.csv")));

        newWorker(indexer).fetch(ds);

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .filteredOn(message -> message.startsWith("Done:")).satisfiesExactly(
                        done -> assertThat(done).contains("imported: 3", "refurbished_from_name: 2", "occasion_from_utm_campaign: 0"),
                        done -> assertThat(done).contains("imported: 2", "refurbished_from_name: 0"));
        ArgumentCaptor<DataFragment> fragments = ArgumentCaptor.forClass(DataFragment.class);
        verify(indexer, org.mockito.Mockito.times(5)).index(fragments.capture(), anyString());
        assertThat(fragments.getAllValues()).filteredOn(f -> f.getProductState() == ProductCondition.REFURBISHED)
                .extracting(DataFragment::getUrl).containsExactly("https://shop.example/a", "https://shop.example/b");
    }

    /**
     * GOU-4853: a Shopify export gives its price in {@code Variant Price}, in the datasource currency as it has no
     * currency column, and its GTIN in {@code Variant Barcode}, without which the offer joins no product. A row
     * without price is still reported, in a bounded message without the row values.
     * GOU-5020: its name comes from {@code Metafield: title_tag [string]}; an empty cell leaves a valid offer without
     * name, neither {@code Handle} nor the multi-line column of the same metafield replaces it.
     */
    @Test
    void shopifyExportGivesPriceGtinAndNameAndReportsARowWithoutPriceBriefly() throws Exception {
        when(csvService.detectSchema(any(File.class), any(Charset.class)))
                .thenReturn(CsvSchema.emptySchema().withHeader().withColumnSeparator(','));
        DataFragmentIndexer indexer = mock(DataFragmentIndexer.class);
        DataSourceProperties ds = datasource(baseUrl() + "/shopify/feed.csv");
        ds.getCsvDatasource().setCurrency(Currency.EUR);

        newWorker(indexer).fetch(ds);

        ArgumentCaptor<DataFragment> fragments = ArgumentCaptor.forClass(DataFragment.class);
        verify(indexer, org.mockito.Mockito.times(3)).index(fragments.capture(), anyString());
        DataFragment priced = fragments.getAllValues().get(0);
        assertThat(priced.getPrice().getPrice()).isEqualTo(1079.90);
        assertThat(priced.getPrice().getCurrency()).isEqualTo(Currency.EUR);
        assertThat(priced.getUrl()).isEqualTo("https://shop.example/parasol");
        assertThat(priced.gtin()).isEqualTo("3760313249233");
        assertThat(priced.getNames()).containsExactly("Parasol déporté 3 x 4 m");
        assertThat(fragments.getAllValues().get(1).getPrice()).isNull();
        DataFragment unnamed = fragments.getAllValues().get(2);
        assertThat(unnamed.getNames()).isEmpty();
        assertThat(unnamed.getPrice().getPrice()).isEqualTo(89.90);
        assertThat(unnamed.gtin()).isEqualTo("3701741507403");
        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .filteredOn(message -> message.startsWith("No price extracted"))
                .singleElement().satisfies(message -> assertThat(message)
                        .contains("Variant Price").doesNotContain("xxxx").hasSizeLessThan(1000));
    }

    /**
     * GOU-5020: the metafield is the last name column, a feed that already names its offers keeps its names.
     */
    @Test
    void titleTagNeverReplacesAnotherNameColumn() throws Exception {
        Map<String, String> row = new LinkedHashMap<>(Map.of("Metafield: title_tag [string]", "Titre SEO", "designation", "Banc",
                "URL", "https://shop.example/banc", "Variant Price", "89.90"));
        DataSourceProperties ds = datasource("https://shop.example/feed.csv");
        ds.getCsvDatasource().setCurrency(Currency.EUR);

        DataFragment fragment = newWorker().parseCsvLine(ds, row, "shop.yml",
                (Logger) LoggerFactory.getLogger("feed-indexing-worker-test"), "feed");

        assertThat(fragment.getNames()).containsExactly("Banc");
    }

    /**
     * GOU-4950: the {@code pre_order} and delay columns of a CSV file, read by their default names, give the stock and
     * the shipping time; {@code pre_order} does not become an attribute of the product.
     */
    @Test
    void preOrderAndDelayColumnsOfAFileGiveStockAndShippingTime() throws Exception {
        when(csvService.detectSchema(any(File.class), any(Charset.class)))
                .thenReturn(CsvSchema.emptySchema().withHeader().withColumnSeparator(';'));
        DataFragmentIndexer indexer = mock(DataFragmentIndexer.class);

        newWorker(indexer).fetch(datasource(baseUrl() + "/preorder/feed.csv"));

        ArgumentCaptor<DataFragment> fragments = ArgumentCaptor.forClass(DataFragment.class);
        verify(indexer, org.mockito.Mockito.times(4)).index(fragments.capture(), anyString());
        assertThat(fragments.getAllValues()).extracting(DataFragment::getInStock).containsExactly(InStock.UNKNOWN,
                InStock.INSTOCK, InStock.UNKNOWN, InStock.OUTOFSTOCK);
        assertThat(fragments.getAllValues()).extracting(DataFragment::getShippingTime).containsExactly(5, 42, null, 21);
        assertThat(fragments.getAllValues()).allSatisfy(fragment -> assertThat(fragment.getAttributes())
                .extracting(attribute -> attribute.getName().toLowerCase())
                .contains("colour").noneMatch(name -> name.contains("order")));
    }

    /** GOU-4370: a source marked Austria gives offers of the Austrian market, labelled in its language. */
    @Test
    void austrianSourceGivesOffersOfTheAustrianMarket() throws Exception {
        when(csvService.detectSchema(any(File.class), any(Charset.class)))
                .thenReturn(CsvSchema.emptySchema().withHeader().withColumnSeparator(';'));
        DataFragmentIndexer indexer = mock(DataFragmentIndexer.class);
        DataSourceProperties ds = datasource(baseUrl() + "/refurbished/feed.csv");
        ds.setMarket(Market.AT);
        ds.setLanguage("de");
        List<SecondMarket> secondMarkets = List.of(new SecondMarket(Market.BE, Set.of("tv")));
        ds.setSecondMarkets(secondMarkets);

        newWorker(indexer).fetch(ds);

        ArgumentCaptor<DataFragment> fragments = ArgumentCaptor.forClass(DataFragment.class);
        verify(indexer, org.mockito.Mockito.times(3)).index(fragments.capture(), anyString());
        assertThat(fragments.getAllValues()).allSatisfy(fragment -> {
            assertThat(fragment.getMarket()).isEqualTo(Market.AT);
            // GOU-5237: what the aggregation needs of the declaration of the source and of the language of its feed
            assertThat(fragment.getSecondMarkets()).isEqualTo(secondMarkets);
            assertThat(fragment.getLanguage()).isEqualTo("de");
            assertThat(fragment.getPrice().getCurrency()).isEqualTo(Currency.EUR);
            assertThat(fragment.getAttributes())
                    .filteredOn(attribute -> "feed_url".equalsIgnoreCase(attribute.getName()))
                    .singleElement().satisfies(attribute -> assertThat(attribute.getLanguage()).isEqualTo("de"));
        });
    }

    /** GOU-5095: the stock, condition and shipping cost labels of a German feed; an unknown stock label is no stock. */
    @ParameterizedTest
    @CsvSource({ "auf Lager,INSTOCK", "ausverkauft,OUTOFSTOCK", "auf Anfrage,UNKNOWN" })
    void germanLabelsOfAnAustrianFeedAreRead(String availability, InStock expected) throws Exception {
        DataSourceProperties ds = datasource("https://shop.example/feed.csv");
        ds.setMarket(Market.AT);
        ds.setLanguage("de");
        Map<String, String> row = new LinkedHashMap<>(Map.of("name", "a", "price", "12,90 EUR", "productURL",
                "https://shop.example/a", "availability", availability, "condition", "Gebraucht - sehr gut",
                "delivery_cost", "versandkostenfrei"));

        DataFragment fragment = newWorker().parseCsvLine(ds, row, "shop.yml",
                (Logger) LoggerFactory.getLogger("feed-indexing-worker-test"), "feed");

        assertThat(fragment.getMarket()).isEqualTo(Market.AT);
        assertThat(fragment.getInStock()).isEqualTo(expected);
        assertThat(fragment.getProductState()).isEqualTo(ProductCondition.OCCASION);
        assertThat(fragment.getShippingCost()).isEqualTo(0.0);
    }

    /** GOU-4370: the currency of the price text is read, the number is not cut by it. */
    @ParameterizedTest
    @CsvSource({ "12.90,12.90", "12.99 EUR,12.99", "EUR 12.99,12.99", "12€99,12.99", "1 299 EUR,1299",
            "'12,90 EUR TTC',12.90", "'12,90 €',12.90" })
    void priceTextInTheMarketCurrencyIsRead(String text, double expected) throws Exception {
        DataFragment fragment = parsePrice(datasource("https://shop.example/feed.csv"), text);

        assertThat(fragment.getPrice().getPrice()).isEqualTo(expected);
        assertThat(fragment.getPrice().getCurrency()).isEqualTo(Currency.EUR);
    }

    /** GOU-4370: no conversion exists, a price in another currency is never read as euros. */
    @ParameterizedTest
    @ValueSource(strings = { "$12.99", "12.99 USD", "£12.99", "12.99 GBP", "CHF 12.90", "12.99 CNY" })
    void priceTextInAnotherCurrencyIsRefused(String text) {
        assertThatThrownBy(() -> parsePrice(datasource("https://shop.example/feed.csv"), text))
                .isInstanceOf(FeedIndexingWorker.ForeignCurrencyException.class);
    }

    /** GOU-4370: {@code defaultCurrency} counts, and must be the currency of the market. */
    @Test
    void defaultCurrencyOfTheSourceApplies() {
        DataSourceProperties ds = datasource("https://shop.example/feed.csv");
        ds.setDefaultCurrency(Currency.USD);

        assertThatThrownBy(() -> parsePrice(ds, "12.90"))
                .isInstanceOf(FeedIndexingWorker.ForeignCurrencyException.class);
    }

    private DataFragment parsePrice(DataSourceProperties ds, String price) throws Exception {
        Map<String, String> row = new LinkedHashMap<>(
                Map.of("name", "a", "price", price, "productURL", "https://shop.example/a"));
        return newWorker().parseCsvLine(ds, row, "shop.yml",
                (Logger) LoggerFactory.getLogger("feed-indexing-worker-test"), "feed");
    }

    private FeedIndexingWorker newWorker() {
        return newWorker(mock(DataFragmentIndexer.class));
    }

    private FeedIndexingWorker newWorker(DataFragmentIndexer indexer) {
        return new FeedIndexingWorker(csvService, mock(DataFragmentCompletionService.class), indexer,
                10, tempDir.resolve("logs").toString(), new RemoteFileCachingService(tempDir.resolve("cache").toString(),
                        new RemoteFileCachingProperties(), tempDir.resolve("feeds").toFile()));
    }

    private DataSourceProperties datasource(String url) {
        DataSourceProperties ds = new DataSourceProperties();
        ds.setName("shop");
        ds.setDatasourceConfigName("shop.yml");
        CsvDataSourceProperties csv = new CsvDataSourceProperties();
        csv.getDatasourceUrls().add(url);
        ds.setCsvDatasource(csv);
        return ds;
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void assertNoSecretLogged() {
        assertThat(appender.list).isNotEmpty();
        assertThat(appender.list).allSatisfy(event -> {
            assertThat(event.getFormattedMessage()).doesNotContain(SECRET);
            for (IThrowableProxy proxy = event.getThrowableProxy(); proxy != null; proxy = proxy.getCause()) {
                assertThat(String.valueOf(proxy.getMessage())).doesNotContain(SECRET);
            }
        });
    }

    private void assertNoSecretInFeedRead() {
        ArgumentCaptor<String> feedKeys = ArgumentCaptor.forClass(String.class);
        verify(csvService).feedReadStarted(feedKeys.capture(), anyString(), anyLong(), any(), any());
        verify(csvService).feedReadEnded(feedKeys.capture(), anyLong(), any(), anyLong(), anyLong(), any());
        assertThat(feedKeys.getAllValues()).hasSize(2).allSatisfy(key -> assertThat(key).doesNotContain(SECRET));
    }
}
