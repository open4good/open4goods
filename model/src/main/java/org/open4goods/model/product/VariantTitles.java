package org.open4goods.model.product;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.vertical.VariantsConfig;
import org.open4goods.model.vertical.VariantsConfig.BrandVocabulary;

/**
 * Reads one offer title of a vertical with variants (ADR 0031 sections 1 and 3): the commercial name, the network word,
 * the clean manufacturer code, the storages and memories, and the colour phrases. Every word comes from the vertical
 * {@link VariantsConfig}.
 */
final class VariantTitles {

	/** The word of a glued {@code +} in a key. */
	private static final String PLUS = "PLUS";

	/** Most words without digit before the first word with a digit of a name ({@code Redmi Note 14}). */
	private static final int MAX_LETTER_WORDS = 3;

	/** Shortest word split from the name it is glued to: a shorter one may end or start a real model. */
	private static final int MIN_GLUED_WORD = 4;

	/** Words before a capacity where a memory card word makes it a card limit ({@code jusqu'à 2 To}). */
	private static final int CARD_WINDOW = 3;

	/** Words after a capacity where a virtual memory word makes it a virtual memory. */
	private static final int VIRTUAL_WINDOW = 2;

	private static final Pattern NO_BREAK_SPACE = Pattern.compile("[\\u00A0\\u202F]");
	private static final Pattern APOSTROPHE = Pattern.compile("['\\u2019`\\u00B4]");
	private static final Pattern DECIMAL = Pattern.compile("(\\d)[.,](\\d)");
	private static final Pattern NUMBER = Pattern.compile("\\d+(\\.\\d+)?");
	private static final Pattern NUMBER_AND_LETTERS = Pattern.compile("(\\d+(?:\\.\\d+)?)([A-Z]+)");
	/** Mark of the optional family words read before a name, kept for the written name only. */
	private static final String OPTIONAL_MARK = "\u0000";
	private static final double THOUSAND = 1000;
	private static final double KIBI = 1024;

	/**
	 * One word of a title.
	 *
	 * @param text  the word, upper case, without accents
	 * @param glued whether it touched the previous word in the title ({@code S25+}, {@code THINKPHONE25})
	 */
	record Token(String text, boolean glued) {
	}

	/**
	 * What one title says.
	 *
	 * @param key      normalised name, without spaces; {@code null} when the title gives no name
	 * @param name     name as written, with the optional family words it gave; {@code null} without name
	 * @param network  the network word of the title, {@code null} without one or with two different ones
	 * @param code     clean manufacturer code, cut at its first {@code /}; {@code null} without one
	 * @param storages storages of the title, in the unit of the axis
	 * @param memories memories of the title, in the unit of the axis
	 * @param extended memories of the title with their virtual part ({@code 36 Go}, {@code 12 + 24 Go}), in the unit of the
	 *                 axis
	 * @param shades   colour phrases of the title, normalised
	 * @param unknown  word that follows the name and is in no list of the vocabulary, maybe a model the vocabulary does
	 *                 not know ({@code Reno15 FS}); {@code null} without one
	 * @param pack     whether the title sells the phone with something else ({@code + Montre}, {@code Pack})
	 * @param other    word of the title that names another product ({@code Leitzphone}, {@code Factice}); {@code null}
	 *                 without one
	 */
	record Reading(String key, String name, String network, String code, Set<Double> storages, Set<Double> memories,
			Set<Double> extended, Set<String> shades, String unknown, boolean pack, String other) {
	}

	/** One colour phrase and the value of the colour axis it gives. */
	record Shade(List<String> words, String phrase, String color) {
	}

	/**
	 * A capacity read in a title, from word {@code start} to word {@code end} excluded; {@code bare} without unit, next
	 * to a {@code +} or a {@code /} and another number.
	 */
	private record Capacity(double value, int start, int end, boolean bare) {
	}

