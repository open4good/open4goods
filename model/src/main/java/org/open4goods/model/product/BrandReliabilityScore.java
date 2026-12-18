package org.open4goods.model.product;

/**
 * Name and metadata keys of the {@code BRAND_RELIABILITY} score (GOU-4405): written by the api batch, read by
 * front-api, which exposes the brand part of the ImpactScore (GOU-4437). One definition for both modules.
 */
public final class BrandReliabilityScore {

	/** Name of the score in {@link Product#getScores()}. */
	public static final String SCORE_NAME = "BRAND_RELIABILITY";

	/** Source of the values, as exposed by front-api (GOU-4438): the Fnac Darty Baromètre SAV. */
	public static final String SOURCE = "FNAC_DARTY_SERVICE_BAROMETER";

	/** Metadata key: edition of the barometer the note comes from. */
	public static final String EDITION = "edition";
	/** Metadata key: publication date of that edition, ISO date. */
	public static final String PUBLISHED_AT = "publishedAt";
	/** Metadata key: barometer family of the product. */
	public static final String FAMILY = "family";
	/** Metadata key: URL of the source. */
	public static final String URL = "url";
	/** Metadata key: date the note was read from the source, when known. */
	public static final String RETRIEVED_AT = "retrievedAt";

	private BrandReliabilityScore() {
	}
}
