package org.open4goods.nudgerfrontapi.service.css;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongConsumer;

import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import com.google.protobuf.util.JsonFormat;
import com.google.shopping.css.v1.CssProduct;
import com.google.shopping.css.v1.CssProductStatus;
import com.google.shopping.css.v1.ListCssProductsResponse;
import com.google.shopping.css.v1.ListQuotaGroupsResponse;
import com.google.shopping.css.v1.QuotaGroup;

/**
 * Daily read of the verdict of Google on the products it holds (GOU-4496): {@code cssProducts.list}, page by page,
 * then {@code quotas.list}, at {@code front.css.sync.max-requests-per-second}. Read only: never an insert or a delete,
 * and independent of the synchronisation, which may stay disabled. Writes one line per GTIN in the NDJSON file of the
 * day and the totals in {@code summary.json} ({@link CssVerdictStore}); a failed read writes its cause there instead,
 * so that {@code GET /api/metriks/css} shows an error, never a zero.
 */
@Service
@ConditionalOnProperty(prefix = "front.css", name = { "enabled", "verdict.enabled" }, havingValue = "true")
public class CssVerdictService implements DisposableBean {

    private static final Logger LOGGER = LoggerFactory.getLogger(CssVerdictService.class);
    /** Largest page of {@code cssProducts.list}. */
    static final int PAGE_SIZE = 1000;
    /** Guard against a page token that never ends: 1,000 pages are a million products. */
    private static final int MAX_PAGES = 1000;
    private static final int TOP_ISSUES = 20;

    private final CssProductsClient client;
    private final CssProperties properties;
    private final CssVerdictStore store;
    private final Clock clock;
    private final LongConsumer sleeper;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean scheduled = new AtomicBoolean();
    /** Thread of the reads, private for the same reason as the one of {@link CssSyncService}. */
    private final ScheduledExecutorService scheduler = Executors
            .newSingleThreadScheduledExecutor(Thread.ofPlatform().name("css-verdict").daemon().factory());
    private Instant lastCall;

    /**
     * @param client     CSS client (real or simulated)
     * @param properties CSS settings
     */
    @Autowired
    public CssVerdictService(CssProductsClient client, CssProperties properties) {
        this(client, properties, Clock.systemUTC(), CssVerdictService::sleepMillis);
    }

    CssVerdictService(CssProductsClient client, CssProperties properties, Clock clock, LongConsumer sleeper) {
        this.client = client;
        this.properties = properties;
        this.store = CssVerdictStore.of(properties);
        this.clock = clock;
        this.sleeper = sleeper;
    }

