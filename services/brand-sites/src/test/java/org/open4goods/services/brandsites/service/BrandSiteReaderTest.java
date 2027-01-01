package org.open4goods.services.brandsites.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.CategoryRule;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.FieldSpec;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.Site;
import org.open4goods.services.brandsites.model.BrandPageRecord;
import org.open4goods.services.brandsites.model.BrandReadReport;
import org.open4goods.services.brandsites.model.BrandSiteState;
import org.open4goods.services.brandsites.model.PageOutcome;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Sessions of the reader against a local server that serves reduced real Bosch pages (ADR 0028, sections 3 and 4).
 * The brand rules are the real {@code bosch.yml} rules, with the addresses of the local server. No request goes to
 * a brand site.
 */
class BrandSiteReaderTest {

    private static final String BRAND = "bosch";
    private static final String FIXTURE_REF = "SMS25GI09F";
    private static final String FIXTURE_GTIN = "4242005498581";
    private static final Instant START = Instant.parse("2026-12-29T08:00:00Z");

    @TempDir
    Path folder;

    @TempDir
    Path imageFolder;

    private HttpServer server;
    private HttpServer imageServer;
    private String origin;
    private String imageOrigin;
    private final MutableClock clock = new MutableClock(START);
    private final List<Hit> hits = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, Responder> routes = new ConcurrentHashMap<>();
    private final List<Hit> imageHits = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, Responder> imageRoutes = new ConcurrentHashMap<>();
    private BrandSiteStore store;
    private BrandSiteCatalog catalog;

    @BeforeEach
    void startServer() throws IOException {
        server = serve(hits, routes);
        imageServer = serve(imageHits, imageRoutes);
        origin = "http://127.0.0.1:" + server.getAddress().getPort();
        imageOrigin = "http://127.0.0.1:" + imageServer.getAddress().getPort();
        store = new BrandSiteStore(folder);
        catalog = testCatalog();
        robots("User-agent: *\nDisallow: /p/FORBID1\n");
    }