	/** The vocabulary of a vertical, normalised once. */
	record Vocabulary(List<List<String>> generic, Map<String, List<List<String>>> optional,
			Map<String, List<List<String>>> kept, Map<String, Pattern> codes, Set<String> suffixes,
			Set<String> networks, Set<String> measureUnits, Map<String, Double> capacityUnits, Set<Double> plausible,
			double maxMemory, double maxExtendedMemory, List<List<String>> memoryWords, List<List<String>> cardWords,
			List<List<String>> virtualWords, List<Shade> shades, List<List<String>> following,
			List<List<String>> packWords, List<List<String>> plusWords, List<List<String>> otherProductWords,
			Map<String, List<String>> gluedWords) {

		static Vocabulary of(VariantsConfig config) {
			Map<String, List<List<String>>> optional = new HashMap<>();
			Map<String, List<List<String>>> kept = new HashMap<>();
			Map<String, Pattern> codes = new HashMap<>();
			config.getBrands().forEach((brand, words) -> {
				String key = ProductDuplicateGroups.normaliseBrand(brand, null);
				BrandVocabulary vocabulary = words == null ? new BrandVocabulary() : words;
				optional.put(key, phrases(vocabulary.getOptionalWords()));
				kept.put(key, phrases(vocabulary.getKeptWords()));
				if (StringUtils.isNotBlank(vocabulary.getCodePattern())) {
					codes.put(key, Pattern.compile(vocabulary.getCodePattern()));
				}
			});
			Map<String, Double> units = new HashMap<>();
			config.getCapacityUnits().forEach((unit, factor) -> units.put(word(unit), factor));
			List<Shade> shades = new ArrayList<>();
			config.getShades().forEach((phrase, color) -> {
				List<String> words = words(phrase);
				if (!words.isEmpty() && StringUtils.isNotBlank(color)) {
					shades.add(new Shade(words, String.join(" ", words), color.trim().toUpperCase(Locale.ROOT)));
				}
			});
			shades.sort(Comparator.comparingInt((Shade shade) -> shade.words().size()).reversed());
			List<List<String>> generic = phrases(config.getGenericWords());
			Map<String, List<String>> glued = new HashMap<>();
			Stream.concat(shades.stream().map(Shade::words), generic.stream())
					.filter(words -> String.join("", words).length() >= MIN_GLUED_WORD)
					.forEach(words -> glued.put(String.join("", words), words));
			return new Vocabulary(generic, optional, kept, codes,
					wordSet(config.getSuffixes()), wordSet(config.getNetworkWords()),
					wordSet(config.getMeasureUnits()), units,
					config.getPlausibleStorage().stream().map(VariantTitles::capacity)
							.collect(Collectors.toSet()),
					config.getMaxMemory() == null ? 0 : config.getMaxMemory(),
					config.getMaxExtendedMemory() == null ? 0 : config.getMaxExtendedMemory(),
					phrases(config.getMemoryWords()),
					phrases(config.getMemoryCardWords()), phrases(config.getVirtualMemoryWords()), shades,
					phrases(config.getFollowingWords()), phrases(config.getPackWords()),
					phrases(config.getPlusWords()), phrases(config.getOtherProductWords()), glued);
		}

		/** The colour a shade gives, {@code null} for a phrase of no shade. */
		String color(String phrase) {
			return shades.stream().filter(shade -> shade.phrase().equals(phrase)).map(Shade::color).findFirst()
					.orElse(null);
		}

		/**
		 * Whether a capacity of a title can be a storage: a storage step, or a multiple of the largest one (2 TB).
		 */
		boolean isStorage(double value) {
			return plausible.contains(value)
					|| (value > 0 && !plausible.isEmpty() && value % Collections.max(plausible) == 0);
		}

		private static List<List<String>> phrases(Collection<String> values) {
			return values.stream().map(VariantTitles::words).filter(words -> !words.isEmpty())
					.sorted(Comparator.comparingInt((List<String> words) -> words.size()).reversed()).toList();
		}

		private static Set<String> wordSet(Collection<String> values) {
			return values.stream().map(VariantTitles::word).filter(StringUtils::isNotEmpty)
					.collect(Collectors.toSet());
		}
	}

	private VariantTitles() {
	}

