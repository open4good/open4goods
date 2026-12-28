package org.open4goods.nudgerfrontapi.service.css;

import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Result of a CSS dry run: per vertical, products examined, eligible, and exclusions by reason (GOU-2080).
 *
 * @param generatedAt ISO-8601 date of the run
 * @param verticals   report of each vertical, by vertical id
 */
public record CssDryRunReport(String generatedAt, Map<String, VerticalReport> verticals) {

    /**
     * @param examined   products examined
     * @param eligible   products eligible (one NDJSON line each)
     * @param exclusions products excluded, by reason; a product failing several rules counts once per reason
     * @param images     images of the eligible products with added text; null in a report written before GOU-4567
     * @param headlineStock       stock announced for the headline offers, whatever
     *                            {@code front.css.require-confirmed-stock}; null in a report written before GOU-4907
     * @param unconfirmedBySource headline offers of {@code headlineStock} not announced in stock, by source
     *                            ({@code datasourceName}); null in a report written before GOU-4907
     * @param deliveryBySource    delivery times announced for the headline offers, by source ({@code datasourceName}),
     *                            whatever {@code front.css.excluded-headline-merchants},
     *                            {@code front.css.allowed-headline-merchants} and
     *                            {@code front.css.headline-max-shipping-days}; null in a report written before GOU-4949
     */
    public record VerticalReport(long examined, long eligible, Map<CssExclusionReason, Long> exclusions,
            ImageReport images, CssHeadlineStock headlineStock, Map<String, Long> unconfirmedBySource,
            Map<String, CssHeadlineDelivery> deliveryBySource) {
    }

    /**
     * Images of the eligible products with text added around the product (GOU-4567).
     *
     * @param flaggedCovers covers with added text, sent as they are
     * @param removed       other images with added text, left out of {@code additionalImageLinks}
     * @param notAnalysed   images without verdict yet, sent: the two other counts are partial until it reaches 0
     */
    public record ImageReport(long flaggedCovers, long removed, long notAnalysed) {

        static final ImageReport NONE = new ImageReport(0, 0, 0);

        ImageReport plus(ImageReport other) {
            return new ImageReport(flaggedCovers + other.flaggedCovers, removed + other.removed,
                    notAnalysed + other.notAnalysed);
        }
    }

    /**
     * @return total of products examined
     */
    public long examined() {
        return verticals.values().stream().mapToLong(VerticalReport::examined).sum();
    }

    /**
     * @return total of eligible products
     */
    public long eligible() {
        return verticals.values().stream().mapToLong(VerticalReport::eligible).sum();
    }

    /**
     * @return the report as Markdown: one table row per vertical with the exclusion counts, then the stock announced for
     *         the headline offers, by vertical and by source, and their delivery times, by source
     */
    public String toMarkdown() {
        StringBuilder md = new StringBuilder("# CSS dry run (").append(generatedAt).append(")\n\n")
                .append("Eligible: **").append(eligible()).append("** / ").append(examined()).append(" examined\n\n")
                .append("| Vertical | Examined | Eligible | Covers with added text | Images removed | Images not analysed "
                        + "| Exclusions |\n|---|---:|---:|---:|---:|---:|---|\n");
        verticals.forEach((id, v) -> md.append("| ").append(id).append(" | ").append(v.examined()).append(" | ")
                .append(v.eligible()).append(" | ")
                .append(v.images() == null ? "- | - | -" : v.images().flaggedCovers() + " | " + v.images().removed()
                        + " | " + v.images().notAnalysed())
                .append(" | ")
                .append(v.exclusions().entrySet().stream().map(e -> e.getKey() + ": " + e.getValue())
                        .collect(Collectors.joining(", ")))
                .append(" |\n"));
        md.append("\n## Stock of the headline offers\n\n")
                .append("Products that pass every other rule, whatever `front.css.require-confirmed-stock`, "
                        + "`front.css.excluded-headline-merchants`, `front.css.allowed-headline-merchants` and "
                        + "`front.css.headline-max-shipping-days`.\n\n")
                .append("| Vertical | In stock | Presumed | Unknown | Out of stock | Never read |\n|---|---:|---:|---:|---:|---:|\n");
        Map<String, Long> bySource = new TreeMap<>();
        verticals.forEach((id, v) -> {
            CssHeadlineStock stock = v.headlineStock();
            md.append("| ").append(id).append(" | ")
                    .append(stock == null ? "- | - | - | - | -" : stock.inStock() + " | " + stock.presumed() + " | " + stock.unknown() + " | "
                            + stock.outOfStock() + " | " + stock.neverRead())
                    .append(" |\n");
            if (v.unconfirmedBySource() != null) {
                v.unconfirmedBySource().forEach((source, count) -> bySource.merge(source, count, Long::sum));
            }
        });
        md.append("\n| Source | Headline offers not announced in stock |\n|---|---:|\n");
        bySource.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> md.append("| ").append(e.getKey()).append(" | ").append(e.getValue()).append(" |\n"));
        appendDeliveryTimes(md);
        return md.toString();
    }

    /** Every vertical together, the source with the most products first. Nothing in a report without these counts. */
    private void appendDeliveryTimes(StringBuilder md) {
        if (verticals.values().stream().allMatch(v -> v.deliveryBySource() == null)) {
            return;
        }
        md.append("\n## Source and delivery time of the headline offers\n\n")
                .append("Products that pass every other rule, whatever `front.css.excluded-headline-merchants`, "
                        + "`front.css.allowed-headline-merchants` and `front.css.headline-max-shipping-days`.\n\n")
                .append("| Source | Products | Unknown | 7 days or less | 8-14 days | 15-30 days | Over 30 days |\n"
                        + "|---|---:|---:|---:|---:|---:|---:|\n");
        Map<String, CssHeadlineDelivery> bySource = new TreeMap<>();
        verticals.values().stream().filter(v -> v.deliveryBySource() != null)
                .forEach(v -> v.deliveryBySource()
                        .forEach((source, d) -> bySource.merge(source, d, CssHeadlineDelivery::plus)));
        bySource.entrySet().stream()
                .sorted(Comparator.comparingLong((Map.Entry<String, CssHeadlineDelivery> e) -> e.getValue().total())
                        .reversed())
                .forEach(e -> appendDelivery(md, e.getKey(), e.getValue()));
        appendDelivery(md, "**All**",
                bySource.values().stream().reduce(CssHeadlineDelivery.NONE, CssHeadlineDelivery::plus));
    }

    private static void appendDelivery(StringBuilder md, String source, CssHeadlineDelivery d) {
        md.append("| ").append(source).append(" | ").append(d.total()).append(" | ").append(d.unknown()).append(" | ")
                .append(d.upTo7Days()).append(" | ").append(d.from8To14Days()).append(" | ")
                .append(d.from15To30Days()).append(" | ").append(d.over30Days()).append(" |\n");
    }
}
