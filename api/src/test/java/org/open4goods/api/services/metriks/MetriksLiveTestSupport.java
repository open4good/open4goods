package org.open4goods.api.services.metriks;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
import org.open4goods.services.contribution.model.AffiliationClick;
import org.open4goods.services.contribution.model.AffiliationClickStats.DayBreakdown;
import org.open4goods.services.contribution.model.AffiliationClickStats.DayClicks;
import org.open4goods.services.contribution.model.AffiliationClickStats.MerchantClicks;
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
        return service(clock, plausible, clicks, deadline,
                new AffiliationMetriksService(List.of(networks), clicks, MerchantDatasourceResolver.none()));
    }

    static MetriksLiveService service(Clock clock, PlausibleStatsClient plausible, FakeClicks clicks,
            Duration deadline, AffiliationMetriksService affiliation) {
        return new MetriksLiveService(plausible, affiliation, clicks, clock, Duration.ofHours(1), Duration.ofMinutes(10),
                deadline);
    }

    static AffiliationReportTransaction sale(String date, AffiliationReportStatus status, String commission) {
        return new AffiliationReportTransaction(LocalDate.parse(date), status, new BigDecimal(commission), "EUR");
    }

    /** A sale of an advertiser, with the click reference the network echoes. */
    static AffiliationReportTransaction sale(String date, AffiliationReportStatus status, String commission,
            String advertiserId, String advertiserName, String clickRef) {
        return new AffiliationReportTransaction(LocalDate.parse(date), status, new BigDecimal(commission), "EUR",
                advertiserId, advertiserName, clickRef);
    }

    /**
     * A resolver knowing two Awin programmes: advertiser {@code 123} is the datasource {@code darty.com}, and
     * {@code fnac.com} carries a programme too.
     */
    static MerchantDatasourceResolver darty() {
        return new MerchantDatasourceResolver() {
            @Override
            public Optional<String> datasourceOf(String network, String advertiserId) {
                return "awin".equals(network) && "123".equals(advertiserId) ? Optional.of("darty.com") : Optional.empty();
            }

            @Override
            public boolean hasProgramme(String network, String datasource) {
                return "awin".equals(network) && List.of("darty.com", "fnac.com").contains(datasource);
            }
        };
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
        /** Filled from the parallel reads of {@link MetriksLiveService}: a plain list loses entries. */
        final List<String> tops = Collections.synchronizedList(new ArrayList<>());
        PlausibleException failure;
        /** Fails the reads without filter only. */
        PlausibleException rawFailure;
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

        /** Twice the visits of {@link #aggregate}. */
        @Override
        public Totals rawAggregate(LocalDate start, LocalDate end) throws PlausibleException {
            checkRaw();
            long days = ChronoUnit.DAYS.between(start, end) + 1;
            return new Totals(30 * days, 40 * days, 50 * days);
        }

        @Override
        public List<DayTotals> rawDaily(LocalDate start, LocalDate end) throws PlausibleException {
            checkRaw();
            return start.datesUntil(end.plusDays(1)).map(day -> new DayTotals(day, new Totals(100, 200, 300))).toList();
        }

        private void checkRaw() throws PlausibleException {
            check();
            if (rawFailure != null) {
                throw rawFailure;
            }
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

    /**
     * Clicks of every day: 2 Awin, 1 other; {@link #failure} thrown when set; {@link #days} overrides the answer.
     * The per-merchant and per-origin breakdown is {@link #breakdown} ({@link #breakdownFailure}), the clicks found by
     * id are {@link #byId} ({@link #lookupFailure}).
     */
    static final class FakeClicks extends AffiliationClickStatsService {
        final AtomicInteger calls = new AtomicInteger();
        final List<String> requests = Collections.synchronizedList(new ArrayList<>());
        final List<List<String>> lookups = Collections.synchronizedList(new ArrayList<>());
        final CountDownLatch lookupInterrupted = new CountDownLatch(1);
        CountDownLatch lookupRelease;
        RuntimeException failure;
        RuntimeException breakdownFailure;
        RuntimeException lookupFailure;
        List<DayClicks> days;
        List<DayBreakdown> breakdown = List.of();
        Map<String, AffiliationClick> byId = Map.of();
        List<MerchantClicks> merchants = List.of();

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

        @Override
        public List<DayBreakdown> breakdownByDay(LocalDate first, LocalDate last, ZoneId zone) {
            if (breakdownFailure != null) {
                throw breakdownFailure;
            }
            return breakdown;
        }

        @Override
        public Map<String, AffiliationClick> findByIds(Collection<String> ids) {
            lookups.add(List.copyOf(ids));
            if (lookupRelease != null) {
                try {
                    lookupRelease.await();
                } catch (InterruptedException e) {
                    lookupInterrupted.countDown();
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted");
                }
            }
            if (lookupFailure != null) {
                throw lookupFailure;
            }
            Map<String, AffiliationClick> found = new LinkedHashMap<>();
            ids.stream().filter(byId::containsKey).forEach(id -> found.put(id, byId.get(id)));
            return found;
        }

        /** Used by {@code /api/metriks/affiliation} only. */
        @Override
        public List<MerchantClicks> countByMerchant(long start, long end) {
            return merchants;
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