	/**
	 * Read a title.
	 *
	 * @param title      the offer title
	 * @param brand      brand of the page, normalised by {@link ProductDuplicateGroups#normaliseBrand}
	 * @param vocabulary vocabulary of the vertical
	 * @return what the title says
	 */
	static Reading read(String title, String brand, Vocabulary vocabulary) {
		String text = normalise(title);
		String code = null;
		Pattern codePattern = vocabulary.codes().get(brand);
		if (codePattern != null) {
			Matcher matcher = codePattern.matcher(text);
			if (matcher.find()) {
				code = StringUtils.substringBefore(matcher.group(), "/");
			}
			text = codePattern.matcher(text).replaceAll(" ");
		}
		List<Token> tokens = withoutGluedFamily(tokens(text, vocabulary), brand, vocabulary);
		int afterBrand = afterBrand(tokens, brand);
		Name name = afterBrand > 0 ? readName(tokens, afterBrand, brand, vocabulary) : null;
		if (name == null) {
			name = readName(tokens, 0, brand, vocabulary);
		}
		String key = null;
		String written = null;
		if (name != null) {
			key = key(name.words());
			written = display(name.words());
		}
		Set<String> networks = new HashSet<>();
		for (Token token : tokens) {
			if (vocabulary.networks().contains(token.text())) {
				networks.add(token.text());
			}
		}
		Set<Double> storages = new LinkedHashSet<>();
		Set<Double> memories = new LinkedHashSet<>();
		Set<Double> extended = new LinkedHashSet<>();
		capacities(tokens, vocabulary, storages, memories, extended);
		return new Reading(StringUtils.trimToNull(key), written, networks.size() == 1 ? networks.iterator().next() : null,
				code, storages, memories, extended, shades(tokens, vocabulary),
				name == null ? null : unknownWord(tokens, name.end(), brand, vocabulary),
				endsWithin(tokens, 0, tokens.size() - 1, vocabulary.packWords()) || sellsMore(tokens, vocabulary),
				otherProduct(tokens, vocabulary));
	}

	/**
	 * Whether a {@code +} apart from the word before it is followed by a word ({@code + Zagg Crystal Defence Case}): the
	 * phone is sold with something, unless the word is a network, a memory, a memory card, a shade or one of the
	 * {@code plusWords} ({@code nano SIM + eSIM}).
	 */
	private static boolean sellsMore(List<Token> tokens, Vocabulary vocabulary) {
		for (int i = 0; i + 1 < tokens.size(); i++) {
			int next = i + 1;
			if ("+".equals(tokens.get(i).text()) && !tokens.get(i).glued()
					&& Character.isLetter(tokens.get(next).text().charAt(0))
					&& !vocabulary.networks().contains(tokens.get(next).text())
					&& matchLength(tokens, next, vocabulary.plusWords()) == 0
					&& matchLength(tokens, next, vocabulary.memoryWords()) == 0
					&& matchLength(tokens, next, vocabulary.virtualWords()) == 0
					&& matchLength(tokens, next, vocabulary.cardWords()) == 0
					&& shadeAt(tokens, next, vocabulary) == null) {
				return true;
			}
		}
		return false;
	}

	/** The first word of the title that names another product, wherever it is; {@code null} without one. */
	private static String otherProduct(List<Token> tokens, Vocabulary vocabulary) {
		for (int i = 0; i < tokens.size(); i++) {
			int length = matchLength(tokens, i, vocabulary.otherProductWords());
			if (length > 0) {
				return tokens.subList(i, i + length).stream().map(Token::text).collect(Collectors.joining(" "));
			}
		}
		return null;
	}

	/** Key of a name: its words without the optional ones, "S25+" and "S25 Plus" being one name. */
	private static String key(List<Token> words) {
		return words.stream().filter(token -> !isOptional(token))
				.map(token -> "+".equals(token.text()) ? PLUS : token.text()).collect(Collectors.joining());
	}

	/** The words of a name and the index after its last one. */
	private record Name(List<Token> words, int end) {
	}

	/**
	 * The word that follows a name, network words apart, when the vocabulary does not know it. A word with a digit, or
	 * glued to one, is a code or a measure ({@code IP68}, {@code CPH2825}).
	 */
	private static String unknownWord(List<Token> tokens, int from, String brand, Vocabulary vocabulary) {
		int i = afterNetworks(tokens, from, vocabulary);
		if (i >= tokens.size() || !tokens.get(i).text().chars().allMatch(Character::isLetter)
				|| (i + 1 < tokens.size() && tokens.get(i + 1).glued()
						&& Character.isDigit(tokens.get(i + 1).text().charAt(0)))) {
			return null;
		}
		boolean known = matchLength(tokens, i, vocabulary.following()) > 0
				|| matchLength(tokens, i, vocabulary.generic()) > 0 || matchLength(tokens, i, List.of(List.of(brand))) > 0
				|| matchLength(tokens, i, vocabulary.memoryWords()) > 0
				|| matchLength(tokens, i, vocabulary.cardWords()) > 0 || shadeAt(tokens, i, vocabulary) != null;
		return known ? null : tokens.get(i).text();
	}

