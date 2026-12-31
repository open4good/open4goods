package org.open4goods.model.product;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.DoublePredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;

/**
 * What proves or contradicts that two pages are the same product (ADR 0027, section 1): the base model cited by an
 * offer title, the measures and the colours read in the titles, and the energy label values between two different EPREL
 * numbers. A shared EPREL number proves nothing, since it is often found through the model name.
 *
 * <p>A page whose own titles disagree is never proven (GOU-5550, GOU-5746): a title that cites another model of the
 * range, a title that sells a bundle, or two titles whose measures differ.</p>
 */
final class SameProductProof {

	/** {@link Evidence#name()} of a title that cites another model of the range than the base model. */
	static final String OTHER_MODEL = "OTHER_MODEL";

	/** {@link Evidence#name()} of a title that sells the appliance with another one. */
	static final String BUNDLE = "BUNDLE";

	/** Last characters of the base model that a title may leave out. */
	private static final int MISSING_CHARACTERS = 3;

	/** Characters of the base model that a title always keeps. A shorter base model is never cited. */
	private static final int KEPT_CHARACTERS = 5;

	/**
	 * First characters of the base model that a word shares with it before differing, from which the word is another
	 * model of the range: {@code 85P8L} for {@code 85P8K}, {@code OLED65C61LA} for {@code OLED55C61LA}.
	 */
	private static final int RANGE_CHARACTERS = 4;

	/**
	 * Words after a connector of which one must hold a digit for the connector to add a model, the ones before it being
	 * short words of letters: {@code KCT 97}, {@code GCH S 482} (GOU-5746).
	 */
	private static final int CONNECTED_MODEL_WORDS = 3;

	/** Characters a title may add or drop inside the model, as the second {@code D} of {@code 100QNEDD87B}. */
	private static final int TYPO_CHARACTERS = 2;

	/** Characters of the model that must follow such a typo, as {@code 87B} in {@code 100QNEDD87B}. */
	private static final int TYPO_CHECK = 2;

	/** Longest word without a digit that starts a connected model, as {@code KCT} in {@code KCT 97 FI}. */
	private static final int CONNECTED_MODEL_PREFIX = 4;

	/**
	 * Words that name a range cooker. Such a title describes its own top ({@code Cuisinière plaque induction 4 zones}):
	 * the bundle terms that start with one of {@link #COOKER_TOP_WORDS} do not make a lot there (GOU-5550).
	 */
	private static final List<List<String>> COOKER_TERMS = List.of(List.of("CUISINIERE"),
			List.of("PIANO", "DE", "CUISSON"), List.of("RANGE", "COOKER"));

	/** First words of the bundle terms that a range cooker title may use for its own top. */
	private static final Set<String> COOKER_TOP_WORDS = Set.of("PLAQUE", "TABLE");

	private static final Pattern NO_BREAK_SPACE = Pattern.compile("[\\u00A0\\u202F]");

	/**
	 * A washer dryer: one title gives the washing capacity, another the drying one, so the kilograms of all its titles
	 * are read together.
	 */
	private static final Pattern WASHER_DRYER = Pattern.compile(
			"\\b(?:S[EÉ]CHANTE?S?|S[EÉ]CHAGE|DRYER|WASCHTROCKNER|LAVASCIUGA|LAVASECADORA)\\b");

	/**
	 * Measures read in the titles, with the gap from which two values are two products: the titles round the values, so
	 * a small gap says nothing.
	 */
	enum Measure {
		INCHES("(?<![\\d.,])(\\d{2,3}(?:[.,]\\d+)?)\\s*(?:POUCES?\\b|PO\\b|INCH(?:ES)?\\b|ZOLL\\b|\"|''|\u201D|\u2033)",
				value -> value >= 19 && value <= 120, 0.05, 0, true),
		// A page gives several volumes (total, fridge and freezer, gross and usable): not compared within a page
		// "250/100 L", "9/5 kg" and "9+6kg" give both values: fridge and freezer, washing and drying
		LITRES("(?<![\\d.,])(?:(\\d{2,3}(?:[.,]\\d+)?)\\s*(?:L|LITRES?|LITERS?)?\\s*/\\s*)?(\\d{2,3}(?:[.,]\\d+)?)"
				+ "\\s*(?:L|LITRES?|LITERS?)\\b", value -> true, 0.05, 0, false),
		KILOGRAMS("(?<![\\d.,])(?:(\\d{1,2}(?:[.,]\\d+)?)\\s*(?:KG)?\\s*[/+]\\s*)?(\\d{1,2}(?:[.,]\\d+)?)\\s*KG\\b",
				value -> value > 0 && value <= 30, 0, 0.5, true),
		PLACE_SETTINGS("(?<![\\d.,])(\\d{1,2})\\s*(?:COUVERTS?|CVTS|(?:MASS)?GEDECKE)\\b", value -> true, 0.05, 0, true);

