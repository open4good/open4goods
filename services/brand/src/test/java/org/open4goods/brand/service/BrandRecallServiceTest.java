package org.open4goods.brand.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.brand.config.BrandServiceProperties;
import org.open4goods.brand.model.ProductRecall;
import org.open4goods.brand.model.RecallSource;
import org.open4goods.brand.service.BrandRecallService.RecallFeed;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Recalls read from extracts of the sources downloaded on 2026-12-06:
 * <ul>
 * <li>{@code recalls/rappelconso-2026-12-06.json}: rows of the RappelConso JSON export
 * (non-food, fields of the default URL);</li>
 * <li>{@code recalls/safetygate-2026-12-06/}: four entries of the French list of Safety Gate
 * weekly reports ({@code reports.xml}) and, for each, some of its alerts kept verbatim
 * ({@code report-<id>.xml}).</li>
 * </ul>
 */
class BrandRecallServiceTest {

    private static final String UNREACHABLE_URL = "http://127.0.0.1:9/rappelconso.json";
    private static final String UNREACHABLE_SAFETY_GATE_URL = "http://127.0.0.1:9/safetygate.xml";
    private static final String SAFETY_GATE_FIXTURE = "/recalls/safetygate-2026-12-06/";

    private final SerialisationService serialisationService = new SerialisationService();

    @TempDir
    Path tmp;

    private BrandService brandService;
    private File extract;

    @BeforeEach
    void setUp() throws Exception {
        brandService = new BrandService(mock(RemoteFileCachingService.class), serialisationService,
                BrandRecallServiceTest::referential, id -> "{}");
        extract = tmp.resolve("rappelconso.json").toFile();
        Files.copy(getClass().getResourceAsStream("/recalls/rappelconso-2026-12-06.json"), extract.toPath());
    }

    @Test
    void attachesRecallsOfAReferentialBrandMostRecentFirst() {
        BrandRecallService service = service(() -> extract, Instant::now);

        assertThat(service.recallsForBrand("PHILIPS"))
                .extracting(ProductRecall::reference, ProductRecall::date)
                .containsExactly(
                        tuple("2024-11-0167", LocalDate.of(2024, 12, 24)),
                        tuple("2024-10-0019", LocalDate.of(2024, 10, 3)));

        ProductRecall latest = service.recallsForBrand("Philips").getFirst();
        assertThat(latest.source()).isEqualTo(RecallSource.RAPPELCONSO);
        assertThat(latest.productLabel()).isEqualTo("perfect care centrale vapeur");
        assertThat(latest.productCategory()).isEqualTo("appareils électriques, outils");
        assertThat(latest.risk()).isEqualTo("blessures");
        assertThat(latest.url()).isEqualTo("https://rappel.conso.gouv.fr/fiche-rappel/16603/interne");
        assertThat(latest.retrievedAt()).isEqualTo(Instant.ofEpochMilli(extract.lastModified()));
    }

    @Test
    void ignoresRecallsWhoseBrandIsNotInTheReferential() {
        BrandRecallService service = service(() -> extract, Instant::now);

        // "electrolux" is a synonym of the referential brand AEG ELECTROLUX
        assertThat(service.recallsForBrand("AEG ELECTROLUX")).extracting(ProductRecall::reference)
                .containsExactly("2022-01-0228");
        // "lg imports" and "philips avent" are other brands: no fuzzy matching
        assertThat(service.recallsForBrand("LG")).isEmpty();
        assertThat(service.recallsForBrand("PHILIPS")).extracting(ProductRecall::reference)
                .doesNotContain("2023-07-0035");
        assertThat(service.recallsForBrand("IKEA")).isEmpty();
        // External brands never feed the referential suggestions
        assertThat(brandService.getMissCounter()).isEmpty();
    }

    @Test
    void unreachableSourceWithoutCachedCopyGivesAnEmptyList() throws Exception {
        assertThat(recallsAfterLoads(cachingService(), "PHILIPS")).isEmpty();
    }