	private static int afterNetworks(List<Token> tokens, int from, Vocabulary vocabulary) {
		int i = from;
		while (i < tokens.size() && vocabulary.networks().contains(tokens.get(i).text())) {
			i++;
		}
		return i;
	}

	/**
	 * Read a commercial name set by a person ({@link SameProductCorrections.Decision#NAME}), with the key a title of
	 * that name gives. Unlike a title, nothing after the name is expected: every word counts, known suffix or not,
	 * except the brand, the generic and optional words before the name, and the network word.
	 *
	 * @param name       the commercial name
	 * @param brand      brand of the page, normalised by {@link ProductDuplicateGroups#normaliseBrand}
	 * @param vocabulary vocabulary of the vertical
	 * @return the name, without capacity nor shade; its key is {@code null} when no word is left
	 */
	static Reading readSetName(String name, String brand, Vocabulary vocabulary) {
		List<Token> tokens = withoutGluedFamily(tokens(normalise(name), vocabulary), brand, vocabulary);
		List<List<String>> optional = vocabulary.optional().getOrDefault(brand, List.of());
		List<List<String>> kept = vocabulary.kept().getOrDefault(brand, List.of());
		List<Token> written = new ArrayList<>();
		Set<String> networks = new HashSet<>();
		int i = Math.max(0, afterBrand(tokens, brand));
		boolean before = true;
		while (i < tokens.size()) {
			Token token = tokens.get(i);
			before = before && matchLength(tokens, i, kept) == 0;
			int family = before ? matchLength(tokens, i, optional) : 0;
			int skipped = before ? matchLength(tokens, i, vocabulary.generic()) : 0;
			if (vocabulary.networks().contains(token.text())) {
				networks.add(token.text());
				i++;
			} else if (family > 0) {
				tokens.subList(i, i + family)
						.forEach(word -> written.add(new Token(OPTIONAL_MARK + word.text(), word.glued())));
				i += family;
			} else if (skipped > 0) {
				i += skipped;
			} else {
				written.add(token);
				before = false;
				i++;
			}
		}
		String key = key(written);
		return new Reading(StringUtils.trimToNull(key), display(written),
				networks.size() == 1 ? networks.iterator().next() : null, null, Set.of(), Set.of(), Set.of(), Set.of(), null,
				false, null);
	}

	/**
	 * Capacity in the unit of the axis: 1,000 and 1,024 are one value.
	 *
	 * @param value a capacity
	 * @return the value, multiples of 1,000 counted as multiples of 1,024
	 */
	static double capacity(double value) {
		if (value >= THOUSAND && value % THOUSAND == 0) {
			return value / THOUSAND * KIBI;
		}
		return value;
	}

	/** Words of a vocabulary entry, normalised as titles are. */
	static List<String> words(String phrase) {
		if (StringUtils.isBlank(phrase)) {
			return List.of();
		}
		return tokens(normalise(phrase), null).stream().map(Token::text).toList();
	}

	private static String word(String value) {
		return String.join("", words(value));
	}

	private static String normalise(String text) {
		String value = NO_BREAK_SPACE.matcher(StringUtils.defaultString(text)).replaceAll(" ");
		value = StringUtils.stripAccents(value).toUpperCase(Locale.ROOT);
		value = APOSTROPHE.matcher(value).replaceAll("");
		return DECIMAL.matcher(value).replaceAll("$1.$2");
	}