		private final Pattern pattern;
		private final DoublePredicate plausible;
		private final double relativeGap;
		private final double absoluteGap;
		/** Whether two titles of one page that differ on this measure describe two appliances. */
		private final boolean single;

		Measure(String pattern, DoublePredicate plausible, double relativeGap, double absoluteGap, boolean single) {
			this.pattern = Pattern.compile(pattern);
			this.plausible = plausible;
			this.relativeGap = relativeGap;
			this.absoluteGap = absoluteGap;
			this.single = single;
		}

		private Set<Double> read(String upperTitle) {
			Set<Double> values = new TreeSet<>();
			Matcher matcher = pattern.matcher(upperTitle);
			while (matcher.find()) {
				for (int group = 1; group <= matcher.groupCount(); group++) {
					if (matcher.group(group) != null) {
						double value = Double.parseDouble(matcher.group(group).replace(',', '.'));
						if (plausible.test(value)) {
							values.add(value);
						}
					}
				}
			}
			return values;
		}

		private boolean differ(double value, double other) {
			return Math.abs(value - other) > Math.max(absoluteGap, relativeGap * Math.max(value, other));
		}

		/** Whether two titles may describe the same product: one value of each is close to one of the other. */
		private boolean agree(Set<Double> values, Set<Double> others) {
			return values.stream().anyMatch(value -> others.stream().anyMatch(other -> !differ(value, other)));
		}

		/**
		 * Whether two titles that do not agree describe two products: no title holds a value of each, as a washer dryer
		 * of {@code 9/5 kg} between {@code 9 kg} and {@code séchage 5 kg}.
		 */
		private boolean conflict(Set<Double> values, Set<Double> others, List<Map<Measure, Set<Double>>> titles) {
			return !agree(values, others) && titles.stream().map(title -> title.get(this))
					.noneMatch(bridge -> bridge != null && agree(bridge, values) && agree(bridge, others));
		}
	}

	/**
	 * What the proof reads of a page, independent of the order of its offers.
	 *
	 * @param product     the page
	 * @param citingTitle first title, in alphabetical order, that cites the base model; {@code null} when none does
	 * @param wholeTitle  first title, in alphabetical order, that holds the cited model whole, without its product
	 *                    number; {@code null} when none does
	 * @param lot         first title of a lot when every title that cites the model, or that sells a lot, sells a
	 *                    lot; {@code null} for an appliance alone
	 * @param doubts      where the page's own titles disagree: another model, a lot for some titles only, two
	 *                    measures that differ; empty when they agree. Such a page stays unproven.
	 * @param measures    per title that has some, in alphabetical order, the values read for each measure
	 * @param counts      per measure, the number of titles that give each value, compared with another page
	 * @param eprel       EPREL registration number, {@code null} when unknown
	 * @param labels      label values declared by the vertical that the page has, per attribute key
	 * @param washerDryer whether a title names a washer dryer, whose kilograms are a washing or a drying capacity
	 * @param colors      number of titles that give each colour family, see {@link SameProductColors#read}
	 */
	record Page(Product product, String citingTitle, String wholeTitle, String lot, List<Evidence> doubts,
			List<Map<Measure, Set<Double>>> measures, Map<Measure, Map<Double, Integer>> counts, String eprel,
			Map<String, IndexedAttribute> labels, boolean washerDryer, Map<String, Integer> colors) {

		/** The same page when a shortened model proves nothing: only a title that holds the model whole cites it. */
		Page citedWholeOnly() {
			return new Page(product, wholeTitle, wholeTitle, lot, doubts, measures, counts, eprel, labels, washerDryer,
					colors);
		}

		/** Whether the titles give one capacity only: washing or drying, they do not say which. */
		private boolean hasOneCapacity() {
			return counts.getOrDefault(Measure.KILOGRAMS, Map.of()).size() == 1;
		}
	}

