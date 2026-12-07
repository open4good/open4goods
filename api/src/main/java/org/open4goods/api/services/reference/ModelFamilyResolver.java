package org.open4goods.api.services.reference;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.open4goods.api.services.reference.ModelFamilyResolution.Outcome;

/**
 * Reads the family key of a laptop from the brand, model and offer titles of a product, or from the brand and model of
 * a registry record (ENERGY STAR, EPEAT, TCO), without writing anything (P0-12,
 * {@code docs/datasources/integration/README.md}). Both sides share {@link #normalize(String)} and the brand rules of
 * {@link ModelFamilyRules}, so a registry token and a title give the same key.
 *
 * <p>The rule is the one of the declared brand; when that brand has none (merchant name, empty), the one of the only
 * brand whose series names appear in the texts. Each text gives at most one key. Keys of which one is a prefix of
 * another count together ({@code X1605V}, {@code X1605VA}): the group cited by most texts wins, then its most cited key,
 * the shortest on a tie; two groups cited as often give {@link Outcome#AMBIGUOUS}. Never throws.
 */
public class ModelFamilyResolver {

	private static final Pattern NOT_LETTER_OR_DIGIT = Pattern.compile("[^A-Z0-9]+");

	private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");

	private static final Pattern APPLE_MARKERS = Pattern.compile("\\b(?:MACBOOK|IMAC)\\b");

	private final List<ModelFamilyRule> rules;

	/** Resolver with {@link ModelFamilyRules#ALL}. */
	public ModelFamilyResolver() {
		this(ModelFamilyRules.ALL);
	}

	/** @param rules brand rules, in the order used to recognise the brand of a text */
	public ModelFamilyResolver(List<ModelFamilyRule> rules) {
		this.rules = List.copyOf(rules);
	}

	/**
	 * Normalisation shared by registry values and titles: no diacritics, upper case, each run of characters other than
	 * letters and digits (spaces, dashes, symbols) replaced by one space.
	 *
	 * @param text text, may be {@code null}
	 * @return normalised text, empty for {@code null}
	 */
	public static String normalize(String text) {
		String plain = text == null ? "" : DIACRITICS.matcher(Normalizer.normalize(text, Normalizer.Form.NFKD)).replaceAll("");
		return NOT_LETTER_OR_DIGIT.matcher(plain.toUpperCase(Locale.ROOT)).replaceAll(" ").strip();
	}

	/**
	 * @param brand declared brand (catalogue brand or registry manufacturer), may be {@code null}
	 * @param texts model then offer titles of a product, or model values of a registry record; blank ones are ignored
	 * @return the family key, or the reason why there is none
	 */
	public ModelFamilyResolution resolve(String brand, Collection<String> texts) {
		List<String> normalized = texts == null ? List.of()
				: texts.stream().map(ModelFamilyResolver::normalize).filter(text -> !text.isEmpty()).toList();
		String normalizedBrand = normalize(brand);
		Optional<ModelFamilyRule> declared = rules.stream().filter(rule -> rule.names(normalizedBrand)).findFirst();
		if (normalized.isEmpty()) {
			return new ModelFamilyResolution(Outcome.NO_INPUT, null, null, null);
		}
		if (normalizedBrand.equals("APPLE") || normalizedBrand.startsWith("APPLE ")
				|| declared.isEmpty() && normalized.stream().anyMatch(text -> APPLE_MARKERS.matcher(text).find())) {
			return new ModelFamilyResolution(Outcome.APPLE, "APPLE", null, null);
		}
		List<ModelFamilyRule> candidates = declared.map(List::of)
				.orElseGet(() -> rules.stream().filter(rule -> normalized.stream().anyMatch(rule::recognises)).toList());
		if (candidates.size() != 1) {
			return new ModelFamilyResolution(Outcome.UNSUPPORTED_BRAND, null, null, null);
		}
		ModelFamilyRule rule = candidates.getFirst();
		String regulatory = normalized.stream().map(rule::regulatoryModel).flatMap(Optional::stream).findFirst().orElse(null);
		List<String> keys = normalized.stream().map(rule::family).flatMap(Optional::stream).toList();
		if (keys.isEmpty()) {
			Outcome outcome = regulatory == null ? Outcome.NO_FAMILY_TOKEN : Outcome.REGULATORY_MODEL_ONLY;
			return new ModelFamilyResolution(outcome, rule.brand(), null, regulatory);
		}
		return elect(keys).map(family -> new ModelFamilyResolution(Outcome.FAMILY, rule.brand(), family, regulatory))
				.orElseGet(() -> new ModelFamilyResolution(Outcome.AMBIGUOUS, rule.brand(), null, regulatory));
	}

	/** The key of the group cited by most texts, empty when two groups tie. */
	private static Optional<String> elect(List<String> keys) {
		Map<String, Long> votes = keys.stream().collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
		Map<String, List<String>> groups = new LinkedHashMap<>();
		votes.keySet().stream().sorted(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()))
				.forEach(key -> groups.keySet().stream().filter(key::startsWith).findFirst().ifPresentOrElse(
						root -> groups.get(root).add(key), () -> groups.put(key, new ArrayList<>(List.of(key)))));
		Map<String, Long> groupVotes = groups.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
				entry -> entry.getValue().stream().mapToLong(votes::get).sum()));
		long best = groupVotes.values().stream().mapToLong(Long::longValue).max().orElse(0);
		List<String> winners = groupVotes.keySet().stream().filter(root -> groupVotes.get(root) == best).toList();
		return winners.size() != 1 ? Optional.empty()
				: groups.get(winners.getFirst()).stream().max(Comparator.comparingLong((String key) -> votes.get(key))
						.thenComparing(Comparator.comparingInt(String::length).reversed()));
	}
}