    /** Schedules the reads once the application is ready; later events are ignored. */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (scheduled.compareAndSet(false, true)) {
            CssProperties.Verdict verdict = properties.getVerdict();
            scheduler.scheduleWithFixedDelay(this::scheduledRun, verdict.getInitialDelay().toMillis(),
                    verdict.getInterval().toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    /** Scheduled entry point: an escaping failure would cancel the next reads. */
    void scheduledRun() {
        try {
            run();
        } catch (Throwable e) {
            LOGGER.error("CSS verdict read failed", e);
        }
    }

    @Override
    public void destroy() {
        scheduler.shutdownNow();
    }

    /**
     * Reads the verdict synchronously.
     *
     * @return the totals, or null when a read is already in progress
     * @throws IOException when the files cannot be written
     * @throws CssClientException when Google refuses a read (the failure is recorded first)
     */
    public CssVerdictSummary run() throws IOException {
        if (!running.compareAndSet(false, true)) {
            LOGGER.warn("CSS verdict read skipped: a read is already in progress");
            return null;
        }
        Path tmp = null;
        try {
            tmp = store.newTemporaryFile();
            CssVerdictSummary summary = read(tmp);
            store.publishDay(tmp, LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC));
            store.writeSummary(summary);
            LOGGER.warn("CSS verdict: {} products, {} {} approved, {} pending, {} disapproved, {} without status, "
                    + "{} with issues; destinations {}", summary.products(), summary.country(), summary.approved(),
                    summary.pending(), summary.disapproved(), summary.noStatus(), summary.withIssues(),
                    summary.destinations());
            return summary;
        } catch (IOException | RuntimeException e) {
            String cause = e instanceof CssClientException c ? c.reason() : e.getClass().getSimpleName();
            LOGGER.warn("CSS verdict read failed ({}): {}", cause, e.getMessage());
            try {
                store.writeSummary(CssVerdictSummary.failed(clock.instant().toString(), cause,
                        properties.getVerdict().getCountry()));
            } catch (IOException write) {
                LOGGER.warn("CSS verdict failure not recorded: {}", write.getMessage());
            }
            throw e;
        } finally {
            if (tmp != null) {
                Files.deleteIfExists(tmp);
            }
            running.set(false);
        }
    }

    private CssVerdictSummary read(Path tmp) throws IOException {
        String country = properties.getVerdict().getCountry();
        Tally tally = new Tally(country);
        JsonFormat.Printer printer = JsonFormat.printer().omittingInsignificantWhitespace();
        try (BufferedWriter out = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            String token = "";
            int pages = 0;
            do {
                pace();
                ListCssProductsResponse page = client.listProducts(PAGE_SIZE, token);
                for (CssProduct product : page.getCssProductsList()) {
                    // The status only: the attributes are the ones we sent
                    out.write(printer.print(product.toBuilder().clearAttributes().build()));
                    out.newLine();
                    tally.add(product.getCssProductStatus());
                }
                token = page.getNextPageToken();
            } while (!token.isEmpty() && ++pages < MAX_PAGES);
        }
        List<CssVerdictSummary.Quota> quotas = new ArrayList<>();
        String token = "";
        int pages = 0;
        do {
            pace();
            ListQuotaGroupsResponse page = client.listQuotaGroups(token);
            for (QuotaGroup group : page.getQuotaGroupsList()) {
                String name = group.getName().substring(group.getName().lastIndexOf('/') + 1);
                quotas.add(new CssVerdictSummary.Quota(name, group.getQuotaUsage(), group.getQuotaLimit(),
                        group.getQuotaMinuteLimit()));
            }
            token = page.getNextPageToken();
        } while (!token.isEmpty() && ++pages < MAX_PAGES);
        return tally.summary(clock.instant().toString(), quotas);
    }

    /** Waits until {@code max-requests-per-second} allows the next call. */
    private void pace() {
        double rate = properties.getSync().getMaxRequestsPerSecond();
        Instant now = clock.instant();
        if (lastCall != null && rate > 0) {
            long wait = lastCall.plusMillis((long) (1000 / rate)).toEpochMilli() - now.toEpochMilli();
            if (wait > 0) {
                sleeper.accept(wait);
            }
        }
        lastCall = clock.instant();
    }

    /** Totals of the products read, for one country. */
    private static final class Tally {
        final String country;
        final Set<String> destinations = new TreeSet<>();
        final Map<CssVerdictSummary.Issue, Long> issues = new HashMap<>();
        long products, approved, pending, disapproved, noStatus, withIssues;

        Tally(String country) {
            this.country = country;
        }

        void add(CssProductStatus status) {
            products++;
            boolean refused = false, waiting = false, accepted = false;
            for (CssProductStatus.DestinationStatus destination : status.getDestinationStatusesList()) {
                destinations.add(destination.getDestination());
                refused |= destination.getDisapprovedCountriesList().contains(country);
                waiting |= destination.getPendingCountriesList().contains(country);
                accepted |= destination.getApprovedCountriesList().contains(country);
            }
            if (refused) {
                disapproved++;
            } else if (waiting) {
                pending++;
            } else if (accepted) {
                approved++;
            } else {
                noStatus++;
            }
            // One count per product and issue, whatever the destinations it is repeated for
            Set<CssVerdictSummary.Issue> keys = new HashSet<>();
            for (CssProductStatus.ItemLevelIssue issue : status.getItemLevelIssuesList()) {
                if (issue.getApplicableCountriesCount() == 0 || issue.getApplicableCountriesList().contains(country)) {
                    keys.add(new CssVerdictSummary.Issue(issue.getCode(), issue.getAttribute(),
                            issue.getServability(), 0));
                }
            }
            keys.forEach(key -> issues.merge(key, 1L, Long::sum));
            if (!keys.isEmpty()) {
                withIssues++;
            }
        }

        CssVerdictSummary summary(String readAt, List<CssVerdictSummary.Quota> quotas) {
            List<CssVerdictSummary.Issue> top = issues.entrySet().stream()
                    .map(e -> new CssVerdictSummary.Issue(e.getKey().code(), e.getKey().attribute(),
                            e.getKey().servability(), e.getValue()))
                    .sorted(Comparator.comparingLong(CssVerdictSummary.Issue::products).reversed()
                            .thenComparing(CssVerdictSummary.Issue::code)
                            .thenComparing(CssVerdictSummary.Issue::attribute))
                    .limit(TOP_ISSUES).toList();
            return new CssVerdictSummary(readAt, null, country, products, approved, pending, disapproved, noStatus,
                    withIssues, List.copyOf(destinations), top, quotas);
        }
    }

    private static void sleepMillis(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("CSS verdict read interrupted", e);
        }
    }
}
