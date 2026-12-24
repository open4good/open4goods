package org.open4goods.nudgerfrontapi.service;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.open4goods.model.localization.Edition;

/**
 * Language of a global search (GOU-4403, ADR 0025 section 11): the offer name fields its text clause matches, and the
 * words the relevance rules ({@link GlobalSearchRelevance}) read or skip (GOU-4418). Words are folded as
 * {@link GlobalSearchRelevance#words} folds them (lower case, no accent: {@code für} is {@code fur}).
 * <p>
 * French is the reference: it matches {@code offerNames} alone and keeps the words of the rules before GOU-4418, so the
 * French search does not change. The other languages also match their sub-field of {@code offerNames}
 * ({@code offerNames.de}, analyzer {@code german_unstemmed}), which drops their stop words. {@code offerNames} itself
 * stays matched, so a query still works before the reindexing that fills the sub-fields. Stemming belongs to the
 * relevance work (ADR 0012).
 */
enum SearchLanguage {

	FR(null, List.of("de", "du", "des", "d"), "pour",
			Set.of("pour", "de", "du", "des", "la", "le", "les", "et", "avec", "sans", "un", "une", "compatible",
					"compatibles"),
			Set.of("a", "au", "aux", "de", "d", "du", "des", "le", "la", "les", "l", "un", "une", "et", "the")),

	DE("de", List.of("von", "vom", "des", "der"), "fur",
			Set.of("fur", "von", "vom", "der", "die", "das", "des", "dem", "den", "und", "mit", "ohne", "ein", "eine",
					"einen", "kompatibel", "kompatible", "passend"),
			Set.of("der", "die", "das", "des", "dem", "den", "ein", "eine", "einen", "einem", "einer", "eines", "und",
					"von", "vom", "zu", "zum", "zur", "the")),

	EN("en", List.of("of"), "for",
			Set.of("for", "of", "the", "a", "an", "and", "with", "without", "compatible"),
			Set.of("a", "an", "the", "of", "and"));

	private final List<String> textFields;
	private final List<String> ofWords;
	private final String forWord;
	private final Set<String> queryStopWords;
	private final Set<String> headFillerWords;

	SearchLanguage(String subField, List<String> ofWords, String forWord, Set<String> queryStopWords,
			Set<String> headFillerWords) {
		String offerNames = GlobalSearchRelevance.OFFER_NAMES_FIELD;
		this.textFields = subField == null ? List.of(offerNames) : List.of(offerNames, offerNames + "." + subField);
		this.ofWords = ofWords;
		this.forWord = forWord;
		this.queryStopWords = queryStopWords;
		this.headFillerWords = headFillerWords;
	}

	/**
	 * @param edition edition of the request, may be {@code null}
	 * @return the search language of the edition
	 */
	static SearchLanguage of(Edition edition) {
		return valueOf(Edition.orDefault(edition).language().toUpperCase(Locale.ROOT));
	}

	/** Offer name fields matched by the text clause. */
	List<String> textFields() {
		return textFields;
	}

	/** Words that open the "of the requested object" clause ({@code moteur de lave-linge}); {@code d} is {@code d'}. */
	List<String> ofWords() {
		return ofWords;
	}

	/** Word introducing the object a part is made for ({@code pour}, {@code für}, {@code for}). */
	String forWord() {
		return forWord;
	}

	/** Words of the query that do not designate an object. */
	Set<String> queryStopWords() {
		return queryStopWords;
	}

	/** Articles and prepositions skipped before the head of a name and around the object of the query. */
	Set<String> headFillerWords() {
		return headFillerWords;
	}
}
