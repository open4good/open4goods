package org.open4goods.nudgerfrontapi.service;

import java.util.List;

import org.open4goods.model.localization.DomainLanguage;

/**
 * Language of a global search (GOU-4403, ADR 0025 section 11): the offer name fields its text clause matches.
 * <p>
 * French is the reference: it matches {@code offerNames} alone, as before GOU-4403, so the French search does not
 * change. The other languages also match their sub-field of {@code offerNames} ({@code offerNames.de}, analyzer
 * {@code german_unstemmed}), which drops their stop words. {@code offerNames} itself stays matched, so a query still
 * works before the reindexing that fills the sub-fields. Stemming belongs to the relevance work (ADR 0012).
 */
enum SearchLanguage {

	FR(null),
	DE("de"),
	EN("en");

	private final List<String> textFields;

	SearchLanguage(String subField) {
		String offerNames = GlobalSearchRelevance.OFFER_NAMES_FIELD;
		this.textFields = subField == null ? List.of(offerNames) : List.of(offerNames, offerNames + "." + subField);
	}

	/**
	 * @param domainLanguage language of the request, may be {@code null}
	 * @return the search language, French when none is given
	 */
	static SearchLanguage of(DomainLanguage domainLanguage) {
		return domainLanguage == DomainLanguage.en ? EN : FR;
	}

	/** Offer name fields matched by the text clause. */
	List<String> textFields() {
		return textFields;
	}
}