	/**
	 * What one title says about the base model.
	 *
	 * @param cites      the title cites the base model and no other model of its range
	 * @param otherModel the title cites another model of the range
	 * @param bundle     the title sells the appliance with another one
	 */
	record TitleReading(boolean cites, boolean otherModel, boolean bundle) {
	}

	/**
	 * Words of a title, upper case, letters and digits only.
	 *
	 * @param words      the words, in order
	 * @param separators characters after each word, up to the next one
	 * @param kept       the words put end to end
	 * @param ends       positions in {@code kept} after which a word ends, {@code kept.length()} included
	 */
	record Words(List<String> words, List<String> separators, String kept, List<Integer> ends) {

		static Words of(String title) {
			String raw = Normalizer.normalize(title, Normalizer.Form.NFD).toUpperCase(Locale.ROOT);
			List<String> words = new ArrayList<>();
			List<String> separators = new ArrayList<>();
			StringBuilder word = new StringBuilder();
			StringBuilder separator = new StringBuilder();
			for (int i = 0; i < raw.length(); i++) {
				char character = raw.charAt(i);
				if (character >= 'A' && character <= 'Z' || character >= '0' && character <= '9') {
					if (word.isEmpty() && !words.isEmpty()) {
						separators.set(words.size() - 1, separator.toString());
					}
					separator.setLength(0);
					word.append(character);
				} else if (Character.getType(character) != Character.NON_SPACING_MARK) {
					if (!word.isEmpty()) {
						words.add(word.toString());
						separators.add("");
						word.setLength(0);
					}
					separator.append(character);
				}
			}
			if (!word.isEmpty()) {
				words.add(word.toString());
				separators.add("");
			} else if (!words.isEmpty()) {
				separators.set(words.size() - 1, separator.toString());
			}
			StringBuilder kept = new StringBuilder();
			List<Integer> ends = new ArrayList<>();
			for (String each : words) {
				kept.append(each);
				ends.add(kept.length());
			}
			if (ends.isEmpty()) {
				ends.add(0);
			}
			return new Words(words, separators, kept.toString(), ends);
		}

		/** Index of the word that holds the character at a position of {@code kept}. */
		int wordAt(int position) {
			for (int index = 0; index < ends.size(); index++) {
				if (position < ends.get(index)) {
					return index;
				}
			}
			return ends.size() - 1;
		}

		/** Position in {@code kept} where a word starts. */
		int start(int index) {
			return index == 0 ? 0 : ends.get(index - 1);
		}
	}

	private SameProductProof() {
	}

