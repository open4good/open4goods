package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService.MerchantDomain;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.google.shopping.css.v1.CssProductInput;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/** Synchronisation scenarios with the simulated client: no network call. */
@Timeout(60)
@ExtendWith(OutputCaptureExtension.class)
class CssSyncServiceTest {

    @TempDir
    Path tmp;

    private final Map<String, Product> index = new LinkedHashMap<>();
    private final List<VerticalConfig> verticals = new ArrayList<>(List.of(CssTestFixtures.vertical()));
    /** Products of the verticals other than the first one, by vertical id. */
    private final Map<String, Map<String, Product>> otherIndexes = new LinkedHashMap<>();
    /** Order of the reads, the end of the read and the calls, to prove the read ends before sending. */
    private final List<String> events = Collections.synchronizedList(new ArrayList<>());
    private final SimulatedCssProductsClient client = new SimulatedCssProductsClient() {
        @Override
        public void insert(CssProductInput input) {
            overlap("insert", input.getRawProvidedId(), () -> super.insert(input));
        }

        @Override
        public void delete(String rawProvidedId, String contentLanguage, String feedLabel) {
            overlap("delete", rawProvidedId, () -> super.delete(rawProvidedId, contentLanguage, feedLabel));
        }
    };
    /** What a call does before its answer, by product: wait, fail... Runs on the call thread. */
    private final Map<String, Runnable> behaviours = new ConcurrentHashMap<>();
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger maxInFlight = new AtomicInteger();
    private final List<CssSyncService> services = new ArrayList<>();
    /** Set to make the read of the vertical fail after this many products. */
    private Integer failReadAfter;
    private ProductRepository repository;
    /** Waits of the run thread; each one moves the test clock, as a real sleep does. */
    private final List<Long> sleeps = new ArrayList<>();
    private Runnable beforeSleep = () -> {
    };
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private CssProperties properties;
    private TestClock clock;
    /** Answer of {@link MerchantDomainsService#partnersLoaded()}: false as after a restart with the api down. */
    private boolean partnersLoaded = true;
    /** Verticals whose read fails at once. */
    private final List<String> failingVerticals = new ArrayList<>();
    /** Datasource whose merchant domain resolution throws: the products offered by it fail. */
    private static final String FAILING_DATASOURCE = "boom.fr";

    @BeforeEach
    void setUp() {
        properties = new CssProperties();
        properties.getSync().setEnabled(true);
        properties.getSync().setStateFile(tmp.resolve("state.json").toString());
        properties.getSync().setMaxRequestsPerSecond(0);
        // The scenarios delete more than 10 % of a few products: the guard has its own tests
        properties.getSync().setMaxDeleteRatio(1);
        clock = new TestClock(Instant.parse("2026-11-10T08:00:00Z"));
    }

    @AfterEach
    void stop() {
        services.forEach(CssSyncService::destroy);
    }

    private void overlap(String operation, String id, Runnable answer) {
        events.add(operation + " " + id);
        maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
        try {
            behaviours.getOrDefault(id, () -> {
            }).run();
            answer.run();
        } finally {
            inFlight.decrementAndGet();
            events.add("answered " + id);
        }
    }