	/**
	 * Words of a normalised text: letters and digits, {@code +} and {@code /} apart, letters glued to digits split,
	 * a number glued to a unit of the vocabulary split.
	 */
	private static List<Token> tokens(String text, Vocabulary vocabulary) {
		List<Token> tokens = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		boolean glued = false;
		boolean touching = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			boolean decimalPoint = c == '.' && i > 0 && i + 1 < text.length() && Character.isDigit(text.charAt(i - 1))
					&& Character.isDigit(text.charAt(i + 1));
			if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || decimalPoint) {
				if (current.isEmpty()) {
					glued = touching;
				}
				current.append(c);
				touching = true;
				continue;
			}
			if (!current.isEmpty()) {
				add(tokens, current.toString(), glued, vocabulary);
				current.setLength(0);
			}
			if (c == '+' || c == '/') {
				tokens.add(new Token(String.valueOf(c), touching));
				touching = true;
			} else {
				touching = false;
			}
		}
		if (!current.isEmpty()) {
			add(tokens, current.toString(), glued, vocabulary);
		}
		return tokens;
	}

	private static void add(List<Token> tokens, String word, boolean glued, Vocabulary vocabulary) {
		int start = 0;
		boolean first = true;
		for (int i = 1; i <= word.length(); i++) {
			boolean split = i == word.length()
					|| (Character.isLetter(word.charAt(i - 1)) && Character.isDigit(word.charAt(i)));
			if (split) {
				addWord(tokens, word.substring(start, i), first ? glued : true, vocabulary);
				start = i;
				first = false;
			}
		}
	}

	/**
	 * Add a word, apart from the shades and generic words glued after its digits: {@code 17ULTRANOIR} is
	 * {@code 17ULTRA} then {@code NOIR}, {@code 10ANDROID} is {@code 10} then {@code ANDROID}.
	 */
	private static void addWord(List<Token> tokens, String word, boolean glued, Vocabulary vocabulary) {
		List<List<String>> after = new ArrayList<>();
		String rest = word;
		List<String> found = vocabulary == null ? null : gluedWords(rest, vocabulary);
		while (found != null) {
			after.addFirst(found);
			rest = rest.substring(0, rest.length() - String.join("", found).length());
			found = gluedWords(rest, vocabulary);
		}
		addNumber(tokens, rest, glued, vocabulary);
		after.stream().flatMap(List::stream).forEach(text -> tokens.add(new Token(text, true)));
	}

	/** The longest phrase of {@code gluedWords} that ends a word starting with a digit; {@code null} without one. */
	private static List<String> gluedWords(String word, Vocabulary vocabulary) {
		if (!Character.isDigit(word.charAt(0)) || Character.isDigit(word.charAt(word.length() - 1))) {
			return null;
		}
		return vocabulary.gluedWords().entrySet().stream()
				.filter(entry -> word.length() > entry.getKey().length() && word.endsWith(entry.getKey()))
				.max(Comparator.comparingInt(entry -> entry.getKey().length())).map(Map.Entry::getValue).orElse(null);
	}

	/**
	 * Words with the brand or an optional family word split from the letters glued after it, when they start a name:
	 * {@code GALAXYS25} is {@code GALAXY} then {@code S25}, {@code REDMINOTE15} is {@code REDMI} then {@code NOTE15}.
	 */
	private static List<Token> withoutGluedFamily(List<Token> tokens, String brand, Vocabulary vocabulary) {
		List<String> families = new ArrayList<>(vocabulary.optional().getOrDefault(brand, List.of()).stream()
				.filter(words -> words.size() == 1).map(List::getFirst).toList());
		families.add(brand);
		List<Token> split = new ArrayList<>();
		for (int i = 0; i < tokens.size(); i++) {
			Token token = tokens.get(i);
			boolean startsName = i + 1 < tokens.size() && tokens.get(i + 1).glued()
					&& Character.isDigit(tokens.get(i + 1).text().charAt(0));
			String family = !startsName ? null
					: families.stream().filter(word -> word.length() >= MIN_GLUED_WORD
							&& token.text().length() > word.length() && token.text().startsWith(word)).findFirst()
							.orElse(null);
			if (family == null) {
				split.add(token);
			} else {
				split.add(new Token(family, token.glued()));
				split.add(new Token(token.text().substring(family.length()), true));
			}
		}
		return split;
	}

	private static void addNumber(List<Token> tokens, String word, boolean glued, Vocabulary vocabulary) {
		Matcher matcher = NUMBER_AND_LETTERS.matcher(word);
		if (vocabulary != null && matcher.matches() && !vocabulary.networks().contains(word)
				&& (vocabulary.capacityUnits().containsKey(matcher.group(2))
						|| vocabulary.measureUnits().contains(matcher.group(2)))) {
			tokens.add(new Token(matcher.group(1), glued));
			tokens.add(new Token(matcher.group(2), true));
		} else {
			tokens.add(new Token(word, glued));
		}
	}

	/** Index after the brand words, -1 when the title does not give the brand. */
	private static int afterBrand(List<Token> tokens, String brand) {
		if (StringUtils.isEmpty(brand)) {
			return -1;
		}
		for (int i = 0; i < tokens.size(); i++) {
			StringBuilder joined = new StringBuilder();
			for (int j = i; j < tokens.size() && joined.length() < brand.length(); j++) {
				joined.append(tokens.get(j).text());
				if (joined.toString().equals(brand)) {
					return j + 1;
				}
			}
		}
		return -1;
	}

	private static boolean isOptional(Token token) {
		return token.text().startsWith(OPTIONAL_MARK);
	}

	/**
	 * The name words from {@code from}: generic words, the brand, optional family words and measures are skipped, then
	 * the name runs up to its first word with a digit and takes the suffixes. {@code null} when the title gives none.
	 */
	private static Name readName(List<Token> tokens, int from, String brand, Vocabulary vocabulary) {
		List<List<String>> optional = vocabulary.optional().getOrDefault(brand, List.of());
		List<List<String>> kept = vocabulary.kept().getOrDefault(brand, List.of());
		List<String> brandWord = List.of(brand);
		List<Token> name = new ArrayList<>();
		int i = from;
		while (i < tokens.size()) {
			Token token = tokens.get(i);
			if (matchLength(tokens, i, kept) > 0) {
				break;
			}
			int skipped = Math.max(matchLength(tokens, i, vocabulary.generic()), matchLength(tokens, i, List.of(brandWord)));
			int family = matchLength(tokens, i, optional);
			if (family > 0) {
				for (int j = i; j < i + family; j++) {
					name.add(new Token(OPTIONAL_MARK + tokens.get(j).text(), tokens.get(j).glued()));
				}
				i += family;
			} else if (skipped > 0) {
				i += skipped;
			} else if (vocabulary.networks().contains(token.text()) || "+".equals(token.text())
					|| "/".equals(token.text())) {
				i++;
			} else if (measureAt(tokens, i, vocabulary)) {
				i += 2;
			} else {
				break;
			}
		}
		int letterWords = 0;
		boolean digit = false;
		while (i < tokens.size() && !digit) {
			int keptLength = matchLength(tokens, i, kept);
			if (keptLength > 0) {
				name.addAll(tokens.subList(i, i + keptLength));
				letterWords += keptLength;
				i += keptLength;
				continue;
			}
			Token token = tokens.get(i);
			if (vocabulary.networks().contains(token.text()) || measureAt(tokens, i, vocabulary)
					|| token.text().contains(".") || "+".equals(token.text()) || "/".equals(token.text())
					|| matchLength(tokens, i, vocabulary.generic()) > 0) {
				return null;
			}
			name.add(token);
			digit = token.text().chars().anyMatch(Character::isDigit);
			if (!digit && ++letterWords > MAX_LETTER_WORDS) {
				return null;
			}
			i++;
		}
		if (!digit) {
			return null;
		}
		while (true) {
			// "Reno15 5G FS": the suffix may come after the network word
			int next = afterNetworks(tokens, i, vocabulary);
			// "S25 5G+coque": a "+" glued to the network word is not the one of "S25+"
			boolean plusOfNetwork = next > i && next < tokens.size() && "+".equals(tokens.get(next).text());
			if (plusOfNetwork || !suffixAt(tokens, next, vocabulary)) {
				return new Name(name, i);
			}
			name.add(tokens.get(next));
			i = next + 1;
		}
	}

	/** A suffix of a name, unless it starts a colour phrase ({@code Realme 16 Air White}). */
	private static boolean suffixAt(List<Token> tokens, int i, Vocabulary vocabulary) {
		if (i >= tokens.size() || !vocabulary.suffixes().contains(tokens.get(i).text())
				|| ("+".equals(tokens.get(i).text()) && !tokens.get(i).glued())) {
			return false;
		}
		return shadeAt(tokens, i, vocabulary) == null;
	}

	/** A number followed by a unit: a measure, never a name. */
	private static boolean measureAt(List<Token> tokens, int i, Vocabulary vocabulary) {
		if (i + 1 >= tokens.size() || !NUMBER.matcher(tokens.get(i).text()).matches()) {
			return false;
		}
		String unit = tokens.get(i + 1).text();
		return vocabulary.measureUnits().contains(unit) || vocabulary.capacityUnits().containsKey(unit);
	}

	private static String display(List<Token> name) {
		StringBuilder written = new StringBuilder();
		for (Token token : name) {
			String text = isOptional(token) ? token.text().substring(1) : token.text();
			if (!written.isEmpty() && !token.glued()) {
				written.append(' ');
			}
			written.append(text);
		}
		return written.toString();
	}

	/** Length of the longest phrase that starts at {@code i}, 0 without one. */
	private static int matchLength(List<Token> tokens, int i, List<List<String>> phrases) {
		for (List<String> phrase : phrases) {
			if (startsWith(tokens, i, phrase)) {
				return phrase.size();
			}
		}
		return 0;
	}

	private static boolean startsWith(List<Token> tokens, int i, List<String> phrase) {
		if (i < 0 || i + phrase.size() > tokens.size()) {
			return false;
		}
		for (int j = 0; j < phrase.size(); j++) {
			if (!phrase.get(j).equals(tokens.get(i + j).text())) {
				return false;
			}
		}
		return true;
	}

	/** Whether a phrase ends at one of the words from {@code from} to {@code to} included. */
	private static boolean endsWithin(List<Token> tokens, int from, int to, List<List<String>> phrases) {
		for (int end = Math.max(0, from); end <= to; end++) {
			for (List<String> phrase : phrases) {
				if (startsWith(tokens, end - phrase.size() + 1, phrase)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * Storages and memories of a title. Card limits and virtual memories are left out; {@code 8 + 256} and
	 * {@code 8/256} give memory then storage, as {@code 16Go/512}; a capacity next to a memory word is
	 * a memory; of several capacities, the ones up to the largest memory and smaller than the largest capacity are
	 * memories. A capacity that can be no storage is never one: it is a memory up to the largest memory, an extended
	 * memory up to the largest extended one ({@code 36 Go}, {@code 12 + 24 Go}), and says nothing above
	 * ({@code Android 1524GB}).
	 */
	private static void capacities(List<Token> tokens, Vocabulary vocabulary, Set<Double> storages,
			Set<Double> memories, Set<Double> extended) {
		List<Capacity> read = new ArrayList<>();
		for (int i = 0; i < tokens.size(); i++) {
			if (!NUMBER.matcher(tokens.get(i).text()).matches()) {
				continue;
			}
			Double factor = i + 1 < tokens.size() ? vocabulary.capacityUnits().get(tokens.get(i + 1).text()) : null;
			double value = Double.parseDouble(tokens.get(i).text());
			if (factor != null) {
				read.add(new Capacity(capacity(value * factor), i, i + 2, false));
			} else if ((isNumberAt(tokens, i + 2) && isPairSeparator(tokens.get(i + 1)))
					|| (isNumberAt(tokens, i - 2) && isPairSeparator(tokens.get(i - 1)))
					|| (isNumberAt(tokens, i - 3) && isPairSeparator(tokens.get(i - 1))
							&& vocabulary.capacityUnits().containsKey(tokens.get(i - 2).text())
							&& !measureAt(tokens, i, vocabulary))) {
				// "8+256 Go", "8/256", "16Go/512": a value without unit next to another one
				read.add(new Capacity(capacity(value), i, i + 1, true));
			}
		}
		List<Capacity> kept = new ArrayList<>();
		for (Capacity capacity : read) {
			boolean card = endsWithin(tokens, capacity.start() - CARD_WINDOW, capacity.start() - 1,
					vocabulary.cardWords());
			boolean virtual = false;
			for (int j = capacity.end(); j < capacity.end() + VIRTUAL_WINDOW && !virtual; j++) {
				virtual = matchLength(tokens, j, vocabulary.virtualWords()) > 0;
			}
			if (!card && !virtual) {
				kept.add(capacity);
			}
		}
		List<Capacity> standalone = new ArrayList<>();
		Set<Capacity> paired = new HashSet<>();
		for (int k = 0; k < kept.size(); k++) {
			Capacity capacity = kept.get(k);
			if (paired.contains(capacity)) {
				continue;
			}
			Capacity next = k + 1 < kept.size() ? kept.get(k + 1) : null;
			if (isExtendedMemory(tokens, capacity, next, k + 2 < kept.size() ? kept.get(k + 2) : null, vocabulary)) {
				memories.add(capacity.value());
				extended.add(capacity(capacity.value() + next.value()));
				paired.add(next);
			} else if (next != null && next.start() == capacity.end() + 1 && isPairSeparator(tokens.get(capacity.end()))
					&& capacity.value() <= vocabulary.maxMemory() && capacity.value() < next.value()
					&& vocabulary.isStorage(next.value()) && (!next.bare() || vocabulary.plausible().contains(next.value()))) {
				memories.add(capacity.value());
				storages.add(next.value());
				paired.add(next);
			} else if (capacity.bare()) {
				// A bare value that is not a memory of a pair says nothing
				continue;
			} else if (matchLength(tokens, capacity.end(), vocabulary.memoryWords()) > 0
					|| (endsWithin(tokens, capacity.start() - 1, capacity.start() - 1, vocabulary.memoryWords())
							&& kept.stream().noneMatch(other -> other.end() == capacity.start() - 1))) {
				addMemory(capacity.value(), vocabulary, memories, extended);
			} else {
				standalone.add(capacity);
			}
		}
		double largest = standalone.stream().mapToDouble(Capacity::value).max().orElse(0);
		boolean several = standalone.stream().map(Capacity::value).distinct().count() > 1;
		for (Capacity capacity : standalone) {
			double value = capacity.value();
			boolean smaller = several && value < largest && value <= vocabulary.maxMemory();
			if (vocabulary.isStorage(value) && !smaller) {
				storages.add(value);
			} else {
				addMemory(value, vocabulary, memories, extended);
			}
		}
	}

	/**
	 * Whether two capacities are a memory and its virtual part: {@code 12 + 24 Go}, where the second one is no storage
	 * step, or {@code 16 + 32} before a storage ({@code (16+32)Go + 512Go}).
	 */
	private static boolean isExtendedMemory(List<Token> tokens, Capacity memory, Capacity virtual, Capacity after,
			Vocabulary vocabulary) {
		if (!isAdded(tokens, memory, virtual) || memory.value() > vocabulary.maxMemory()
				|| memory.value() > virtual.value()
				|| memory.value() + virtual.value() > vocabulary.maxExtendedMemory()) {
			return false;
		}
		boolean beforeStorage = isAdded(tokens, virtual, after) && !after.bare() && after.value() > virtual.value()
				&& vocabulary.isStorage(after.value());
		return beforeStorage || !virtual.bare() && !vocabulary.isStorage(virtual.value());
	}

	/** Whether only a {@code +} is between two capacities. */
	private static boolean isAdded(List<Token> tokens, Capacity first, Capacity second) {
		return second != null && second.start() == first.end() + 1 && "+".equals(tokens.get(first.end()).text());
	}

	/** Add a capacity that is not a storage: a memory, an extended one, or nothing when it is too large for both. */
	private static void addMemory(double value, Vocabulary vocabulary, Set<Double> memories, Set<Double> extended) {
		if (value > vocabulary.maxMemory() && value <= vocabulary.maxExtendedMemory()) {
			extended.add(value);
		} else if (value <= vocabulary.maxMemory() || vocabulary.isStorage(value)) {
			memories.add(value);
		}
	}

	private static boolean isNumberAt(List<Token> tokens, int i) {
		return i >= 0 && i < tokens.size() && NUMBER.matcher(tokens.get(i).text()).matches();
	}

	private static boolean isPairSeparator(Token token) {
		return "+".equals(token.text()) || "/".equals(token.text());
	}

	/** The longest colour phrase that starts at {@code i}, {@code null} without one. */
	private static Shade shadeAt(List<Token> tokens, int i, Vocabulary vocabulary) {
		return vocabulary.shades().stream().filter(shade -> startsWith(tokens, i, shade.words())).findFirst()
				.orElse(null);
	}

	/** Colour phrases of the title, the longest at each place. */
	private static Set<String> shades(List<Token> tokens, Vocabulary vocabulary) {
		Set<String> found = new LinkedHashSet<>();
		int i = 0;
		while (i < tokens.size()) {
			Shade match = shadeAt(tokens, i, vocabulary);
			if (match == null) {
				i++;
			} else {
				found.add(match.phrase());
				i += match.words().size();
			}
		}
		return found;
	}
}