	/**
	 * Read a page.
	 *
	 * @param product         the page
	 * @param baseModel       base model of the candidate key
	 * @param citedModel      the same model without article number nor product number, that the titles cite
	 * @param labelAttributes label attribute keys declared by the vertical
	 * @param bundleTerms     words that name another appliance in a title of the vertical
	 * @param colors          colours that the vertical reads in the titles
	 * @return what the proof needs of it
	 */
	static Page read(Product product, String baseModel, String citedModel, Collection<String> labelAttributes,
			Collection<String> bundleTerms, SameProductColors colors) {
		List<String> titles = product.getOfferNames() == null ? List.of()
				: product.getOfferNames().stream().filter(StringUtils::isNotBlank).sorted().toList();
		List<List<String>> terms = bundleTerms.stream().map(term -> Words.of(term).words())
				.filter(words -> !words.isEmpty()).toList();
		String citingTitle = null;
		String wholeTitle = null;
		List<Evidence> doubts = new ArrayList<>();
		String otherModel = null;
		String bundle = null;
		String alone = null;
		List<Map<Measure, Set<Double>>> measures = new ArrayList<>();
		Map<Measure, Map<Double, Integer>> counts = new EnumMap<>(Measure.class);
		boolean washerDryer = false;
		for (String title : titles) {
			TitleReading reading = readTitle(title, baseModel, citedModel, terms);
			if (reading.cites() && citingTitle == null) {
				citingTitle = title;
			}
			wholeTitle = wholeTitle == null && holdsWhole(title, baseModel, citedModel) ? title : wholeTitle;
			otherModel = otherModel == null && reading.otherModel() ? title : otherModel;
			bundle = bundle == null && reading.bundle() ? title : bundle;
			alone = alone == null && reading.cites() && !reading.bundle() ? title : alone;
			String upper = NO_BREAK_SPACE.matcher(title).replaceAll(" ").toUpperCase(Locale.ROOT);
			washerDryer |= WASHER_DRYER.matcher(upper).find();
			Map<Measure, Set<Double>> values = new EnumMap<>(Measure.class);
			for (Measure measure : Measure.values()) {
				Set<Double> read = measure.read(upper);
				if (!read.isEmpty()) {
					values.put(measure, read);
					read.forEach(value -> counts.computeIfAbsent(measure, m -> new TreeMap<>()).merge(value, 1,
							Integer::sum));
				}
			}
			if (!values.isEmpty()) {
				measures.add(values);
			}
		}
		if (washerDryer) {
			Set<Double> kilograms = new TreeSet<>();
			measures.forEach(values -> kilograms.addAll(values.getOrDefault(Measure.KILOGRAMS, Set.of())));
			measures.stream().filter(values -> values.containsKey(Measure.KILOGRAMS))
					.forEach(values -> values.put(Measure.KILOGRAMS, kilograms));
		}
		if (otherModel != null) {
			doubts.add(new Evidence(EvidenceKind.TITLE, OTHER_MODEL, otherModel, null, null));
		}
		if (bundle != null && alone != null) {
			doubts.add(new Evidence(EvidenceKind.TITLE, BUNDLE, bundle, null, null));
		}
		doubts.addAll(measureContradictions(measures, product.gtin()));
		Map<String, IndexedAttribute> labels = new LinkedHashMap<>();
		if (product.getAttributes() != null && product.getAttributes().getIndexed() != null) {
			for (String key : labelAttributes) {
				IndexedAttribute attribute = product.getAttributes().getIndexed().get(key);
				if (attribute != null && StringUtils.isNotBlank(attribute.getValue())) {
					labels.put(key, attribute);
				}
			}
		}
		return new Page(product, citingTitle, wholeTitle, alone == null ? bundle : null, List.copyOf(doubts),
				List.copyOf(measures), counts,
				product.getExternalIds() == null ? null : StringUtils.trimToNull(product.getExternalIds().getEprel()),
				labels, washerDryer, colors.read(titles));
	}

	/**
	 * Whether a title cites the base model, comparing letters and digits only, and cites no other model of its range
	 * ({@link #readTitle}).
	 *
	 * @param title     offer title
	 * @param baseModel base model, letters and digits only
	 * @return {@code true} when the model is cited
	 */
	static boolean cites(String title, String baseModel) {
		return title != null && readTitle(title, baseModel, List.of()).cites();
	}

	/**
	 * What a title says about a model whose referential value also holds an article number or a product number
	 * (GOU-5881). The title cites the short model or the whole one. Another model is read against the short model only:
	 * compared with the product number, the suffix of {@code CNsfd 7723-20} would be another model. The product number
	 * itself says two things that the short model does not: another number of its series is another model
	 * ({@link #citesAnotherNumber}), and a connector may follow it ({@code KOFFP46H 949498277 + KCT 97}).
	 *
	 * @param title      offer title
	 * @param baseModel  base model, letters and digits only
	 * @param citedModel the same model without article number nor product number
	 * @param terms      bundle terms of the vertical, as words
	 * @return the reading
	 */
	static TitleReading readTitle(String title, String baseModel, String citedModel, List<List<String>> terms) {
		TitleReading whole = readTitle(title, baseModel, terms);
		if (citedModel.equals(baseModel)) {
			return whole;
		}
		TitleReading cited = readTitle(title, citedModel, terms);
		String productNumber = StringUtils.substringAfter(baseModel, citedModel);
		boolean otherModel = cited.otherModel() || citesAnotherNumber(title, productNumber);
		return new TitleReading((whole.cites() || cited.cites()) && !otherModel, otherModel,
				whole.bundle() || cited.bundle());
	}

