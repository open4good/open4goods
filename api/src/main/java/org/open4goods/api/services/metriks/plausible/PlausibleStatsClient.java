package org.open4goods.api.services.metriks.plausible;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Read-only client of the Plausible Stats API v2 ({@code POST <base-url>/api/v2/query}, a read despite its verb),
 * used by {@code GET /api/metriks/live} (GOU-4573). Nothing is ever written to Plausible.
 * <p>
 * Request: {@code {site_id, metrics, date_range: ["yyyy-MM-dd", "yyyy-MM-dd"], dimensions?, order_by?,
 * pagination?, filters?}}, authenticated by {@code Authorization: Bearer <key>}. A custom {@code date_range} of two dates is
 * inclusive and read in the <b>Reporting timezone of the site</b> (Plausible site settings), which also sets the day
 * boundaries of {@code time:day}: the site is expected to report in Europe/Paris, like the Metriks windows. The
 * response is {@code {results: [{dimensions: [...], metrics: [...]}], meta}}, the metric values being in the order
 * of the requested {@code metrics}. A {@code time:day} bucket without any event is absent from the response: it is a
 * real {@code 0}, filled here.
 * <p>
 * Every read counts the traffic without the robot ({@link PlausibleTrafficFilter}, GOU-5230), except the ones named
 * {@code raw}, which send no {@code filters}.
 * <p>
 * Failures never become zeros: a missing key, an HTTP error, a timeout or an unreadable response is a
 * {@link PlausibleException} with a secret-free message (see there); the caller reports the source in error.
 */
@Service
public class PlausibleStatsClient {

    static final String BASE_URL_PROPERTY = "metriks.plausible.base-url";
    static final String SITE_ID_PROPERTY = "metriks.plausible.site-id";
    public static final String API_KEY_PROPERTY = "metriks.plausible.api-key";
    /** Self-hosted instance that tracks the site (decision of the CTO, 19/12/2026). */
    public static final String DEFAULT_BASE_URL = "https://plausible.nudger.fr";
    static final String QUERY_PATH = "/api/v2/query";
    private static final List<String> METRICS = List.of("visitors", "visits", "pageviews");
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    /**
     * Traffic figures of a period.
     *
     * @param visitors  unique visitors of the whole period (not additive over days)
     * @param visits    visits
     * @param pageviews page views
     */
    public record Totals(long visitors, long visits, long pageviews) {
        static final Totals ZERO = new Totals(0, 0, 0);
    }

    /**
     * Traffic of one day.
     */
    public record DayTotals(LocalDate date, Totals totals) {
    }

    /**
     * One row of a ranking.
     *
     * @param key   source name ({@code visit:source}) or page path ({@code event:page})
     * @param totals traffic of that source or page over the period
     */
    public record Ranked(String key, Totals totals) {
    }

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;
    private final String baseUrl;
    private final String siteId;
    private final String apiKey;

    @Autowired
    public PlausibleStatsClient(@Value("${" + BASE_URL_PROPERTY + ":" + DEFAULT_BASE_URL + "}") String baseUrl,
            @Value("${" + SITE_ID_PROPERTY + ":nudger.fr}") String siteId,
            @Value("${" + API_KEY_PROPERTY + ":}") String apiKey) {
        this(baseUrl, siteId, apiKey, HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
    }

    PlausibleStatsClient(String baseUrl, String siteId, String apiKey, HttpClient httpClient) {
        String url = StringUtils.hasText(baseUrl) ? baseUrl.trim() : DEFAULT_BASE_URL;
        this.baseUrl = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        this.siteId = siteId == null ? "" : siteId.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.httpClient = httpClient;
    }

    /**
     * @return the names of the required properties that are not set (the API key); empty when configured
     */
    public List<String> missingCredentials() {
        return StringUtils.hasText(apiKey) ? List.of() : List.of(API_KEY_PROPERTY);
    }

    /**
     * @return the configured credential values, so that a caller can scrub them from any message
     */
    public List<String> secretValues() {
        return StringUtils.hasText(apiKey) ? List.of(apiKey) : List.of();
    }

    /**
     * Traffic of {@code [start, end]} as a single aggregate: the unique visitors of a period do not add up day by day.
     *
     * @throws PlausibleException when the key is missing or Plausible cannot be read
     */
    public Totals aggregate(LocalDate start, LocalDate end) throws PlausibleException {
        return aggregate("agrégat", start, end, true);
    }

    /**
     * Same as {@link #aggregate} for everything Plausible received, robot and other hosts included.
     *
     * @throws PlausibleException when the key is missing or Plausible cannot be read
     */
    public Totals rawAggregate(LocalDate start, LocalDate end) throws PlausibleException {
        return aggregate("agrégat brut", start, end, false);
    }

    private Totals aggregate(String step, LocalDate start, LocalDate end, boolean filtered) throws PlausibleException {
        JsonNode results = query(step, start, end, List.of(), null, null, filtered);
        if (results.isEmpty()) {
            // A period with no event: Plausible has nothing to report, which is a real zero.
            return Totals.ZERO;
        }
        return totals(results.get(0), step);
    }

    /**
     * Traffic per day of {@code [start, end]}, one entry per day, a day without any event being a real zero.
     *
     * @throws PlausibleException when the key is missing or Plausible cannot be read
     */
    public List<DayTotals> daily(LocalDate start, LocalDate end) throws PlausibleException {
        return daily("série par jour", start, end, true);
    }

    /**
     * Same as {@link #daily} for everything Plausible received, robot and other hosts included.
     *
     * @throws PlausibleException when the key is missing or Plausible cannot be read
     */
    public List<DayTotals> rawDaily(LocalDate start, LocalDate end) throws PlausibleException {
        return daily("série brute par jour", start, end, false);
    }

    private List<DayTotals> daily(String step, LocalDate start, LocalDate end, boolean filtered)
            throws PlausibleException {
        JsonNode results = query(step, start, end, List.of("time:day"), null, null, filtered);
        Map<LocalDate, Totals> byDay = new LinkedHashMap<>();
        for (JsonNode row : results) {
            try {
                byDay.put(LocalDate.parse(dimension(row, step)), totals(row, step));
            } catch (DateTimeParseException e) {
                throw new PlausibleException("Plausible : réponse illisible (" + step + ")");
            }
        }
        List<DayTotals> days = new ArrayList<>();
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            days.add(new DayTotals(day, byDay.getOrDefault(day, Totals.ZERO)));
        }
        return days;
    }

