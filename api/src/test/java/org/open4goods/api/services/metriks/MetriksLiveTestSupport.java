package org.open4goods.api.services.metriks;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.open4goods.api.services.metriks.affiliation.AffiliationMetriksService;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportClient;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportException;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportStatus;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportTransaction;
import org.open4goods.api.services.metriks.affiliation.MerchantDatasourceResolver;
import org.open4goods.api.services.metriks.plausible.PlausibleException;
import org.open4goods.api.services.metriks.plausible.PlausibleStatsClient;
import org.open4goods.services.contribution.model.AffiliationClickStats.DayClicks;
import org.open4goods.services.contribution.model.AffiliationNetwork;
import org.open4goods.services.contribution.service.AffiliationClickStatsService;

/**
 * Fakes of the sources of {@link MetriksLiveService}: no network, no Elasticsearch.
 */
final class MetriksLiveTestSupport {

    private MetriksLiveTestSupport() {
    }

    static MetriksLiveService service(Clock clock, PlausibleStatsClient plausible, FakeClicks clicks,
            Duration deadline, AffiliationReportClient... networks) {
        return new MetriksLiveService(plausible, new AffiliationMetriksService(List.of(networks), clicks,
                MerchantDatasourceResolver.none()), clicks, clock, Duration.ofHours(1), Duration.ofMinutes(10), deadline);
    }

    static AffiliationReportTransaction sale(String date, AffiliationReportStatus status, String commission) {
        return new AffiliationReportTransaction(LocalDate.parse(date), status, new BigDecimal(commission), "EUR");
    }

    /** A clock the test moves. */
    static final class MovableClock extends Clock {
        Instant now;

        MovableClock(String instant) {
            now = Instant.parse(instant);
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return MetriksLiveService.ZONE;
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

    /**
     * Plausible answering, for a period of n days, 10n visitors, 20n visits and 30n page views; a day of the series
     * has its day of month as visitors. Every read throws {@link #failure} (or {@link #crash}) when set.
     */
    static class FakePlausible extends PlausibleStatsClient {
        final AtomicInteger calls = new AtomicInteger();
        final List<String> tops = new ArrayList<>();
        PlausibleException failure;
        RuntimeException crash;

        FakePlausible(String apiKey) {
            super("http://127.0.0.1:9", "nudger.fr", apiKey);
        }

        FakePlausible() {
            this("PLAUSIBLE-TEST-KEY");
        }

        void check() throws PlausibleException {
            calls.incrementAndGet();
            if (failure != null) {
                throw failure;
            }
            if (crash != null) {
                throw crash;
            }
        }

        @Override
        public Totals aggregate(LocalDate start, LocalDate end) throws PlausibleException {
            check();
            long days = ChronoUnit.DAYS.between(start, end) + 1;
            return new Totals(10 * days, 20 * days, 30 * days);
        }

        @Override
        public List<DayTotals> daily(LocalDate start, LocalDate end) throws PlausibleException {
            check();
            return start.datesUntil(end.plusDays(1)).map(day -> new DayTotals(day,
                    new Totals(day.getDayOfMonth(), 2L * day.getDayOfMonth(), 3L * day.getDayOfMonth()))).toList();
        }

        @Override
        public List<Ranked> topSources(LocalDate start, LocalDate end, int limit) throws PlausibleException {
            check();
            tops.add("sources " + start + " " + end + " " + limit);
            return List.of(new Ranked("Google", new Totals(5, 6, 7)));
        }

        @Override
        public List<Ranked> topPages(LocalDate start, LocalDate end, int limit) throws PlausibleException {
            check();
            tops.add("pages " + start + " " + end + " " + limit);
            return List.of(new Ranked("/", new Totals(1, 2, 3)));
        }
    }

    /** Clicks of every day: 2 Awin, 1 other; {@link #failure} thrown when set; {@link #days} overrides the answer. */
    static final class FakeClicks extends AffiliationClickStatsService {
        final AtomicInteger calls = new AtomicInteger();
        final List<String> requests = new ArrayList<>();
        RuntimeException failure;
        List<DayClicks> days;

        FakeClicks() {
            super(null);
        }

        @Override
        public List<DayClicks> countByDay(LocalDate first, LocalDate last, ZoneId zone) {
            calls.incrementAndGet();
            requests.add(first + " " + last + " " + zone);
            if (failure != null) {
                throw failure;
            }
            if (days != null) {
                return days;
            }
            return first.datesUntil(last.plusDays(1)).map(day -> {
                Map<String, Long> clicks = new LinkedHashMap<>();
                for (AffiliationNetwork network : AffiliationNetwork.values()) {
                    clicks.put(network.key(), 0L);
                }
                clicks.put("awin", 2L);
                clicks.put("other", 1L);
                return new DayClicks(day, clicks, 3);
            }).toList();
        }
    }

    /** A network answering {@link #transactions}, or failing, or blocking until {@link #release} opens. */
    static final class FakeNetwork implements AffiliationReportClient {
        final String network;
        final AtomicInteger calls = new AtomicInteger();
        final CountDownLatch interrupted = new CountDownLatch(1);
        List<AffiliationReportTransaction> transactions = List.of();
        List<String> secrets = List.of();
        AffiliationReportException failure;
        RuntimeException crash;
        CountDownLatch release;

        FakeNetwork(String network) {
            this.network = network;
        }

        @Override
        public String network() {
            return network;
        }

        @Override
        public String displayName() {
            return network.substring(0, 1).toUpperCase() + network.substring(1);
        }

        @Override
        public List<String> missingCredentials() {
            return List.of();
        }

        @Override
        public List<String> secretValues() {
            return secrets;
        }

        @Override
        public List<AffiliationReportTransaction> fetchTransactions(LocalDate startDate, LocalDate endDate, ZoneId zone)
                throws AffiliationReportException {
            calls.incrementAndGet();
            if (release != null) {
                try {
                    release.await();
                } catch (InterruptedException e) {
                    interrupted.countDown();
                    Thread.currentThread().interrupt();
                    throw new AffiliationReportException(displayName() + " : appel interrompu");
                }
            }
            if (failure != null) {
                throw failure;
            }
            if (crash != null) {
                throw crash;
            }
            return transactions;
        }
    }
}