	/**
	 * Whether a title holds the cited model with its last characters (GOU-5887). The start of a word written after a space
	 * does not give them: {@code EW6S326A blanc} does not hold {@code EW6S326ABL}, nor {@code LND5FE18S 177 cm}
	 * {@code LND5FE18S1}.
	 *
	 * @param title      offer title
	 * @param baseModel  base model, letters and digits only
	 * @param citedModel the same model without article number nor product number
	 * @return {@code true} when no character of the model is missing
	 */
	static boolean holdsWhole(String title, String baseModel, String citedModel) {
		Words words = Words.of(title);
		String kept = words.kept();
		for (int at = kept.indexOf(citedModel); at >= 0; at = kept.indexOf(citedModel, at + 1)) {
			int end = at + citedModel.length();
			int last = words.wordAt(end - 1);
			boolean cutsAWord = !words.ends().contains(end) && words.start(last) > at
					&& words.separators().get(last - 1).chars().anyMatch(Character::isWhitespace);
			if (!cutsAWord || kept.startsWith(baseModel, at)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a title holds another product number of the same series: as long, with the same first
	 * {@value #RANGE_CHARACTERS} digits ({@code EW6S326A 914342347} for {@code EW6S326ABL 914342346}).
	 */
	private static boolean citesAnotherNumber(String title, String productNumber) {
		return productNumber.length() > RANGE_CHARACTERS && Words.of(title).words().stream()
				.anyMatch(word -> word.length() == productNumber.length() && StringUtils.isNumeric(word)
						&& word.startsWith(productNumber.substring(0, RANGE_CHARACTERS)) && !word.equals(productNumber));
	}

	/**
	 * What a title says about the base model, comparing letters and digits only.
	 * <ul>
	 * <li><b>Cited</b>: the title holds the base model. The last characters may be <em>missing</em>, not different: a
	 * shortened model only counts when its word ends there, so that the next model of the range does not prove this
	 * one.</li>
	 * <li><b>Another model</b>: a word starts with at least {@value #RANGE_CHARACTERS} characters of the base model,
	 * then goes on with another character ({@code 85P8L} for {@code 85P8K}, {@code 65P8K} for {@code 65P89KX1}), in a
	 * word that holds a digit. A letter where the model has a digit, or the reverse, is only a suffix past the
	 * shortened model ({@code HW90BP14357GTUFR}, {@code TQ55LST7D2025}) and only a typo when the word goes on with
	 * the model after one or two added or dropped characters ({@code 100QNEDD87B}, {@code 50QN70B}). Past a word end, the next word is another model only if it is glued by a hyphen, slash
	 * or dot, holds a digit and has letters and digits where the rest of the model has them ({@code ELF814-3b} for
	 * {@code ELF8142B7158448000}, {@code ELF1014-4b} for {@code ELF10142N8009875}), so that {@code OLED83G6 4K} still
	 * cites {@code OLED83G64LW}; a word of letters as long as the rest of the model ({@code CI-54177 ST} for
	 * {@code CI54177NF}) is ambiguous and cites nothing. A word as long as the model, of the same shape and one
	 * character apart, is another model wherever it differs ({@code 50QV01V} for {@code 50UV01V}). A title that cites
	 * another model does not cite the base model (GOU-5550, GOU-5746).</li>
	 * <li><b>Bundle</b>, in a vertical that declares {@code bundleTerms}: the title names another appliance of the
	 * vertical, or a {@code +} or {@code ET} right after the base model adds another model
	 * ({@code EH 6427 AD+KCT 97 FI}). A title that names a range cooker describes its own top: a term that starts with
	 * {@code plaque} or {@code table} is not a lot there, a hood or a connected model still is.</li>
	 * </ul>
	 *
	 * @param title     offer title
	 * @param baseModel base model, letters and digits only
	 * @param terms     bundle terms of the vertical, as words
	 * @return the reading
	 */
	static TitleReading readTitle(String title, String baseModel, List<List<String>> terms) {
		Words words = Words.of(title);
		// A vertical without bundle terms does not sell bundles: a split air conditioner is "MSZ-HR50VF + MUZ-HR50VF"
		boolean bundles = !terms.isEmpty();
		// A range cooker describes its own top: only the hood and a connected model make it a lot
		List<List<String>> lotTerms = bundles && hasTerm(words.words(), COOKER_TERMS)
				? terms.stream().filter(term -> !COOKER_TOP_WORDS.contains(term.get(0))).toList()
				: terms;
		boolean bundle = bundles && hasTerm(words.words(), lotTerms);
		if (baseModel == null || baseModel.length() < KEPT_CHARACTERS) {
			return new TitleReading(false, false, bundle);
		}
		String kept = words.kept();
		int shortest = Math.max(KEPT_CHARACTERS, baseModel.length() - MISSING_CHARACTERS);
		boolean cited = false;
		boolean otherModel = words.words().stream().anyMatch(word -> isNeighbour(word, baseModel));
		// A citation may start anywhere, as before GOU-5550; another model starts a word
		for (int at = 0; at < kept.length(); at++) {
			int shared = sharedLength(kept, at, baseModel);
			if (shared == baseModel.length()) {
				cited = true;
				bundle |= bundles && connectsAnotherModel(words, at + shared, baseModel);
				continue;
			}
			int end = at + shared;
			boolean wordStart = at == 0 || words.ends().contains(at);
			Departure departure = wordStart && shared >= RANGE_CHARACTERS && end < kept.length()
					? departure(words, at, end, baseModel)
					: Departure.NONE;
			if (departure == Departure.OTHER_MODEL) {
				otherModel = true;
			} else if (departure == Departure.NONE) {
				int cut = shortenedEnd(words, at + shortest, end);
				if (cut >= 0) {
					cited = true;
					bundle |= bundles && connectsAnotherModel(words, cut, baseModel);
				}
			}
		}
		return new TitleReading(cited && !otherModel, otherModel, bundle);
	}

	/** Characters of the base model found at a position of the title, from its start. */
	private static int sharedLength(String kept, int at, String baseModel) {
		int shared = 0;
		while (shared < baseModel.length() && at + shared < kept.length()
				&& kept.charAt(at + shared) == baseModel.charAt(shared)) {
			shared++;
		}
		return shared;
	}

	/** What a title holds where it leaves the base model. */
	private enum Departure {
		/** Nothing that looks like the rest of a model. */
		NONE,
		/** Another model of the range. */
		OTHER_MODEL,
		/** A word of letters shaped as the rest of the model: perhaps another model, perhaps a plain word. */
		AMBIGUOUS
	}

	/**
	 * What the title holds where it leaves the base model. A model holds a digit and is written in one piece: the word
	 * where the title leaves the model must hold a digit and, when it is not the word where the citation starts, be
	 * glued to the previous one by a hyphen, a slash or a dot ({@code ELF814-3b}), not by a space ({@code OLED83G6 4K}).
	 * Inside a word, any other character is another model ({@code 85P8L} for {@code 85P8K}, {@code 65P8K} for
	 * {@code 65P89KX1}), except a character of the other kind past the shortened model ({@code HW90BP14357GTUFR}) or
	 * one that a typo explains ({@code 100QNEDD87B}); {@code OCEANIC} does not rival {@code OCEACCF97W4}. Past a word end, the next word is another
	 * model when it has letters and digits where the rest of the model has them ({@code ELF814-3b} for
	 * {@code ELF8142B…}, {@code ELF1014-4b} for {@code ELF10142N…}); a word of letters that replaces all of them
	 * ({@code CI-54177 ST} for {@code CI54177NF}) is ambiguous and neither proves nor contradicts.
	 *
	 * @param words title words
	 * @param at    position in {@code kept} where the model starts
	 * @param end   position in {@code kept} where the title and the base model differ
	 * @param base  base model
	 */
	private static Departure departure(Words words, int at, int end, String base) {
		int index = words.wordAt(end);
		String word = words.words().get(index);
		String rest = base.substring(end - at);
		boolean glued = index == words.wordAt(at) || !words.separators().get(index - 1).isEmpty()
				&& words.separators().get(index - 1).chars().noneMatch(Character::isWhitespace);
		if (!words.ends().contains(end)) {
			if (!glued || word.chars().noneMatch(Character::isDigit)) {
				return Departure.NONE;
			}
			boolean sameKind = Character.isDigit(words.kept().charAt(end)) == Character.isDigit(rest.charAt(0));
			// A letter where the model has a digit is another model too, 65P8K for 65P89KX1, unless it only changes
			// the suffix (HW90BP14357GTUFR, TQ55LST7D2025) or adds or drops a character (100QNEDD87B, 50QN70B) (GOU-5746)
			return sameKind || end - at < Math.max(KEPT_CHARACTERS, base.length() - MISSING_CHARACTERS)
					&& !isTypo(words.kept(), end, words.start(index) + word.length(), rest)
							? Departure.OTHER_MODEL
							: Departure.NONE;
		}
		if (word.length() > rest.length()) {
			return Departure.NONE;
		}
		for (int i = 0; i < word.length(); i++) {
			if (Character.isDigit(word.charAt(i)) != Character.isDigit(rest.charAt(i))) {
				return Departure.NONE;
			}
		}
		// Its first character differs from the model: ELF1014-4b for ELF10142N8009875 (GOU-5746)
		if (word.chars().anyMatch(Character::isDigit)) {
			return glued && word.length() > 1 ? Departure.OTHER_MODEL : Departure.NONE;
		}
		return word.length() == rest.length() ? Departure.AMBIGUOUS : Departure.NONE;
	}

	/**
	 * Whether the title only adds or drops up to {@value #TYPO_CHARACTERS} characters at {@code end}: past them, the
	 * word goes on with at least {@value #TYPO_CHECK} characters of the rest of the model ({@code 100QNEDD87B} for
	 * {@code 100QNED87B6}, {@code 50QN70B} for {@code 50QNED70B6C}).
	 */
	private static boolean isTypo(String kept, int end, int wordEnd, String rest) {
		for (int skipped = 1; skipped <= TYPO_CHARACTERS; skipped++) {
			int added = wordEnd - end - skipped;
			if (added >= TYPO_CHECK && added <= rest.length() && kept.regionMatches(end + skipped, rest, 0, added)) {
				return true;
			}
			int dropped = Math.min(wordEnd - end, rest.length() - skipped);
			if (dropped >= TYPO_CHECK && kept.regionMatches(end, rest, skipped, dropped)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether a word is a neighbour of the base model: as long, with letters and digits at the same places, one
	 * character apart, wherever it is ({@code 50QV01V} for {@code 50UV01V}, GOU-5746). Such a word is another model of
	 * the range, even when it differs before {@value #RANGE_CHARACTERS} characters.
	 */
	private static boolean isNeighbour(String word, String baseModel) {
		if (word.length() != baseModel.length() || word.chars().noneMatch(Character::isDigit)
				|| word.chars().noneMatch(Character::isLetter)) {
			return false;
		}
		int differences = 0;
		for (int i = 0; i < word.length(); i++) {
			if (Character.isDigit(word.charAt(i)) != Character.isDigit(baseModel.charAt(i))) {
				return false;
			}
			differences += word.charAt(i) == baseModel.charAt(i) ? 0 : 1;
		}
		return differences == 1;
	}

	/** Last word end from which a shortened base model is cited, {@code -1} when none. */
	private static int shortenedEnd(Words words, int shortest, int end) {
		int cut = -1;
		for (int wordEnd : words.ends()) {
			if (wordEnd >= shortest && wordEnd <= end) {
				cut = wordEnd;
			}
		}
		return cut;
	}

	/**
	 * Whether a {@code +} or {@code ET} right after the base model adds another model: a word that holds a digit, or up
	 * to two short words of letters followed by one that does ({@code KCT 97}, {@code GCH S 482}).
	 *
	 * @param words     title words
	 * @param end       position in {@code kept} where the citation ends
	 * @param baseModel base model, that the title may repeat after the connector
	 */
	private static boolean connectsAnotherModel(Words words, int end, String baseModel) {
		if (!words.ends().contains(end) || end == 0) {
			return false;
		}
		int index = words.wordAt(end - 1);
		int next;
		if (words.separators().get(index).contains("+")) {
			next = index + 1;
		} else if (index + 1 < words.words().size() && "ET".equals(words.words().get(index + 1))) {
			next = index + 2;
		} else {
			return false;
		}
		if (next >= words.words().size() || !Character.isLetter(words.words().get(next).charAt(0))
				|| words.kept().startsWith(baseModel, words.start(next))) {
			return false;
		}
		for (String word : words.words().subList(next, Math.min(words.words().size(), next + CONNECTED_MODEL_WORDS))) {
			if (word.chars().anyMatch(Character::isDigit)) {
				return true;
			}
			if (word.length() > CONNECTED_MODEL_PREFIX) {
				return false;
			}
		}
		return false;
	}

	private static boolean hasTerm(List<String> words, List<List<String>> terms) {
		for (List<String> term : terms) {
			for (int at = 0; at + term.size() <= words.size(); at++) {
				if (words.subList(at, at + term.size()).equals(term)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * What contradicts that two pages are the same product: a lot against an appliance alone, or two lots, whose
	 * composition the titles do not prove the same; a measure whose values have none in common and whose most frequent
	 * values differ; between two different EPREL numbers, a label value; two colours (GOU-5890). The colour comes last,
	 * so that a page that differs otherwise shows the other difference.
	 *
	 * <p>Two values that do not measure the same thing contradict nothing (GOU-5856): the kilograms of a washer dryer
	 * when a page gives one capacity only, washing for one page and drying for the other; the class, and what is
	 * computed with it, of a label from before 2021 against one of the scale in force.</p>
	 *
	 * @param page               the page judged
	 * @param other              a page already joined
	 * @param rescaledAttributes label attribute keys whose computation changed with the scale of the label
	 * @return the contradictions, empty when nothing separates the pages
	 */
	static List<Evidence> contradictions(Page page, Page other, Collection<String> rescaledAttributes) {
		List<Evidence> evidence = new ArrayList<>();
		String otherGtin = other.product().gtin();
		if (page.lot() != null || other.lot() != null) {
			evidence.add(new Evidence(EvidenceKind.TITLE, BUNDLE, page.lot() != null ? page.lot() : page.citingTitle(),
					other.lot() != null ? other.lot() : other.citingTitle(), otherGtin));
		}
		page.counts().forEach((measure, values) -> {
			Map<Double, Integer> otherValues = other.counts().get(measure);
			if (otherValues == null || !Collections.disjoint(values.keySet(), otherValues.keySet())) {
				return;
			}
			if (measure == Measure.KILOGRAMS && (page.washerDryer() || other.washerDryer())
					&& (page.hasOneCapacity() || other.hasOneCapacity())) {
				return;
			}
			double value = mostFrequent(values);
			double otherValue = mostFrequent(otherValues);
			if (measure.differ(value, otherValue)) {
				evidence.add(new Evidence(EvidenceKind.MEASURE, measure.name(), String.valueOf(value),
						String.valueOf(otherValue), otherGtin));
			}
		});
		if (page.eprel() != null && other.eprel() != null && !page.eprel().equals(other.eprel())) {
			boolean rescaled = rescaledAttributes.stream()
					.anyMatch(key -> onTwoScales(page.labels().get(key), other.labels().get(key)));
			page.labels().forEach((key, label) -> {
				IndexedAttribute otherLabel = other.labels().get(key);
				if (otherLabel != null && !(rescaled && rescaledAttributes.contains(key)) && !sameValue(label, otherLabel)) {
					evidence.add(new Evidence(EvidenceKind.LABEL, key, label.getValue(), otherLabel.getValue(),
							otherGtin));
				}
			});
		}
		evidence.addAll(SameProductColors.contradictions(page.colors(), other.colors(), otherGtin));
		return evidence;
	}

	/**
	 * Per measure that an appliance has once (inches, kilograms, place settings), the first pair of titles of a page
	 * whose values differ: no value of one is close to a value of the other, and no title of the page holds both. A
	 * page gives several volumes (total, fridge alone, usable volume): they are not compared within a page.
	 *
	 * @param titles measures of the titles of a page
	 * @param gtin   GTIN of the page
	 */
	private static List<Evidence> measureContradictions(List<Map<Measure, Set<Double>>> titles, String gtin) {
		List<Evidence> evidence = new ArrayList<>();
		for (Measure measure : Measure.values()) {
			if (!measure.single) {
				continue;
			}
			search: for (Map<Measure, Set<Double>> title : titles) {
				Set<Double> values = title.get(measure);
				if (values == null) {
					continue;
				}
				for (Map<Measure, Set<Double>> otherTitle : titles) {
					Set<Double> otherValues = otherTitle.get(measure);
					if (otherValues != null && measure.conflict(values, otherValues, titles)) {
						evidence.add(new Evidence(EvidenceKind.MEASURE, measure.name(),
								String.valueOf(values.iterator().next()), String.valueOf(otherValues.iterator().next()),
								gtin));
						break search;
					}
				}
			}
		}
		return evidence;
	}

	/** Value of the most titles, the smallest on a tie. */
	private static double mostFrequent(Map<Double, Integer> values) {
		return values.entrySet().stream()
				.min(Map.Entry.<Double, Integer>comparingByValue(Comparator.reverseOrder())
						.thenComparing(Map.Entry.comparingByKey()))
				.orElseThrow().getKey();
	}

	/** Whether two energy classes come from two scales: only one of them has a {@code +} ({@code A+++} and {@code A}). */
	private static boolean onTwoScales(IndexedAttribute label, IndexedAttribute other) {
		return label != null && other != null && label.getValue().contains("+") != other.getValue().contains("+");
	}

	private static boolean sameValue(IndexedAttribute label, IndexedAttribute other) {
		if (label.getNumericValue() != null && other.getNumericValue() != null) {
			return Objects.equals(label.getNumericValue(), other.getNumericValue());
		}
		return label.getValue().trim().equalsIgnoreCase(other.getValue().trim());
	}
}
