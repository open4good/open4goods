package org.open4goods.api.services.metriks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.metriks.MetriksLiveTestSupport.sale;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.open4goods.api.dto.metriks.MetriksLiveResponse;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.Day;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.NetworkDay;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.NetworkSeries;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.RawTraffic;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.Source;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.Window;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.FakeClicks;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.FakeNetwork;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.FakePlausible;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.MovableClock;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportException;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportStatus;
import org.open4goods.api.services.metriks.plausible.PlausibleException;
import org.open4goods.api.services.metriks.plausible.PlausibleStatsClient;

/**
 * Tests {@link MetriksLiveService} without any network: series and windows in Europe/Paris, null (never 0) for a
 * source in error, disabled networks, deadline, and the cache wiring.
 */
class MetriksLiveServiceTest {

    private static final Duration DEADLINE = Duration.ofSeconds(5);
    private static final LocalDate LAST = LocalDate.parse("2026-10-25");
    private static final RawTraffic RAW_DAY = new RawTraffic(100, 200, 300);

    /** Monday 2026-10-26, 09:00 in Paris: yesterday is Sunday 25, the day the clock goes back. */
    private final MovableClock clock = new MovableClock("2026-10-26T08:00:00Z");
    private final FakePlausible plausible = new FakePlausible();
    private final FakeClicks clicks = new FakeClicks();
    private final FakeNetwork awin = new FakeNetwork("awin");
    private final FakeNetwork effiliation = new FakeNetwork("effiliation");

    MetriksLiveServiceTest() {
        awin.transactions = List.of(sale("2026-10-25", AffiliationReportStatus.VALIDATED, "10.00"),
                sale("2026-10-25", AffiliationReportStatus.PENDING, "5.00"),
                sale("2026-10-25", AffiliationReportStatus.DECLINED, "99.00"),
                sale("2026-10-01", AffiliationReportStatus.PENDING, "2.50"),
                sale("2026-08-30", AffiliationReportStatus.PENDING, "7.00"));
        effiliation.transactions = List.of(sale("2026-10-25", AffiliationReportStatus.PENDING, "1.25"));
    }

    private MetriksLiveService service() {
        return MetriksLiveTestSupport.service(clock, plausible, clicks, DEADLINE, awin, effiliation);
    }

    private static Map<String, Source> sources(MetriksLiveResponse response) {
        return response.sources().stream().collect(Collectors.toMap(Source::id, source -> source));
    }

    private static NetworkSeries network(MetriksLiveResponse response, String network) {
        return response.networks().stream().filter(n -> n.network().equals(network)).findFirst().orElseThrow();
    }

    private static NetworkDay day(NetworkSeries series, String date) {
        return series.days().stream().filter(d -> d.date().equals(LocalDate.parse(date))).findFirst().orElseThrow();
    }

