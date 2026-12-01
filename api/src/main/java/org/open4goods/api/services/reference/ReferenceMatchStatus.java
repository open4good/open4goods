package org.open4goods.api.services.reference;

/**
 * Outcome of a {@link ReferenceMatcher} attempt. Only the two {@code MATCHED_*} values attach a record to a product.
 */
public enum ReferenceMatchStatus {

	/** The record and the product share a GTIN. */
	MATCHED_GTIN,

	/** One candidate only carries the brand and the model, within one vertical. */
	MATCHED_BRAND_MODEL,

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
	 * @return {@code true} when the record is attached to the candidate
	 */
	public boolean isMatched() {
		return this == MATCHED_GTIN || this == MATCHED_BRAND_MODEL;
	}
}
