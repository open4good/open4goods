package org.open4goods.api.services.metriks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.metriks.MetriksLiveTestSupport.sale;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.open4goods.api.dto.metriks.MetriksEvent;
import org.open4goods.api.dto.metriks.MetriksLiveResponse;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.MerchantDay;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.OriginDay;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.Sale;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.Source;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.FakeClicks;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.FakeNetwork;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.FakePlausible;
import org.open4goods.api.services.metriks.MetriksLiveTestSupport.MovableClock;
import org.open4goods.api.services.metriks.affiliation.AffiliationMetriksService;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportException;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportStatus;
import org.open4goods.services.contribution.model.AffiliationClick;
import org.open4goods.services.contribution.model.AffiliationClickStats.DayBreakdown;
import org.open4goods.services.contribution.model.AffiliationClickStats.MerchantClicks;
import org.open4goods.services.contribution.model.AffiliationClickStats.OriginClicks;

/**
 * Tests {@code merchantDays}, {@code sales} and {@code originClicks} of {@link MetriksLiveService} without any
 * network: merchants named as in {@code /api/metriks/affiliation}, declined sales excluded, a network in error or
 * clicks in error giving {@code null} (never 0), no row for a day without click nor sale.
 */
class MetriksLiveRevenueTest {

    private static final String AWIN_URL = "https://www.awin1.com/cread.php";
    private static final LocalDate D20 = LocalDate.parse("2026-10-20");
    private static final LocalDate D22 = LocalDate.parse("2026-10-22");
    private static final LocalDate D24 = LocalDate.parse("2026-10-24");
    private static final LocalDate D25 = LocalDate.parse("2026-10-25");

    /** Monday 2026-10-26, 09:00 in Paris: the days run from 2026-08-31 to 2026-10-25. */
    private final MovableClock clock = new MovableClock("2026-10-26T08:00:00Z");
    private final FakePlausible plausible = new FakePlausible();
    private final FakeClicks clicks = new FakeClicks();
    private final FakeNetwork awin = new FakeNetwork("awin");
    private final FakeNetwork effiliation = new FakeNetwork("effiliation");

    MetriksLiveRevenueTest() {
        awin.transactions = List.of(
                sale("2026-10-25", AffiliationReportStatus.VALIDATED, "10.00", "123", "Darty", "c1"),
                sale("2026-10-25", AffiliationReportStatus.PENDING, "5.00", "123", null, "c2"),
                sale("2026-10-25", AffiliationReportStatus.DECLINED, "99.00", "123", "Darty", "c3"),
                sale("2026-10-20", AffiliationReportStatus.PENDING, "2.50", "456", "Boulanger", null),
                sale("2026-10-20", AffiliationReportStatus.PENDING, "1.00", "789", null, "lost"));
        effiliation.transactions = List.of(sale("2026-10-24", AffiliationReportStatus.VALIDATED, "3.00", null, null,
                " c4 "));
        clicks.breakdown = List.of(
                new DayBreakdown(D22, List.of(new MerchantClicks("shop.kwanko.example", "kwanko", 1)),
                        List.of(new OriginClicks("/fours/bar", 1))),
                new DayBreakdown(D24, List.of(new MerchantClicks("darty.com", "awin", 1)),
                        List.of(new OriginClicks("/fours/foo", 1))),
                new DayBreakdown(D25, List.of(new MerchantClicks("darty.com", "awin", 4),
                        new MerchantClicks("shop.example", "other", 2), new MerchantClicks("fnac.com", "awin", 1),
                        new MerchantClicks("rueducommerce.fr", "awin", 1)),
                        List.of(new OriginClicks("/blog/four", 3), new OriginClicks("(none)", 1))));
        clicks.byId = Map.of(
                "c1", AffiliationClick.of("darty.com", AWIN_URL, "0123456789012", "/fours/foo", "/blog/four", 0),
                "c2", AffiliationClick.of("darty.com", AWIN_URL, null, "/fours/foo", null, 0),
                "c4", AffiliationClick.of("boulanger.com", "https://track.effiliation.com/r", "1234567890123", null,
                        null, 0));
    }

    private MetriksLiveService service() {
        return MetriksLiveTestSupport.service(clock, plausible, clicks, Duration.ofSeconds(5),
                new AffiliationMetriksService(List.of(awin, effiliation), clicks, MetriksLiveTestSupport.darty()));
    }