    /** A slow answer: the run thread has time to go on if it does not wait for it. */
    private static void slow() {
        try {
            Thread.sleep(50);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private static void waitUntil(BooleanSupplier condition) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("timeout");
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(2));
        }
    }

    private Map<String, CssSyncState.Entry> savedState() {
        try {
            return new CssSyncStateStore(tmp.resolve("state.json")).load().entries();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    /** Waits for another thread; a wait that never ends fails the test instead of blocking it. */
    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(20, TimeUnit.SECONDS)) {
                throw new AssertionError("timeout");
            }
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    /** Keeps a call in flight until the run has recorded these failures, plus the time to leave its sending loop. */
    private void answerOnceFailed(String reason, int failures) {
        waitUntil(() -> meters.find("css.products.call.duration").tag("result", reason).timers().stream()
                .mapToLong(t -> t.count()).sum() >= failures);
        slow();
    }

    private static Runnable refuse(String reason) {
        return () -> {
            throw new CssClientException(reason, "refused", null);
        };
    }

    private List<String> calls() {
        synchronized (events) {
            return events.stream().filter(e -> e.startsWith("insert") || e.startsWith("delete")).toList();
        }
    }

    private CssSyncService service() {
        repository = mock(ProductRepository.class);
        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> {
            String vertical = i.<VerticalConfig>getArgument(0).getId();
            if (failingVerticals.contains(vertical)) {
                throw new IllegalStateException("vertical read failed");
            }
            return read(otherIndexes.getOrDefault(vertical, index));
        });
        VerticalsConfigService verticalsConfig = mock(VerticalsConfigService.class);
        when(verticalsConfig.getConfigsWithoutDefault(true)).thenReturn(verticals);
        MerchantDomainsService domains = mock(MerchantDomainsService.class);
        Function<String, MerchantDomain> fixture = CssTestFixtures.resolver();
        Function<String, MerchantDomain> resolver = name -> {
            if (FAILING_DATASOURCE.equals(name)) {
                throw new IllegalStateException("resolution failed");
            }
            return fixture.apply(name);
        };
        when(domains.domainResolver()).thenReturn(resolver);
        when(domains.partnersLoaded()).thenAnswer(i -> partnersLoaded);
        CssProductInputMapper mapper = CssTestFixtures.mapper(properties, clock);
        CssSyncService service = new CssSyncService(repository, verticalsConfig, domains,
                CssTestFixtures.eligibility(properties),
                mapper, client, properties, meters, clock, millis -> {
                    beforeSleep.run();
                    sleeps.add(millis);
                    clock.advance(Duration.ofMillis(millis));
                });
        services.add(service);
        return service;
    }

    /** The vertical read as the point in time read does: lazily, failing like an incomplete read when asked. */
    private Stream<Product> read(Map<String, Product> indexed) {
        List<Product> products = new ArrayList<>(indexed.values());
        Iterator<Product> source = products.iterator();
        Iterator<Product> reader = new Iterator<>() {
            int read;

            @Override
            public boolean hasNext() {
                if (failReadAfter != null && read == failReadAfter) {
                    throw new IllegalStateException("vertical read incomplete");
                }
                return source.hasNext();
            }

            @Override
            public Product next() {
                read++;
                Product product = source.next();
                events.add("read " + product.gtin());
                return product;
            }
        };
        return StreamSupport.stream(Spliterators.spliteratorUnknownSize(reader, Spliterator.ORDERED), false)
                .onClose(() -> events.add("read closed"));
    }

    /** Valid GTIN-13 built from a 12 digit base. */
    private static String gtin(int n) {
        String base = String.format("400638%06d", n);
        int sum = 0;
        for (int i = 0; i < 12; i++) {
            sum += (base.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        }
        return base + (10 - sum % 10) % 10;
    }

    private Product put(int n, String title, boolean eligible) {
        return eligible ? put(n, title, "shop-a.fr", "shop-b.fr") : put(n, title, "shop-a.fr");
    }

    private Product put(int n, String title, String... datasources) {
        Product p = CssTestFixtures.product(java.util.Arrays.stream(datasources)
                .map(d -> CssTestFixtures.offer(d, 100)).toArray(org.open4goods.model.price.AggregatedPrice[]::new));
        String gtin = gtin(n);
        p.setId(Long.parseLong(gtin));
        p.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, gtin);
        p.getNames().getDisplayName().put("fr", title);
        // The CSS title is brand and model (GOU-4566): the model follows the title
        p.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL,
                title.startsWith("Acme ") ? title.substring("Acme ".length()) : title);
        p.getNames().getUrl().put("fr", "produit-" + gtin);
        index.put(gtin, p);
        return p;
    }

    @Test
    void firstSendInsertsEveryEligibleProductOnceAndSurvivesRestart() throws IOException {
        put(1, "Acme X-100", true);
        put(2, "Acme X-200", true);
        put(3, "Acme seul marchand", false);

        CssSyncReport first = service().run();

        assertThat(first.inserted()).isEqualTo(2);
        assertThat(first.examined()).isEqualTo(3);
        assertThat(client.inserted()).hasSize(2);
        assertThat(meters.counter("css.products.sent", "type", "insert").count()).isEqualTo(2);
        assertThat(meters.find("css.products.sync.duration").timer()).isNotNull();

        // New instance, same state file: nothing is sent again
        clock.advance(Duration.ofHours(1));
        CssSyncReport second = service().run();
        assertThat(second.inserted()).isZero();
        assertThat(second.unchanged()).isEqualTo(2);
        assertThat(client.inserted()).hasSize(2);
    }

    @Test
    void completedRunsAreKeptInTheHistoryAcrossRestarts() throws IOException {
        put(1, "Acme X-100", true);
        service().run();
        put(1, "Acme X-100 nouvelle édition", true);
        clock.advance(Duration.ofHours(6));
        service().run();

        // New beans on the same files: the restart keeps both runs
        CssSyncStatsService.SyncWindow window = new CssSyncStatsService(properties, clock).lastRuns(Duration.ofHours(24));
        assertThat(window.runs()).isEqualTo(2);
        assertThat(window.inserted()).isEqualTo(2);
        assertThat(window.lastRunAt()).isEqualTo("2026-11-10T14:00:00Z");
        assertThat(new CssSyncStatsService(properties, clock).heldProducts(Duration.ofHours(24)).byVertical())
                .containsOnlyKeys(CssTestFixtures.vertical().getId());
    }

    @Test
    void modifiedProductIsInsertedAgain() throws IOException {
        put(1, "Acme X-100", true);
        service().run();

        put(1, "Acme X-100 nouvelle édition", true);
        clock.advance(Duration.ofHours(1));
        CssSyncReport report = service().run();

        assertThat(report.inserted()).isEqualTo(1);
        assertThat(client.inserted()).hasSize(2);
        assertThat(client.inserted().get(1).getAttributes().getTitle()).isEqualTo("Acme X-100 nouvelle édition");
    }

    @Test
    void noLongerEligibleOrRemovedProductIsDeleted() throws IOException {
        put(1, "Acme X-100", true);
        put(2, "Acme X-200", true);
        service().run();

        put(1, "Acme X-100", false); // loses its second merchant
        index.remove(gtin(2)); // disappears from the index
        clock.advance(Duration.ofHours(1));
        CssSyncReport report = service().run();

        assertThat(report.deleted()).isEqualTo(2);
        assertThat(client.deleted()).containsExactlyInAnyOrder(gtin(1), gtin(2));
        assertThat(meters.counter("css.products.deleted").count()).isEqualTo(2);

        // Deleted products are forgotten: nothing more to do
        assertThat(service().run().deleted()).isZero();
    }

    @Test
    void unchangedProductIsSentAgainBeforeExpirationOnly() throws IOException {
        put(1, "Acme X-100", true); // expiration: 3 days, resend-before: 24 h
        service().run();

        clock.advance(Duration.ofHours(24));
        assertThat(service().run().renewed()).isZero();

        clock.advance(Duration.ofHours(25)); // 49 h: expires in 23 h
        CssSyncReport report = service().run();
        assertThat(report.renewed()).isEqualTo(1);
        assertThat(report.inserted()).isZero();
        assertThat(client.inserted()).hasSize(2);
        assertThat(client.inserted().get(1).getAttributes().getExpirationDate().getSeconds())
                .isGreaterThan(client.inserted().get(0).getAttributes().getExpirationDate().getSeconds());

        // Right after a renewal nothing is due
        clock.advance(Duration.ofHours(1));
        assertThat(service().run().renewed()).isZero();
    }

    @Test
    void productLosingItsOffersIsNotRenewedAndExpiresByItself() throws IOException {
        put(1, "Acme X-100", true);
        service().run();

        put(1, "Acme X-100", false);
        clock.advance(Duration.ofDays(4)); // already expired at Google
        CssSyncReport report = service().run();

        assertThat(report.expired()).isEqualTo(1);
        assertThat(report.deleted()).isZero();
        assertThat(client.deleted()).isEmpty();
        assertThat(meters.counter("css.products.expired").count()).isEqualTo(1);
    }

    @Test
    void partialFailureThenResumeOnlySendsWhatFailed() throws IOException {
        put(1, "A", true);
        put(2, "B", true);
        put(3, "C", true);
        client.failFor(gtin(2));

        CssSyncReport first = service().run();
        assertThat(first.inserted()).isEqualTo(2);
        assertThat(first.rejected()).containsEntry("SIMULATED_FAILURE", 1L);
        assertThat(meters.counter("css.products.rejected", "reason", "SIMULATED_FAILURE").count()).isEqualTo(1);

        client.stopFailing();
        clock.advance(Duration.ofMinutes(10));
        CssSyncReport second = service().run();

        assertThat(second.inserted()).isEqualTo(1);
        assertThat(second.unchanged()).isEqualTo(2);
        assertThat(client.inserted()).hasSize(3);
    }

    @Test
    void tooManyConsecutiveFailuresAbortTheRun() throws IOException {
        properties.getSync().setMaxConcurrentRequests(1); // exact count: no other call in flight at the abort
        properties.getSync().setMaxConsecutiveFailures(2);
        for (int i = 1; i <= 5; i++) {
            put(i, "P" + i, true);
            client.failFor(gtin(i));
        }

        CssSyncReport report = service().run();

        assertThat(report.aborted()).isTrue();
        assertThat(report.rejectedCount()).isEqualTo(2);
    }

    @Test
    void capLimitsTheCallsPerRunAndTheNextRunContinues() throws IOException {
        properties.getSync().setMaxProductsPerRun(2);
        for (int i = 1; i <= 5; i++) {
            put(i, "P" + i, true);
        }

        CssSyncReport first = service().run();
        assertThat(first.inserted()).isEqualTo(2);
        assertThat(first.capped()).isTrue();

        clock.advance(Duration.ofMinutes(10));
        CssSyncReport second = service().run();
        assertThat(second.inserted()).isEqualTo(2);
        assertThat(client.inserted()).hasSize(4);
    }

    @Test
    void verticalFilterSkipsOtherVerticals() throws IOException {
        put(1, "A", true);
        properties.getSync().getVerticals().add("other");

        CssSyncReport report = service().run();

        assertThat(report.examined()).isZero();
        assertThat(client.inserted()).isEmpty();
    }

    @Test
    void closedGtinListSendsOnlyTheListedProductsRunAfterRun() throws IOException {
        for (int i = 1; i <= 5; i++) {
            put(i, "P" + i, true);
        }
        properties.getSync().getGtins().addAll(List.of(gtin(2), " " + gtin(4) + " "));

        CssSyncReport first = service().run();
        assertThat(first.inserted()).isEqualTo(2);
        assertThat(first.examined()).isEqualTo(2);
        assertThat(client.inserted()).extracting(i -> i.getRawProvidedId())
                .containsExactlyInAnyOrder(gtin(2), gtin(4));

        // Next runs (every 6 h) never extend the sample
        clock.advance(Duration.ofHours(6));
        CssSyncReport second = service().run();
        assertThat(second.inserted()).isZero();
        assertThat(second.deleted()).isZero();
        assertThat(client.inserted()).hasSize(2);
    }

    @Test
    void productRemovedFromTheClosedListIsDeleted() throws IOException {
        put(1, "A", true);
        put(2, "B", true);
        properties.getSync().getGtins().addAll(List.of(gtin(1), gtin(2)));
        service().run();

        properties.getSync().getGtins().remove(gtin(2));
        clock.advance(Duration.ofHours(6));
        CssSyncReport report = service().run();

        assertThat(report.deleted()).isEqualTo(1);
        assertThat(client.deleted()).containsExactly(gtin(2));
    }

    @Test
    void verticalIsReadByPointInTimeAndEntirelyBeforeTheFirstCall() throws IOException {
        put(1, "A", true);
        put(2, "B", true);
        service().run();
        put(1, "A", false); // to delete
        put(2, "B2", true); // to send again
        put(3, "C", true); // new
        events.clear();

        clock.advance(Duration.ofHours(6));
        service().run();

        assertThat(events.subList(0, 4)).containsExactly("read " + gtin(1), "read " + gtin(2), "read " + gtin(3),
                "read closed");
        assertThat(calls()).containsExactlyInAnyOrder("delete " + gtin(1), "insert " + gtin(2), "insert " + gtin(3));
    }

    @Test
    void readFailureInAVerticalDeletesNothingAndKeepsTheState() throws IOException {
        put(1, "A", true);
        put(2, "B", true);
        put(3, "C", true);
        service().run();
        outOfStock(put(1, "A", true)); // would be deleted for its headline offer, which no guard withholds
        put(2, "B2", true); // would be sent again
        index.remove(gtin(3)); // would be deleted as gone
        failReadAfter = 2;

        clock.advance(Duration.ofHours(6));
        CssSyncReport failed = service().run();

        assertThat(client.deleted()).isEmpty();
        assertThat(client.inserted()).hasSize(3);
        assertThat(events).contains("read closed");
        // The skipped vertical is counted in the run kept in the history, for Metriks (GOU-4569)
        assertThat(failed.verticalErrors()).isEqualTo(1);
        assertThat(failed.aborted()).isFalse();
        List<CssSyncHistoryStore.Run> runs = CssSyncHistoryStore.nextTo(tmp.resolve("state.json")).read();
        assertThat(runs).hasSize(2);
        assertThat(runs.getLast().report().verticalErrors()).isEqualTo(1);
        assertThat(runs.getLast().report().examined()).isEqualTo(2);
        assertThat(runs.getFirst().report().verticalErrors()).isZero();
        // The state of the products already sent is kept: once the read works, only the changes are sent
        failReadAfter = null;
        put(3, "C", true);
        CssSyncReport report = service().run();
        assertThat(report.deleted()).isEqualTo(1);
        assertThat(report.inserted()).isEqualTo(1);
        assertThat(report.unchanged()).isEqualTo(1);
    }

    @Test
    void errorOnAProductSkipsItAndTheOthersAreSent() throws IOException {
        put(1, "A", true);
        put(2, "B", FAILING_DATASOURCE, "shop-b.fr");
        put(3, "C", true);

        CssSyncReport report = service().run();

        assertThat(report.productErrors()).isEqualTo(1);
        assertThat(report.inserted()).isEqualTo(2);
        assertThat(report.aborted()).isFalse();
        // Calls run in parallel: the order of the sends is not fixed
        assertThat(client.inserted()).extracting(CssProductInput::getRawProvidedId)
                .containsExactlyInAnyOrder(gtin(1), gtin(3));
        assertThat(meters.counter("css.products.errors").count()).isEqualTo(1);
    }

    @Test
    void errorOnAHeldProductNeitherDeletesNorForgetsIt() throws IOException {
        put(1, "A", true);
        put(2, "B", true);
        service().run();
        put(2, "B", FAILING_DATASOURCE, "shop-b.fr");

        clock.advance(Duration.ofHours(6));
        CssSyncReport report = service().run();

        assertThat(report.productErrors()).isEqualTo(1);
        assertThat(client.deleted()).isEmpty();
        assertThat(savedState()).containsKey(gtin(2));
    }

    @Test
    void errorInAVerticalSkipsItAndTheNextOnesAreTreated() throws IOException {
        put(1, "A", true);
        service().run();
        index.remove(gtin(1)); // would be deleted as gone if the failed vertical counted as scanned
        failingVerticals.add("tv");
        VerticalConfig fridge = CssTestFixtures.vertical();
        fridge.setId("refrigerator");
        verticals.add(fridge);
        Product second = put(4, "Réfrigérateur", true);
        index.remove(gtin(4));
        otherIndexes.put("refrigerator", Map.of(gtin(4), second));

        clock.advance(Duration.ofHours(6));
        CssSyncReport report = service().run();

        assertThat(report.verticalErrors()).isEqualTo(1);
        assertThat(report.inserted()).isEqualTo(1);
        assertThat(client.inserted()).extracting(CssProductInput::getRawProvidedId).contains(gtin(4));
        assertThat(client.deleted()).isEmpty();
        assertThat(savedState()).containsKeys(gtin(1), gtin(4));
    }

    @Test
    void onlyTheHeadlineOfferDeletesGoWhileTheAffiliationPartnersAreNotLoaded() throws IOException {
        put(1, "A", true);
        put(2, "B", true);
        put(3, "C", true);
        service().run();
        put(1, "A", false);
        index.remove(gtin(2));
        outOfStock(put(3, "C", false)); // too few merchants as well: its headline offer is enough
        partnersLoaded = false;

        clock.advance(Duration.ofHours(6));
        CssSyncReport report = service().run();

        assertThat(client.deleted()).containsExactly(gtin(3));
        assertThat(report.deleted()).isEqualTo(1);
        assertThat(report.offerDeleted()).isEqualTo(1);
        assertThat(report.deletesWithheld()).isEqualTo(2);
        assertThat(report.deleteGuard()).isEqualTo(CssSyncReport.GUARD_NO_PARTNERS);
        assertThat(savedState()).containsOnlyKeys(gtin(1), gtin(2));

        // Partners back: the deletes go
        partnersLoaded = true;
        clock.advance(Duration.ofHours(6));
        assertThat(service().run().deleted()).isEqualTo(2);
    }

    /** 100 held products and the default ratio of 10 %, 6 h before the next run. */
    private void hold100Products() throws IOException {
        properties.getSync().setMaxDeleteRatio(new CssProperties().getSync().getMaxDeleteRatio());
        for (int i = 1; i <= 100; i++) {
            put(i, "P" + i, true);
        }
        service().run();
        clock.advance(Duration.ofHours(6));
        events.clear();
    }

    /** Every offer out of stock: {@code UNUSABLE_HEADLINE_OFFER}. */
    private static void outOfStock(Product product) {
        product.getPrice().getOffers().forEach(o -> o.setQuantityInStock(0));
    }

    /** Rejects the products {@code from} to {@code to} for their headline offer, by each of its three reasons. */
    private void rejectForHeadlineOffer(int from, int to) {
        // The eligibility of the fixtures reads the system clock: past the 24 h of the headline offer, still fresh (48 h)
        long stale = System.currentTimeMillis() - Duration.ofHours(30).toMillis();
        for (int i = from; i <= to; i++) {
            switch (i % 3) {
                case 0 -> outOfStock(put(i, "P" + i, true));
                case 1 -> put(i, "P" + i, true).getPrice().getOffers().forEach(o -> o.setTimeStamp(stale));
                default -> put(i, "P" + i, new String[0]); // NO_FRESH_OFFER
            }
        }
    }

    private void removeFromTheIndex(int from, int to) {
        for (int i = from; i <= to; i++) {
            index.remove(gtin(i));
        }
    }

    @Test
    void halfOfTheProductsRejectedForTheirHeadlineOfferAreAllDeleted() throws IOException {
        hold100Products();
        rejectForHeadlineOffer(1, 50);

        CssSyncReport report = service().run();

        assertThat(client.deleted()).hasSize(50);
        assertThat(report.deleted()).isEqualTo(50);
        assertThat(report.offerDeleted()).isEqualTo(50);
        assertThat(report.deletesWithheld()).isZero();
        assertThat(report.deleteGuard()).isNull();
        assertThat(savedState()).hasSize(50);
        assertThat(CssSyncHistoryStore.nextTo(tmp.resolve("state.json")).read().getLast().report()).isEqualTo(report);
    }

    private static void stock(Product product, InStock stock) {
        product.getPrice().getOffers().forEach(o -> o.setStockStatus(stock));
    }

    /**
     * GOU-4907: held products whose headline offer is no longer confirmed are deleted, whatever the guards on the
     * other deletes, even with too few merchants as when the partners are not loaded.
     */
    @Test
    void heldProductsOfUnconfirmedStockAreDeletedUnderBothGuards() throws IOException {
        properties.setRequireConfirmedStock(true);
        properties.getSync().setMaxDeleteRatio(0.10);
        for (int i = 1; i <= 10; i++) {
            stock(put(i, "P" + i, true), InStock.INSTOCK);
        }
        assertThat(service().run().inserted()).isEqualTo(10);
        stock(put(1, "P1", true), InStock.UNKNOWN);
        stock(put(2, "P2", false), null); // a single merchant as well
        removeFromTheIndex(9, 10);

        clock.advance(Duration.ofHours(6));
        CssSyncReport tooMany = service().run();

        assertThat(client.deleted()).containsExactlyInAnyOrder(gtin(1), gtin(2));
        assertThat(tooMany.offerDeleted()).isEqualTo(2);
        assertThat(tooMany.deletesWithheld()).isEqualTo(2);
        assertThat(tooMany.deleteGuard()).isEqualTo(CssSyncReport.GUARD_TOO_MANY_DELETES);

        stock(put(3, "P3", false), InStock.OUTOFSTOCK);
        partnersLoaded = false;
        clock.advance(Duration.ofHours(6));
        CssSyncReport noPartners = service().run();

        assertThat(client.deleted()).contains(gtin(3)).hasSize(3);
        assertThat(noPartners.deleteGuard()).isEqualTo(CssSyncReport.GUARD_NO_PARTNERS);
    }

    /**
     * GOU-4907: the measure covers the products read that pass every other rule, the closed list only when there is
     * one, and does not depend on the setting. It reads the vertical once.
     */
    @Test
    void reportCountsTheStockOfTheHeadlineOffersWhateverTheSetting() throws IOException {
        stock(put(1, "A", true), InStock.INSTOCK);
        stock(put(2, "B", true), InStock.UNKNOWN);
        stock(put(3, "C", true), InStock.OUTOFSTOCK);
        put(4, "D", true); // never read
        stock(put(5, "E", false), InStock.UNKNOWN); // left out by another rule
        stock(put(6, "F", true), InStock.UNKNOWN); // outside the closed list
        IntStream.rangeClosed(1, 5).forEach(i -> properties.getSync().getGtins().add(gtin(i)));

        CssSyncReport off = service().run();
        verify(repository, times(1)).getProductsMatchingVerticalId(any());
        properties.setRequireConfirmedStock(true);
        clock.advance(Duration.ofHours(6));
        CssSyncReport on = service().run();

        assertThat(off.inserted()).isEqualTo(4);
        assertThat(on.offerDeleted()).isEqualTo(3);
        assertThat(off.headlineStock()).isEqualTo(new CssHeadlineStock(1, 1, 1, 1, 0)).isEqualTo(on.headlineStock());
        assertThat(CssSyncHistoryStore.nextTo(tmp.resolve("state.json")).read())
                .extracting(CssSyncHistoryStore.Run::report).containsExactly(off, on);

        properties.getSync().getGtins().clear();
        assertThat(service().run().headlineStock()).isEqualTo(new CssHeadlineStock(1, 2, 1, 1, 0));
    }

    /** A product of two merchants whose headline offer, the cheapest, comes from {@code source} in this many days. */
    private Product putHeadline(int n, String source, Integer days) {
        Product p = put(n, "P" + n, source, "shop-z.fr");
        p.getPrice().getOffers().forEach(o -> {
            boolean headline = source.equals(o.getDatasourceName());
            o.setPrice(headline ? 100d : 110d);
            o.setShippingTime(headline ? days : Integer.valueOf(1));
        });
        return p;
    }

    /**
     * GOU-4949: turning on the merchant list, then the delivery limit, deletes every held product they refuse, beyond
     * the ratio of the other deletes and with the partners not loaded; the others are left alone.
     */
    @Test
    void heldProductsOfAListedMerchantOrDeliveredTooLateAreDeletedWithoutGuard() throws IOException {
        properties.getSync().setMaxDeleteRatio(new CssProperties().getSync().getMaxDeleteRatio());
        IntStream.rangeClosed(1, 10).forEach(i -> putHeadline(i, "shop-a.fr", 15));
        IntStream.rangeClosed(11, 20).forEach(i -> putHeadline(i, "shop-b.fr", 14));
        IntStream.rangeClosed(21, 30).forEach(i -> putHeadline(i, "shop-c.fr", 15));
        IntStream.rangeClosed(31, 40).forEach(i -> putHeadline(i, "shop-c.fr", null));
        assertThat(service().run().inserted()).isEqualTo(40);

        // Listed, but never at the top: nothing changes, not even the fingerprint of an input
        properties.setExcludedHeadlineMerchants(Set.of("shop-z.fr"));
        clock.advance(Duration.ofHours(1));
        CssSyncReport notAtTheTop = service().run();
        assertThat(notAtTheTop.unchanged()).isEqualTo(40);
        assertThat(notAtTheTop.deleted()).isZero();

        properties.setExcludedHeadlineMerchants(Set.of(" Shop-A.fr"));
        clock.advance(Duration.ofHours(1));
        CssSyncReport merchant = service().run();
        assertThat(client.deleted())
                .containsExactlyInAnyOrderElementsOf(IntStream.rangeClosed(1, 10).mapToObj(CssSyncServiceTest::gtin).toList());
        assertThat(merchant.offerDeleted()).isEqualTo(10);
        assertThat(merchant.offerDeleteAlert()).isTrue();
        assertThat(merchant.deletesWithheld()).isZero();
        assertThat(merchant.deleteGuard()).isNull();

        properties.setHeadlineMaxShippingDays(14);
        partnersLoaded = false;
        clock.advance(Duration.ofHours(1));
        CssSyncReport delivery = service().run();
        assertThat(delivery.offerDeleted()).isEqualTo(10);
        assertThat(delivery.deleteGuard()).isNull();
        assertThat(savedState()).containsOnlyKeys(IntStream.concat(IntStream.rangeClosed(11, 20),
                IntStream.rangeClosed(31, 40)).mapToObj(CssSyncServiceTest::gtin).toList());
    }

    /**
     * GOU-5407: turning on the allowed sources deletes every held product with another one at the top, beyond the ratio
     * of the other deletes and with the partners not loaded; the others are left alone.
     */
    @Test
    void heldProductsOfAMerchantOutOfTheAllowedOnesAreDeletedWithoutGuard() throws IOException {
        properties.getSync().setMaxDeleteRatio(new CssProperties().getSync().getMaxDeleteRatio());
        IntStream.rangeClosed(1, 10).forEach(i -> putHeadline(i, "shop-a.fr", 1));
        IntStream.rangeClosed(11, 20).forEach(i -> putHeadline(i, "shop-b.fr", 1));
        assertThat(service().run().inserted()).isEqualTo(20);

        // shop-z.fr, the second merchant of every product, is out of the list: it changes nothing
        properties.setAllowedHeadlineMerchants(Set.of("shop-a.fr", "SHOP-B.fr "));
        clock.advance(Duration.ofHours(1));
        CssSyncReport allAllowed = service().run();
        assertThat(allAllowed.unchanged()).isEqualTo(20);
        assertThat(allAllowed.deleted()).isZero();

        properties.setAllowedHeadlineMerchants(Set.of("SHOP-B.fr "));
        partnersLoaded = false;
        clock.advance(Duration.ofHours(1));
        CssSyncReport report = service().run();
        assertThat(client.deleted())
                .containsExactlyInAnyOrderElementsOf(IntStream.rangeClosed(1, 10).mapToObj(CssSyncServiceTest::gtin).toList());
        assertThat(report.offerDeleted()).isEqualTo(10);
        assertThat(report.offerDeleteAlert()).isTrue();
        assertThat(report.deletesWithheld()).isZero();
        assertThat(report.deleteGuard()).isNull();
        assertThat(report.deliveryBySource()).isEqualTo(allAllowed.deliveryBySource());
        assertThat(savedState())
                .containsOnlyKeys(IntStream.rangeClosed(11, 20).mapToObj(CssSyncServiceTest::gtin).toList());
    }

    /**
     * GOU-4949: the counts by source and delivery time cover the closed list only when there is one, and do not depend
     * on the settings; those of the stock (GOU-4907) do not either.
     */
    @Test
    void reportCountsTheSourceAndDeliveryTimeOfTheHeadlineOffersWhateverTheSettings() throws IOException {
        putHeadline(1, "shop-a.fr", 3);
        putHeadline(2, "shop-a.fr", 31);
        putHeadline(3, "shop-b.fr", null);
        putHeadline(4, "shop-b.fr", 10).setCoverImagePath(null); // left out by another rule
        putHeadline(5, "shop-b.fr", 20); // outside the closed list
        IntStream.rangeClosed(1, 4).forEach(i -> properties.getSync().getGtins().add(gtin(i)));

        CssSyncReport off = service().run();
        properties.setExcludedHeadlineMerchants(Set.of("shop-b.fr"));
        properties.setHeadlineMaxShippingDays(30);
        clock.advance(Duration.ofHours(1));
        CssSyncReport on = service().run();

        assertThat(off.inserted()).isEqualTo(3);
        assertThat(on.offerDeleted()).isEqualTo(2);
        assertThat(off.deliveryBySource()).isEqualTo(Map.of("shop-a.fr", new CssHeadlineDelivery(0, 1, 0, 0, 1),
                "shop-b.fr", new CssHeadlineDelivery(1, 0, 0, 0, 0))).isEqualTo(on.deliveryBySource());
        assertThat(off.headlineStock()).isEqualTo(new CssHeadlineStock(0, 0, 0, 3, 0)).isEqualTo(on.headlineStock());
        assertThat(CssSyncHistoryStore.nextTo(tmp.resolve("state.json")).read())
                .extracting(CssSyncHistoryStore.Run::report).containsExactly(off, on);

        properties.getSync().getGtins().clear();
        assertThat(service().run().deliveryBySource()).containsEntry("shop-b.fr",
                new CssHeadlineDelivery(1, 0, 0, 1, 0));
    }

    /** GOU-4907: above the ratio, the deletes of the headline offer raise an alert and all go. */
    @Test
    void manyDeletesForTheHeadlineOfferRaiseAnAlertAndAreNotWithheld(CapturedOutput output) throws IOException {
        hold100Products();
        rejectForHeadlineOffer(1, 11);

        CssSyncReport report = service().run();

        assertThat(report.offerDeleted()).isEqualTo(11);
        assertThat(report.offerDeleteAlert()).isTrue();
        assertThat(report.deletesWithheld()).isZero();
        assertThat(client.deleted()).hasSize(11);
        assertThat(output).containsPattern("WARN.*11 products deleted for their headline offer, for 100 held products");
        assertThat(CssSyncHistoryStore.nextTo(tmp.resolve("state.json")).read().getLast().report().offerDeleteAlert())
                .isTrue();
    }

    /** GOU-4907: held at the start of the run, 100, not the 209 held once the inserts of the run are made. */
    @Test
    void alertComparesWithTheProductsHeldAtTheStartOfTheRun() throws IOException {
        hold100Products();
        rejectForHeadlineOffer(1, 11);
        IntStream.rangeClosed(101, 220).forEach(i -> put(i, "P" + i, true));

        CssSyncReport report = service().run();

        assertThat(report.inserted()).isEqualTo(120);
        assertThat(report.offerDeleteAlert()).isTrue();
    }

    @Test
    void deletesForTheHeadlineOfferUpToTheRatioRaiseNoAlert(CapturedOutput output) throws IOException {
        hold100Products();
        rejectForHeadlineOffer(1, 10);
        removeFromTheIndex(11, 15); // the other deletes do not count

        CssSyncReport report = service().run();

        assertThat(report.offerDeleted()).isEqualTo(10);
        assertThat(report.deleted()).isEqualTo(15);
        assertThat(report.offerDeleteAlert()).isFalse();
        assertThat(output).doesNotContain("deleted for their headline offer");
    }

    /** GOU-4907: a run that fails during these deletes still says it, with the deletes already made. */
    @Test
    void failedRunKeepsTheAlertOfTheDeletesAlreadyMade() throws IOException {
        hold100Products();
        rejectForHeadlineOffer(1, 30);
        behaviours.put(gtin(20), () -> {
            throw new IllegalArgumentException("bug");
        });

        assertThatThrownBy(() -> service().run()).isInstanceOf(IllegalStateException.class);

        CssSyncReport report = CssSyncHistoryStore.nextTo(tmp.resolve("state.json")).read().getLast().report();
        assertThat(report.failure()).isEqualTo("IllegalStateException");
        assertThat(report.offerDeleted()).isGreaterThan(10);
        assertThat(report.offerDeleteAlert()).isTrue();
        assertThat(report.headlineStock()).isNotNull();
    }

    @Test
    void halfOfTheProductsGoneFromTheIndexAreAllWithheld() throws IOException {
        hold100Products();
        removeFromTheIndex(1, 50);

        CssSyncReport report = service().run();

        assertThat(client.deleted()).isEmpty();
        assertThat(report.deletesWithheld()).isEqualTo(50);
        assertThat(report.deleteGuard()).isEqualTo(CssSyncReport.GUARD_TOO_MANY_DELETES);
        assertThat(savedState()).hasSize(100);
    }

    @Test
    void onlyTheOtherDeletesAreWithheldNextToThoseOfTheHeadlineOffer() throws IOException {
        hold100Products();
        rejectForHeadlineOffer(1, 50);
        removeFromTheIndex(51, 70);

        CssSyncReport report = service().run();

        assertThat(report.deleted()).isEqualTo(50);
        assertThat(report.offerDeleted()).isEqualTo(50);
        assertThat(report.deletesWithheld()).isEqualTo(20);
        assertThat(report.deleteGuard()).isEqualTo(CssSyncReport.GUARD_TOO_MANY_DELETES);
        assertThat(client.deleted()).hasSize(50).doesNotContain(gtin(51), gtin(70));
        assertThat(savedState()).hasSize(50).containsKeys(gtin(51), gtin(70));
    }

    @Test
    void ratioCountsTheOtherDeletesOnlyAndTheyGoLast() throws IOException {
        hold100Products();
        rejectForHeadlineOffer(1, 50);
        removeFromTheIndex(51, 60); // exactly 10 % of the held products
        behaviours.put(gtin(50), CssSyncServiceTest::slow); // even a slow answer holds the second group back

        CssSyncReport report = service().run();

        assertThat(report.deleted()).isEqualTo(60);
        assertThat(report.offerDeleted()).isEqualTo(50);
        assertThat(report.deletesWithheld()).isZero();
        assertThat(report.deleteGuard()).isNull();
        List<String> others = IntStream.rangeClosed(51, 60).mapToObj(i -> "delete " + gtin(i)).toList();
        assertThat(calls().subList(50, 60)).containsExactlyInAnyOrderElementsOf(others);
        assertThat(events.indexOf("answered " + gtin(50))).isLessThan(events.indexOf(calls().get(50)));
    }

    @Test
    void productOutsideTheClosedListIsNotEvaluatedAndStaysUnderTheGuards() throws IOException {
        put(1, "A", true);
        put(2, "B", true);
        service().run();
        properties.getSync().getGtins().add(gtin(1));
        outOfStock(put(2, "B", true));
        partnersLoaded = false;

        clock.advance(Duration.ofHours(6));
        CssSyncReport report = service().run();

        assertThat(client.deleted()).isEmpty();
        assertThat(report.examined()).isEqualTo(1);
        assertThat(report.deletesWithheld()).isEqualTo(1);
        assertThat(report.deleteGuard()).isEqualTo(CssSyncReport.GUARD_NO_PARTNERS);
    }

    @Test
    void capCutsTheOtherDeletesBeforeThoseOfTheHeadlineOffer() throws IOException {
        for (int i = 1; i <= 5; i++) {
            put(i, "P" + i, true);
        }
        service().run();
        removeFromTheIndex(1, 2);
        rejectForHeadlineOffer(3, 5);
        // A new try after a refusal of the quota keeps its cause, and counts in the cap
        AtomicInteger tries = new AtomicInteger();
        behaviours.put(gtin(3), () -> {
            if (tries.getAndIncrement() == 0) {
                refuse("RESOURCE_EXHAUSTED").run();
            }
        });
        properties.getSync().setMaxProductsPerRun(4);

        clock.advance(Duration.ofHours(6));
        CssSyncReport report = service().run();

        assertThat(report.capped()).isTrue();
        assertThat(client.deleted()).containsExactlyInAnyOrder(gtin(3), gtin(4), gtin(5));
        assertThat(report.offerDeleted()).isEqualTo(3);
        clock.advance(Duration.ofHours(6));
        CssSyncReport next = service().run();
        assertThat(next.deleted()).isEqualTo(2);
        assertThat(next.offerDeleted()).isZero();
    }

    @Test
    void insertsReachingTheCapLeaveEveryDeleteToTheNextRun() throws IOException {
        for (int i = 1; i <= 4; i++) {
            put(i, "P" + i, true);
        }
        service().run();
        rejectForHeadlineOffer(1, 1);
        removeFromTheIndex(2, 2);
        put(3, "P3 modifié", true);
        put(4, "P4 modifié", true);
        properties.getSync().setMaxProductsPerRun(2);

        clock.advance(Duration.ofHours(6));
        CssSyncReport report = service().run();

        assertThat(report.inserted()).isEqualTo(2);
        assertThat(report.capped()).isTrue();
        assertThat(client.deleted()).isEmpty();
        assertThat(savedState()).containsKeys(gtin(1), gtin(2));
        clock.advance(Duration.ofHours(6));
        assertThat(service().run().deleted()).isEqualTo(2);
    }

    @Test
    void noHeldProductLeavesNothingToWithhold() throws IOException {
        hold100Products();
        rejectForHeadlineOffer(1, 50);
        removeFromTheIndex(51, 100);
        partnersLoaded = false;

        clock.advance(Duration.ofDays(4)); // everything expired at Google
        CssSyncReport report = service().run();

        assertThat(report.expired()).isEqualTo(100);
        assertThat(client.deleted()).isEmpty();
        assertThat(report.deletesWithheld()).isZero();
        assertThat(report.deleteGuard()).isNull();
        assertThat(report.offerDeleteAlert()).isFalse();
        assertThat(savedState()).isEmpty();
    }

    /** 100 held products, {@code deletes} of them no longer eligible, under the default ratio of 10 %. */
    private CssSyncReport runWithDeletes(int deletes) throws IOException {
        hold100Products();
        for (int i = 1; i <= deletes; i++) {
            put(i, "P" + i, false);
        }
        return service().run();
    }

    @Test
    void moreThanTenPercentOfDeletesAreAllWithheldWithAWarning(CapturedOutput output) throws IOException {
        CssSyncReport report = runWithDeletes(11);

        assertThat(output).contains("WARN").contains("11 deletes withheld (TOO_MANY_DELETES) for 100 held products");
        assertThat(client.deleted()).isEmpty();
        assertThat(report.deleted()).isZero();
        assertThat(report.deletesWithheld()).isEqualTo(11);
        assertThat(report.deleteGuard()).isEqualTo(CssSyncReport.GUARD_TOO_MANY_DELETES);
        assertThat(meters.counter("css.products.deletes.withheld", "guard", "TOO_MANY_DELETES").count())
                .isEqualTo(11);
        assertThat(savedState()).hasSize(100);
        assertThat(CssSyncHistoryStore.nextTo(tmp.resolve("state.json")).read().getLast().report().deleteGuard())
                .isEqualTo(CssSyncReport.GUARD_TOO_MANY_DELETES);
    }

    @Test
    void upToTenPercentOfDeletesAreSent() throws IOException {
        CssSyncReport report = runWithDeletes(9);

        assertThat(report.deleted()).isEqualTo(9);
        assertThat(report.deleteGuard()).isNull();
        assertThat(report.deletesWithheld()).isZero();
        assertThat(client.deleted()).hasSize(9);
        assertThat(savedState()).hasSize(91);
    }

    @Test
    void exactlyTenPercentOfDeletesAreSent() throws IOException {
        CssSyncReport report = runWithDeletes(10);

        assertThat(report.deleted()).isEqualTo(10);
        assertThat(report.deleteGuard()).isNull();
        assertThat(report.deletesWithheld()).isZero();
        assertThat(client.deleted()).hasSize(10);
        assertThat(savedState()).hasSize(90);
    }

    @Test
    void rateLimitSpacesTheCalls() throws IOException {
        properties.getSync().setMaxRequestsPerSecond(2); // 500 ms between two calls
        for (int i = 1; i <= 3; i++) {
            put(i, "P" + i, true);
        }

        service().run();

        // The test clock only moves while the run waits: the 2nd and 3rd calls wait the whole interval
        assertThat(sleeps).containsExactly(500L, 500L);
    }

    @Test
    void callsOverlapUpToTheLimitAndStayAtTheRateLimit() throws IOException {
        properties.getSync().setMaxConcurrentRequests(3);
        properties.getSync().setMaxRequestsPerSecond(2);
        CountDownLatch threeInFlight = new CountDownLatch(3);
        for (int i = 1; i <= 9; i++) {
            put(i, "P" + i, true);
            // No answer before three calls are in flight: a sequential run would time out here
            behaviours.put(gtin(i), () -> {
                threeInFlight.countDown();
                await(threeInFlight);
            });
        }

        CssSyncReport report = service().run();

        assertThat(report.inserted()).isEqualTo(9);
        assertThat(maxInFlight).hasValue(3);
        // Every call but the first waited its turn, those in flight together included
        assertThat(sleeps).hasSize(8).containsOnly(500L);
        assertThat(meters.get("css.products.call.duration").tags("operation", "insert", "result", "success").timer()
                .count()).isEqualTo(9);
    }

    @Test
    void oneConcurrentRequestKeepsTheCallsSequential() throws IOException {
        properties.getSync().setMaxConcurrentRequests(0); // at least 1
        for (int i = 1; i <= 5; i++) {
            put(i, "P" + i, true);
        }

        assertThat(service().run().inserted()).isEqualTo(5);
        assertThat(maxInFlight).hasValue(1);
    }

    @Test
    void parallelRunWithFailuresKeepsAnExactStateAndTheNextRunSendsOnlyWhatFailed() throws IOException {
        properties.getSync().setMaxConcurrentRequests(8);
        List<String> failed = new ArrayList<>();
        for (int i = 1; i <= 200; i++) {
            put(i, "P" + i, true);
            if (i % 7 == 0) {
                client.failFor(gtin(i));
                failed.add("insert " + gtin(i));
            }
        }
        // Calls answer in another order than the one they were made in: no ten failures in a row though
        properties.getSync().setMaxConsecutiveFailures(1000);

        CssSyncReport first = service().run();
        assertThat(first.inserted()).isEqualTo(200 - failed.size());
        assertThat(first.rejectedCount()).isEqualTo(failed.size());
        assertThat(savedState()).hasSize(200 - failed.size());

        client.stopFailing();
        events.clear();
        clock.advance(Duration.ofHours(6));
        CssSyncReport second = service().run();

        assertThat(second.unchanged()).isEqualTo(200 - failed.size());
        assertThat(calls()).containsExactlyInAnyOrderElementsOf(failed);
        assertThat(savedState()).hasSize(200);
    }

    @Test
    void tenFailuresInARowStopTheCallsAndThoseInFlightAreRecorded() throws IOException {
        put(1, "slow", true);
        behaviours.put(gtin(1), () -> answerOnceFailed("INTERNAL", 10)); // accepted, but after the abort
        for (int i = 2; i <= 50; i++) {
            put(i, "P" + i, true);
            behaviours.put(gtin(i), refuse("INTERNAL"));
        }

        CssSyncReport report = service().run();

        assertThat(report.aborted()).isTrue();
        // 10 failures, then at most the two other calls in flight with the slow one
        assertThat(report.rejectedCount()).isBetween(10L, 12L);
        assertThat(calls()).hasSize((int) report.rejectedCount() + 1);
        assertThat(report.inserted()).isEqualTo(1);
        assertThat(savedState()).containsOnlyKeys(gtin(1));
    }

    @Test
    void successBetweenFailuresKeepsTheRunGoing() throws IOException {
        properties.getSync().setMaxConcurrentRequests(1);
        properties.getSync().setMaxConsecutiveFailures(2);
        for (int i = 1; i <= 6; i++) {
            put(i, "P" + i, true);
            if (i % 2 == 0) {
                client.failFor(gtin(i));
            }
        }

        CssSyncReport report = service().run();

        assertThat(report.aborted()).isFalse();
        assertThat(report.inserted()).isEqualTo(3);
        assertThat(report.rejectedCount()).isEqualTo(3);
    }

    @Test
    void accessRefusalStopsTheRunAtOnce() throws IOException {
        for (String reason : List.of("PERMISSION_DENIED", "UNAUTHENTICATED")) {
            index.clear();
            events.clear();
            for (int i = 1; i <= 50; i++) {
                put(i, "P" + i, true);
                behaviours.put(gtin(i), refuse(reason));
            }

            CssSyncReport report = service().run();

            assertThat(report.aborted()).isTrue();
            assertThat(report.rejected()).containsOnlyKeys(reason);
            assertThat(calls()).hasSizeBetween(1, 4); // the calls in flight at the first refusal
        }
    }

    @Test
    void quotaRefusalPausesThenTriesAgain() throws IOException {
        properties.getSync().setMaxConcurrentRequests(1);
        put(1, "A", true);
        put(2, "B", true);
        AtomicInteger refusals = new AtomicInteger(2);
        behaviours.put(gtin(1), () -> {
            if (refusals.getAndDecrement() > 0) {
                refuse("RESOURCE_EXHAUSTED").run();
            }
        });

        CssSyncReport report = service().run();

        assertThat(sleeps).containsExactly(10_000L, 20_000L);
        assertThat(calls()).containsExactly("insert " + gtin(1), "insert " + gtin(1), "insert " + gtin(1),
                "insert " + gtin(2));
        assertThat(report.inserted()).isEqualTo(2);
        assertThat(report.rejected()).isEmpty();
        assertThat(meters.get("css.products.call.duration").tags("result", "RESOURCE_EXHAUSTED").timer().count())
                .isEqualTo(2);
    }

    @Test
    void quotaRefusalIsRejectedAfterThreeNewTries() throws IOException {
        properties.getSync().setMaxConcurrentRequests(1);
        put(1, "A", true);
        put(2, "B", true);
        behaviours.put(gtin(1), refuse("RESOURCE_EXHAUSTED"));

        CssSyncReport report = service().run();

        assertThat(sleeps).containsExactly(10_000L, 20_000L, 40_000L);
        assertThat(report.rejected()).containsExactly(Map.entry("RESOURCE_EXHAUSTED", 1L));
        assertThat(report.inserted()).isEqualTo(1);
        assertThat(report.aborted()).isFalse();
    }

    @Test
    void rateLimitAppliesAgainAfterAQuotaPause() throws IOException {
        properties.getSync().setMaxConcurrentRequests(1);
        properties.getSync().setMaxRequestsPerSecond(2);
        for (int i = 1; i <= 3; i++) {
            put(i, "P" + i, true);
        }
        AtomicInteger refusals = new AtomicInteger(1);
        behaviours.put(gtin(1), () -> {
            if (refusals.getAndDecrement() > 0) {
                refuse("RESOURCE_EXHAUSTED").run();
            }
        });

        assertThat(service().run().inserted()).isEqualTo(3);
        assertThat(sleeps).containsExactly(10_000L, 500L, 500L);
    }

    @Test
    void callsRefusedTogetherByTheQuotaShareOnePause() throws IOException {
        Map<String, Boolean> refused = new ConcurrentHashMap<>();
        CountDownLatch othersInFlight = new CountDownLatch(3);
        CountDownLatch pausing = new CountDownLatch(1);
        for (int i = 1; i <= 4; i++) {
            String id = gtin(i);
            boolean first = i == 1;
            put(i, "P" + i, true);
            behaviours.put(id, () -> {
                if (refused.putIfAbsent(id, true) == null) {
                    if (first) {
                        await(othersInFlight);
                    } else {
                        othersInFlight.countDown();
                        await(pausing);
                    }
                    refuse("RESOURCE_EXHAUSTED").run();
                }
            });
        }
        // The run already waits when the three other refusals come in: dated at the start of the pause, read at its end
        beforeSleep = () -> {
            pausing.countDown();
            waitUntil(() -> clock.callThreadReads.get() >= 4);
        };

        assertThat(service().run().inserted()).isEqualTo(4);
        assertThat(sleeps).containsExactly(10_000L);
    }

    @Test
    void productsAlwaysRefusedByTheQuotaPauseTheRunOnlyOnce() throws IOException {
        properties.getSync().setMaxConcurrentRequests(1);
        for (int i = 1; i <= 8; i++) {
            put(i, "P" + i, true);
            if (i % 2 == 1) {
                behaviours.put(gtin(i), refuse("RESOURCE_EXHAUSTED"));
            }
        }

        CssSyncReport report = service().run();

        assertThat(sleeps).containsExactly(10_000L, 20_000L, 40_000L);
        assertThat(report.rejected()).containsExactly(Map.entry("RESOURCE_EXHAUSTED", 4L));
        assertThat(report.inserted()).isEqualTo(4);
        assertThat(report.aborted()).isFalse();
    }

    @Test
    void nextVerticalIsReadOnceEveryCallOfThePreviousOneIsAnswered() throws IOException {
        Product second = put(4, "Réfrigérateur", true);
        index.clear();
        for (int i = 1; i <= 3; i++) {
            put(i, "P" + i, true);
            behaviours.put(gtin(i), CssSyncServiceTest::slow);
        }
        VerticalConfig fridge = CssTestFixtures.vertical();
        fridge.setId("refrigerator");
        verticals.add(fridge);
        otherIndexes.put("refrigerator", Map.of(gtin(4), second));

        assertThat(service().run().inserted()).isEqualTo(4);

        List<String> seen = List.copyOf(events);
        assertThat(seen.subList(0, seen.indexOf("read " + gtin(4)))).contains("answered " + gtin(1),
                "answered " + gtin(2), "answered " + gtin(3));
        assertThat(savedState().get(gtin(4)).vertical()).isEqualTo("refrigerator");
    }

    @Test
    void lostAnswerFailsTheRunAndReleasesTheLocks() throws IOException {
        put(1, "A", true);
        CssSyncService service = service();
        Duration timeout = service.answerTimeout;
        service.answerTimeout = Duration.ofMillis(100);
        clock.failOnCallThreads = true; // the call thread dies before it hands its answer over

        assertThatThrownBy(service::run).isInstanceOf(IllegalStateException.class).hasMessageContaining("No answer");

        clock.failOnCallThreads = false;
        service.answerTimeout = timeout;
        assertThat(service.run().inserted()).isEqualTo(1);
    }

    @Test
    void callThatNeverEndsDoesNotHoldTheLocks() throws IOException {
        put(1, "A", true);
        CountDownLatch cut = new CountDownLatch(1);
        behaviours.put(gtin(1), () -> {
            try {
                Thread.sleep(Duration.ofSeconds(30));
            } catch (InterruptedException e) {
                cut.countDown();
            }
        });
        CssSyncService service = service();
        Duration timeout = service.answerTimeout;
        service.answerTimeout = Duration.ofMillis(100);

        assertThatThrownBy(service::run).isInstanceOf(IllegalStateException.class).hasMessageContaining("No answer");
        await(cut); // given up by the run, not waited for until its end

        behaviours.clear();
        service.answerTimeout = timeout;
        assertThat(service.run().inserted()).isEqualTo(1);
    }

    @Test
    void capIsNeverExceededNewTriesIncluded() throws IOException {
        properties.getSync().setMaxProductsPerRun(5);
        for (int i = 1; i <= 20; i++) {
            put(i, "P" + i, true);
        }
        behaviours.put(gtin(1), refuse("RESOURCE_EXHAUSTED"));

        CssSyncReport report = service().run();

        assertThat(calls()).hasSize(5);
        assertThat(report.capped()).isTrue();
        // Each product called is either sent or rejected once, even when the cap leaves no room for the new try
        assertThat(report.rejected()).containsExactly(Map.entry("RESOURCE_EXHAUSTED", 1L));
        assertThat(report.inserted()).isEqualTo(savedState().size());
    }

    @Test
    void goneProductsAreDeletedOnceEveryInsertIsAnswered() throws IOException {
        for (int i = 1; i <= 6; i++) {
            put(i, "P" + i, true);
        }
        service().run();
        index.remove(gtin(5));
        index.remove(gtin(6));
        // Fewer inserts than calls allowed in flight: only the wait before the deletes can hold these back
        for (int i = 1; i <= 2; i++) {
            put(i, "P" + i + " modifié", true);
            behaviours.put(gtin(i), CssSyncServiceTest::slow);
        }
        events.clear();

        clock.advance(Duration.ofHours(6));
        CssSyncReport report = service().run();

        assertThat(report.deleted()).isEqualTo(2);
        List<String> seen = List.copyOf(events);
        int firstDelete = seen.indexOf(seen.stream().filter(e -> e.startsWith("delete")).findFirst().orElseThrow());
        assertThat(seen.subList(0, firstDelete)).contains("answered " + gtin(1), "answered " + gtin(2));
    }

    @Test
    void unexpectedErrorFailsTheRunOnceTheCallsInFlightAreRecorded() throws IOException {
        properties.getSync().setMaxConcurrentRequests(2); // both first calls in flight, the others not made yet
        put(1, "slow", true);
        behaviours.put(gtin(1), () -> answerOnceFailed("UNEXPECTED", 1));
        put(2, "bug", true);
        behaviours.put(gtin(2), () -> {
            throw new IllegalArgumentException("bug");
        });
        put(3, "never called", true);

        assertThatThrownBy(() -> service().run()).isInstanceOf(IllegalStateException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class);

        assertThat(savedState()).containsOnlyKeys(gtin(1));
    }

    @Test
    void stopMakesNoNewCallAndSavesTheCallsInFlight() throws Exception {
        properties.getSync().setMaxConcurrentRequests(2);
        properties.getSync().setInitialDelay(Duration.ZERO);
        CountDownLatch called = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        for (int i = 1; i <= 10; i++) {
            put(i, "P" + i, true);
            behaviours.put(gtin(i), () -> {
                called.countDown();
                await(release);
            });
        }
        CssSyncService service = service();
        service.onApplicationReady();
        await(called);

        Thread stop = Thread.ofPlatform().start(service::destroy);
        // The stop request is there once the run thread no longer waits for an answer in the normal state
        while (stop.getState() != Thread.State.TIMED_WAITING) {
            Thread.sleep(5);
        }
        release.countDown();
        stop.join();

        assertThat(calls()).hasSize(2);
        assertThat(service.lastReport().aborted()).isTrue();
        assertThat(service.lastReport().inserted()).isEqualTo(2);
        assertThat(savedState()).hasSize(2);
    }

    @Test
    void stopSavesTheStateWithoutWaitingForASlowCall() throws Exception {
        properties.getSync().setMaxConcurrentRequests(1);
        properties.getSync().setInitialDelay(Duration.ZERO);
        CountDownLatch called = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        for (int i = 1; i <= 8; i++) {
            put(i, "P" + i, true);
        }
        behaviours.put(gtin(6), () -> {
            called.countDown();
            await(release);
        });
        CssSyncService service = service();
        service.onApplicationReady();
        await(called);
        assertThat(savedState()).isEmpty(); // fewer products than between two checkpoints

        Thread stop = Thread.ofPlatform().start(service::destroy);
        waitUntil(() -> savedState().size() == 5);
        release.countDown();
        stop.join();

        assertThat(savedState()).hasSize(6).containsKey(gtin(6));
    }

    @Test
    void stopSavesEachAnswerEvenWhenAnotherCallIsSlower() throws Exception {
        properties.getSync().setInitialDelay(Duration.ZERO);
        CountDownLatch called = new CountDownLatch(2);
        Map<String, CountDownLatch> releases = Map.of(gtin(1), new CountDownLatch(1), gtin(2), new CountDownLatch(1));
        releases.forEach((id, release) -> behaviours.put(id, () -> {
            called.countDown();
            await(release);
        }));
        put(1, "A", true);
        put(2, "slower", true);
        CssSyncService service = service();
        service.onApplicationReady();
        await(called);

        Thread stop = Thread.ofPlatform().start(service::destroy);
        waitUntil(() -> stop.getState() == Thread.State.TIMED_WAITING); // the stop request is sent
        releases.get(gtin(1)).countDown();
        waitUntil(() -> savedState().size() == 1);
        releases.get(gtin(2)).countDown();
        stop.join();

        assertThat(savedState()).containsOnlyKeys(gtin(1), gtin(2));
    }

    @Test
    void intervalCountsFromTheEndOfTheRun() throws Exception {
        properties.getSync().setInitialDelay(Duration.ZERO);
        properties.getSync().setInterval(Duration.ofMillis(200));
        CssSyncService service = service();
        List<Long> starts = Collections.synchronizedList(new ArrayList<>());
        List<Long> ends = Collections.synchronizedList(new ArrayList<>());
        doAnswer(i -> {
            starts.add(System.nanoTime());
            Thread.sleep(250); // longer than the interval: counted from the start, the next run would follow at once
            ends.add(System.nanoTime());
            return Stream.empty();
        }).when(repository).getProductsMatchingVerticalId(any());

        service.onApplicationReady();
        waitUntil(() -> starts.size() >= 2);

        assertThat(starts.get(1) - ends.get(0)).isGreaterThanOrEqualTo(TimeUnit.MILLISECONDS.toNanos(200));
    }

    @Test
    void secondReadyEventSchedulesNothingMore() {
        properties.getSync().setInitialDelay(Duration.ZERO);
        properties.getSync().setInterval(Duration.ofHours(1));
        CssSyncService service = service();

        service.onApplicationReady();
        service.onApplicationReady();
        waitUntil(() -> service.lastReport() != null);
        slow();

        verify(repository).getProductsMatchingVerticalId(any());
    }

    @Test
    void runsHaveTheirOwnThreadAndOneFailureDoesNotCancelTheNextOnes() throws Exception {
        properties.getSync().setInitialDelay(Duration.ZERO);
        properties.getSync().setInterval(Duration.ofMillis(20));
        CssSyncService service = service();
        CountDownLatch twoRuns = new CountDownLatch(2);
        List<String> threads = Collections.synchronizedList(new ArrayList<>());
        doAnswer(i -> {
            threads.add(Thread.currentThread().getName());
            twoRuns.countDown();
            throw new OutOfMemoryError("simulated");
        }).when(repository).getProductsMatchingVerticalId(any());

        service.onApplicationReady();
        await(twoRuns);
        service.destroy();

        assertThat(threads).containsOnly("css-sync");
    }

    /** Clock moved by hand. */
    private static final class TestClock extends Clock {
        private volatile Instant now;
        /** Times read by the call threads, which date their answers. */
        final AtomicInteger callThreadReads = new AtomicInteger();
        volatile boolean failOnCallThreads;

        TestClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            Instant read = now;
            if (Thread.currentThread().getName().startsWith("css-sync-call-")) {
                if (failOnCallThreads) {
                    throw new OutOfMemoryError("simulated");
                }
                callThreadReads.incrementAndGet();
            }
            return read;
        }
    }
}