    private static HttpServer serve(List<Hit> hits, Map<String, Responder> routes) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            hits.add(new Hit(path, System.nanoTime(), exchange.getRequestHeaders().getFirst("User-Agent")));
            Responder responder = routes.get(path);
            try {
                if (responder == null) {
                    send(exchange, 404, "text/html", "not found");
                } else {
                    responder.respond(exchange);
                }
            } catch (IOException e) {
                // the reader cut the request
            } finally {
                exchange.close();
            }
        });
        server.start();
        return server;
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        imageServer.stop(0);
    }

    @Test
    void readsOnePagePerSecondAndKeepsOnlyFactsInTheStore() throws Exception {
        sitemap("/p/" + FIXTURE_REF, "/p/KIL32NSE0", "/p/FORBID1", "/p/MOVED1", "/q/OUT1", "/aide/contact");
        page(FIXTURE_REF, fixture("bosch-SMS25GI09F.html"));
        page("KIL32NSE0", fixture("bosch-KIL32NSE0.html"));
        routes.put("/p/MOVED1", exchange -> redirect(exchange, "/p/OTHER1"));
        page("OTHER1", product("OTHER1", gtin(1)));
        BrandSiteReader reader = reader();

        BrandReadReport report = reader.read(BRAND);

        assertThat(paths()).containsExactly("/robots.txt", "/sitemap.xml", "/p/" + FIXTURE_REF, "/p/KIL32NSE0", "/p/MOVED1");
        assertThat(gapsMillis()).allSatisfy(gap -> assertThat(gap).isGreaterThanOrEqualTo(990));
        assertThat(hits).allSatisfy(hit -> assertThat(hit.userAgent()).isEqualTo(BrandHttpClient.USER_AGENT));
        assertThat(report.getMode()).isEqualTo(BrandReadReport.Mode.FULL);
        assertThat(report.getProducts()).isEqualTo(2);
        assertThat(report.getRobotsForbidden()).isEqualTo(1);
        assertThat(report.getRedirectsRefused()).isEqualTo(1);
        assertThat(report.getOutOfScope()).containsEntry("/q/", 1);
        assertThat(report.getNonProductUrls()).isEqualTo(1);
        assertThat(report.getAttributes()).containsEntry("WEIGHT", 2);
        assertThat(report.isRefused()).isFalse();

        BrandPageRecord stored = store.page(BRAND, FIXTURE_REF).orElseThrow();
        assertThat(stored.outcome()).isEqualTo(PageOutcome.PRODUCT);
        assertThat(stored.gtin()).isEqualTo(FIXTURE_GTIN);
        assertThat(stored.vertical()).isEqualTo("dishwasher");
        assertThat(stored.contentHash()).isNotBlank();
        assertThat(store.page(BRAND, "MOVED1").orElseThrow().outcome()).isEqualTo(PageOutcome.UNPROVEN);
        assertThat(store.page(BRAND, "OTHER1")).isEmpty();
        assertThat(store.page(BRAND, "FORBID1")).isEmpty();

        String json;
        try (Stream<Path> files = Files.walk(folder)) {
            json = files.filter(Files::isRegularFile).map(BrandSiteReaderTest::read).collect(Collectors.joining("\n"));
        }
        assertThat(json).doesNotContain("pose-libre 60 cm", "\"description\"", "\"name\"", "\"price\"",
                "offers");
    }

    @Test
    void freshPagesAreNotReadAgainAndAPoorReadingKeepsTheProduct() throws Exception {
        sitemap("/p/" + FIXTURE_REF, "/p/KIL32NSE0");
        page(FIXTURE_REF, fixture("bosch-SMS25GI09F.html"));
        page("KIL32NSE0", fixture("bosch-KIL32NSE0.html"));
        BrandSiteReader reader = reader();
        reader.read(BRAND);
        BrandPageRecord good = store.page(BRAND, FIXTURE_REF).orElseThrow();
        BrandPageRecord fridge = store.page(BRAND, "KIL32NSE0").orElseThrow();

        hits.clear();
        clock.advance(Duration.ofDays(1));
        BrandReadReport fresh = reader.read(BRAND);
        assertThat(paths()).containsExactly("/robots.txt");
        assertThat(fresh.getFresh()).isEqualTo(2);

        hits.clear();
        clock.advance(Duration.ofDays(300));
        page(FIXTURE_REF, "<html><body><p>Page du produit</p></body></html>");
        routes.remove("/p/KIL32NSE0");
        BrandReadReport late = reader.read(BRAND);

        assertThat(paths()).containsExactly("/robots.txt", "/sitemap.xml", "/p/" + FIXTURE_REF, "/p/KIL32NSE0");
        assertThat(late.getKept()).isEqualTo(1);
        assertThat(late.getGone()).isEqualTo(1);
        assertThat(store.page(BRAND, FIXTURE_REF).orElseThrow()).isEqualTo(good);
        BrandPageRecord gone = store.page(BRAND, "KIL32NSE0").orElseThrow();
        assertThat(gone.outcome()).isEqualTo(PageOutcome.GONE);
        assertThat(gone.httpStatus()).isEqualTo(404);
        assertThat(gone.gtin()).isEqualTo(fridge.gtin());
        assertThat(gone.rows()).isEqualTo(fridge.rows());
    }

    @Test
    void stopsAtTheFirstRefusalProbesThenSuspendsAfterThreeRefusedSessions() throws Exception {
        sitemap("/p/A1", "/p/B1", "/p/C1");
        page("A1", product("A1", gtin(11)));
        routes.put("/p/B1", exchange -> send(exchange, 403, "text/html", "forbidden"));
        page("C1", product("C1", gtin(13)));
        BrandSiteReader reader = reader();

        BrandReadReport first = reader.read(BRAND);
        assertThat(paths()).containsExactly("/robots.txt", "/sitemap.xml", "/p/A1", "/p/B1");
        assertThat(first.isRefused()).isTrue();
        assertThat(first.getStopReason()).contains("HTTP 403");
        assertThat(store.state(BRAND).isProbePending()).isTrue();

        hits.clear();
        BrandReadReport probe = reader.read(BRAND);
        assertThat(probe.getMode()).isEqualTo(BrandReadReport.Mode.PROBE);
        assertThat(paths()).containsExactly("/robots.txt");

        hits.clear();
        routes.put("/p/B1", exchange -> send(exchange, 429, "text/html", "slow down"));
        BrandReadReport second = reader.read(BRAND);
        assertThat(paths()).containsExactly("/robots.txt", "/p/B1");
        assertThat(second.getStopReason()).contains("HTTP 429");
        assertThat(store.state(BRAND).getRefusedSessions()).isEqualTo(2);

        hits.clear();
        routes.put("/robots.txt", exchange -> send(exchange, 503, "text/plain", "busy"));
        BrandReadReport third = reader.read(BRAND);
        assertThat(third.isSuspended()).isTrue();
        assertThat(store.state(BRAND).isSuspended()).isTrue();

        hits.clear();
        BrandReadReport suspended = reader.read(BRAND);
        assertThat(suspended.getMode()).isEqualTo(BrandReadReport.Mode.SUSPENDED);
        assertThat(hits).isEmpty();

        BrandSiteState enabled = reader.enableAgain(BRAND);
        assertThat(enabled.isSuspended()).isFalse();
        assertThat(enabled.getRefusedSessions()).isZero();
    }

    @Test
    void aCutConnectionStopsTheSession() throws Exception {
        sitemap("/p/A1", "/p/B1");
        routes.put("/p/A1", exchange -> {
            exchange.sendResponseHeaders(200, 10_000);
            OutputStream out = exchange.getResponseBody();
            out.write("<html><body>".getBytes(StandardCharsets.UTF_8));
            out.flush();
            throw new IOException("cut");
        });
        page("B1", product("B1", gtin(12)));

        BrandReadReport report = reader().read(BRAND);

        assertThat(report.isRefused()).isTrue();
        assertThat(report.getStopReason()).contains("connection cut");
        assertThat(paths()).doesNotContain("/p/B1");
    }

    @Test
    void anInterruptedSessionResumesWithoutReadingAFreshPageAgain() throws Exception {
        sitemap("/p/A1", "/p/B1", "/p/C1");
        page("A1", product("A1", gtin(21)));
        page("C1", product("C1", gtin(23)));
        AtomicReference<Thread> session = new AtomicReference<>();
        String pageB = product("B1", gtin(22));
        routes.put("/p/B1", exchange -> {
            session.get().interrupt();
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            send(exchange, 200, "text/html; charset=utf-8", pageB);
        });
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                reader().read(BRAND);
            } catch (Throwable e) {
                failure.set(e);
            }
        });
        session.set(thread);
        thread.start();
        thread.join(30_000);

        assertThat(failure.get()).isInstanceOf(InterruptedException.class);
        assertThat(paths()).doesNotContain("/p/C1");
        assertThat(store.page(BRAND, "A1")).isPresent();
        assertThat(store.state(BRAND).isInterrupted()).isTrue();

        hits.clear();
        page("B1", pageB);
        clock.advance(Duration.ofMinutes(2));
        BrandReadReport resumed = reader().read(BRAND);

        assertThat(resumed.isResumed()).isTrue();
        assertThat(paths()).doesNotContain("/p/A1", "/sitemap.xml").contains("/p/C1");
        assertThat(store.page(BRAND, "C1").orElseThrow().outcome()).isEqualTo(PageOutcome.PRODUCT);
        assertThat(store.state(BRAND).isInterrupted()).isFalse();
    }

    @Test
    void anInterruptionWhileABodyIsReadIsNotARefusal() throws Exception {
        sitemap("/p/A1", "/p/B1");
        page("B1", product("B1", gtin(24)));
        AtomicReference<Thread> session = new AtomicReference<>();
        byte[] pageA = product("A1", gtin(25)).getBytes(StandardCharsets.UTF_8);
        routes.put("/p/A1", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, pageA.length);
            OutputStream out = exchange.getResponseBody();
            out.write(pageA, 0, 100);
            out.flush();
            try {
                // the reader is in the body when the api stops
                Thread.sleep(300);
                session.get().interrupt();
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            out.write(pageA, 100, pageA.length - 100);
            out.close();
        });
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                reader().read(BRAND);
            } catch (Throwable e) {
                failure.set(e);
            }
        });
        session.set(thread);
        thread.start();
        thread.join(30_000);

        assertThat(failure.get()).isInstanceOf(InterruptedException.class);
        assertThat(paths()).doesNotContain("/p/B1");
        BrandSiteState state = store.state(BRAND);
        assertThat(state.isInterrupted()).isTrue();
        assertThat(state.getRefusedSessions()).isZero();
        assertThat(state.isProbePending()).isFalse();
    }

    @Test
    void aReadingThatLostItsCategoryKeepsTheProductAndCountsAsPoor() throws Exception {
        String smegRef = "FAB32LRD6";
        BrandSiteCatalog smeg = smegCatalog();
        sitemap("/p/" + smegRef);
        String html = fixture("smeg-FAB32LRD6.html");
        page(smegRef, html);
        BrandSiteReader reader = new BrandSiteReader(smeg, store, new BarcodeValidationService(), clock,
                BrandHttpClient.defaultHttpClient(), brand -> Set.of());
        reader.read("smeg");
        BrandPageRecord good = store.page("smeg", smegRef).orElseThrow();
        assertThat(good.outcome()).isEqualTo(PageOutcome.PRODUCT);
        assertThat(good.vertical()).isEqualTo("refrigerator");
        int poorBefore = (int) store.state("smeg").getRecentPoorReadings().stream().filter(Boolean::booleanValue).count();

        clock.advance(Duration.ofDays(300));
        // Smeg renames its category row: the page keeps its GTIN but has no category
        page(smegRef, html.replace("Famille:", "Gamme:"));
        BrandReadReport late = reader.read("smeg");

        assertThat(late.getKept()).isEqualTo(1);
        assertThat(late.getOutOfScope()).containsEntry("(none)", 1);
        assertThat(store.page("smeg", smegRef).orElseThrow()).isEqualTo(good);
        List<Boolean> window = store.state("smeg").getRecentPoorReadings();
        assertThat(window.getLast()).isTrue();
        assertThat(window.stream().filter(Boolean::booleanValue).count()).isEqualTo(poorBefore + 1);
    }

    @Test
    void manyPoorPagesSuspendTheBrokenReader() throws Exception {
        BrandSiteState state = new BrandSiteState();
        state.setRecentPoorReadings(Collections.nCopies(BrandSiteReader.POOR_LIMIT, true));
        store.save(BRAND, state);
        sitemap("/p/A1", "/p/B1");
        page("A1", "<html><body><div data-testid=\"feature-list\"></div></body></html>");
        page("B1", product("B1", gtin(31)));

        BrandReadReport report = reader().read(BRAND);

        assertThat(report.isSuspended()).isTrue();
        assertThat(report.getStopReason()).contains("broken reader");
        assertThat(paths()).doesNotContain("/p/B1");
        assertThat(store.state(BRAND).isSuspended()).isTrue();
    }

    @Test
    void aControlPageWithoutGtinIsARefusal() throws Exception {
        sitemap("/p/A1", "/p/B1");
        page("A1", "<html><head><script src=\"/cdn-cgi/challenge-platform/x.js\"></script></head><body></body></html>");
        page("B1", product("B1", gtin(41)));

        BrandReadReport report = reader().read(BRAND);

        assertThat(report.isRefused()).isTrue();
        assertThat(paths()).doesNotContain("/p/B1");
    }

    @Test
    void theCrawlDelayOfRobotsTxtIsKeptWhenLongerThanTheSiteDelay() throws Exception {
        robots("User-agent: *\nCrawl-delay: 2\n");
        sitemap("/p/A1");
        page("A1", product("A1", gtin(51)));

        reader().read(BRAND);

        assertThat(paths()).containsExactly("/robots.txt", "/sitemap.xml", "/p/A1");
        assertThat(gapsMillis()).allSatisfy(gap -> assertThat(gap).isGreaterThanOrEqualTo(1990));
    }

    @Test
    void theRealRobotsFilesAllowTheProductPagesOnly() throws Exception {
        BrandSite site = catalog.sites(BRAND).getFirst();
        routes.put("/robots.txt", exchange -> send(exchange, 200, "text/plain", fixture("bosch-robots.txt")));
        BrandHttpClient bosch = new BrandHttpClient(site, BrandHttpClient.defaultHttpClient(), new HostThrottle(),
                BrandHttpClient.ANSWER_TIMEOUT);
        bosch.loadRobots();
        assertThat(bosch.isAllowed(URI.create(origin + "/fr/product/lave-vaisselle/lave-vaisselle-pose-libre/" + FIXTURE_REF)))
                .isTrue();
        assertThat(bosch.isAllowed(URI.create(origin + "/fr/search/lave-vaisselle"))).isFalse();
        assertThat(bosch.isAllowed(URI.create(origin + "/fr/manual/" + FIXTURE_REF))).isFalse();

        routes.put("/robots.txt", exchange -> send(exchange, 200, "text/plain", fixture("smeg-robots.txt")));
        BrandHttpClient smeg = new BrandHttpClient(site, BrandHttpClient.defaultHttpClient(), new HostThrottle(),
                BrandHttpClient.ANSWER_TIMEOUT);
        smeg.loadRobots();
        assertThat(smeg.isAllowed(URI.create(origin + "/fr/produits/FAB32LRD6"))).isTrue();
        assertThat(smeg.isAllowed(URI.create(origin + "/fr/promotions/soldes-hiver"))).isFalse();
    }

    @Test
    void aPageIsDueAfterSixMonthsSpreadOverOneMonth() {
        BrandPageRecord page = new BrandPageRecord("u", "u", FIXTURE_REF, FIXTURE_GTIN, null, null, List.of(), List.of(),
                START, START, null, PageOutcome.PRODUCT, 200);
        long spread = Math.floorMod(FIXTURE_REF.hashCode(), BrandSiteReader.PAGE_SPREAD_DAYS);
        Instant due = START.plus(BrandSiteReader.PAGE_FRESHNESS).plus(Duration.ofDays(spread));

        assertThat(BrandSiteReader.isDue(null, START)).isTrue();
        assertThat(BrandSiteReader.isDue(page, START.plus(Duration.ofDays(179)))).isFalse();
        assertThat(BrandSiteReader.isDue(page, due.minusSeconds(1))).isFalse();
        assertThat(BrandSiteReader.isDue(page, due)).isTrue();
    }

    /** ADR 0028, section 8: the first six images of a stored page that is wanted, once each, on the image hosts only. */
    @Test
    void theImagesOfTheWantedPagesAreDownloadedOnceUnderTheReadingRules() throws Exception {
        sitemap("/p/A1", "/p/B1", "/p/GONE1");
        List<String> images = new ArrayList<>(List.of("https://elsewhere.example/0.webp"));
        for (int i = 1; i <= 8; i++) {
            images.add(imageOrigin + "/" + i + ".webp");
            image("/" + i + ".webp");
        }
        stored("A1", images);
        stored("B1", List.of(imageOrigin + "/other.webp"));
        imageRoutes.put("/robots.txt", exchange -> send(exchange, 200, "text/plain", "User-agent: *\nDisallow: /2.webp\n"));
        imageRoutes.remove("/3.webp");
        imageRoutes.put("/4.webp", exchange -> send(exchange, 200, "text/html", "<html>sorry</html>"));
        BrandSiteReader reader = imageReader("A1"::equals);

        BrandReadReport first = reader.read(BRAND);

        assertThat(paths()).containsExactly("/robots.txt", "/sitemap.xml", "/p/GONE1");
        assertThat(paths(imageHits)).containsExactly("/robots.txt", "/1.webp", "/3.webp", "/4.webp", "/5.webp", "/6.webp");
        assertThat(gapsMillis(imageHits)).allSatisfy(gap -> assertThat(gap).isGreaterThanOrEqualTo(990));
        assertThat(imageHits).allSatisfy(hit -> assertThat(hit.userAgent()).isEqualTo(BrandHttpClient.USER_AGENT));
        assertThat(first.getImagesDownloaded()).isEqualTo(3);
        assertThat(first.getImagesFailed()).isEqualTo(3);
        assertThat(first.getImagesLeft()).isZero();
        assertThat(first.getImageStopReason()).isNull();
        try (Stream<Path> files = Files.list(imageFolder)) {
            assertThat(files).containsExactlyInAnyOrder(imageFile(imageOrigin + "/1.webp"),
                    imageFile(imageOrigin + "/5.webp"), imageFile(imageOrigin + "/6.webp"));
        }

        imageHits.clear();
        clock.advance(Duration.ofDays(1));
        BrandReadReport second = reader.read(BRAND);
        assertThat(imageHits).isEmpty();
        assertThat(second.getImagesDownloaded()).isZero();

        // An image lost from the cache comes back; one that failed is asked again after a month
        Files.delete(imageFile(imageOrigin + "/1.webp"));
        image("/3.webp");
        reader.read(BRAND);
        assertThat(paths(imageHits)).containsExactly("/robots.txt", "/1.webp");
        imageHits.clear();
        clock.advance(BrandImageDownloader.RETRY_DELAY);
        reader.read(BRAND);
        assertThat(paths(imageHits)).containsExactly("/robots.txt", "/3.webp", "/4.webp");
        assertThat(imageFile(imageOrigin + "/3.webp")).exists();
    }

    /** ADR 0028, section 3: a refusal of the image host stops the images, never the reading of the pages. */
    @Test
    void aRefusalOfTheImageHostStopsTheImagesAlone() throws Exception {
        sitemap("/p/A1");
        stored("A1", List.of(imageOrigin + "/1.webp", imageOrigin + "/2.webp"));
        imageRoutes.put("/1.webp", exchange -> send(exchange, 403, "text/html", "forbidden"));
        image("/2.webp");
        BrandSiteReader reader = imageReader(reference -> true);

        BrandReadReport first = reader.read(BRAND);
        assertThat(paths(imageHits)).containsExactly("/robots.txt", "/1.webp");
        assertThat(first.getImageStopReason()).contains("HTTP 403");
        assertThat(first.isRefused()).isFalse();
        assertThat(store.state(BRAND).getRefusedSessions()).isZero();
        assertThat(store.state(BRAND).isProbePending()).isFalse();

        imageHits.clear();
        reader.read(BRAND);
        assertThat(paths(imageHits)).containsExactly("/robots.txt");

        imageHits.clear();
        imageRoutes.put("/1.webp", exchange -> send(exchange, 200, "text/html", "<script src=\"/challenge-platform/x\">"));
        assertThat(reader.read(BRAND).getImageStopReason()).contains("control page");
        // The refused image comes last; as for the pages, the others of the session do not reset the count
        assertThat(paths(imageHits)).containsExactly("/robots.txt", "/2.webp", "/1.webp");
        assertThat(store.state(BRAND).getRefusedImageSessions()).isEqualTo(2);

        imageRoutes.put("/robots.txt", exchange -> send(exchange, 403, "text/plain", "forbidden"));
        reader.read(BRAND);
        imageHits.clear();
        BrandReadReport suspended = reader.read(BRAND);
        assertThat(imageHits).isEmpty();
        assertThat(suspended.getImageStopReason()).contains("suspended");
        assertThat(suspended.isRefused()).isFalse();

        imageRoutes.remove("/robots.txt");
        image("/1.webp");
        reader.enableAgain(BRAND);
        assertThat(reader.read(BRAND).getImagesDownloaded()).isEqualTo(1);
        assertThat(store.state(BRAND).getRefusedImageSessions()).isZero();
    }

    /** GOU-5536: a 500, 502 or 504 is a passing error, as for a page: the image is asked again in the next session. */
    @Test
    void anImageAnsweredByAServerErrorIsAskedAgainInTheNextSession() throws Exception {
        sitemap("/p/A1");
        stored("A1", Stream.of(500, 502, 504).map(status -> imageOrigin + "/" + status + ".webp").toList());
        for (int status : List.of(500, 502, 504)) {
            imageRoutes.put("/" + status + ".webp", exchange -> send(exchange, status, "text/html", "error"));
        }
        BrandSiteReader reader = imageReader(reference -> true);

        BrandReadReport first = reader.read(BRAND);
        assertThat(first.getImageStopReason()).isNull();

        image("/500.webp");
        image("/502.webp");
        image("/504.webp");
        assertThat(reader.read(BRAND).getImagesDownloaded()).isEqualTo(3);
        assertThat(first.getImageServerErrors()).isEqualTo(3);
        assertThat(first.getImagesFailed()).isZero();
    }

    /** A body that goes silent ends the session of the pages, or the images, and never holds the only thread. */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void aBodyThatGoesSilentIsCutAtTheAnswerTimeout(boolean image) throws Exception {
        CountDownLatch end = new CountDownLatch(1);
        Responder silent = exchange -> {
            exchange.getResponseHeaders().add("Content-Type", image ? "image/webp" : "text/html");
            exchange.sendResponseHeaders(200, 1000);
            exchange.getResponseBody().write(new byte[10]);
            exchange.getResponseBody().flush();
            try {
                end.await(60, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
        sitemap("/p/A1");
        if (image) {
            stored("A1", List.of(imageOrigin + "/1.webp"));
            imageRoutes.put("/1.webp", silent);
        } else {
            routes.put("/p/A1", silent);
        }
        BrandSiteReader reader = imageReader(reference -> true, Duration.ofSeconds(1));
        try {
            BrandReadReport report = assertTimeoutPreemptively(Duration.ofSeconds(15), () -> reader.read(BRAND));

            assertThat(report.isRefused()).isEqualTo(!image);
            assertThat(image ? report.getImageStopReason() : report.getStopReason()).contains("connection cut");
            assertThat(imageFile(imageOrigin + "/1.webp")).doesNotExist();
        } finally {
            end.countDown();
        }
    }

    private BrandSiteReader imageReader(Predicate<String> wanted) {
        return imageReader(wanted, BrandHttpClient.ANSWER_TIMEOUT);
    }

    private BrandSiteReader imageReader(Predicate<String> wanted, Duration answerTimeout) {
        return new BrandSiteReader(catalog, store, new BarcodeValidationService(), clock,
                BrandHttpClient.defaultHttpClient(), brand -> Set.of(), new BrandImageTarget() {
                    @Override
                    public Predicate<String> wanted(String brand) {
                        return wanted;
                    }

                    @Override
                    public Path file(String url) {
                        return imageFile(url);
                    }
                }, answerTimeout);
    }

    private Path imageFile(String url) {
        return imageFolder.resolve(url.substring(url.lastIndexOf('/') + 1));
    }

    private void image(String path) {
        imageRoutes.put(path, exchange -> send(exchange, 200, "image/webp", "RIFF " + path));
    }

    /** A product page read at an earlier session, still fresh. */
    private void stored(String reference, List<String> images) {
        store.save(BRAND, new BrandPageRecord(origin + "/p/" + reference, origin + "/p/" + reference, reference,
                FIXTURE_GTIN, null, "dishwasher", List.of(), images, START, START, "hash", PageOutcome.PRODUCT, 200));
    }

    private BrandSiteReader reader() {
        return new BrandSiteReader(catalog, store, new BarcodeValidationService(), clock,
                BrandHttpClient.defaultHttpClient(), brand -> Set.of());
    }

    /** The real Bosch rules on the local server: products under /p/ (dishwasher) and /q/ (not read). */
    private BrandSiteCatalog testCatalog() {
        Site real = BrandSiteCatalog.load().sites(BRAND).getFirst().definition();
        Site local = new Site(real.id(), List.of(origin), List.of(imageOrigin), List.of(origin + "/sitemap.xml"),
                "http://127\\.0\\.0\\.1:\\d+/[pq]/(?<ref>[A-Z0-9][A-Z0-9-]*)", 1000L,
                new FieldSpec(null, null, null, null, true), List.of(new CategoryRule("/p/", "dishwasher")),
                real.extraction(), real.controlPageMarkers(), real.labels(), real.ranges());
        return new BrandSiteCatalog(List.of(new BrandSiteDefinition(BRAND, List.of(local))));
    }

    /** The real Smeg rules on the local server: the category is the "Famille" row of the page. */
    private BrandSiteCatalog smegCatalog() {
        Site real = BrandSiteCatalog.load().sites("smeg").getFirst().definition();
        Site local = new Site(real.id(), List.of(origin), List.of(imageOrigin), List.of(origin + "/sitemap.xml"),
                "http://127\\.0\\.0\\.1:\\d+/p/(?<ref>[A-Z0-9][A-Za-z0-9-]*)", 1000L, real.category(),
                real.categories(), real.extraction(), real.controlPageMarkers(), real.labels(), real.ranges());
        return new BrandSiteCatalog(List.of(new BrandSiteDefinition("smeg", List.of(local))));
    }

    private void robots(String body) {
        routes.put("/robots.txt", exchange -> send(exchange, 200, "text/plain", body));
    }

    private void sitemap(String... paths) {
        StringBuilder xml = new StringBuilder(
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n");
        for (String path : paths) {
            xml.append("<url><loc>").append(origin).append(path).append("</loc></url>\n");
        }
        String body = xml.append("</urlset>\n").toString();
        routes.put("/sitemap.xml", exchange -> send(exchange, 200, "application/xml", body));
    }

    private void page(String reference, String html) {
        routes.put("/p/" + reference, exchange -> send(exchange, 200, "text/html; charset=utf-8", html));
    }

    /** The real dishwasher page with another reference and GTIN. */
    private static String product(String reference, String gtin) throws IOException {
        return fixture("bosch-SMS25GI09F.html").replace(FIXTURE_REF, reference).replace(FIXTURE_GTIN, gtin);
    }

    /** A valid EAN-13 of the Bosch prefix. */
    private static String gtin(int seed) {
        String body = "424200549" + String.format("%03d", seed);
        int sum = 0;
        for (int i = 0; i < body.length(); i++) {
            sum += (body.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        }
        return body + (10 - sum % 10) % 10;
    }

    private List<String> paths() {
        return paths(hits);
    }

    private static List<String> paths(List<Hit> hits) {
        synchronized (hits) {
            return hits.stream().map(Hit::path).toList();
        }
    }

    private List<Long> gapsMillis() {
        return gapsMillis(hits);
    }

    private static List<Long> gapsMillis(List<Hit> hits) {
        List<Long> gaps = new ArrayList<>();
        synchronized (hits) {
            for (int i = 1; i < hits.size(); i++) {
                gaps.add((hits.get(i).nanos() - hits.get(i - 1).nanos()) / 1_000_000);
            }
        }
        return gaps;
    }

    private static void send(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void redirect(HttpExchange exchange, String location) throws IOException {
        exchange.getResponseHeaders().add("Location", location);
        exchange.sendResponseHeaders(301, -1);
    }

    static String fixture(String name) throws IOException {
        try (InputStream in = BrandSiteReaderTest.class.getResourceAsStream("/fixtures/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Hit(String path, long nanos, String userAgent) {
    }

    @FunctionalInterface
    private interface Responder {
        void respond(HttpExchange exchange) throws IOException;
    }

    private static final class MutableClock extends Clock {

        private volatile Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
