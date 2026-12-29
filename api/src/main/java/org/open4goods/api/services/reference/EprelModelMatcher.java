package org.open4goods.api.services.reference;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.services.referencedatasets.config.yml.EprelModelRule;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;

/**
 * Exact EPREL model rule of a vertical (GOU-5621, {@link EprelModelRule}): a product takes the record whose model equals
 * the EPREL model identifier of the product, never a family. Names are compared upper case, on their letters and digits
 * only, without the series words that a register writes and EPREL does not ({@code ProLite XUB2792HSU-B6} is
 * {@code XUB2792HSU-B6}), and without a leading word equal to the first word of the EPREL supplier ({@code HP 727pu}
 * is {@code 727pu} for HP). The EPREL identifier is read whole and in its parts around parentheses: Lenovo writes
 * {@code T27h-20(C19270QT1)}, ViewSonic {@code VS18981(VG2748a-2)}, HP {@code P24v G5 (HSD-0130-Q)}.
 * <ol>
 * <li>No EPREL model on the product: no value.</li>
 * <li>Equal names: the first record by precedence ({@link ReferenceProjectionService#winner}); records that tie with
 * other attributes leave no value.</li>
 * <li>A near name, one containing the other ({@code GW2790}, {@code GW2790TC}), or a register model with wildcards
 * ({@code PL279*HS*}): no value, the model is not identified with certainty.</li>
 * <li>Otherwise, a product placed on the market by EPREL in {@link EprelModelRule#getAbsentFromYear()} or after takes
 * the absence record of the provider; an older product, or one without date, keeps no value.</li>
 * </ol>
 */
final class EprelModelMatcher {

	/** Series words of the TCO register that EPREL does not write: iiyama, Eizo, NEC. */
	static final Set<String> SERIES_WORDS = Set.of("PROLITE", "FLEXSCAN", "COLOREDGE", "MULTISYNC");

	/** Below this length, a name contained in another is not near: {@code 27} is in every 27 inch model. */
	static final int NEAR_MIN_LENGTH = 4;

	private static final Pattern WORD_SEPARATOR = Pattern.compile("[^A-Z0-9*]+");
	private static final Pattern PARENTHESIS = Pattern.compile("[()]");

	/** What a product of the vertical takes. */
	enum Kind {
		/** A record names the model of the product. */
		EQUAL,
		/** Records name the model with other values: no value. */
		CONFLICT,
		/** A record names a model near it: no value. */
		NEAR,
		/** No record names it: the absence record. */
		ABSENT,
		/** No EPREL model, no placement date, placed before the rule, or no absence rule: no value. */
		NONE
	}

	/**
	 * @param kind   what the product takes
	 * @param record record to write, {@code null} without value
	 */
	record Decision(Kind kind, ReferenceRecord record) {
	}

	/** A register name: its normalized key, its first word and the key without it, its wildcard pattern. */
	private record Name(String key, String lead, String rest, Pattern wildcard, ReferenceRecord record) {
	}

	private final List<Name> names = new ArrayList<>();
	private final Map<String, List<ReferenceRecord>> byKey = new HashMap<>();
	private final Map<String, Map<String, List<ReferenceRecord>>> byLeadAndRest = new HashMap<>();
	private final Comparator<ReferenceRecord> precedence;
	private final ReferenceRecord absence;
	private final Integer absentFromYear;

	/**
	 * @param records    records of the vertical
	 * @param precedence order of the provider, {@code null} when every record ties
	 * @param absence    absence record of the provider, {@code null} when an absence means nothing
	 * @param rule       rule of the vertical, {@code null} for no absence
	 */
	EprelModelMatcher(Collection<ReferenceRecord> records, Comparator<ReferenceRecord> precedence,
			ReferenceRecord absence, EprelModelRule rule) {
		this.precedence = precedence;
		this.absence = absence;
		this.absentFromYear = rule == null ? null : rule.getAbsentFromYear();
		for (ReferenceRecord record : records) {
			for (String model : record.models()) {
				List<String> words = words(model);
				if (words.isEmpty()) {
					continue;
				}
				String key = String.join("", words);
				String lead = words.size() > 1 ? words.getFirst() : null;
				String rest = lead == null ? null : String.join("", words.subList(1, words.size()));
				Pattern wildcard = key.indexOf('*') < 0 ? null
						: Pattern.compile(Arrays.stream(key.split("\\*", -1)).map(Pattern::quote)
								.reduce((a, b) -> a + "[A-Z0-9]*" + b).orElse(""));
				names.add(new Name(key, lead, rest, wildcard, record));
				if (wildcard == null) {
					byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(record);
					if (lead != null) {
						byLeadAndRest.computeIfAbsent(lead, k -> new HashMap<>())
								.computeIfAbsent(rest, k -> new ArrayList<>()).add(record);
					}
				}
			}
		}
	}

