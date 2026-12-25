package org.open4goods.api.services.metriks;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.open4goods.api.dto.metriks.MetriksLiveResponse;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.Day;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.MerchantDay;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.NetworkDay;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.NetworkSeries;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.OriginDay;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.RawTraffic;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.Sale;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.Source;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.Top;
import org.open4goods.api.dto.metriks.MetriksLiveResponse.Window;
import org.open4goods.api.services.metriks.affiliation.AffiliationMetriksService;
import org.open4goods.api.services.metriks.affiliation.AffiliationMetriksService.Figures;
import org.open4goods.api.services.metriks.affiliation.AffiliationMetriksService.MerchantSale;
import org.open4goods.api.services.metriks.affiliation.AffiliationMetriksService.NetworkDays;
import org.open4goods.api.services.metriks.affiliation.AffiliationReportClient;
import org.open4goods.api.services.metriks.plausible.PlausibleException;
import org.open4goods.api.services.metriks.plausible.PlausibleStatsClient;
import org.open4goods.api.services.metriks.plausible.PlausibleStatsClient.DayTotals;
import org.open4goods.api.services.metriks.plausible.PlausibleStatsClient.Ranked;
import org.open4goods.api.services.metriks.plausible.PlausibleStatsClient.Totals;
import org.open4goods.services.contribution.model.AffiliationClick;
import org.open4goods.services.contribution.model.AffiliationClickStats.DayBreakdown;
import org.open4goods.services.contribution.model.AffiliationClickStats.DayClicks;
import org.open4goods.services.contribution.model.AffiliationClickStats.MerchantClicks;
import org.open4goods.services.contribution.model.AffiliationNetwork;
import org.open4goods.services.contribution.service.AffiliationClickStatsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;

/**
 * Builds {@code GET /api/metriks/live} (GOU-4573): Plausible traffic, outbound clicks ({@code affiliation-clicks})
 * and affiliation revenue, per day over the 56 days ending yesterday in Europe/Paris, plus the traffic of the page
 * windows; then, per day, the clicks and revenue of each merchant, the clicks of each origin, and the sales with the
 * origin of their click. Read only everywhere.
 * <p>
 * Every source is read in parallel within one deadline: a source still running is cancelled and in error. A failed
 * source is {@code error} with a secret-free message and its figures are {@code null}, the others are still served;
 * the computation never throws, so an error response is cached for {@code metriks.live.error-ttl} and the networks
 * (TimeOne: 3 calls per 15 minutes) are never hammered. A complete response is cached for
 * {@code metriks.live.cache-ttl}, one computation at a time ({@link MetriksLiveCache}).
 */
@Service
public class MetriksLiveService {

    /** Time zone of the days and windows; Plausible must report in the same one (site setting). */
    public static final ZoneId ZONE = AffiliationMetriksService.ZONE;
    static final int DAYS = 56;
    /** Longest computation: beyond it the sources still running are in error. */
    static final Duration DEADLINE = Duration.ofSeconds(60);
    static final String OK = "ok";
    static final String ERROR = "error";
    private static final List<String> REVENUE = List.of("awin", "effiliation", "kwanko", "tradetracker", "timeone",
            "materielnet");
    private static final List<String> CLICKS_ONLY = List.of("amazon", "other");
    private static final Set<String> CLICK_KEYS = Arrays.stream(AffiliationNetwork.values()).map(AffiliationNetwork::key)
            .collect(Collectors.toSet());
    /** {@code 1d} = yesterday, {@code 7d} = [D-7, D-1], {@code prev28d} = [D-56, D-29]... D being today. */
    private static final List<Span> WINDOWS = List.of(new Span("1d", 1, 0), new Span("prev1d", 1, 1),
            new Span("7d", 7, 0), new Span("prev7d", 7, 7), new Span("28d", 28, 0), new Span("prev28d", 28, 28));
    private static final Logger LOGGER = LoggerFactory.getLogger(MetriksLiveService.class);

