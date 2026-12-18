package org.open4goods.services.feedservice.service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Tells whether a campaign or feed name announces used or refurbished goods.
 * <p>
 * Names and keywords are lower-cased, stripped of accents and split on every non alphanumeric character; a keyword
 * matches when its words appear consecutively in the name, so {@code used} matches "Used phones" but not "Housed".
 * Keywords are normalized once, at construction.
 * </p>
 */
public final class UsedKeywordMatcher {

	/** Default used-goods keywords. Bare "used" is left out: "Most used gadgets" is not used goods. */
	public static final List<String> DEFAULT_KEYWORDS = List.of("occasion", "d'occasion", "reconditionné",
			"reconditionnée", "reconditionnés", "reconditionnées", "reconditioned", "remis à neuf", "seconde main",
			"second hand", "pre owned", "refurbished", "refurb");

	private static final Pattern DIACRITICS = Pattern.compile("\\p{M}");

	private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^\\p{L}\\p{N}]+");

	/** Keywords, each one as its list of normalized words. */
	private final List<List<String>> keywords = new ArrayList<>();

	/**
	 * @param rawKeywords keywords as configured, blank ones are ignored
	 */
	public UsedKeywordMatcher(Collection<String> rawKeywords) {
		if (rawKeywords != null) {
			for (String raw : rawKeywords) {
				List<String> words = words(raw);
				if (!words.isEmpty()) {
					keywords.add(words);
				}
			}
		}
	}

	/**
	 * @param names names to test (campaign name, feed name...), {@code null} ones are ignored
	 * @return the first matching keyword in its normalized form, {@code null} when no name matches
	 */
	public String firstMatch(String... names) {
		for (String name : names) {
			List<String> nameWords = words(name);
			for (List<String> keyword : keywords) {
				if (containsSequence(nameWords, keyword)) {
					return String.join(" ", keyword);
				}
			}
		}
		return null;
	}

	private static boolean containsSequence(List<String> words, List<String> keyword) {
		for (int start = 0; start + keyword.size() <= words.size(); start++) {
			if (words.subList(start, start + keyword.size()).equals(keyword)) {
				return true;
			}
		}
		return false;
	}

	private static List<String> words(String value) {
		if (value == null || value.isBlank()) {
			return List.of();
		}
		String normalized = DIACRITICS.matcher(Normalizer.normalize(value, Normalizer.Form.NFD)).replaceAll("")
				.toLowerCase(Locale.ROOT);
		List<String> words = new ArrayList<>();
		for (String word : NON_ALPHANUMERIC.split(normalized)) {
			if (!word.isEmpty()) {
				words.add(word);
			}
		}
		return words;
	}
}
