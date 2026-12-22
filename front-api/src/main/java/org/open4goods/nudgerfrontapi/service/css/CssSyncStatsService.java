package org.open4goods.nudgerfrontapi.service.css;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Aggregates of the CSS synchronisation read from its files (GOU-4497): the runs of {@link CssSyncHistoryStore} and
 * the products held by Google in the {@link CssSyncState}. Exists with {@code front.css.enabled=true}, even when the
 * synchronisation is disabled: the files then give the last known figures, or nothing. Never calls Google, never
 * scans the index, and returns counts only (no GTIN).
 */
@Service
@ConditionalOnProperty(prefix = "front.css", name = "enabled", havingValue = "true")
public class CssSyncStatsService {

    /** Key of the state entries without a vertical in {@link HeldProducts#byVertical()}. */
    public static final String UNKNOWN_VERTICAL = "unknown";

    private static final Logger LOGGER = LoggerFactory.getLogger(CssSyncStatsService.class);

    /**
     * Runs ended in a window.
     *
     * @param from      start of the window (ISO instant, included)
     * @param runs      runs ended in the window
     * @param inserted  inserts of new or modified products
     * @param renewed   inserts renewing an unchanged product
     * @param deleted   deletes
     * @param rejected  failed calls by reason
     * @param lastRunAt end of the last stored run, even before the window; null when none
     * @param aborted   runs stopped before their end, failed ones included (GOU-4496)
     * @param capped    runs stopped on {@code max-products-per-run}
     * @param failures  failed runs by cause
     * @param productErrors   products skipped on an error (GOU-4569)
     * @param verticalErrors  verticals skipped on an error of their read (GOU-4569)
     * @param deletesWithheld deletes withheld by a guard (GOU-4569), never those of the headline offer (GOU-4897)
     * @param withheld        runs that withheld deletes, by guard
     * @param offerDeleted    part of {@code deleted}: products rejected for their headline offer (GOU-4897)
     * @param offerDeleteAlerts runs whose {@code offerDeleted} exceeded {@code front.css.sync.max-delete-ratio} of the
     *                        held products (GOU-4907)
     */
    public record SyncWindow(String from, long runs, long inserted, long renewed, long deleted,
            Map<String, Long> rejected, String lastRunAt, long aborted, long capped, Map<String, Long> failures,
            long productErrors, long verticalErrors, long deletesWithheld, Map<String, Long> withheld,
            long offerDeleted, long offerDeleteAlerts) {

        /** A window without product or vertical error and without withheld delete. */
        public SyncWindow(String from, long runs, long inserted, long renewed, long deleted,
                Map<String, Long> rejected, String lastRunAt, long aborted, long capped, Map<String, Long> failures) {
            this(from, runs, inserted, renewed, deleted, rejected, lastRunAt, aborted, capped, failures, 0, 0, 0,
                    Map.of(), 0, 0);
        }
    }

    /**
     * Products of the state file.
     *
     * @param byVertical    products held by Google (expiration not passed), by vertical; a vertical of the state
     *                      whose products all expired stays at 0, an entry without vertical counts under
     *                      {@link #UNKNOWN_VERTICAL}
     * @param expiringSoon  held products whose expiration falls within the requested delay
     * @param expired       products of the state whose expiration has passed (no longer held by Google)
     */
    public record HeldProducts(Map<String, Long> byVertical, long expiringSoon, long expired) {
    }

    private final CssSyncStateStore stateStore;
    private final CssSyncHistoryStore historyStore;
    private final Clock clock;

    /**
     * @param properties CSS settings ({@code front.css.sync.state-file})
     */
    @Autowired
    public CssSyncStatsService(CssProperties properties) {
        this(properties, Clock.systemUTC());
    }

    CssSyncStatsService(CssProperties properties, Clock clock) {
        Path stateFile = Path.of(properties.getSync().getStateFile());
        this.stateStore = new CssSyncStateStore(stateFile);
        this.historyStore = CssSyncHistoryStore.nextTo(stateFile);
        this.clock = clock;
    }

