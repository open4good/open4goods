package org.open4goods.nudgerfrontapi.service.css;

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
     */
    public record VerticalReport(long examined, long eligible, Map<CssExclusionReason, Long> exclusions,
            ImageReport images, CssHeadlineStock headlineStock, Map<String, Long> unconfirmedBySource) {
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
     *         the headline offers, by vertical and by source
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
                .append("Products that pass every other rule, whatever `front.css.require-confirmed-stock`.\n\n")
                .append("| Vertical | In stock | Unknown | Out of stock | Never read |\n|---|---:|---:|---:|---:|\n");
        Map<String, Long> bySource = new TreeMap<>();
        verticals.forEach((id, v) -> {
            CssHeadlineStock stock = v.headlineStock();
            md.append("| ").append(id).append(" | ")
                    .append(stock == null ? "- | - | - | -" : stock.inStock() + " | " + stock.unknown() + " | "
                            + stock.outOfStock() + " | " + stock.neverRead())
                    .append(" |\n");
            if (v.unconfirmedBySource() != null) {
                v.unconfirmedBySource().forEach((source, count) -> bySource.merge(source, count, Long::sum));
            }
        });
        md.append("\n| Source | Headline offers not announced in stock |\n|---|---:|\n");
        bySource.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .forEach(e -> md.append("| ").append(e.getKey()).append(" | ").append(e.getValue()).append(" |\n"));
        return md.toString();
    }
}
