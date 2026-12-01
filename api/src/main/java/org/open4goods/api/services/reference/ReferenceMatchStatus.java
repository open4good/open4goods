package org.open4goods.api.services.reference;

/**
 * Outcome of a {@link ReferenceMatcher} selection. Only the two {@code MATCHED_*} values attach a record to a
 * product.
 */
public enum ReferenceMatchStatus {

	/** The record and the product share a GTIN. */
	MATCHED_GTIN,

	/** One candidate only carries the brand and the model. */
	MATCHED_BRAND_MODEL,

	/** Several candidates remain equally likely (sibling variants): rejected rather than guessed. */
	AMBIGUOUS,

	/** No candidate carries enough evidence. */
	NO_MATCH;

	/**
	 * @return {@code true} when the record is attached to the candidate
	 */
	public boolean isMatched() {
		return this == MATCHED_GTIN || this == MATCHED_BRAND_MODEL;
	}
}