    /**
     * @param window duration ending now, for instance 24 h
     * @return the sums of the runs ended in {@code [now - window, now]}; no run when the history does not exist
     * @throws IOException when the history exists but cannot be read (the next run replaces it, GOU-4497)
     */
    public SyncWindow lastRuns(Duration window) throws IOException {
        Instant now = clock.instant();
        Instant from = now.minus(window);
        List<CssSyncHistoryStore.Run> runs = historyStore.read();
        long count = 0, inserted = 0, renewed = 0, deleted = 0, aborted = 0, capped = 0;
        long productErrors = 0, verticalErrors = 0, deletesWithheld = 0, offerDeleted = 0, offerDeleteAlerts = 0;
        Map<String, Long> rejected = new TreeMap<>();
        Map<String, Long> failures = new TreeMap<>();
        Map<String, Long> withheld = new TreeMap<>();
        for (CssSyncHistoryStore.Run run : runs) {
            Instant at = Instant.parse(run.finishedAt());
            if (at.isBefore(from) || at.isAfter(now)) {
                continue;
            }
            CssSyncReport report = run.report();
            count++;
            inserted += report.inserted();
            renewed += report.renewed();
            deleted += report.deleted();
            aborted += report.aborted() ? 1 : 0;
            capped += report.capped() ? 1 : 0;
            if (report.failure() != null) {
                failures.merge(report.failure(), 1L, Long::sum);
            }
            productErrors += report.productErrors();
            verticalErrors += report.verticalErrors();
            deletesWithheld += report.deletesWithheld();
            offerDeleted += report.offerDeleted();
            offerDeleteAlerts += report.offerDeleteAlert() ? 1 : 0;
            if (report.deleteGuard() != null) {
                withheld.merge(report.deleteGuard(), 1L, Long::sum);
            }
            if (report.rejected() != null) {
                report.rejected().forEach((reason, n) -> rejected.merge(reason, n, Long::sum));
            }
        }
        String lastRunAt = runs.isEmpty() ? null : runs.getLast().finishedAt();
        return new SyncWindow(from.toString(), count, inserted, renewed, deleted, rejected, lastRunAt, aborted, capped,
                failures, productErrors, verticalErrors, deletesWithheld, withheld, offerDeleted,
                offerDeleteAlerts);
    }

    /**
     * @param expiringWithin delay of {@link HeldProducts#expiringSoon()}, for instance 24 h
     * @return the counts of the state file, empty when it does not exist
     * @throws IOException when the state file exists but cannot be read
     */
    public HeldProducts heldProducts(Duration expiringWithin) throws IOException {
        Instant now = clock.instant();
        Instant soon = now.plus(expiringWithin);
        Map<String, Long> byVertical = new TreeMap<>();
        long expiringSoon = 0, expired = 0, withoutVertical = 0;
        for (CssSyncState.Entry entry : stateStore.load().entries().values()) {
            Instant expiresAt = Instant.parse(entry.expiresAt());
            String vertical = entry.vertical();
            if (vertical == null || vertical.isBlank()) {
                vertical = UNKNOWN_VERTICAL;
                withoutVertical++;
            }
            if (!expiresAt.isAfter(now)) {
                expired++;
                // Still known: its count goes to 0 instead of disappearing
                byVertical.putIfAbsent(vertical, 0L);
                continue;
            }
            byVertical.merge(vertical, 1L, Long::sum);
            if (!expiresAt.isAfter(soon)) {
                expiringSoon++;
            }
        }
        if (withoutVertical > 0) {
            LOGGER.warn("CSS synchronisation state: {} entries without vertical, counted under '{}'", withoutVertical,
                    UNKNOWN_VERTICAL);
        }
        return new HeldProducts(byVertical, expiringSoon, expired);
    }
}
