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
     */
    public record SyncWindow(String from, long runs, long inserted, long renewed, long deleted,
            Map<String, Long> rejected, String lastRunAt) {
    }

    /**
     * Products of the state file.
     *
     * @param byVertical    products held by Google (expiration not passed), by vertical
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
     * @return the sums of the runs ended in {@code [now - window, now]}
     */
    public SyncWindow lastRuns(Duration window) {
        Instant now = clock.instant();
        Instant from = now.minus(window);
        List<CssSyncHistoryStore.Run> runs = historyStore.load();
        long count = 0, inserted = 0, renewed = 0, deleted = 0;
        Map<String, Long> rejected = new TreeMap<>();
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
            if (report.rejected() != null) {
                report.rejected().forEach((reason, n) -> rejected.merge(reason, n, Long::sum));
            }
        }
        String lastRunAt = runs.isEmpty() ? null : runs.getLast().finishedAt();
        return new SyncWindow(from.toString(), count, inserted, renewed, deleted, rejected, lastRunAt);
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
        long expiringSoon = 0, expired = 0;
        for (CssSyncState.Entry entry : stateStore.load().entries().values()) {
            Instant expiresAt = Instant.parse(entry.expiresAt());
            if (!expiresAt.isAfter(now)) {
                expired++;
                continue;
            }
            byVertical.merge(String.valueOf(entry.vertical()), 1L, Long::sum);
            if (!expiresAt.isAfter(soon)) {
                expiringSoon++;
            }
        }
        return new HeldProducts(byVertical, expiringSoon, expired);
    }
}
