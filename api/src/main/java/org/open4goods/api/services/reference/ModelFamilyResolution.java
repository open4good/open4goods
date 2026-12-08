package org.open4goods.api.services.reference;

/**
 * Result of {@link ModelFamilyResolver#resolve}: a family key, or the reason why there is none.
 *
 * @param outcome         what the resolver found
 * @param brand           canonical brand of the rule used ({@code ASUS}), {@code null} when no rule applies
 * @param family          family key ({@code X1605VA}, {@code ELITEBOOK 840 G6}), set for {@link Outcome#FAMILY} only
 * @param regulatoryModel regulatory model read in the texts ({@code HSN-Q38C-4}, {@code P192G}), kept apart from the
 *                        family key, {@code null} when none
 */
public record ModelFamilyResolution(Outcome outcome, String brand, String family, String regulatoryModel) {

	/** What the resolver found. */
	public enum Outcome {
		/** A family key. */
		FAMILY,
		/** No family key, a regulatory model. */
		REGULATORY_MODEL_ONLY,
		/** No text to read. */
		NO_INPUT,
		/** Apple: registries use {@code A2179} numbers, titles "MacBook Pro 15 (2019)". */
		APPLE,
		/** No rule for the brand, nor series name of a known brand in the texts (generic brands). */
		UNSUPPORTED_BRAND,
		/** The brand rule found nothing (all-in-one, consumer line without rule, title without model). */
		NO_FAMILY_TOKEN,
		/** Texts cite as often families that are not {@link ModelFamilyResolver#compatible(String, String) compatible}. */
		AMBIGUOUS
	}

	/** @return {@code true} when a family key was found */
	public boolean hasFamily() {
		return outcome == Outcome.FAMILY;
	}
}