    /** Waits at most 10 s for {@code condition}, failing instead of hanging. */
    private static void awaitUntil(java.util.function.BooleanSupplier condition) {
        long limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("condition not reached within 10 s").isLessThan(limit);
            Thread.onSpinWait();
        }
    }

    @Test
    void live_givesThe56DaysTheNetworksAndTheWindows() {
        MetriksLiveResponse response = service().live();

        assertThat(response.zone()).isEqualTo("Europe/Paris");
        assertThat(response.lastDay()).isEqualTo(LAST);
        assertThat(response.firstDay()).isEqualTo(LocalDate.parse("2026-08-31"));
        assertThat(response.days()).hasSize(56);
        assertThat(response.days().get(0).date()).isEqualTo(response.firstDay());
        // Generated commissions by sale date: pending + validated, declined excluded, out-of-range sale ignored.
        assertThat(response.days().get(55)).isEqualTo(new Day(LAST, 25L, 50L, 75L, 3L, new BigDecimal("6.25"),
                new BigDecimal("10.00"), 3L, RAW_DAY));
        assertThat(response.days().get(31)).isEqualTo(new Day(LocalDate.parse("2026-10-01"), 1L, 2L, 3L, 3L,
                new BigDecimal("2.50"), new BigDecimal("0.00"), 1L, RAW_DAY));
        // A day without sale is a real 0.
        assertThat(response.days().get(0).sales()).isZero();
        assertThat(response.days().get(0).commissionPending()).isEqualByComparingTo("0");

        assertThat(sources(response)).containsEntry("plausible", new Source("plausible", "traffic", "ok", null))
                .containsEntry("clicks", new Source("clicks", "clicks", "ok", null))
                .containsEntry("awin", new Source("awin", "revenue", "ok", null))
                .containsEntry("timeone", new Source("timeone", "revenue", "disabled", "Réseau non activé"))
                .containsEntry("amazon", new Source("amazon", "clicks_only", "ok", null));
        assertThat(response.sources()).extracting(Source::id).containsExactly("plausible", "clicks", "awin",
                "effiliation", "kwanko", "tradetracker", "timeone", "materielnet", "amazon", "other");

        assertThat(day(network(response, "awin"), "2026-10-25"))
                .isEqualTo(new NetworkDay(LAST, 2L, new BigDecimal("5.00"), new BigDecimal("10.00"), 2L));
        assertThat(day(network(response, "effiliation"), "2026-10-25"))
                .isEqualTo(new NetworkDay(LAST, 0L, new BigDecimal("1.25"), new BigDecimal("0.00"), 1L));
        // Disabled: no revenue; TimeOne clicks are not attributed (not a click network).
        assertThat(day(network(response, "timeone"), "2026-10-25")).isEqualTo(new NetworkDay(LAST, null, null, null, null));
        assertThat(day(network(response, "kwanko"), "2026-10-25")).isEqualTo(new NetworkDay(LAST, 0L, null, null, null));
        assertThat(day(network(response, "other"), "2026-10-25")).isEqualTo(new NetworkDay(LAST, 1L, null, null, null));

        assertThat(response.windows()).containsOnlyKeys("1d", "prev1d", "7d", "prev7d", "28d", "prev28d");
        Window yesterday = response.windows().get("1d");
        assertThat(yesterday.start()).isEqualTo(LAST);
        assertThat(yesterday.end()).isEqualTo(LAST);
        assertThat(yesterday.visitors()).isEqualTo(10L);
        assertThat(response.windows()).allSatisfy((key, window) -> assertThat(window.raw().visits())
                .as(key).isEqualTo(2 * window.visits()));
        assertThat(yesterday.raw()).isEqualTo(new RawTraffic(30, 40, 50));
        assertThat(yesterday.topSources()).extracting(t -> t.key()).containsExactly("Google");
        assertThat(response.windows().get("prev1d").start()).isEqualTo(LocalDate.parse("2026-10-24"));
        assertThat(response.windows().get("7d")).extracting(Window::start, Window::end, Window::pageviews)
                .containsExactly(LocalDate.parse("2026-10-19"), LAST, 210L);
        assertThat(response.windows().get("prev7d")).extracting(Window::start, Window::end)
                .containsExactly(LocalDate.parse("2026-10-12"), LocalDate.parse("2026-10-18"));
        assertThat(response.windows().get("28d")).extracting(Window::start, Window::end)
                .containsExactly(LocalDate.parse("2026-09-28"), LAST);
        Window previous28 = response.windows().get("prev28d");
        assertThat(previous28.start()).isEqualTo(response.firstDay());
        assertThat(previous28.end()).isEqualTo(LocalDate.parse("2026-09-27"));
        assertThat(previous28.topSources()).isNull();
        assertThat(previous28.topPages()).isNull();
        assertThat(plausible.tops).containsExactlyInAnyOrder("sources 2026-10-25 2026-10-25 10",
                "pages 2026-10-25 2026-10-25 20", "sources 2026-10-19 2026-10-25 10", "pages 2026-10-19 2026-10-25 20",
                "sources 2026-09-28 2026-10-25 10", "pages 2026-09-28 2026-10-25 20");
    }

    @Test
    void yesterday_isTheDayInParisAcrossTheClockChange() {
        // 26/10 00:30 in Paris (CET) but still the 25th in UTC: yesterday is the 25th.
        clock.now = java.time.Instant.parse("2026-10-25T23:30:00Z");
        assertThat(service().compute().windows().get("1d").start()).isEqualTo(LAST);
        // 25/10 23:30 in Paris (CET), the 25-hour day: yesterday is the 24th.
        clock.now = java.time.Instant.parse("2026-10-25T22:30:00Z");
        assertThat(service().compute().lastDay()).isEqualTo(LocalDate.parse("2026-10-24"));
        // 25/10 00:30 in Paris (CEST) but still the 24th in UTC: yesterday is the 24th, not the 23rd.
        clock.now = java.time.Instant.parse("2026-10-24T22:30:00Z");
        MetriksLiveResponse response = service().compute();
        assertThat(response.windows().get("1d")).extracting(Window::start, Window::end)
                .containsExactly(LocalDate.parse("2026-10-24"), LocalDate.parse("2026-10-24"));
        assertThat(response.windows().get("7d").start()).isEqualTo(LocalDate.parse("2026-10-18"));
        assertThat(clicks.requests).last().isEqualTo("2026-08-30 2026-10-24 Europe/Paris");
    }

    @Test
    void aNetworkInError_isNullNeverZero_andTheOtherSourcesAreServed() {
        awin.failure = new AffiliationReportException("Awin : HTTP 503 (transactions)");

        MetriksLiveResponse response = service().live();

        assertThat(sources(response).get("awin")).isEqualTo(new Source("awin", "revenue", "error",
                "Awin : HTTP 503 (transactions)"));
        // No partial sum: the daily totals are unknown.
        assertThat(response.days().get(55)).isEqualTo(new Day(LAST, 25L, 50L, 75L, 3L, null, null, null, RAW_DAY));
        // The network keeps its clicks, the other network its revenue.
        assertThat(day(network(response, "awin"), "2026-10-25")).isEqualTo(new NetworkDay(LAST, 2L, null, null, null));
        assertThat(day(network(response, "effiliation"), "2026-10-25").commissionPending()).isEqualByComparingTo("1.25");
        assertThat(sources(response).get("plausible").status()).isEqualTo("ok");
    }

    @Test
    void plausibleWithoutKey_isInErrorWithNullTraffic() {
        PlausibleStatsClient withoutKey = new PlausibleStatsClient("http://127.0.0.1:9", "nudger.fr", "");

        MetriksLiveResponse response = MetriksLiveTestSupport.service(clock, withoutKey, clicks, DEADLINE, awin, effiliation).live();

        assertThat(sources(response).get("plausible")).isEqualTo(new Source("plausible", "traffic", "error",
                "Credential manquant : metriks.plausible.api-key"));
        assertThat(response.days().get(55)).extracting(Day::visitors, Day::visits, Day::pageviews, Day::clicks)
                .containsExactly(null, null, null, 3L);
        assertThat(response.windows().get("7d")).extracting(Window::visitors, Window::topSources, Window::topPages)
                .containsExactly(null, null, null);
        assertThat(response.days().get(55).commissionValidated()).isEqualByComparingTo("10.00");
    }

    @Test
    void plausibleInError_isInErrorWithItsMessage() {
        plausible.failure = new PlausibleException("Plausible : HTTP 503 (agrégat)");

        MetriksLiveResponse response = service().live();

        assertThat(sources(response).get("plausible").status()).isEqualTo("error");
        assertThat(sources(response).get("plausible").message()).startsWith("Plausible : HTTP 503");
        assertThat(response.windows().get("1d").visitors()).isNull();
        assertThat(response.days()).allSatisfy(day -> assertThat(day.visitors()).isNull());
    }

    @Test
    void aRawReadInError_putsPlausibleInErrorWithNullRawNeverZero() {
        plausible.rawFailure = new PlausibleException("Plausible : HTTP 503 (agrégat brut)");

        MetriksLiveResponse response = service().live();

        assertThat(sources(response).get("plausible")).isEqualTo(new Source("plausible", "traffic", "error",
                "Plausible : HTTP 503 (agrégat brut)"));
        assertThat(response.days()).allSatisfy(day -> assertThat(day.raw()).isNull());
        assertThat(response.windows()).allSatisfy((key, window) -> assertThat(window.raw()).as(key).isNull());
        // The filtered figures were read: they are served.
        assertThat(response.days().get(55).visits()).isEqualTo(50L);
        assertThat(response.windows().get("7d").visits()).isEqualTo(140L);
    }

    @Test
    void clicksInError_areNullForEveryNetworkAndTheClicksOnlyOnes() {
        clicks.failure = new IllegalStateException("cluster down");

        MetriksLiveResponse response = service().live();

        assertThat(sources(response).get("clicks")).isEqualTo(new Source("clicks", "clicks", "error",
                "Clics indisponibles : Elasticsearch en erreur (IllegalStateException)"));
        assertThat(sources(response).get("other").status()).isEqualTo("error");
        assertThat(response.days()).allSatisfy(day -> assertThat(day.clicks()).isNull());
        assertThat(day(network(response, "awin"), "2026-10-25"))
                .isEqualTo(new NetworkDay(LAST, null, new BigDecimal("5.00"), new BigDecimal("10.00"), 2L));
    }

    @Test
    @Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aSourceBeyondTheDeadline_isInErrorAndInterrupted_theOthersAreServed() throws Exception {
        awin.release = new CountDownLatch(1);
        try {
            long start = System.nanoTime();
            MetriksLiveResponse response = MetriksLiveTestSupport.service(clock, plausible, clicks, Duration.ofSeconds(1), awin, effiliation)
                    .live();

            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
            assertThat(sources(response).get("awin").status()).isEqualTo("error");
            assertThat(sources(response).get("awin").message()).startsWith("délai dépassé");
            assertThat(sources(response).get("effiliation").status()).isEqualTo("ok");
            assertThat(response.days().get(55).visitors()).isEqualTo(25L);
            assertThat(awin.interrupted.await(5, TimeUnit.SECONDS)).as("the late call is cancelled").isTrue();
        } finally {
            awin.release.countDown();
        }
    }

    @Test
    void anUnexpectedFailure_neverEscapes_andIsCachedForTheErrorTtl() {
        plausible.crash = new NullPointerException("boom");
        awin.crash = new IllegalArgumentException("boom");
        // Fewer days than asked: assembling the response fails.
        clicks.days = List.of();
        MetriksLiveService service = service();

        MetriksLiveResponse response = service.live();

        assertThat(response.sources()).hasSize(10).allSatisfy(source -> {
            assertThat(source.status()).isEqualTo("error");
            assertThat(source.message()).isEqualTo("erreur inattendue (NullPointerException)");
        });
        assertThat(response.days()).hasSize(56).allSatisfy(day -> assertThat(day.visitors()).isNull());
        // Same shape as a normal response: the six windows and every network, with null figures.
        assertThat(response.windows()).containsOnlyKeys("1d", "prev1d", "7d", "prev7d", "28d", "prev28d")
                .allSatisfy((key, window) -> assertThat(window.visitors()).isNull());
        assertThat(response.windows().get("7d").start()).isEqualTo(LocalDate.parse("2026-10-19"));
        assertThat(response.networks()).hasSize(8).allSatisfy(series -> assertThat(series.days()).hasSize(56)
                .allSatisfy(day -> assertThat(day.clicks()).isNull()));
        clock.advance(Duration.ofMinutes(9));
        assertThat(service.live()).isSameAs(response);
        assertThat(clicks.calls).hasValue(1);
        clock.advance(Duration.ofMinutes(2));
        service.live();
        assertThat(clicks.calls).hasValue(2);
    }

    @Test
    void twoCallsWithinTheTtl_readTheSourcesOnce() {
        MetriksLiveService service = service();
        MetriksLiveResponse first = service.live();
        int plausibleCalls = plausible.calls.get();

        clock.advance(Duration.ofMinutes(59));
        assertThat(service.live()).isSameAs(first);
        assertThat(awin.calls).hasValue(1);
        assertThat(clicks.calls).hasValue(1);
        assertThat(plausible.calls).hasValue(plausibleCalls);

        clock.advance(Duration.ofMinutes(2));
        assertThat(service.live()).isNotSameAs(first);
        assertThat(awin.calls).hasValue(2);
    }

    @Test
    void anErrorResponse_expiresAfterTheErrorTtl() {
        effiliation.failure = new AffiliationReportException("Effiliation : HTTP 500 (transactions)");
        MetriksLiveService service = service();
        service.live();

        clock.advance(Duration.ofMinutes(9));
        service.live();
        assertThat(awin.calls).hasValue(1);

        clock.advance(Duration.ofMinutes(2));
        service.live();
        assertThat(awin.calls).hasValue(2);
        assertThat(effiliation.calls).hasValue(2);
    }

    @Test
    void twoConcurrentCalls_readTheSourcesOnce() throws Exception {
        awin.release = new CountDownLatch(1);
        MetriksLiveService service = service();
        AtomicReference<MetriksLiveResponse> firstResponse = new AtomicReference<>();
        AtomicReference<MetriksLiveResponse> secondResponse = new AtomicReference<>();
        Thread first = new Thread(() -> firstResponse.set(service.live()));
        first.start();
        awaitUntil(() -> awin.calls.get() > 0);
        Thread second = new Thread(() -> secondResponse.set(service.live()));
        second.start();
        try {
            // The second call waits for the lock of the computation in progress.
            awaitUntil(() -> second.getState() == Thread.State.WAITING);
        } finally {
            awin.release.countDown();
            first.join(10_000);
            second.join(10_000);
        }

        assertThat(awin.calls).hasValue(1);
        assertThat(clicks.calls).hasValue(1);
        assertThat(secondResponse.get()).isSameAs(firstResponse.get()).isNotNull();
    }
}