    private static Source source(MetriksLiveResponse response, String id) {
        return response.sources().stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void merchantDays_salesAndOriginClicks_perDay() {
        MetriksLiveResponse response = service().live();

        assertThat(response.merchantDays()).containsExactly(
                // Advertisers not matched to a datasource: named by the network, clicks not measured.
                new MerchantDay(D20, "Annonceur 789", "awin", null, new BigDecimal("1.00"), 1L),
                new MerchantDay(D20, "Boulanger", "awin", null, new BigDecimal("2.50"), 1L),
                // Disabled network: its clicks, no revenue.
                new MerchantDay(D22, "shop.kwanko.example", "kwanko", 1L, null, null),
                // A day with clicks but no sale of a merchant that sells: a real 0.
                new MerchantDay(D24, "darty.com", "awin", 1L, new BigDecimal("0.00"), 0L),
                new MerchantDay(D24, "(annonceur non fourni)", "effiliation", null, new BigDecimal("3.00"), 1L),
                // Generated commission = pending + validated, declined excluded.
                new MerchantDay(D25, "darty.com", "awin", 4L, new BigDecimal("15.00"), 2L),
                // No sale, programme known: a real 0; programme unknown: not measured.
                new MerchantDay(D25, "fnac.com", "awin", 1L, new BigDecimal("0.00"), 0L),
                new MerchantDay(D25, "rueducommerce.fr", "awin", 1L, null, null),
                // Clicks only network.
                new MerchantDay(D25, "shop.example", "other", 2L, null, null));
        // A day without click nor sale has no row.
        assertThat(response.merchantDays()).noneMatch(row -> row.date().equals(LocalDate.parse("2026-10-23")));

        assertThat(response.sales()).containsExactly(
                new Sale(D20, "awin", "Boulanger", "pending", new BigDecimal("2.50"), null, List.of()),
                // Click reference not found: no click attached.
                new Sale(D20, "awin", "Annonceur 789", "pending", new BigDecimal("1.00"), null, List.of()),
                // Click without content nor originating page; reference trimmed.
                new Sale(D24, "effiliation", "(annonceur non fourni)", "validated", new BigDecimal("3.00"), "(none)",
                        List.of("1234567890123")),
                // contentPath first, else originPath.
                new Sale(D25, "awin", "darty.com", "validated", new BigDecimal("10.00"), "/blog/four",
                        List.of("0123456789012")),
                new Sale(D25, "awin", "darty.com", "pending", new BigDecimal("5.00"), "/fours/foo", List.of()));
        // The declined sale's click is never looked up.
        assertThat(clicks.lookups).containsExactlyInAnyOrder(List.of("lost", "c1", "c2"), List.of("c4"));

        assertThat(response.originClicks()).containsExactly(new OriginDay(D22, "/fours/bar", 1),
                new OriginDay(D24, "/fours/foo", 1), new OriginDay(D25, "/blog/four", 3),
                new OriginDay(D25, "(none)", 1));
        assertThat(source(response, "clicks").status()).isEqualTo("ok");
    }

    @Test
    void aNetworkInError_keepsItsClicks_withNullRevenue_andHasNoSale() {
        awin.failure = new AffiliationReportException("Awin : HTTP 503 (transactions)");

        MetriksLiveResponse response = service().live();

        assertThat(source(response, "awin").status()).isEqualTo("error");
        assertThat(response.merchantDays()).filteredOn(row -> row.network().equals("awin")).containsExactly(
                new MerchantDay(D24, "darty.com", "awin", 1L, null, null),
                new MerchantDay(D25, "darty.com", "awin", 4L, null, null),
                new MerchantDay(D25, "fnac.com", "awin", 1L, null, null),
                new MerchantDay(D25, "rueducommerce.fr", "awin", 1L, null, null));
        assertThat(response.merchantDays()).filteredOn(row -> row.network().equals("effiliation"))
                .extracting(MerchantDay::sales).containsExactly(1L);
        assertThat(response.sales()).extracting(Sale::network).containsExactly("effiliation");
        assertThat(response.originClicks()).hasSize(4);
    }

    @Test
    void clicksInError_leaveEveryClickFigureNull_andNoSaleNorOrigin() {
        IllegalStateException down = new IllegalStateException("cluster down");
        List<Runnable> failures = List.of(() -> clicks.failure = down, () -> clicks.breakdownFailure = down,
                () -> clicks.lookupFailure = down);
        for (Runnable failure : failures) {
            clicks.failure = null;
            clicks.breakdownFailure = null;
            clicks.lookupFailure = null;
            failure.run();

            MetriksLiveResponse response = service().live();

            assertThat(source(response, "clicks")).isEqualTo(new Source("clicks", "clicks", "error",
                    "Clics indisponibles : Elasticsearch en erreur (IllegalStateException)"));
            assertThat(response.days()).allSatisfy(day -> assertThat(day.clicks()).isNull());
            assertThat(response.networks()).allSatisfy(series -> assertThat(series.days())
                    .allSatisfy(day -> assertThat(day.clicks()).isNull()));
            // The sales are still summed per merchant, without clicks.
            assertThat(response.merchantDays()).containsExactly(
                    new MerchantDay(D20, "Annonceur 789", "awin", null, new BigDecimal("1.00"), 1L),
                    new MerchantDay(D20, "Boulanger", "awin", null, new BigDecimal("2.50"), 1L),
                    new MerchantDay(D24, "(annonceur non fourni)", "effiliation", null, new BigDecimal("3.00"), 1L),
                    new MerchantDay(D25, "darty.com", "awin", null, new BigDecimal("15.00"), 2L));
            // Their origin is unknown, not "no click attached".
            assertThat(response.sales()).isNull();
            assertThat(response.originClicks()).isNull();
            assertThat(source(response, "awin").status()).isEqualTo("ok");
        }
    }

    @Test
    void clicksInError_andNoSaleRead_giveNullMerchantDays_notAnEmptyList() {
        clicks.breakdownFailure = new IllegalStateException("cluster down");
        // Networks in error, then networks read without any sale: no row either way, the list is unknown.
        awin.failure = new AffiliationReportException("Awin : HTTP 503 (transactions)");
        effiliation.failure = new AffiliationReportException("Effiliation : HTTP 500 (transactions)");
        assertThat(service().live().merchantDays()).isNull();

        awin.failure = null;
        effiliation.failure = null;
        awin.transactions = List.of();
        effiliation.transactions = List.of();
        assertThat(service().live().merchantDays()).isNull();

        // With the clicks read, no click and no sale is a true empty list.
        clicks.breakdownFailure = null;
        clicks.breakdown = List.of();
        assertThat(service().live().merchantDays()).isEmpty();
    }

    @Test
    @Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aClickLookupBeyondTheDeadline_isCancelledWithItsNetwork() throws Exception {
        clicks.lookupRelease = new CountDownLatch(1);
        try {
            long start = System.nanoTime();
            MetriksLiveResponse response = MetriksLiveTestSupport.service(clock, plausible, clicks,
                    Duration.ofSeconds(1), new AffiliationMetriksService(List.of(awin, effiliation), clicks,
                            MetriksLiveTestSupport.darty())).live();

            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
            assertThat(source(response, "awin").message()).startsWith("délai dépassé");
            assertThat(clicks.lookupInterrupted.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            clicks.lookupRelease.countDown();
        }
    }

    @Test
    void anUnexpectedFailure_givesNullFields() {
        // Fewer days than asked: assembling the response fails.
        clicks.days = List.of();

        MetriksLiveResponse response = service().live();

        assertThat(response.sources()).allSatisfy(source -> assertThat(source.status()).isEqualTo("error"));
        assertThat(response.merchantDays()).isNull();
        assertThat(response.sales()).isNull();
        assertThat(response.originClicks()).isNull();
    }

    @Test
    void merchantNames_areThoseOfAffiliation() {
        // The affiliation report reads today's windows: the sales sit 3 days ago in both.
        clock.now = Instant.now();
        String day = LocalDate.now(MetriksLiveService.ZONE).minusDays(3).toString();
        awin.transactions = List.of(sale(day, AffiliationReportStatus.PENDING, "1.00", "123", "Darty", "r1"),
                sale(day, AffiliationReportStatus.PENDING, "1.00", "456", "Boulanger", null),
                sale(day, AffiliationReportStatus.PENDING, "1.00", "789", null, null),
                // The name is given on a declined sale only: still the name of the advertiser.
                sale(day, AffiliationReportStatus.DECLINED, "1.00", "555", "Fnac", null),
                sale(day, AffiliationReportStatus.PENDING, "1.00", "555", null, null));
        effiliation.transactions = List.of(sale(day, AffiliationReportStatus.VALIDATED, "1.00", null, null, null));
        clicks.breakdown = List.of();
        AffiliationMetriksService affiliation = new AffiliationMetriksService(List.of(awin, effiliation), clicks,
                MetriksLiveTestSupport.darty());

        MetriksEvent merchants = affiliation.collectEvents().stream()
                .filter(event -> event.getId().equals("affiliation.merchants.sales")).findFirst().orElseThrow();
        MetriksLiveResponse live = MetriksLiveTestSupport.service(clock, plausible, clicks, Duration.ofSeconds(5),
                affiliation).live();

        @SuppressWarnings("unchecked")
        Set<String> reported = ((List<Map<String, Object>>) merchants.getParams().get("rows")).stream()
                .map(row -> row.get("network") + " " + row.get("merchant")).collect(Collectors.toSet());
        assertThat(reported).containsExactlyInAnyOrder("awin darty.com", "awin Boulanger", "awin Annonceur 789",
                "awin Fnac", "effiliation (annonceur non fourni)");
        assertThat(Stream.concat(live.merchantDays().stream().map(row -> row.network() + " " + row.merchant()),
                live.sales().stream().map(row -> row.network() + " " + row.merchant())).collect(Collectors.toSet()))
                .isEqualTo(reported);
    }
}
