package org.open4goods.api.services.reference;

/**
 * Outcome of a {@link ReferenceMatcher} attempt. {@link #isMatched() MATCHED_GTIN and MATCHED_BRAND_MODEL} attach a
 * record to one product; {@link #MATCHED_FAMILY} links it to the products of its family.
 */
public enum ReferenceMatchStatus {

	/** The record and the product share a GTIN. */
	MATCHED_GTIN,

	/** One candidate only carries the brand and the model, within one vertical. */
	MATCHED_BRAND_MODEL,

	/**
	 * The record names a family (P0-12): it links every product of the population whose brand and family key match
	 * ({@link ReferenceMatcher#matchFamily}), no single candidate.
	 */
	MATCHED_FAMILY,

	/**
	 * Several candidates remain equally likely (sibling variants, several products for one model): rejected rather
	 * than guessed.
	 */
	AMBIGUOUS,

	/** No candidate carries enough evidence, or the record is outside a vertical and has no matching GTIN. */
	NO_MATCH,

	/** The GTIN matches, but the category of the source contradicts the vertical of the product: rejected. */
	CATEGORY_CONFLICT;

	/**
	 * @return {@code true} when the record is attached to its single candidate, {@code false} for
	 *         {@link #MATCHED_FAMILY}
	 */
	public boolean isMatched() {
		return this == MATCHED_GTIN || this == MATCHED_BRAND_MODEL;
	}
}