    /**
     * The {@code limit} sources ({@code visit:source}) with the most visitors over {@code [start, end]}.
     *
     * @throws PlausibleException when the key is missing or Plausible cannot be read
     */
    public List<Ranked> topSources(LocalDate start, LocalDate end, int limit) throws PlausibleException {
        return ranking("sources", "visit:source", start, end, limit);
    }

    /**
     * The {@code limit} pages ({@code event:page}) with the most visitors over {@code [start, end]}.
     *
     * @throws PlausibleException when the key is missing or Plausible cannot be read
     */
    public List<Ranked> topPages(LocalDate start, LocalDate end, int limit) throws PlausibleException {
        return ranking("pages", "event:page", start, end, limit);
    }

    private List<Ranked> ranking(String step, String dimension, LocalDate start, LocalDate end, int limit)
            throws PlausibleException {
        ArrayNode order = objectMapper.createArrayNode();
        order.addArray().add("visitors").add("desc");
        JsonNode results = query(step, start, end, List.of(dimension), order, limit, true);
        List<Ranked> rows = new ArrayList<>();
        for (JsonNode row : results) {
            rows.add(new Ranked(dimension(row, step), totals(row, step)));
        }
        return rows;
    }

    private JsonNode query(String step, LocalDate start, LocalDate end, List<String> dimensions, ArrayNode orderBy,
            Integer limit, boolean filtered) throws PlausibleException {
        if (!missingCredentials().isEmpty()) {
            throw new PlausibleException("Credential manquant : " + API_KEY_PROPERTY);
        }
        ObjectNode body = objectMapper.createObjectNode();
        body.put("site_id", siteId);
        ArrayNode metrics = body.putArray("metrics");
        for (String metric : METRICS) {
            metrics.add(metric);
        }
        body.putArray("date_range").add(start.toString()).add(end.toString());
        if (!dimensions.isEmpty()) {
            ArrayNode dims = body.putArray("dimensions");
            for (String dimension : dimensions) {
                dims.add(dimension);
            }
        }
        if (orderBy != null) {
            body.set("order_by", orderBy);
        }
        if (limit != null) {
            body.putObject("pagination").put("limit", limit).put("offset", 0);
        }
        if (filtered) {
            body.set("filters", objectMapper.valueToTree(PlausibleTrafficFilter.FILTERS));
        }
        HttpResponse<String> response;
        try {
            response = httpClient.send(HttpRequest.newBuilder(URI.create(baseUrl + QUERY_PATH))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body))).build(),
                    HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            throw new PlausibleException("Plausible : délai dépassé (" + step + ")");
        } catch (IOException | IllegalArgumentException e) {
            throw new PlausibleException("Plausible : erreur réseau (" + step + ", " + e.getClass().getSimpleName() + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PlausibleException("Plausible : appel interrompu (" + step + ")");
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new PlausibleException("Plausible : HTTP " + response.statusCode() + " (" + step + ")");
        }
        try {
            JsonNode results = objectMapper.readTree(response.body() == null ? "" : response.body()).get("results");
            if (results == null || !results.isArray()) {
                throw new PlausibleException("Plausible : réponse illisible (" + step + ")");
            }
            return results;
        } catch (JacksonException e) {
            throw new PlausibleException("Plausible : réponse JSON illisible (" + step + ")");
        }
    }

    private static String dimension(JsonNode row, String step) throws PlausibleException {
        JsonNode dimensions = row.get("dimensions");
        if (dimensions == null || !dimensions.isArray() || dimensions.isEmpty() || !dimensions.get(0).isString()) {
            throw new PlausibleException("Plausible : réponse illisible (" + step + ")");
        }
        return dimensions.get(0).asString();
    }

    private static Totals totals(JsonNode row, String step) throws PlausibleException {
        JsonNode metrics = row.get("metrics");
        if (metrics == null || !metrics.isArray() || metrics.size() < METRICS.size()
                || !metrics.get(0).isNumber() || !metrics.get(1).isNumber() || !metrics.get(2).isNumber()) {
            throw new PlausibleException("Plausible : réponse illisible (" + step + ")");
        }
        return new Totals(metrics.get(0).asLong(), metrics.get(1).asLong(), metrics.get(2).asLong());
    }
}
