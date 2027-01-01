package org.open4goods.model.product;

import java.util.List;
import java.util.Map;

import org.open4goods.model.localization.Market;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The products of one model (same brand and name), stored on each of its pages under {@code modelGroup.variants}
 * (ADR 0031 section 5, GOU-5760): the page draws its swatches and its grid from it and reads nothing more. Computed by
 * {@link VariantSummaries}, not searchable.
 *
 * @param count     products of the model; more than {@code pages} when the list is cut
 *                  ({@link VariantSummaries#LISTED_VARIANTS})
 * @param pages     the products, by storage, memory, colour, shade and GTIN
 * @param linesOnly on a cut list, whether it lacks a cell of the grid or the lowest price of one (GOU-5978); {@code null}
 *                  on a whole list and on a list stored before this field: read {@link #showsLinesOnly()}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record VariantList(int count, List<Variant> pages, Boolean linesOnly) {

	/** A whole list, or one stored before {@code linesOnly}. */
	public VariantList(int count, List<Variant> pages) {
		this(count, pages, null);
	}

	/**
	 * @return whether the page shows one price per capacity instead of the grid by colour; a cut list stored before
	 *         {@code linesOnly} does
	 */
	public boolean showsLinesOnly() {
		return linesOnly != null ? linesOnly : pages != null && count > pages.size();
	}

	/**
	 * One product of the model: a page, or the head of the pages joined as the same product.
	 *
	 * @param gtin    GTIN of the page ({@link ProductModelGroup#getHeadId()} of the joined pages)
	 * @param storage storage, in the unit of the axis; {@code null} when not stored
	 * @param memory  memory, in the unit of the axis; {@code null} when neither stored nor part of the line
	 *                key ({@link VariantLines#lineMemory})
	 * @param color   {@code COLOR} value, {@code null} when not stored
	 * @param shade   shade of the titles ({@link ProductModelGroup#getShade()}), {@code null} when unknown
	 * @param url     slug of the page by language ({@code names.url}), {@code null} without any
	 * @param prices  by market, best fresh price by condition bucket of the page and its joined pages; {@code null}
	 *                without offer
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record Variant(String gtin, Double storage, Double memory, String color, String shade,
			Map<String, String> url, Map<Market, VariantPrices> prices) {

		/** @return whether the product had an offer when the list was computed */
		public boolean hasOffer() {
			return prices != null && !prices.isEmpty();
		}
	}
}
