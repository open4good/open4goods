package org.open4goods.nudgerfrontapi.service.css;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService.MerchantDomain;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import com.google.protobuf.util.JsonFormat;
import com.google.shopping.css.v1.CssProductInput;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Synchronisation of the eligible products with Google CSS (GOU-2081). Compares each run with the last successful
 * send ({@link CssSyncState}, fingerprint of the {@link CssProductInput} per {@code rawProvidedId}) and sends only:
 * <ul>
 * <li>an insert (upsert) for a new or modified eligible product;</li>
 * <li>a delete for a product that is no longer eligible, losing its fresh offers included (or no longer in the
 * index, once its vertical was fully scanned); a product whose input already expired at Google is only
 * forgotten;</li>
 * <li>an insert again, before {@code expirationDate}, for an unchanged product still eligible
 * ({@code front.css.sync.resend-before}).</li>
 * </ul>
 * With {@code front.css.sync.gtins} (closed list of the first sample), the other products are ignored and, once their
 * vertical is fully scanned, deleted from Google if they were sent before.
 * A failed call leaves the state of that product untouched, so the next run retries it without resending the rest.
 * <p>
 * Incidents (GOU-4569). An error on a product skips that product, an error in the read of a vertical skips that
 * vertical: the run goes on and its report counts them. The deletes of the run are sent last, once every vertical is
 * read, in two groups (GOU-4897):
 * </p>
 * <ul>
 * <li>first the products read by this run and rejected for their headline offer
 * ({@link CssExclusionReason#HEADLINE_OFFER_REASONS}), always sent, whatever the guards below;</li>
 * <li>then the others (gone from the index, outside the closed list, any other reason), only when the affiliation
 * partners are loaded and this group stays within {@code front.css.sync.max-delete-ratio} of the held products;
 * otherwise none of them is sent (warning, counted in the report): a withheld product is not renewed and expires at
 * Google by itself.</li>
 * </ul>
 * <p>
 * Threads (GOU-4530). One run at a time, on the thread of this service ({@code css-sync}), never on the shared
 * {@code @Scheduled} thread of front-api. The calls of a vertical overlap, up to
 * {@code front.css.sync.max-concurrent-requests}: the {@code css-sync-call-*} threads only make the call and hand over
 * its {@link Answer}. The run thread alone holds the rest (pace, cap, state, counters, checkpoints), so nothing of
 * {@link Run} is shared. No call is in flight between two verticals, before the final deletes and when the state is
 * saved at the end of a run.
 * </p>
 * Metrics: {@code css.products.sent|rejected|deleted|expired}, {@code css.products.sync.duration} and
 * {@code css.products.call.duration} (one call to Google, by operation and result); each completed report is also kept
 * in {@link CssSyncHistoryStore}, which survives a restart (GOU-4497).
 */
@Service
@ConditionalOnProperty(prefix = "front.css", name = { "enabled", "sync.enabled" }, havingValue = "true")
public class CssSyncService implements DisposableBean {

    private static final Logger LOGGER = LoggerFactory.getLogger(CssSyncService.class);
    private static final int SAVE_EVERY = 50;
    private static final String QUOTA_EXCEEDED = "RESOURCE_EXHAUSTED";
    /** Refusals that every other call of the run would get too: the run stops at the first one. */
    private static final Set<String> ACCESS_DENIED = Set.of("PERMISSION_DENIED", "UNAUTHENTICATED");
    /** New tries of a call refused by the quota; the pauses (10, 20, 40 s) outlast the minute of a Google quota. */
    private static final int QUOTA_RETRIES = 3;
    private static final Duration QUOTA_FIRST_PAUSE = Duration.ofSeconds(10);
    /** Time given at shutdown to the calls in flight, once the state is saved. */
    private static final Duration STOP_TIMEOUT = Duration.ofSeconds(10);

    private final ProductRepository productRepository;
    private final VerticalsConfigService verticalsConfigService;
    private final MerchantDomainsService merchantDomainsService;
    private final CssEligibilityService eligibilityService;
    private final CssProductInputMapper mapper;
    private final CssProductsClient client;
    private final CssProperties properties;
    private final MeterRegistry meterRegistry;
    private final Clock clock;
    private final LongConsumer sleeper;
    private final CssSyncStateStore store;
    private final CssSyncHistoryStore history;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean scheduled = new AtomicBoolean();
    /**
     * Thread of the runs. Private on purpose: as a bean, Spring Boot would no longer create its default scheduler and
     * every {@code @Scheduled} job of front-api would move to this thread.
     */
    private final ScheduledExecutorService scheduler = Executors
            .newSingleThreadScheduledExecutor(Thread.ofPlatform().name("css-sync").daemon().factory());
    private volatile CssSyncReport last;
    /** Beyond the 60 s a call of the Google client lasts at most: an answer that late never comes. Set by tests. */
    Duration answerTimeout = Duration.ofMinutes(2);

    /**
     * @param productRepository      product index
     * @param verticalsConfigService vertical configurations
     * @param merchantDomainsService merchant domain rules
     * @param eligibilityService     eligibility rules
     * @param mapper                 product to CssProductInput mapping
     * @param client                 CSS client (real or simulated)
     * @param properties             CSS settings
     * @param meterRegistry          metrics
     */
    @Autowired
    public CssSyncService(ProductRepository productRepository, VerticalsConfigService verticalsConfigService,
            MerchantDomainsService merchantDomainsService, CssEligibilityService eligibilityService,
            CssProductInputMapper mapper, CssProductsClient client, CssProperties properties,
            MeterRegistry meterRegistry) {
        this(productRepository, verticalsConfigService, merchantDomainsService, eligibilityService, mapper, client,
                properties, meterRegistry, Clock.systemUTC(), CssSyncService::sleepMillis);
    }

    CssSyncService(ProductRepository productRepository, VerticalsConfigService verticalsConfigService,
            MerchantDomainsService merchantDomainsService, CssEligibilityService eligibilityService,
            CssProductInputMapper mapper, CssProductsClient client, CssProperties properties,
            MeterRegistry meterRegistry, Clock clock, LongConsumer sleeper) {
        this.productRepository = productRepository;
        this.verticalsConfigService = verticalsConfigService;
        this.merchantDomainsService = merchantDomainsService;
        this.eligibilityService = eligibilityService;
        this.mapper = mapper;
        this.client = client;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
        this.sleeper = sleeper;
        this.store = new CssSyncStateStore(Path.of(properties.getSync().getStateFile()));
        this.history = CssSyncHistoryStore.nextTo(Path.of(properties.getSync().getStateFile()));
    }

    /**
     * @return the report of the last run since startup, or null
     */
    public CssSyncReport lastReport() {
        return last;
    }

    /**
     * Schedules the runs once the application is ready: the first one after {@code front.css.sync.initial-delay}, the
     * next ones {@code front.css.sync.interval} after the end of the previous one. Later events are ignored.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (scheduled.compareAndSet(false, true)) {
            CssProperties.Sync sync = properties.getSync();
            scheduler.scheduleWithFixedDelay(this::scheduledRun, sync.getInitialDelay().toMillis(),
                    sync.getInterval().toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    /**
     * Scheduled entry point. Every failure is logged, errors included: one that escapes would silently cancel the next
     * runs.
     */
    void scheduledRun() {
        try {
            run();
        } catch (Throwable e) {
            LOGGER.error("CSS synchronisation failed", e);
        }
    }

    /**
     * Stops the runs: no new call, the state is saved at once, then at each answer of the calls in flight, for
     * {@link #STOP_TIMEOUT} at most (a later answer is lost: the next run sends that product again). Spring destroys
     * this bean before the client it depends on.
     */
    @Override
    public void destroy() {
        scheduler.shutdownNow();
        try {
            if (!scheduler.awaitTermination(STOP_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
                LOGGER.warn("CSS synchronisation still running {} after the stop request", STOP_TIMEOUT);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Runs one synchronisation synchronously.
     *
     * @return the report, or null when another run (this instance or another one sharing the state file) is in progress
     * @throws IOException when the state cannot be read or written
     */
    public CssSyncReport run() throws IOException {
        if (!running.compareAndSet(false, true)) {
            LOGGER.warn("CSS synchronisation skipped: a run is already in progress");
            return null;
        }
        try (CssSyncStateStore.Lock lock = store.tryLock()) {
            if (lock == null) {
                LOGGER.warn("CSS synchronisation skipped: state file locked by another instance");
                return null;
            }
            Timer.Sample sample = Timer.start(meterRegistry);
            try {
                return doRun();
            } finally {
                sample.stop(meterRegistry.timer("css.products.sync.duration"));
            }
        } finally {
            running.set(false);
        }
    }

    /** Counters, pace and calls in flight of one run. Used by the run thread only, except {@link #answers}. */
    private final class Run {
        final CssProperties.Sync sync = properties.getSync();
        final int maxInFlight = Math.max(1, sync.getMaxConcurrentRequests());
        final Instant now = clock.instant();
        final CssSyncState state;
        final ExecutorService callers;
        /** Filled by the call threads, in the order of the answers of Google. */
        final BlockingQueue<Answer> answers = new LinkedBlockingQueue<>();
        final Map<String, Long> rejected = new TreeMap<>();
        long examined, inserted, renewed, deleted, unchanged, expired, calls, sinceSave, callNanos;
        long productErrors, verticalErrors, deletesWithheld, offerDeleted;
        String deleteGuard;
        boolean offerDeleteAlert;
        CssHeadlineStock headlineStock = CssHeadlineStock.NONE;
        final Map<String, CssHeadlineDelivery> deliveryBySource = new TreeMap<>();
        /** Deletes of the products no longer eligible, sent once every vertical is read. */
        final List<Call> deletes = new ArrayList<>();
        int consecutiveFailures, inFlight;
        boolean capped, aborted, interrupted;
        /** Set once a product was refused by the quota after every new try: the next ones are not worth the pauses. */
        boolean quotaGivenUp;
        Throwable unexpected;
        Instant lastCall;
        Instant pausedUntil;

        Run(CssSyncState state, ExecutorService callers) {
            this.state = state;
            this.callers = callers;
        }

        /** @return false when the cap is reached or the run is aborted: no more call may be made */
        boolean canCall() {
            if (Thread.interrupted()) {
                interrupted();
            }
            if (aborted) {
                return false;
            }
            if (sync.getMaxProductsPerRun() > 0 && calls >= sync.getMaxProductsPerRun()) {
                capped = true;
                return false;
            }
            return true;
        }

        /**
         * Sleeps until the rate limit and the quota pause allow the next call.
         *
         * @return true when it slept: answers may have come in meanwhile, so the caller must check again
         */
        boolean waitForTurn() {
            Instant earliest = pausedUntil;
            if (lastCall != null && sync.getMaxRequestsPerSecond() > 0) {
                Instant next = lastCall.plusMillis((long) (1000 / sync.getMaxRequestsPerSecond()));
                earliest = earliest == null || next.isAfter(earliest) ? next : earliest;
            }
            Instant current = clock.instant();
            if (earliest == null || !current.isBefore(earliest)) {
                return false;
            }
            sleeper.accept(Math.max(1, Duration.between(current, earliest).toMillis()));
            return true;
        }

        void start(Call call) {
            lastCall = clock.instant();
            calls++;
            callers.execute(() -> answers.add(call(call)));
            inFlight++;
        }

        /**
         * @return the next answer, waiting for it: an interruption stops the new calls, never the recording
         * @throws IllegalStateException when no answer comes (its thread died): the run fails instead of holding the
         *                               locks for ever
         */
        Answer nextAnswer() {
            while (true) {
                try {
                    Answer answer = answers.poll(answerTimeout.toMillis(), TimeUnit.MILLISECONDS);
                    if (answer == null) {
                        int lost = inFlight;
                        inFlight = 0;
                        throw new IllegalStateException("No answer from " + lost + " CSS calls for " + answerTimeout);
                    }
                    inFlight--;
                    return answer;
                } catch (InterruptedException e) {
                    interrupted();
                }
            }
        }

        /** No new call from now on. The state is saved at once: the JVM may stop before the end of the run. */
        void interrupted() {
            if (!interrupted) {
                interrupted = true;
                aborted = true;
                LOGGER.warn("CSS synchronisation interrupted: {} calls in flight to record, no new call", inFlight);
                save(this);
            }
        }

        /** @param failure short cause of a run that failed, null when it ended */
        CssSyncReport report(String failure) {
            return new CssSyncReport(examined, inserted, renewed, deleted, unchanged, expired, new TreeMap<>(rejected),
                    capped, aborted || failure != null, failure, productErrors, verticalErrors, deletesWithheld,
                    deleteGuard, offerDeleted, offerDeleteAlert, headlineStock, new TreeMap<>(deliveryBySource));
        }

        void failed(String reason, String message, String id) {
            rejected.merge(reason, 1L, Long::sum);
            meterRegistry.counter("css.products.rejected", "reason", reason).increment();
            LOGGER.warn("CSS call rejected for {}: {} ({})", id, reason, message);
            consecutiveFailures++;
            if (aborted) {
                return;
            }
            if (ACCESS_DENIED.contains(reason)) {
                aborted = true;
                LOGGER.error("CSS synchronisation aborted: access refused by Google ({})", reason);
            } else if (consecutiveFailures >= sync.getMaxConsecutiveFailures()) {
                aborted = true;
                LOGGER.error("CSS synchronisation aborted after {} consecutive failures", consecutiveFailures);
            }
        }
    }

    private CssSyncReport doRun() throws IOException {
        ExecutorService callers = Executors
                .newThreadPerTaskExecutor(Thread.ofVirtual().name("css-sync-call-", 0).factory());
        Run run = null;
        try {
            run = new Run(store.load(), callers);
            return doRun(run);
        } catch (IOException | RuntimeException e) {
            recordFailure(run, e);
            throw e;
        } finally {
            // No call is left, except one that outlived answerTimeout: not waited for, or it would hold the locks
            callers.shutdownNow();
            if (run != null && run.interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Keeps a failed run in the history (GOU-4496): without it, a run that throws leaves no trace for Metriks. Only
     * the class or the reason of the failure: an exception message may name a GTIN.
     */
    private void recordFailure(Run run, Exception e) {
        String cause = e instanceof CssClientException c ? c.reason() : e.getClass().getSimpleName();
        CssSyncReport report = run == null ? new CssSyncReport(0, 0, 0, 0, 0, 0, Map.of(), false, true, cause)
                : run.report(cause);
        last = report;
        try {
            history.append(clock.instant(), report);
        } catch (IOException | RuntimeException write) {
            LOGGER.warn("CSS synchronisation history not written", write);
        }
        LOGGER.warn("CSS synchronisation failed ({}): {}", cause, report);
    }

    private CssSyncReport doRun(Run run) throws IOException {
        // Before and after the resolver: partners loaded in between would let a resolver without them pass the guard
        boolean partnersLoaded = merchantDomainsService.partnersLoaded();
        Function<String, MerchantDomain> resolver = merchantDomainsService.domainResolver();
        partnersLoaded &= merchantDomainsService.partnersLoaded();
        Set<String> selected = run.sync.getVerticals();
        Set<String> gtins = closedList(run.sync.getGtins());
        Set<String> seen = new HashSet<>();
        Set<String> scannedVerticals = new HashSet<>();
        try {
            // Inputs already past their expiration: Google dropped them, they are not deleted but sent again if still eligible
            run.state.entries().values().stream().filter(e -> Instant.parse(e.expiresAt()).isBefore(run.now))
                    .forEach(e -> {
                        run.expired++;
                        meterRegistry.counter("css.products.expired").increment();
                    });
            long held = run.state.entries().size() - run.expired;
            for (VerticalConfig vertical : verticalsConfigService.getConfigsWithoutDefault(true)) {
                if (!selected.isEmpty() && !selected.contains(vertical.getId())) {
                    continue;
                }
                if (scanVertical(run, vertical, resolver, gtins, seen)) {
                    scannedVerticals.add(vertical.getId());
                }
                if (!run.canCall()) {
                    break;
                }
            }
            // Products gone from the index of a fully scanned vertical are no longer eligible
            run.state.entries().entrySet().stream()
                    .filter(e -> !seen.contains(e.getKey()) && scannedVerticals.contains(e.getValue().vertical()))
                    .map(e -> Call.delete(e.getKey(), e.getValue().vertical(), false)).forEach(run.deletes::add);
            sendDeletes(run, held, partnersLoaded);
        } finally {
            store.save(run.state);
        }
        if (!gtins.isEmpty() && !seen.containsAll(gtins)) {
            LOGGER.warn("CSS synchronisation: GTINs of the closed list not found in the scanned verticals: {}",
                    gtins.stream().filter(g -> !seen.contains(g)).toList());
        }
        CssSyncReport report = run.report(null);
        last = report;
        try {
            history.append(clock.instant(), report);
        } catch (IOException e) {
            LOGGER.warn("CSS synchronisation history not written", e);
        }
        LOGGER.warn("CSS synchronisation: {} in {}, {} calls of {} ms on average", report,
                Duration.between(run.now, clock.instant()), run.calls,
                run.calls == 0 ? 0 : TimeUnit.NANOSECONDS.toMillis(run.callNanos / run.calls));
        return report;
    }

    /**
     * Sends the deletes of the run in two groups (GOU-4897). The products rejected for their headline offer go first,
     * whatever the guards: these reasons come from the offers just read, not from the affiliation partners. They go
     * before the others so that {@code max-products-per-run} cuts the others first; a run whose inserts already reached
     * this cap sends no delete at all, the next one tries again.
     * <p>
     * The others are sent unless a guard withholds them all (GOU-4569): the affiliation partners are not loaded (a
     * restart while the api was down: the merchant domains of their portals are unknown, so products wrongly fall under
     * the merchant threshold), or this group alone exceeds {@code max-delete-ratio} of the held products. Without held
     * product there is nothing to withhold: the entries left have expired and are only forgotten.
     * </p>
     * <p>
     * The first group over the same ratio raises an alert (GOU-4907), which holds nothing back.
     * </p>
     *
     * @param held products held by Google at the start of the run (expiration not passed)
     */
    private void sendDeletes(Run run, long held, boolean partnersLoaded) {
        Map<Boolean, List<Call>> byCause = run.deletes.stream().collect(Collectors.partitioningBy(Call::forOffer));
        List<Call> others = byCause.get(false);
        // Only the products still held: the others are forgotten, with no call
        long planned = others.stream().map(c -> run.state.entries().get(c.id()))
                .filter(e -> e != null && !Instant.parse(e.expiresAt()).isBefore(run.now)).count();
        String guard = null;
        if (planned > 0 && !partnersLoaded) {
            guard = CssSyncReport.GUARD_NO_PARTNERS;
        } else if (planned > run.sync.getMaxDeleteRatio() * held) {
            guard = CssSyncReport.GUARD_TOO_MANY_DELETES;
        }
        if (guard != null) {
            // Before any call: a run that fails on the first group still reports what it withheld
            run.deleteGuard = guard;
            run.deletesWithheld = planned;
            meterRegistry.counter("css.products.deletes.withheld", "guard", guard).increment(planned);
            LOGGER.warn("CSS synchronisation: {} deletes withheld ({}) for {} held products, max ratio {}", planned,
                    guard, held, run.sync.getMaxDeleteRatio());
        }
        // Two sends: every answer of the first group is recorded before the first call of the second one
        try {
            send(run, byCause.get(true));
        } finally {
            // Deletes made, not planned; also when the send fails, for the report of the failed run
            alertOfferDeletes(run, held);
        }
        if (guard == null) {
            send(run, others);
        }
    }

    private static void alertOfferDeletes(Run run, long held) {
        if (run.offerDeleted > run.sync.getMaxDeleteRatio() * held) {
            run.offerDeleteAlert = true;
            LOGGER.warn("CSS synchronisation: {} products deleted for their headline offer, for {} held products (alert "
                    + "ratio {}); none was withheld", run.offerDeleted, held, run.sync.getMaxDeleteRatio());
        }
    }

    /**
     * Reads the whole vertical, then sends what changed (GOU-4523). The read ends before the first call: sending
     * 1,000 products at 2 requests/s outlived the 1 minute scroll of {@code exportAll}, and even a page of 500 of
     * the point in time read takes 250 s to send, close to its 5 minute keep-alive. A read that fails or stays
     * incomplete ({@link ProductRepository#getProductsMatchingVerticalId(VerticalConfig)}) skips the vertical
     * before any call (GOU-4569): nothing is sent or deleted, the state of the products already sent is kept. An
     * error on one product skips that product only. Its deletes go to {@link Run#deletes}, sent after every vertical.
     *
     * @return true when the vertical was entirely scanned (neither capped, aborted nor failed)
     */
    private boolean scanVertical(Run run, VerticalConfig vertical, Function<String, MerchantDomain> resolver,
            Set<String> gtins, Set<String> seen) throws IOException {
        if (!run.canCall()) {
            return false;
        }
        List<Call> pending = new ArrayList<>();
        List<Call> deletes = new ArrayList<>();
        try (Stream<Product> products = productRepository.getProductsMatchingVerticalId(vertical)) {
            for (var it = products.iterator(); it.hasNext();) {
                Product product = it.next();
                String id = product.gtin();
                if (!gtins.isEmpty() && (id == null || !gtins.contains(id))) {
                    // Outside the closed list: not seen, so deleted below if it was sent before
                    continue;
                }
                run.examined++;
                if (id != null) {
                    // Seen even on an error: a product of the index is never deleted as gone
                    seen.add(id);
                }
                try {
                    Call call = plan(run, product, vertical, resolver);
                    if (call != null) {
                        (call.isDelete() ? deletes : pending).add(call);
                    }
                } catch (RuntimeException e) {
                    run.productErrors++;
                    meterRegistry.counter("css.products.errors").increment();
                    LOGGER.warn("CSS synchronisation: product {} of {} skipped on an error", id, vertical.getId(), e);
                }
            }
        } catch (RuntimeException e) {
            run.verticalErrors++;
            meterRegistry.counter("css.verticals.errors").increment();
            LOGGER.error("CSS synchronisation: vertical {} skipped, its read failed", vertical.getId(), e);
            return false;
        }
        run.deletes.addAll(deletes);
        send(run, pending);
        return !run.capped && !run.aborted;
    }

    /**
     * @return the call a product needs: a delete when it is no longer eligible and was sent, an insert when it is new,
     *         modified or close to its expiration, null otherwise
     */
    private Call plan(Run run, Product product, VerticalConfig vertical, Function<String, MerchantDomain> resolver) {
        String id = product.gtin();
        CssEligibility result = eligibilityService.evaluate(product, vertical, resolver);
        if (result.stockMeasured()) {
            run.headlineStock = run.headlineStock.plus(result.headlineOffer().getStockStatus());
        }
        if (result.deliveryMeasured()) {
            CssHeadlineDelivery.count(run.deliveryBySource, result.headlineOffer());
        }
        if (!result.eligible()) {
            return id != null && run.state.entries().containsKey(id)
                    ? Call.delete(id, vertical.getId(), result.rejectedForHeadlineOffer())
                    : null;
        }
        CssProductInput input = mapper.map(product, vertical);
        String fingerprint = fingerprint(input);
        CssSyncState.Entry known = run.state.entries().get(id);
        boolean changed = known == null || !known.fingerprint().equals(fingerprint);
        boolean renew = known != null && !changed
                && Instant.parse(known.expiresAt()).minus(run.sync.getResendBefore()).isBefore(run.now);
        if (!changed && !renew) {
            run.unchanged++;
            return null;
        }
        return Call.insert(id, vertical.getId(), input, fingerprint, renew);
    }

    /**
     * A call to make: a delete when {@code input} is null, an insert otherwise.
     *
     * @param forOffer true for the delete of a product rejected for its headline offer, which no guard withholds
     * @param attempt  1 for the first try, more after a refusal of the quota
     */
    private record Call(String id, String vertical, CssProductInput input, String fingerprint, boolean renew,
            boolean forOffer, int attempt) {

        static Call insert(String id, String vertical, CssProductInput input, String fingerprint, boolean renew) {
            return new Call(id, vertical, input, fingerprint, renew, false, 1);
        }

        static Call delete(String id, String vertical, boolean forOffer) {
            return new Call(id, vertical, null, null, false, forOffer, 1);
        }

        boolean isDelete() {
            return input == null;
        }

        Call nextAttempt() {
            return new Call(id, vertical, input, fingerprint, renew, forOffer, attempt + 1);
        }
    }

    /** Outcome of a call, handed over by its thread: {@code error} is null when Google accepted it. */
    private record Answer(Call call, Instant at, long nanos, Throwable error) {
    }

    /** Makes one call. Runs on a call thread: touches nothing of the run. */
    private Answer call(Call call) {
        long start = System.nanoTime();
        Throwable error = null;
        try {
            if (call.isDelete()) {
                client.delete(call.id(), properties.getContentLanguage(), properties.getFeedLabel());
            } else {
                client.insert(call.input());
            }
        } catch (Throwable e) {
            error = e;
        }
        return new Answer(call, clock.instant(), System.nanoTime() - start, error);
    }

    /**
     * Makes the calls, up to {@code max-concurrent-requests} at the same time and never above
     * {@code max-requests-per-second}, and records their answers. Stops making calls when the run is capped or aborted.
     * Returns, or throws, only once every answer is recorded; an answer that never comes fails the run instead.
     *
     * @throws IllegalStateException when a call failed with anything else than a {@link CssClientException} (its cause)
     */
    private void send(Run run, List<Call> calls) {
        Deque<Call> queue = new ArrayDeque<>(calls.size());
        for (Call call : calls) {
            CssSyncState.Entry known = run.state.entries().get(call.id());
            if (call.isDelete() && known != null && Instant.parse(known.expiresAt()).isBefore(run.now)) {
                // Already expired at Google: nothing to delete, only forget it
                run.state.entries().remove(call.id());
            } else {
                queue.add(call);
            }
        }
        try {
            while (!queue.isEmpty() || run.inFlight > 0) {
                // The answers already there first: they may stop the run, pause it or give a call to make again
                if (run.inFlight > 0 && (!run.answers.isEmpty() || queue.isEmpty() || run.inFlight >= run.maxInFlight)) {
                    record(run, run.nextAnswer(), queue);
                } else if (!run.canCall()) {
                    break;
                } else if (!run.waitForTurn()) {
                    run.start(queue.poll());
                }
            }
        } finally {
            while (run.inFlight > 0) {
                record(run, run.nextAnswer(), queue);
            }
        }
        // Refused by the quota, then stopped before the next try: rejected, like any call without success
        queue.stream().filter(c -> c.attempt() > 1)
                .forEach(c -> run.failed(QUOTA_EXCEEDED, "run stopped before the next try", c.id()));
        if (run.unexpected != null) {
            throw new IllegalStateException("CSS call failed unexpectedly", run.unexpected);
        }
    }

    /** Records an answer in the state, the counters and the metrics; a call to make again goes back to the queue. */
    private void record(Run run, Answer answer, Deque<Call> queue) {
        Call call = answer.call();
        Throwable error = answer.error();
        String reason = error == null ? null : error instanceof CssClientException e ? e.reason() : "UNEXPECTED";
        run.callNanos += answer.nanos();
        meterRegistry.timer("css.products.call.duration", "operation", call.isDelete() ? "delete" : "insert",
                "result", error == null ? "success" : reason).record(answer.nanos(), TimeUnit.NANOSECONDS);
        // Deleting what is already absent at Google: same outcome as a delete
        if (error == null || call.isDelete() && "NOT_FOUND".equals(reason)) {
            succeeded(run, call);
        } else if (!(error instanceof CssClientException)) {
            // Not an answer of Google (a bug): the run fails once the calls in flight are recorded
            LOGGER.error("CSS call failed unexpectedly for {}", call.id(), error);
            run.aborted = true;
            if (run.unexpected == null) {
                run.unexpected = error;
            }
        } else if (QUOTA_EXCEEDED.equals(reason) && call.attempt() <= QUOTA_RETRIES && !run.quotaGivenUp
                && !run.aborted) {
            Duration pause = QUOTA_FIRST_PAUSE.multipliedBy(1L << (call.attempt() - 1));
            // From the answer: the calls in flight refused together share one pause
            Instant until = answer.at().plus(pause);
            if (run.pausedUntil == null || until.isAfter(run.pausedUntil)) {
                run.pausedUntil = until;
            }
            LOGGER.warn("CSS quota exceeded for {} (try {}): no call for {}", call.id(), call.attempt(), pause);
            queue.addFirst(call.nextAttempt());
        } else {
            run.quotaGivenUp |= QUOTA_EXCEEDED.equals(reason);
            run.failed(reason, error.getMessage(), call.id());
        }
    }

    private void succeeded(Run run, Call call) {
        run.consecutiveFailures = 0;
        if (call.isDelete()) {
            run.state.entries().remove(call.id());
            run.deleted++;
            run.offerDeleted += call.forOffer() ? 1 : 0;
            meterRegistry.counter("css.products.deleted").increment();
        } else {
            Instant expires = Instant.ofEpochSecond(call.input().getAttributes().getExpirationDate().getSeconds());
            run.state.entries().put(call.input().getRawProvidedId(),
                    new CssSyncState.Entry(call.fingerprint(), call.vertical(), run.now.toString(), expires.toString()));
            if (call.renew()) {
                run.renewed++;
            } else {
                run.inserted++;
            }
            meterRegistry.counter("css.products.sent", "type", call.renew() ? "renewal" : "insert").increment();
        }
        checkpoint(run);
    }

    /** Persists the state regularly so an interrupted run does not resend what was already accepted. */
    private void checkpoint(Run run) {
        // Once interrupted, each answer is saved: a slower call must not lose it if the JVM stops first
        if (++run.sinceSave >= SAVE_EVERY || run.interrupted) {
            save(run);
        }
    }

    /** Saves the state during a run; a failure is only logged, the save at the end of the run decides. */
    private void save(Run run) {
        run.sinceSave = 0;
        try {
            store.save(run.state);
        } catch (IOException e) {
            LOGGER.warn("CSS synchronisation state checkpoint failed", e);
        }
    }

    /** @return the trimmed, non blank GTINs of the closed list (empty: no restriction) */
    private static Set<String> closedList(Set<String> gtins) {
        Set<String> list = new HashSet<>();
        if (gtins != null) {
            gtins.stream().filter(g -> g != null && !g.isBlank()).map(String::trim).forEach(list::add);
        }
        return list;
    }

    /**
     * Fingerprint of an input ignoring its {@code expirationDate}, which changes at every mapping.
     */
    static String fingerprint(CssProductInput input) {
        CssProductInput stable = input.toBuilder()
                .setAttributes(input.getAttributes().toBuilder().clearExpirationDate()).build();
        try {
            String text = JsonFormat.printer().omittingInsignificantWhitespace().print(stable);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Unable to fingerprint " + input.getRawProvidedId(), e);
        }
    }

    private static void sleepMillis(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