    private final PlausibleStatsClient plausible;
    private final AffiliationMetriksService affiliation;
    private final AffiliationClickStatsService clicks;
    private final Clock clock;
    private final Duration deadline;
    private final MetriksLiveCache<MetriksLiveResponse> cache;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    @Autowired
    public MetriksLiveService(PlausibleStatsClient plausible, AffiliationMetriksService affiliation,
            AffiliationClickStatsService clicks, @Value("${metriks.live.cache-ttl:PT1H}") Duration ttl,
            @Value("${metriks.live.error-ttl:PT10M}") Duration errorTtl) {
        this(plausible, affiliation, clicks, Clock.system(ZONE), ttl, errorTtl, DEADLINE);
    }

    MetriksLiveService(PlausibleStatsClient plausible, AffiliationMetriksService affiliation,
            AffiliationClickStatsService clicks, Clock clock, Duration ttl, Duration errorTtl, Duration deadline) {
        this.plausible = plausible;
        this.affiliation = affiliation;
        this.clicks = clicks;
        this.clock = clock;
        this.deadline = deadline;
        this.cache = new MetriksLiveCache<>(clock, ttl, errorTtl,
                response -> response.sources().stream().anyMatch(source -> ERROR.equals(source.status())));
    }

    /**
     * @return the live figures, from the cache when still valid; never throws
     */
    public MetriksLiveResponse live() {
        return cache.get(this::compute);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    MetriksLiveResponse compute() {
        Instant now = clock.instant();
        LocalDate last = LocalDate.ofInstant(now, ZONE).minusDays(1);
        LocalDate first = last.minusDays(DAYS - 1L);
        try {
            return read(now, first, last);
        } catch (RuntimeException e) {
            // A bug must not escape: an error response is cached for error-ttl instead of a retry on every call.
            String message = "erreur inattendue (" + e.getClass().getSimpleName() + ")";
            LOGGER.error("Metriks live en erreur : {}", message);
            List<Source> sources = new ArrayList<>(List.of(new Source("plausible", "traffic", ERROR, message),
                    new Source("clicks", "clicks", ERROR, message)));
            REVENUE.forEach(network -> sources.add(new Source(network, "revenue", ERROR, message)));
            CLICKS_ONLY.forEach(network -> sources.add(new Source(network, "clicks_only", ERROR, message)));
            List<NetworkSeries> networks = sources.stream().skip(2).map(source -> new NetworkSeries(source.id(),
                    first.datesUntil(last.plusDays(1)).map(day -> new NetworkDay(day, null, null, null, null)).toList()))
                    .toList();
            Map<String, Window> windows = new LinkedHashMap<>();
            WINDOWS.forEach(span -> windows.put(span.key(),
                    new Window(span.start(last), span.end(last), null, null, null, null, null, null)));
            return new MetriksLiveResponse(now, ZONE.getId(), first, last, sources, first.datesUntil(last.plusDays(1))
                    .map(date -> new Day(date, null, null, null, null, null, null, null, null)).toList(), networks, windows,
                    null, null, null);
        }
    }

    private MetriksLiveResponse read(Instant now, LocalDate first, LocalDate last) {
        Map<String, Callable<Object>> tasks = new LinkedHashMap<>();
        tasks.put("plausible.days", () -> plausible.daily(first, last));
        tasks.put("plausible.raw.days", () -> plausible.rawDaily(first, last));
        for (Span span : WINDOWS) {
            tasks.put("plausible." + span.key(), () -> plausible.aggregate(span.start(last), span.end(last)));
            tasks.put("plausible.raw." + span.key(), () -> plausible.rawAggregate(span.start(last), span.end(last)));
            if (span.offset() == 0) {
                tasks.put("plausible.sources." + span.key(),
                        () -> plausible.topSources(span.start(last), span.end(last), 10));
                tasks.put("plausible.pages." + span.key(),
                        () -> plausible.topPages(span.start(last), span.end(last), 20));
            }
        }
        tasks.put("clicks", () -> clicks.countByDay(first, last, ZONE));
        tasks.put("clicks.detail", () -> clicks.breakdownByDay(first, last, ZONE));
        List<String> revenue = new ArrayList<>(REVENUE);
        for (AffiliationReportClient client : affiliation.clients()) {
            tasks.put(client.network(), () -> sold(client, first, last));
            if (!revenue.contains(client.network())) {
                revenue.add(client.network());
            }
        }
        Map<String, Outcome> outcomes = run(tasks);

        String trafficError = outcomes.entrySet().stream().filter(e -> e.getKey().startsWith("plausible."))
                .map(e -> e.getValue().error()).filter(error -> error != null).findFirst().orElse(null);
        // One status for the clicks: any click read in error leaves every click figure null (as /affiliation).
        String clickError = outcomes.get("clicks").error() != null ? outcomes.get("clicks").error()
                : outcomes.get("clicks.detail").error();
        Map<String, AffiliationClick> clicksOfSales = new HashMap<>();
        for (String network : revenue) {
            Outcome outcome = outcomes.get(network);
            if (outcome != null && outcome.error() == null) {
                clickError = clickError != null ? clickError : outcome.<Revenue>value().clicksError();
                clicksOfSales.putAll(outcome.<Revenue>value().clicks());
            }
        }
        Outcome clicked = clickError == null ? outcomes.get("clicks") : new Outcome(null, clickError);
        List<Source> sources = new ArrayList<>(List.of(
                new Source("plausible", "traffic", status(trafficError), trafficError),
                new Source("clicks", "clicks", status(clicked.error()), clicked.error())));
        Map<String, NetworkDays> read = new LinkedHashMap<>();
        boolean complete = true;
        for (String network : revenue) {
            Outcome outcome = outcomes.get(network);
            String error = outcome == null ? null : outcome.error() != null ? outcome.error()
                    : outcome.<Revenue>value().read().error();
            if (outcome == null) {
                sources.add(new Source(network, "revenue", "disabled", "Réseau non activé"));
            } else if (error != null) {
                sources.add(new Source(network, "revenue", ERROR, error));
                complete = false;
            } else {
                sources.add(new Source(network, "revenue", OK, null));
                read.put(network, outcome.<Revenue>value().read());
            }
        }
        CLICKS_ONLY.forEach(network -> sources.add(
                new Source(network, "clicks_only", status(clicked.error()), clicked.error())));

        Map<LocalDate, Totals> traffic = byDay(outcomes.get("plausible.days"), DayTotals::date, DayTotals::totals);
        Map<LocalDate, Totals> rawTraffic = byDay(outcomes.get("plausible.raw.days"), DayTotals::date,
                DayTotals::totals);
        Map<LocalDate, DayClicks> clicksByDay = byDay(clicked, DayClicks::date, Function.identity());
        List<Day> days = new ArrayList<>();
        for (LocalDate date = first; !date.isAfter(last); date = date.plusDays(1)) {
            LocalDate day = date;
            Totals totals = traffic == null ? null : traffic.get(day);
            Figures figures = complete ? read.values().stream().map(n -> n.days().getOrDefault(day, Figures.ZERO))
                    .reduce(Figures.ZERO, Figures::plus) : null;
            days.add(new Day(day, totals == null ? null : totals.visitors(), totals == null ? null : totals.visits(),
                    totals == null ? null : totals.pageviews(), clicksByDay == null ? null : clicksByDay.get(day).total(),
                    figures == null ? null : money(figures.pending()), figures == null ? null : money(figures.validated()),
                    figures == null ? null : figures.sales(), raw(rawTraffic == null ? null : rawTraffic.get(day))));
        }

        List<NetworkSeries> networks = new ArrayList<>();
        List<String> all = new ArrayList<>(revenue);
        all.addAll(CLICKS_ONLY);
        for (String network : all) {
            NetworkDays sold = read.get(network);
            boolean clickable = clicksByDay != null && CLICK_KEYS.contains(network);
            networks.add(new NetworkSeries(network, first.datesUntil(last.plusDays(1)).map(day -> {
                Figures figures = sold == null ? null : sold.days().getOrDefault(day, Figures.ZERO);
                return new NetworkDay(day, clickable ? clicksByDay.get(day).clicks().get(network) : null,
                        figures == null ? null : money(figures.pending()),
                        figures == null ? null : money(figures.validated()), figures == null ? null : figures.sales());
            }).toList()));
        }

        Map<String, Window> windows = new LinkedHashMap<>();
        for (Span span : WINDOWS) {
            Outcome aggregate = outcomes.get("plausible." + span.key());
            Totals totals = aggregate.error() == null ? aggregate.value() : null;
            Outcome raw = outcomes.get("plausible.raw." + span.key());
            windows.put(span.key(), new Window(span.start(last), span.end(last),
                    totals == null ? null : totals.visitors(), totals == null ? null : totals.visits(),
                    totals == null ? null : totals.pageviews(),
                    tops(outcomes.get("plausible.sources." + span.key())),
                    tops(outcomes.get("plausible.pages." + span.key())),
                    raw(raw.error() == null ? raw.value() : null)));
        }
        List<DayBreakdown> breakdown = clicked.error() == null ? outcomes.get("clicks.detail").value() : null;
        return new MetriksLiveResponse(now, ZONE.getId(), first, last, sources, days, networks, windows,
                merchantDays(read, breakdown), breakdown == null ? null : sales(read, clicksOfSales),
                breakdown == null ? null : breakdown.stream().flatMap(day -> day.origins().stream()
                        .map(origin -> new OriginDay(day.date(), origin.origin(), origin.clicks()))).toList());
    }

    /** One network per sale date, with the clicks its sales come from (looked up here, within the deadline). */
    private Revenue sold(AffiliationReportClient client, LocalDate first, LocalDate last) {
        NetworkDays read = affiliation.readDays(client, first, last);
        List<String> refs = read.sales().stream().map(MerchantSale::clickRef).filter(ref -> ref != null && !ref.isBlank())
                .map(String::trim).distinct().toList();
        try {
            return new Revenue(read, refs.isEmpty() ? Map.of() : clicks.findByIds(refs), null);
        } catch (RuntimeException e) {
            String message = AffiliationMetriksService.clicksError(e);
            LOGGER.warn("Metriks live {} : clics des ventes en erreur : {}", client.network(), message);
            return new Revenue(read, Map.of(), message);
        }
    }

    /**
     * Rows (date, network, merchant) with a click or a sale. As in {@code affiliation.merchants.sales}: the clicks of
     * a merchant without any click over the 56 days are {@code null} (advertiser not matched to its datasource), and
     * so are the sales of a network not read, or of a merchant without sale whose programme is not known. With the
     * clicks in error and no sale read, the list is {@code null}: an empty list would say "no merchant".
     */
    private List<MerchantDay> merchantDays(Map<String, NetworkDays> read, List<DayBreakdown> breakdown) {
        Map<String, MerchantDay> rows = new TreeMap<>();
        Set<String> sold = new HashSet<>();
        Set<String> clicked = new HashSet<>();
        for (NetworkDays network : read.values()) {
            for (MerchantSale sale : network.sales()) {
                sold.add(network.network() + "\u0000" + sale.merchant());
                rows.merge(sale.date() + "\u0000" + network.network() + "\u0000" + sale.merchant(), new MerchantDay(
                        sale.date(), sale.merchant(), network.network(), 0L, sale.commission(), 1L), MetriksLiveService::plus);
            }
        }
        for (DayBreakdown day : breakdown == null ? List.<DayBreakdown>of() : breakdown) {
            for (MerchantClicks click : day.merchants()) {
                clicked.add(click.network() + "\u0000" + click.merchant());
                rows.merge(day.date() + "\u0000" + click.network() + "\u0000" + click.merchant(), new MerchantDay(
                        day.date(), click.merchant(), click.network(), click.clicks(), BigDecimal.ZERO, 0L),
                        MetriksLiveService::plus);
            }
        }
        if (breakdown == null && rows.isEmpty()) {
            return null;
        }
        return rows.values().stream().map(row -> {
            String merchant = row.network() + "\u0000" + row.merchant();
            boolean measured = read.containsKey(row.network())
                    && (sold.contains(merchant) || affiliation.hasProgramme(row.network(), row.merchant()));
            return new MerchantDay(row.date(), row.merchant(), row.network(),
                    breakdown != null && clicked.contains(merchant) ? row.clicks() : null,
                    measured ? money(row.commission()) : null, measured ? row.sales() : null);
        }).toList();
    }

    private static MerchantDay plus(MerchantDay a, MerchantDay b) {
        return new MerchantDay(a.date(), a.merchant(), a.network(), a.clicks() + b.clicks(),
                a.commission().add(b.commission()), a.sales() + b.sales());
    }

    /** The sales of the networks read, by date, with the origin and the GTIN of their click when it is found. */
    private static List<Sale> sales(Map<String, NetworkDays> read, Map<String, AffiliationClick> clicks) {
        List<Sale> sales = new ArrayList<>();
        for (NetworkDays network : read.values()) {
            for (MerchantSale sale : network.sales()) {
                AffiliationClick click = sale.clickRef() == null ? null : clicks.get(sale.clickRef().trim());
                String gtin = click == null ? null : click.getGtin();
                sales.add(new Sale(sale.date(), network.network(), sale.merchant(),
                        sale.status().name().toLowerCase(Locale.ROOT), money(sale.commission()),
                        click == null ? null : AffiliationMetriksService.originOf(click),
                        gtin == null || gtin.isBlank() ? List.of() : List.of(gtin)));
            }
        }
        sales.sort(Comparator.comparing(Sale::date));
        return sales;
    }

    /**
     * Runs every task in parallel and waits for them until the deadline; the ones still running are cancelled.
     */
    private Map<String, Outcome> run(Map<String, Callable<Object>> tasks) {
        List<Future<Object>> futures;
        try {
            futures = executor.invokeAll(new ArrayList<>(tasks.values()), deadline.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            futures = List.of();
        }
        Map<String, Outcome> outcomes = new LinkedHashMap<>();
        int index = 0;
        for (String key : tasks.keySet()) {
            Outcome outcome = index < futures.size() ? outcome(key, futures.get(index))
                    : new Outcome(null, "appel interrompu");
            index++;
            if (outcome.error() != null) {
                LOGGER.warn("Metriks live {} en erreur : {}", key, outcome.error());
            }
            outcomes.put(key, outcome);
        }
        return outcomes;
    }

    /**
     * Value or secret-free error of a finished or cancelled task: Plausible and click messages are built without
     * secret (and scrubbed again), any other failure is reported by its type only.
     */
    private Outcome outcome(String key, Future<Object> future) {
        if (future.isCancelled()) {
            return new Outcome(null, "délai dépassé (" + deadline.toSeconds() + " s)");
        }
        try {
            return new Outcome(future.get(), null);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof PlausibleException) {
                return new Outcome(null, AffiliationMetriksService.scrub(cause.getMessage(), plausible.secretValues()));
            }
            if (key.startsWith("clicks") && cause instanceof RuntimeException failure) {
                return new Outcome(null, AffiliationMetriksService.clicksError(failure));
            }
            return new Outcome(null, "erreur inattendue (" + cause.getClass().getSimpleName() + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Outcome(null, "appel interrompu");
        }
    }

    private static <T, V> Map<LocalDate, V> byDay(Outcome outcome, Function<T, LocalDate> date, Function<T, V> value) {
        return outcome.error() != null ? null
                : outcome.<List<T>>value().stream().collect(Collectors.toMap(date, value));
    }

    private static List<Top> tops(Outcome outcome) {
        return outcome == null || outcome.error() != null ? null : outcome.<List<Ranked>>value().stream()
                .map(r -> new Top(r.key(), r.totals().visitors(), r.totals().visits(), r.totals().pageviews())).toList();
    }

    private static RawTraffic raw(Totals totals) {
        return totals == null ? null : new RawTraffic(totals.visitors(), totals.visits(), totals.pageviews());
    }

    private static String status(String error) {
        return error == null ? OK : ERROR;
    }

    private static BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    /** A window of {@code days} days ending {@code offset} days before yesterday. */
    private record Span(String key, int days, int offset) {
        LocalDate end(LocalDate last) {
            return last.minusDays(offset);
        }

        LocalDate start(LocalDate last) {
            return end(last).minusDays(days - 1L);
        }
    }

    /** A network read, the clicks of its sales by id, and the secret-free error of their lookup. */
    private record Revenue(NetworkDays read, Map<String, AffiliationClick> clicks, String clicksError) {
    }

    /** Value of a task, or its secret-free error. */
    private record Outcome(Object result, String error) {
        @SuppressWarnings("unchecked")
        <T> T value() {
            return (T) result;
        }
    }
}