	/**
	 * @param product product of the vertical, with its EPREL model, supplier and placement dates
	 * @return what it takes
	 */
	Decision decide(Product product) {
		EprelProduct eprel = product.getEprelDatas();
		if (eprel == null || StringUtils.isBlank(eprel.getModelIdentifier())) {
			return new Decision(Kind.NONE, null);
		}
		List<String> supplier = words(eprel.getSupplierOrTrademark());
		String brand = supplier.isEmpty() ? null : supplier.getFirst();
		Set<String> keys = productKeys(eprel.getModelIdentifier(), brand);
		Set<ReferenceRecord> equal = new LinkedHashSet<>();
		for (String key : keys) {
			equal.addAll(byKey.getOrDefault(key, List.of()));
			if (brand != null) {
				equal.addAll(byLeadAndRest.getOrDefault(brand, Map.of()).getOrDefault(key, List.of()));
			}
		}
		if (!equal.isEmpty()) {
			ReferenceRecord winner = ReferenceProjectionService.winner(List.copyOf(equal), precedence);
			return winner == null ? new Decision(Kind.CONFLICT, null) : new Decision(Kind.EQUAL, winner);
		}
		if (keys.stream().anyMatch(key -> isNear(key, brand))) {
			return new Decision(Kind.NEAR, null);
		}
		Integer year = placementYear(eprel);
		if (absence == null || absentFromYear == null || year == null || year < absentFromYear) {
			return new Decision(Kind.NONE, null);
		}
		return new Decision(Kind.ABSENT, absence);
	}

	/** The keys of an EPREL model identifier: whole, then each part around its parentheses. */
	static Set<String> productKeys(String modelIdentifier, String brand) {
		Set<String> keys = new LinkedHashSet<>();
		Stream.concat(Stream.of(modelIdentifier), Arrays.stream(PARENTHESIS.split(modelIdentifier))).forEach(part -> {
			List<String> words = new ArrayList<>(words(part.replace("*", " ")));
			if (brand != null && words.size() > 1 && words.getFirst().equals(brand)) {
				words.removeFirst();
			}
			String key = String.join("", words);
			if (!key.isEmpty()) {
				keys.add(key);
			}
		});
		return keys;
	}

	private boolean isNear(String key, String brand) {
		for (Name name : names) {
			if (name.wildcard() != null ? name.wildcard().matcher(key).matches()
					: contains(name.key(), key) || brand != null && brand.equals(name.lead()) && contains(name.rest(), key)) {
				return true;
			}
		}
		return false;
	}

	/** One name contains the other, the shorter of at least {@value #NEAR_MIN_LENGTH} characters. */
	private static boolean contains(String name, String key) {
		String shorter = name.length() <= key.length() ? name : key;
		String longer = shorter == name ? key : name;
		return shorter.length() >= NEAR_MIN_LENGTH && longer.contains(shorter);
	}

	/** Year of the first EPREL placement on the market, in UTC; {@code null} without date. */
	static Integer placementYear(EprelProduct eprel) {
		return Stream.of(eprel.getOnMarketFirstStartDate(), eprel.getOnMarketStartDate()).filter(Objects::nonNull)
				.filter(seconds -> seconds > 0).min(Long::compare)
				.map(seconds -> Instant.ofEpochSecond(seconds).atZone(ZoneOffset.UTC).getYear()).orElse(null);
	}

	/** Upper case words of letters, digits and wildcards, without the series words. */
	static List<String> words(String name) {
		if (StringUtils.isBlank(name)) {
			return List.of();
		}
		return WORD_SEPARATOR.splitAsStream(name.toUpperCase(Locale.ROOT)).filter(word -> !word.isEmpty())
				.filter(word -> !SERIES_WORDS.contains(word)).toList();
	}
}
