package org.open4goods.api.dto.metriks;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Response of {@code GET /api/metriks/live} (GOU-4573): traffic, outbound clicks and affiliation revenue read live,
 * per day over 56 days, plus the traffic aggregates of the page windows. A figure of a source in error is
 * {@code null}, never 0 (nulls are always serialised); a real 0 stays 0.
 *
 * @param generatedAt when the sources were read (the response is cached)
 * @param zone        time zone of the days ({@code Europe/Paris})
 * @param firstDay    first day of the series, {@code lastDay} - 55
 * @param lastDay     yesterday in {@code zone}
 * @param sources     status of each source
 * @param days        one row per day, {@code firstDay} to {@code lastDay}
 * @param networks    per network, one row per day
 * @param windows     traffic of {@code 1d}, {@code prev1d}, {@code 7d}, {@code prev7d}, {@code 28d}, {@code prev28d}
 * @param merchantDays clicks and revenue per day and merchant, rows with a click or a sale only; {@code null} when
 *                     the clicks cannot be read and no sale is read
 * @param sales        the sales of the networks read, declined excluded, by date; {@code null} when the clicks
 *                     cannot be read (their origin is then unknown)
 * @param originClicks clicks per day and origin, rows with a click only; {@code null} when the clicks cannot be read
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record MetriksLiveResponse(Instant generatedAt, String zone, LocalDate firstDay, LocalDate lastDay,
        List<Source> sources, List<Day> days, List<NetworkSeries> networks, Map<String, Window> windows,
        List<MerchantDay> merchantDays, List<Sale> sales, List<OriginDay> originClicks) {

    /**
     * @param id      {@code plausible}, {@code clicks} or a network key
     * @param kind    {@code traffic}, {@code clicks}, {@code revenue} or {@code clicks_only}
     * @param status  {@code ok}, {@code error} or {@code disabled} (network not enabled)
     * @param message secret-free reason of an error or of {@code disabled}, otherwise {@code null}
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Source(String id, String kind, String status, String message) {
    }

    /**
     * Traffic of a day or a window as Plausible received it: robot and other hosts included (GOU-5230). The
     * {@code visitors}, {@code visits} and {@code pageviews} next to it leave them out.
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record RawTraffic(long visitors, long visits, long pageviews) {
    }

    /**
     * Figures of one day. Commissions (EUR) and sales by sale date, declined excluded, summed over the revenue
     * networks read: {@code null} as soon as one enabled network is in error (never a partial sum).
     *
     * @param raw traffic before the robot is left out, {@code null} when it cannot be read
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Day(LocalDate date, Long visitors, Long visits, Long pageviews, Long clicks,
            BigDecimal commissionPending, BigDecimal commissionValidated, Long sales, RawTraffic raw) {
    }

    /**
     * @param network network key
     * @param days    one row per day
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record NetworkSeries(String network, List<NetworkDay> days) {
    }

    /**
     * Figures of one network on one day: {@code clicks} is {@code null} when the clicks cannot be read or are not
     * attributed to that network (TimeOne), the revenue fields when the network is in error, disabled or clicks only.
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record NetworkDay(LocalDate date, Long clicks, BigDecimal commissionPending, BigDecimal commissionValidated,
            Long sales) {
    }

    /**
     * Traffic of a window, read as one Plausible aggregate (unique visitors do not add up day by day).
     *
     * @param topSources the 10 sources with the most visitors ({@code 1d}, {@code 7d} and {@code 28d} only)
     * @param topPages   the 20 pages with the most visitors ({@code 1d}, {@code 7d} and {@code 28d} only)
     * @param raw        traffic before the robot is left out, {@code null} when it cannot be read
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Window(LocalDate start, LocalDate end, Long visitors, Long visits, Long pageviews,
            List<Top> topSources, List<Top> topPages, RawTraffic raw) {
    }

    /**
     * @param key source name or page path
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Top(String key, long visitors, long visits, long pageviews) {
    }

    /**
     * Clicks and revenue of one merchant on one day, merchant named as in {@code /api/metriks/affiliation}.
     *
     * @param clicks     {@code null} when the clicks cannot be read or the merchant has no click over the 56 days (an
     *                   advertiser not matched to its datasource)
     * @param commission generated commission (pending + validated, EUR); with {@code sales}, {@code null} when the
     *                   network is not read (error, disabled, clicks only) or the merchant has no sale and no known
     *                   programme
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record MerchantDay(LocalDate date, String merchant, String network, Long clicks, BigDecimal commission,
            Long sales) {
    }

    /**
     * One sale, not declined.
     *
     * @param status {@code pending} or {@code validated}
     * @param origin {@code contentPath} of the click of the sale, otherwise its {@code originPath} (otherwise
     *               {@code (none)}); {@code null} when the sale has no click attached
     * @param gtins  GTIN of the clicked product (none or one)
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Sale(LocalDate date, String network, String merchant, String status, BigDecimal commission,
            String origin, List<String> gtins) {
    }

    /**
     * Clicks of one origin on one day ({@code contentPath}, otherwise {@code originPath}, otherwise {@code (none)}).
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record OriginDay(LocalDate date, String origin, long clicks) {
    }
}