    @Test
    void unreachableSourceKeepsTheCachedCopy() throws Exception {
        RemoteFileCachingService cachingService = cachingService();
        File cached = RemoteFileCachingService.resolveCacheFile(tmp.resolve("cache").toString(), UNREACHABLE_URL);
        Files.copy(extract.toPath(), cached.toPath());
        cached.setLastModified(System.currentTimeMillis() - Duration.ofDays(3).toMillis());

        assertThat(recallsAfterLoads(cachingService, "PHILIPS")).hasSize(2);
    }

    @Test
    void failedReloadKeepsTheLastRecallsAndRetriesLater() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-06T10:00:00Z"));
        AtomicInteger loads = new AtomicInteger();
        BrandRecallService service = service(() -> {
            if (loads.incrementAndGet() > 1) {
                throw new IllegalStateException("source down");
            }
            return extract;
        }, now::get);
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);

        now.set(now.get().plus(Duration.ofHours(23)));
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
        assertThat(loads).hasValue(1);

        now.set(now.get().plus(Duration.ofHours(2)));
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
        assertThat(loads).hasValue(2);

        now.set(now.get().plus(BrandRecallService.RETRY_AFTER_FAILURE).minusSeconds(1));
        service.recallsForBrand("PHILIPS");
        assertThat(loads).hasValue(2);
        now.set(now.get().plusSeconds(1));
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
        assertThat(loads).hasValue(3);
    }

    @Test
    void downloadsNothingUntilRecallsAreRequested() throws Exception {
        RemoteFileCachingService cachingService = mock(RemoteFileCachingService.class);
        when(cachingService.getResource(anyString(), anyInt(), anyString()))
                .thenAnswer(call -> safetyGateFixture(call.getArgument(0)));
        BrandServiceProperties.Recalls properties = new BrandServiceProperties().getRecalls();
        doReturn(extract).when(cachingService).getResource(eq(properties.getRappelConsoUrl()), anyInt(), anyString());
        ExecutorService loader = Executors.newFixedThreadPool(2);

        BrandRecallService service = new BrandRecallService(cachingService, serialisationService, brandService,
                properties, loader);
        verifyNoInteractions(cachingService);

        service.recallsForBrand("PHILIPS");
        // Both loads were submitted by the first call: waiting for them, then reading
        loader.shutdown();
        assertThat(loader.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
        assertThat(service.recallsForBrand("AEG ELECTROLUX")).hasSize(1);
        assertThat(service.recallsForBrand("SAMSUNG")).extracting(ProductRecall::reference)
                .containsExactly("SR/03109/26", "A12/03093/23");
        verify(cachingService, times(1)).getResource(eq(properties.getRappelConsoUrl()), eq(1), eq("RappelConso"));
        verify(cachingService, times(1)).getResource(eq(properties.getSafetyGateReportsUrl()), eq(1),
                eq("Safety Gate weekly reports"));
        verify(cachingService, times(1)).getResource(anyString(), eq(SafetyGateRecalls.REPORT_REFRESH_DAYS),
                eq("Safety Gate Report-2024-4"));
    }

    @Test
    void rappelConsoBeingLoadedNeverHoldsACall() throws Exception {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-06T10:00:00Z"));
        AtomicReference<CountDownLatch> release = new AtomicReference<>(new CountDownLatch(1));
        AtomicInteger loads = new AtomicInteger();
        List<Thread> loadThreads = new CopyOnWriteArrayList<>();
        Executor background = task -> loadThreads.add(Thread.ofPlatform().name("test-load").start(task));
        BrandRecallService service = new BrandRecallService(brandService, now::get, List.of(new RecallFeed(
                "RappelConso", BrandRecallService.rappelConso(() -> {
                    loads.incrementAndGet();
                    release.get().await();
                    return extract;
                }, serialisationService), Duration.ofDays(1), background)));

        // First load blocked: answered at once, nothing known yet
        assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> assertThat(service.recallsForBrand("PHILIPS")).isEmpty());
        release.get().countDown();
        loadThreads.getFirst().join();
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);

        // Daily reload blocked: concurrent calls get the recalls already loaded and start no other load
        release.set(new CountDownLatch(1));
        now.set(now.get().plus(Duration.ofDays(1)));
        ExecutorService callers = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Integer>> calls = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                calls.add(() -> service.recallsForBrand("PHILIPS").size());
            }
            List<Future<Integer>> sizes = assertTimeoutPreemptively(Duration.ofSeconds(5),
                    () -> callers.invokeAll(calls));
            for (Future<Integer> size : sizes) {
                assertThat(size.get()).isEqualTo(2);
            }
        } finally {
            callers.shutdownNow();
        }
        assertThat(loadThreads).hasSize(2);

        release.get().countDown();
        loadThreads.get(1).join();
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
        assertThat(loads).hasValue(2);
        assertThat(loadThreads).hasSize(2);
    }

    @Test
    void preloadLoadsEverySourceOnceAndKeepsTheRefreshAndRetryDelays() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-06T10:00:00Z"));
        AtomicInteger rappelConsoLoads = new AtomicInteger();
        AtomicInteger safetyGateLoads = new AtomicInteger();
        // The failing source comes first: it must not prevent the other one from loading
        BrandRecallService service = service(() -> {
            rappelConsoLoads.incrementAndGet();
            throw new IllegalStateException("source down");
        }, now::get, new RecallFeed("Safety Gate", () -> {
            safetyGateLoads.incrementAndGet();
            return List.of();
        }, Duration.ofDays(1), Runnable::run));

        service.preload();
        assertThat(rappelConsoLoads).hasValue(1);
        assertThat(safetyGateLoads).hasValue(1);

        // Already loaded or waiting for its retry: neither a visit nor another preload loads again
        service.recallsForBrand("PHILIPS");
        service.preload();
        assertThat(rappelConsoLoads).hasValue(1);
        assertThat(safetyGateLoads).hasValue(1);

        now.set(now.get().plus(BrandRecallService.RETRY_AFTER_FAILURE));
        service.recallsForBrand("PHILIPS");
        assertThat(rappelConsoLoads).hasValue(2);
        assertThat(safetyGateLoads).hasValue(1);
        now.set(now.get().plus(Duration.ofDays(1)));
        service.recallsForBrand("PHILIPS");
        assertThat(safetyGateLoads).hasValue(2);
    }

    @Test
    void loadsRunOnTheNamedPoolStoppedOnClose() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        AtomicReference<Thread> loadThread = new AtomicReference<>();
        RemoteFileCachingService cachingService = mock(RemoteFileCachingService.class);
        when(cachingService.getResource(anyString(), anyInt(), anyString())).thenAnswer(call -> {
            if ("RappelConso".equals(call.getArgument(2))) {
                loadThread.set(Thread.currentThread());
                started.countDown();
                try {
                    new CountDownLatch(1).await();
                } catch (InterruptedException e) {
                    interrupted.countDown();
                    throw e;
                }
            }
            return tmp.resolve("never-downloaded.xml").toFile();
        });
        BrandRecallService service = new BrandRecallService(cachingService, serialisationService, brandService,
                recallProperties(UNREACHABLE_URL));

        assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> assertThat(service.recallsForBrand("PHILIPS")).isEmpty());
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(loadThread.get().getName()).startsWith("brand-recalls-");
        assertThat(loadThread.get().isDaemon()).isTrue();

        service.close();
        assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
        // Closed: still answered, without a new load
        assertThat(service.recallsForBrand("PHILIPS")).isEmpty();
    }

    @Test
    void attachesSafetyGateAlertsOfATopBrand() {
        BrandRecallService service = service(() -> extract, Instant::now,
                safetyGateFeed((url, days, label) -> safetyGateFixture(url), 4, Runnable::run));

        assertThat(service.recallsForBrand("SAMSUNG"))
                .extracting(ProductRecall::source, ProductRecall::reference, ProductRecall::date)
                .containsExactly(
                        tuple(RecallSource.SAFETY_GATE, "SR/03109/26", LocalDate.of(2026, 11, 24)),
                        tuple(RecallSource.SAFETY_GATE, "A12/03093/23", LocalDate.of(2024, 1, 29)));

        ProductRecall latest = service.recallsForBrand("Samsung").getFirst();
        assertThat(latest.productLabel()).isEqualTo("Chargeur USB – Fast Charger with 15 W Power");
        assertThat(latest.productCategory()).isEqualTo("Appareils et équipements électriques");
        assertThat(latest.risk()).isEqualTo("Choc électrique");
        assertThat(latest.url()).isEqualTo("https://ec.europa.eu/safety-gate-alerts/screen/webReport/alertDetail/10119514");
        assertThat(latest.retrievedAt()).isNotNull();

        // RappelConso recalls are still listed, with their own source
        assertThat(service.recallsForBrand("PHILIPS")).extracting(ProductRecall::source)
                .containsOnly(RecallSource.RAPPELCONSO).hasSize(2);
        // "Apple (counterfeit)" and "LG Energy Solution" are not the referential brands APPLE and LG
        assertThat(service.recallsForBrand("APPLE")).isEmpty();
        assertThat(service.recallsForBrand("LG")).isEmpty();
        assertThat(brandService.getMissCounter()).isEmpty();
    }

    /**
     * GOU-3997: two toy recalls whose raw brand is exactly {@code LG} (RappelConso {@code 2022-08-0002}, model
     * "lg 9341"; Safety Gate {@code A12/01292/24}, model "LG4866"), fields as published on 2026-12-08, are not LG
     * Electronics; the Safety Gate alert {@code INFO/00147/23} on an LG TV remote control is.
     */
    @Test
    void doesNotAttachToyOrChildcareRecallsOfAReferentialBrand() throws Exception {
        List<RecallFeed> feeds = lgRecallFeeds();

        BrandRecallService service = new BrandRecallService(brandService, Instant::now, feeds);
        assertThat(service.recallsForBrand("LG"))
                .extracting(ProductRecall::source, ProductRecall::reference, ProductRecall::productCategory)
                .containsExactly(tuple(RecallSource.SAFETY_GATE, "INFO/00147/23",
                        "Appareils et équipements électriques"));

        // Without the exclusion, the exact brand attaches all three
        BrandRecallService unfiltered = new BrandRecallService(brandService, Instant::now, List.of(), feeds);
        assertThat(unfiltered.recallsForBrand("LG")).extracting(ProductRecall::reference)
                .containsExactly("A12/01292/24", "INFO/00147/23", "2022-08-0002");
        assertThat(brandService.getMissCounter()).isEmpty();
    }

    @Test
    void excludedCategoriesAreConfigurableAndIgnoreCaseAccentsAndSpacing() throws Exception {
        assertThat(new BrandServiceProperties().getRecalls().getExcludedCategories())
                .containsExactly("bébés-enfants (hors alimentaire)", "Jouets");
        assertThat(BrandRecallService.categoryKey(" Bébés-enfants  (HORS alimentaire)\u00a0"))
                .isEqualTo(BrandRecallService.categoryKey("bebes-enfants (hors alimentaire)"));
        assertThat(BrandRecallService.categoryKey(null)).isEmpty();

        // Only the toy category excluded: the childcare recall of RappelConso is attached again
        BrandRecallService service = new BrandRecallService(brandService, Instant::now, List.of(" JOUETS ", ""),
                lgRecallFeeds());
        assertThat(service.recallsForBrand("LG")).extracting(ProductRecall::reference)
                .containsExactly("INFO/00147/23", "2022-08-0002");
    }

    @Test
    void warnsWhenNoRecallReadIsInAnExcludedCategory() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(BrandRecallService.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            // Default categories: the toy recall of each source is in one of them
            new BrandRecallService(brandService, Instant::now, lgRecallFeeds()).recallsForBrand("LG");
            assertThat(logs.list).extracting(ILoggingEvent::getLevel).doesNotContain(Level.WARN);

            // A category renamed at the source: no recall read matches the list any more
            new BrandRecallService(brandService, Instant::now, List.of("Jouets et jeux"), lgRecallFeeds())
                    .recallsForBrand("LG");
            assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.WARN)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .containsExactly(
                            "None of the 1 RappelConso recalls read is in an excluded category [jouets et jeux]: "
                                    + "check that the source has not renamed them",
                            "None of the 2 Safety Gate recalls read is in an excluded category [jouets et jeux]: "
                                    + "check that the source has not renamed them");
        } finally {
            logger.detachAppender(logs);
        }
    }

    /**
     * @return a RappelConso export holding recall {@code 2022-08-0002} and Safety Gate weekly reports holding alerts
     *         {@code A12/01292/24} (Report-2024-21) and {@code INFO/00147/23} (Report-2023-46), all with the raw
     *         brand {@code LG}, loaded in the calling thread
     */
    private List<RecallFeed> lgRecallFeeds() throws Exception {
        File rappelConso = tmp.resolve("rappelconso-lg.json").toFile();
        Files.writeString(rappelConso.toPath(), """
                [
                 {
                  "numero_fiche": "2022-08-0002",
                  "date_publication": "2022-08-04T10:19:10+00:00",
                  "marque_produit": "lg",
                  "libelle": "girls doctorset",
                  "categorie_produit": "bébés-enfants (hors alimentaire)",
                  "sous_categorie_produit": "jouets",
                  "risques_encourus": "arrêt respiratoire|intoxication",
                  "lien_vers_la_fiche_rappel": "https://rappel.conso.gouv.fr/fiche-rappel/7760/interne"
                 }
                ]
                """);
        String listUrl = "https://ec.europa.eu/safety-gate-alerts/api/download/weeklyReport/list/xml/fr";
        File list = tmp.resolve("safetygate-lg-reports.xml").toFile();
        Files.writeString(list.toPath(), """
                <Safety-Gate>
                  <weeklyReport><reference>Report-2024-21</reference><publicationDate>24/05/2024</publicationDate>
                    <URL>https://ec.europa.eu/safety-gate-alerts/api/download/weeklyReport/detail/xml/10000202</URL>
                  </weeklyReport>
                  <weeklyReport><reference>Report-2023-46</reference><publicationDate>17/11/2023</publicationDate>
                    <URL>https://ec.europa.eu/safety-gate-alerts/api/download/weeklyReport/detail/xml/10000176</URL>
                  </weeklyReport>
                </Safety-Gate>
                """);
        File toy = tmp.resolve("safetygate-lg-10000202.xml").toFile();
        Files.writeString(toy.toPath(), """
                <Safety-Gate><notifications>
                  <caseNumber>A12/01292/24</caseNumber><publicationDate>16-05-2024</publicationDate>
                  <reference><![CDATA[https://ec.europa.eu/safety-gate-alerts/screen/webReport/alertDetail/10013098]]></reference>
                  <category><![CDATA[Jouets]]></category><product><![CDATA[Boule gonflable]]></product>
                  <brand><![CDATA[LG]]></brand><type_numberOfModel><![CDATA[LG4866]]></type_numberOfModel>
                  <riskType><![CDATA[Risque chimique]]></riskType>
                </notifications></Safety-Gate>
                """);
        File remote = tmp.resolve("safetygate-lg-10000176.xml").toFile();
        Files.writeString(remote.toPath(), """
                <Safety-Gate><notifications>
                  <caseNumber>INFO/00147/23</caseNumber><publicationDate>09-11-2023</publicationDate>
                  <reference><![CDATA[https://ec.europa.eu/safety-gate-alerts/screen/webReport/alertDetail/10010766]]></reference>
                  <category><![CDATA[Appareils et équipements électriques]]></category>
                  <product><![CDATA[Télécommande ]]></product><brand><![CDATA[LG]]></brand><name><![CDATA[]]></name>
                  <riskType><![CDATA[Environnement]]></riskType>
                </notifications></Safety-Gate>
                """);
        SafetyGateRecalls.ResourceFetcher fetcher = (url, days, label) -> url.equals(listUrl) ? list
                : url.endsWith("/10000202") ? toy : remote;
        return List.of(
                new RecallFeed("RappelConso", BrandRecallService.rappelConso(() -> rappelConso, serialisationService),
                        Duration.ofDays(1), Runnable::run),
                new RecallFeed("Safety Gate", new SafetyGateRecalls(fetcher, listUrl, 2, 1), Duration.ofDays(1),
                        Runnable::run));
    }

    @Test
    void readsOnlyTheMostRecentWeeklyReports() {
        List<String> fetched = new ArrayList<>();
        BrandRecallService service = service(() -> extract, Instant::now, safetyGateFeed((url, days, label) -> {
            fetched.add(label);
            return safetyGateFixture(url);
        }, 3, Runnable::run));

        assertThat(service.recallsForBrand("SAMSUNG")).extracting(ProductRecall::reference)
                .containsExactly("SR/03109/26");
        assertThat(fetched).containsExactly("Safety Gate weekly reports", "Safety Gate Report-2026-44",
                "Safety Gate Report-2025-32", "Safety Gate Report-2024-27");
    }

    @Test
    void safetyGateIsLoadedInTheBackgroundOnce() {
        List<Runnable> tasks = new CopyOnWriteArrayList<>();
        Executor background = tasks::add;
        BrandRecallService service = service(() -> extract, Instant::now,
                safetyGateFeed((url, days, label) -> safetyGateFixture(url), 4, background));

        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
        assertThat(service.recallsForBrand("SAMSUNG")).isEmpty();
        assertThat(tasks).hasSize(1);

        tasks.getFirst().run();
        assertThat(service.recallsForBrand("SAMSUNG")).hasSize(2);
        assertThat(tasks).hasSize(1);
    }

    @Test
    void missingWeeklyReportKeepsTheLastAlerts() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-06T10:00:00Z"));
        AtomicInteger loads = new AtomicInteger();
        BrandRecallService service = service(() -> extract, now::get, safetyGateFeed((url, days, label) -> {
            if (label.equals("Safety Gate weekly reports")) {
                loads.incrementAndGet();
            }
            if (loads.get() > 1 && label.equals("Safety Gate Report-2024-4")) {
                return tmp.resolve("never-downloaded.xml").toFile();
            }
            return safetyGateFixture(url);
        }, 4, Runnable::run));
        assertThat(service.recallsForBrand("SAMSUNG")).hasSize(2);

        now.set(now.get().plus(Duration.ofDays(1)));
        assertThat(service.recallsForBrand("SAMSUNG")).hasSize(2);
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
        assertThat(loads).hasValue(2);
    }

    @Test
    void unreachableSafetyGateWithoutCachedCopyGivesNoAlert() {
        RemoteFileCachingService cachingService = cachingService();
        BrandRecallService service = service(() -> extract, Instant::now,
                new RecallFeed("Safety Gate", new SafetyGateRecalls(cachingService::getResource,
                        UNREACHABLE_SAFETY_GATE_URL, 4, 1), Duration.ofDays(1), Runnable::run));

        assertThat(service.recallsForBrand("SAMSUNG")).isEmpty();
        assertThat(service.recallsForBrand("PHILIPS")).hasSize(2);
    }

    @Test
    void unreachableSafetyGateKeepsTheCachedCopy() throws Exception {
        RemoteFileCachingService cachingService = cachingService();
        String cacheFolder = tmp.resolve("cache").toString();
        File cachedList = RemoteFileCachingService.resolveCacheFile(cacheFolder, UNREACHABLE_SAFETY_GATE_URL);
        Files.copy(safetyGateFixture(UNREACHABLE_SAFETY_GATE_URL).toPath(), cachedList.toPath());
        cachedList.setLastModified(System.currentTimeMillis() - Duration.ofDays(3).toMillis());
        for (SafetyGateRecalls.WeeklyReport report : SafetyGateRecalls
                .latestReports(SafetyGateRecalls.records(cachedList, "weeklyReport"), 4)) {
            // Published reports cached and fresh: nothing is downloaded
            Files.copy(safetyGateFixture(report.url()).toPath(),
                    RemoteFileCachingService.resolveCacheFile(cacheFolder, report.url()).toPath());
        }
        BrandRecallService service = service(() -> extract, Instant::now,
                new RecallFeed("Safety Gate", new SafetyGateRecalls(cachingService::getResource,
                        UNREACHABLE_SAFETY_GATE_URL, 4, 1), Duration.ofDays(1), Runnable::run));

        assertThat(service.recallsForBrand("SAMSUNG")).hasSize(2);
    }

    private BrandRecallService service(BrandRecallService.RecallFileLoader loader, Supplier<Instant> clock,
            RecallFeed... others) {
        List<RecallFeed> feeds = new ArrayList<>();
        feeds.add(new RecallFeed("RappelConso", BrandRecallService.rappelConso(loader, serialisationService),
                Duration.ofDays(1), Runnable::run));
        feeds.addAll(List.of(others));
        return new BrandRecallService(brandService, clock, feeds);
    }

    /**
     * @return the recalls of the brand once the loads submitted by a first call to a service with the default sources
     *         ({@link #UNREACHABLE_URL}, {@link #UNREACHABLE_SAFETY_GATE_URL}) are over
     */
    private List<ProductRecall> recallsAfterLoads(RemoteFileCachingService cachingService, String brand)
            throws Exception {
        ExecutorService loader = Executors.newFixedThreadPool(2);
        BrandRecallService service = new BrandRecallService(cachingService, serialisationService, brandService,
                recallProperties(UNREACHABLE_URL), loader);
        service.recallsForBrand(brand);
        loader.shutdown();
        assertThat(loader.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        return service.recallsForBrand(brand);
    }

    private static RecallFeed safetyGateFeed(SafetyGateRecalls.ResourceFetcher fetcher, int weeks,
            Executor executor) {
        return new RecallFeed("Safety Gate",
                new SafetyGateRecalls(fetcher, new BrandServiceProperties().getRecalls().getSafetyGateReportsUrl(),
                        weeks, 1),
                Duration.ofDays(1), executor);
    }

    /**
     * @return the fixture of a weekly report URL, or the list of the weekly reports for any other URL
     */
    private static File safetyGateFixture(String url) throws Exception {
        Matcher report = Pattern.compile("/detail/xml/(\\d+)").matcher(url);
        String name = report.find() ? "report-" + report.group(1) + ".xml" : "reports.xml";
        return Path.of(BrandRecallServiceTest.class.getResource(SAFETY_GATE_FIXTURE + name).toURI()).toFile();
    }

    private RemoteFileCachingService cachingService() {
        RemoteFileCachingProperties properties = new RemoteFileCachingProperties();
        properties.setConnectionTimeout(1000);
        properties.setReadTimeout(1000);
        return new RemoteFileCachingService(tmp.resolve("cache").toString(), properties, tmp.resolve("feeds").toFile());
    }

    private static BrandServiceProperties.Recalls recallProperties(String url) {
        BrandServiceProperties.Recalls properties = new BrandServiceProperties().getRecalls();
        properties.setRappelConsoUrl(url);
        properties.setSafetyGateReportsUrl(UNREACHABLE_SAFETY_GATE_URL);
        return properties;
    }

    private static String referential() {
        return """
                {
                  "version": 3,
                  "brands": [
                    { "canonicalName": "PHILIPS", "company-id": "koninklijke-philips-nv", "synonyms": [] },
                    { "canonicalName": "AEG ELECTROLUX", "company-id": "electrolux-ab", "synonyms": ["Electrolux"] },
                    { "canonicalName": "LG", "company-id": "lg-electronics-inc", "synonyms": ["LG Electronics"] },
                    { "canonicalName": "SAMSUNG", "company-id": "samsung-electronics-co-ltd", "synonyms": [] },
                    { "canonicalName": "APPLE", "company-id": "apple-inc", "synonyms": [] }
                  ],
                  "suggestions": []
                }
                """;
    }
}
