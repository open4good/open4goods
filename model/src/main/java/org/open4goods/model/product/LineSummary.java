package org.open4goods.model.product;

import java.util.List;
import java.util.Map;

import org.open4goods.model.localization.Market;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Summary of a line, stored on its head under {@code modelGroup.line} (ADR 0031 section 4, GOU-5760): what the lists
 * read for the card price, the sort, the budget and condition filters, the offers count and the colour filter. Computed
 * by {@link VariantSummaries}, searchable.
 *
 * @param prices by market, lowest fresh price of every page of the line by condition bucket; {@code null} without offer
 * @param colors {@code COLOR} values of the pages of the line, sorted; {@code null} without any
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LineSummary(Map<Market, VariantPrices> prices, List<String> colors) {
}
