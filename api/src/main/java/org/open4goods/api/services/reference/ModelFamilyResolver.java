package org.open4goods.api.services.reference;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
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
 * brand whose series names appear in the texts. Each text gives at most one key. {@link #compatible(String, String)
 * Compatible} keys count together ({@code X1605V}, {@code X1605VA}): the group cited by most texts wins, then its most
 * cited key, the shortest when the most cited keys are compatible. The texts of one product name one model, so a key
 * that another key completes word by word ({@code ELITEBOOK 840} for {@code ELITEBOOK 840 G6}) is never elected: its
 * votes go to each group of the keys that complete it. Two groups cited as often, or most cited keys of one group that
 * are not compatible ({@code FA608UMI}, {@code FA608UP}), give {@link Outcome#AMBIGUOUS}. Never throws.
 */
public class ModelFamilyResolver {

	private static final Pattern NOT_LETTER_OR_DIGIT = Pattern.compile("[^A-Z0-9]+");

	private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");

	/** A plus sign closing a number or a generation ("ThinkBook 14 G4+ IAP", "14+"), not "A+" nor "16+512". */
	private static final Pattern PLUS_AFTER_DIGIT = Pattern.compile("(?<=[0-9])\\+(?![A-Z0-9])");

	private static final Pattern APPLE_MARKERS = Pattern.compile("\\b(?:MACBOOK|IMAC)\\b");

	/**
	 * Processors that a ThinkPad or a ZBook key leaves out, read in titles ("Ryzen 7", "X Elite X1E-78-100",
	 * "Core Ultra 7") or in the processor column of a registry ({@code AMD}, {@code Qualcomm}, {@code Intel}). Not a
	 * bare "Core" (8-core Ryzen) nor "Ultra" (ZBook Ultra, AMD).
	 */
	private static final Map<String, Pattern> PROCESSORS = Map.of(
			"AMD", Pattern.compile("\\b(?:AMD|RYZEN)\\b"),
			"SNAPDRAGON", Pattern.compile("\\b(?:SNAPDRAGON|QUALCOMM|X ELITE|X PLUS|X1E|X1P)\\b"),
			"INTEL", Pattern.compile("\\b(?:INTEL|CORE (?:I[3579]|ULTRA|[3579])|I[3579]|ULTRA [579]|CELERON|PENTIUM|XEON)\\b"));

	private static final Pattern HP_SERIES = Pattern.compile("^(?:ELITEBOOK|PROBOOK|ZBOOK)\\b");

	/**
	 * HP AMD mark after the generation ("ZBook Power 16 inch G11 A"), read for HP keys only: a ThinkPad title writes
	 * "G4 A+" for a refurbished grade.
	 */
	private static final Pattern HP_AMD_MARK = Pattern.compile("\\bG[0-9]{1,2} A\\b");

	/** HP keys whose number is a size and whose generation has no processor letter ({@code ZBOOK POWER 16 G11}). */
	private static final Pattern HP_PROCESSOR_LEFT_OUT = Pattern
			.compile("^(?:ELITEBOOK|PROBOOK|ZBOOK)(?: [A-Z0-9]+)? [0-9]{1,2}[A-Z]? G[0-9]{1,2}$");

	/** Screen size after the generation of a one-digit HP series ("EliteBook 8 G1i 14 inch"), not a memory size. */
	private static final Pattern HP_SERIES_SIZE = Pattern.compile("\\b(?:ELITEBOOK|PROBOOK|ZBOOK)(?: [A-Z0-9]+)? [0-9]"
			+ " G[0-9]{1,2}[A-Z]{0,2} (1[0-8])\\b(?! (?:GO|GB|TO|TB|RAM)\\b)");

	/**
	 * Screen size a merchant writes with its unit ({@code 14"}, {@code 14 pouces}, {@code 14 inch}, {@code 13,3"}),
	 * decimals included, read in the raw title: normalisation drops the quote, so a bare number ({@code 16 Go},
	 * {@code 14p}) is never a size here.
	 */
	private static final Pattern WRITTEN_SCREEN_SIZE = Pattern.compile(
			"(?<![0-9A-Za-z.,])(1[0-9](?:[.,][0-9])?) ?(?:[\"\u201d\u2033]|''|-?inch(?:es)?\\b|pouces?\\b|po\\b)",
			Pattern.CASE_INSENSITIVE);

	/** A title about an accessory ("Sacoche HP Prelude 14\""): its size is the one of the laptop it carries. */
	private static final Pattern ACCESSORY = Pattern.compile("\\b(?:sacoches?|housses?|sacs?|sacs? [a\u00e0] dos|backpacks?|"
			+ "[e\u00e9]tuis?|pochettes?|mallettes?|sleeves?|bags?|cases?|filtres? de confidentialit[e\u00e9]|"
			+ "privacy filters?|protections? [e\u00e9]crans?|prot[e\u00e8]ge[- ][e\u00e9]crans?|screen protectors?)\\b",
			Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);

	/** Series names their makers write with two capitals; other words of letters only get one. */
	private static final Map<String, String> SERIES_NAMES = Map.of("THINKPAD", "ThinkPad", "THINKBOOK", "ThinkBook",
			"IDEAPAD", "IdeaPad", "ELITEBOOK", "EliteBook", "PROBOOK", "ProBook", "ZBOOK", "ZBook");

	/** Words of three letters at most that are words, not codes ({@code LOQ}, {@code XPS}, {@code IRL}, {@code TCO}). */
	private static final Map<String, String> SHORT_WORDS = Map.of("GEN", "Gen", "PRO", "Pro");

	private static final Pattern PLUS_WORD = Pattern.compile("(?<=[0-9])PLUS$");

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
	 * Normalisation shared by registry values and titles: no diacritics, upper case, a plus sign closing a number written
	 * {@code PLUS} ({@code G4PLUS}: the ThinkBook 14 G4+ is another model than the G4), each other run of characters
	 * other than letters and digits (spaces, dashes, symbols) replaced by one space.
	 *
	 * @param text text, may be {@code null}
	 * @return normalised text, empty for {@code null}
	 */
	public static String normalize(String text) {
		String plain = text == null ? "" : DIACRITICS.matcher(Normalizer.normalize(text, Normalizer.Form.NFKD)).replaceAll("");
		String plus = PLUS_AFTER_DIGIT.matcher(plain.toUpperCase(Locale.ROOT)).replaceAll("PLUS");
		return NOT_LETTER_OR_DIGIT.matcher(plus).replaceAll(" ").strip();
	}

	/**
	 * The family key as a model is written ({@code ThinkPad T14 Gen 3} for {@code THINKPAD T14 GEN 3}), for the model of
	 * a product that has no other (GOU-4688): series names in their makers' case, other words of letters with one
	 * capital ({@code Latitude}, {@code Carbon}, {@code Gen}) but the codes of three letters at most ({@code LOQ},
	 * {@code XPS}, {@code IRL}), {@code 2IN1} as {@code 2-in-1}, a plus closing a number as {@code +} ({@code G4+}).
	 * Codes with a digit stay in capitals ({@code X1605VA}, {@code G11}). {@link #normalize(String)} gives the key back.
	 *
	 * @param family family key, may be {@code null}
	 * @return the readable family, {@code null} for {@code null}
	 */
	public static String displayName(String family) {
		if (family == null) {
			return null;
		}
		return Arrays.stream(family.split(" ")).filter(word -> !word.isEmpty()).map(ModelFamilyResolver::displayWord)
				.collect(Collectors.joining(" "));
	}

	private static String displayWord(String word) {
		if ("2IN1".equals(word)) {
			return "2-in-1";
		}
		if (word.chars().anyMatch(Character::isDigit)) {
			return PLUS_WORD.matcher(word).replaceFirst("+");
		}
		if (SERIES_NAMES.containsKey(word)) {
			return SERIES_NAMES.get(word);
		}
		if (word.length() <= 3) {
			return SHORT_WORDS.getOrDefault(word, word);
		}
		return word.charAt(0) + word.substring(1).toLowerCase(Locale.ROOT);
	}

	/**
	 * Whether two family keys can name the same family, the base of the P0-12 link of a registry token to a product,
	 * which also compares their {@link #variants variant words}. A key of one code ({@code FA608}, {@code X1605VA}) is
	 * compatible with a code it starts, or that starts it, when the longer code goes on with a letter: the processor
	 * and graphics letters are added at the end, a digit makes another number ({@code S410} and {@code S4100VA} are
	 * two models). A key of several words ({@code THINKPAD T14 GEN 3}) is compatible with the same key only: a key
	 * without generation or variant ({@code THINKPAD T14}, {@code LATITUDE 7310}) names no single model, so it goes
	 * neither with {@code THINKPAD T14 GEN 3} nor with {@code LATITUDE 7310 2IN1}, and {@code ELITEBOOK 840 G1} not
	 * with {@code ELITEBOOK 840 G10}.
	 *
	 * @param a family key, may be {@code null}
	 * @param b family key, may be {@code null}
	 * @return {@code true} when both are set and compatible, in either order
	 */
	public static boolean compatible(String a, String b) {
		if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
			return false;
		}
		String shorter = a.length() <= b.length() ? a : b;
		String longer = shorter == a ? b : a;
		if (longer.equals(shorter)) {
			return true;
		}
		return longer.indexOf(' ') < 0 && longer.startsWith(shorter)
				&& Character.isLetter(longer.charAt(shorter.length()));
	}

	/**
	 * Variant words that a family key leaves out, read anywhere in the texts: the processor of a ThinkPad, or of an HP
	 * key whose number is a size ({@code ZBOOK POWER 16 G11}): {@code AMD}, {@code INTEL} or {@code SNAPDRAGON}; and
	 * the screen size written after the generation of a one-digit HP series ({@code 14} for "EliteBook 8 G1i 14 inch",
	 * where {@code 840} tells the size). Codes carry their variant (processor letter of ASUS, last digit of a Dell
	 * code), HP numbers and generation letters their processor ({@code 845}, {@code G1I}): none. P0-12 links a registry
	 * record to a product when both write the same variant words and {@link #processorKnown know their processor}; the
	 * one tolerance is the screen size of an HP series ({@link #writtenScreenSizes}, see
	 * {@link ReferenceMatcher#matchFamily}).
	 *
	 * @param family family key of the texts
	 * @param texts  texts the key was read from
	 * @return the variant words, empty when none
	 */
	public static Set<String> variants(String family, Collection<String> texts) {
		Set<String> variants = new TreeSet<>();
		List<String> normalized = texts.stream().map(ModelFamilyResolver::normalize).toList();
		boolean hp = HP_SERIES.matcher(family).find();
		if (leavesProcessorOut(family)) {
			PROCESSORS.forEach((processor, pattern) -> normalized.stream()
					.filter(text -> pattern.matcher(text).find()).findAny().ifPresent(text -> variants.add(processor)));
			if (hp && normalized.stream().anyMatch(text -> HP_AMD_MARK.matcher(text).find())) {
				variants.add("AMD");
			}
		}
		if (hp) {
			normalized.forEach(text -> HP_SERIES_SIZE.matcher(text).results().forEach(size -> variants.add(size.group(1))));
		}
		return variants;
	}

	/**
	 * The screen sizes the raw texts write with a unit ({@code 14"}, {@code 16 pouces}), for the HP series whose key
	 * has no size ({@code ELITEBOOK 6 G1Q}) while the registry names write it ("EliteBook 6 G1q 14 inch"): the size
	 * of a product is the one its titles write, never one deduced from the registry. The value is exact ({@code 14.5"}
	 * is not 14, {@code 13,3"} is {@code 13.3}); titles about an accessory (sacoche, housse, sleeve...) are not read.
	 * Several sizes give a set of several, which links nothing.
	 *
	 * @param texts model then offer titles of a product, not normalised
	 * @return the sizes written, empty when none
	 */
	public static Set<String> writtenScreenSizes(Collection<String> texts) {
		Set<String> sizes = new TreeSet<>();
		texts.stream().filter(text -> text != null && !ACCESSORY.matcher(text).find()).forEach(text -> WRITTEN_SCREEN_SIZE
				.matcher(text).results().forEach(size -> sizes.add(size.group(1).replace(',', '.').replaceFirst("\\.0$", ""))));
		return sizes;
	}

	/** @return {@code true} for the key of an HP business series ({@code ELITEBOOK 840 G6}) */
	public static boolean isHpSeries(String family) {
		return family != null && HP_SERIES.matcher(family).find();
	}

	/**
	 * Whether the variant words of a key tell its processor: always for a key that carries it, one processor read
	 * otherwise ({@link #variants}). A name without processor word is not read as Intel: ENERGY STAR leaves "AMD" out
	 * of most AMD ThinkPads (21QJ is "ThinkPad T14 Gen 6"), so a registry gives its processor column beside the names.
	 *
	 * @param family   family key
	 * @param variants its {@link #variants}
	 * @return {@code false} when P0-12 must not link the key, its processor being unknown or contradictory
	 */
	public static boolean processorKnown(String family, Set<String> variants) {
		return !leavesProcessorOut(family) || variants.stream().filter(PROCESSORS::containsKey).count() == 1;
	}

	private static boolean leavesProcessorOut(String family) {
		return family.startsWith("THINKPAD ") || HP_PROCESSOR_LEFT_OUT.matcher(family).matches();
	}

	/**
	 * @param brand declared brand (catalogue brand or registry manufacturer), may be {@code null}
	 * @param texts model then offer titles of a product, or model values of a registry record; blank ones are ignored
	 * @return the family key, or the reason why there is none
	 */
	public ModelFamilyResolution resolve(String brand, Collection<String> texts) {
		return resolve(brand, texts, true);
	}

	/**
	 * {@link #resolve(String, Collection)} with the rule of the declared brand only: a brand that names no rule
	 * (merchant, other maker) gives {@link Outcome#UNSUPPORTED_BRAND}, never the rule of the series names read in the
	 * texts ("Zenbook" in an ACER title). P0-12 links with it, so that the brand compared is the declared one.
	 *
	 * @param brand declared brand, may be {@code null}
	 * @param texts as for {@link #resolve(String, Collection)}
	 * @return the family key, or the reason why there is none
	 */
	public ModelFamilyResolution resolveDeclared(String brand, Collection<String> texts) {
		return resolve(brand, texts, false);
	}

	/**
	 * The models a registry record lists, for a {@link ModelFamilyRule#listed() listed} rule: TCO writes the codes of
	 * one certificate in one value ({@code NP760XJG, NP764XJG, ..., NP764BJG}), and a value gives one key, its first
	 * code. Each value is split on its commas, blank parts dropped; P0-12 links the record by each of them
	 * ({@link ReferenceMatcher#matchFamily}).
	 *
	 * @param brand declared brand, may be {@code null}
	 * @param texts model values of a registry record
	 * @return the listed models, empty when the rule of the declared brand is not listed or when no value holds a comma
	 */
	public List<String> listedModels(String brand, Collection<String> texts) {
		String normalizedBrand = normalize(brand);
		boolean listed = rules.stream().filter(rule -> rule.names(normalizedBrand)).findFirst()
				.map(ModelFamilyRule::listed).orElse(false);
		if (!listed || texts == null || texts.stream().noneMatch(text -> text != null && text.indexOf(',') >= 0)) {
			return List.of();
		}
		return texts.stream().filter(Objects::nonNull).flatMap(text -> Arrays.stream(text.split(","))).map(String::strip)
				.filter(text -> !text.isEmpty()).distinct().toList();
	}

	/**
	 * The machine types that texts write, for the rule of the declared brand ({@link ModelFamilyRule#machineType}):
	 * several machine types share a family key ({@code 21U2}, {@code 21T9} and {@code 21SX} are a
	 * {@code THINKPAD E14 GEN 7}) and a registry may certify each of them ({@link ReferenceMatcher#matchFamily}).
	 *
	 * @param brand declared brand, may be {@code null}
	 * @param texts model then offer titles of a product, or model values of a registry record
	 * @return the machine types, empty when the rule has none or the texts write none
	 */
	public Set<String> machineTypes(String brand, Collection<String> texts) {
		String normalizedBrand = normalize(brand);
		Optional<ModelFamilyRule> rule = rules.stream().filter(candidate -> candidate.names(normalizedBrand)).findFirst();
		if (rule.isEmpty() || texts == null) {
			return Set.of();
		}
		return texts.stream().filter(Objects::nonNull).map(ModelFamilyResolver::normalize)
				.flatMap(text -> rule.get().machineTypes(text).stream()).collect(Collectors.toCollection(TreeSet::new));
	}

	private ModelFamilyResolution resolve(String brand, Collection<String> texts, boolean borrowMarkers) {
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
		List<ModelFamilyRule> candidates = declared.map(List::of).orElseGet(() -> !borrowMarkers ? List.of()
				: rules.stream().filter(rule -> normalized.stream().anyMatch(rule::recognises)).toList());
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

	/**
	 * The most cited key of the group cited by most texts; empty when two groups tie, or when the most cited keys of the
	 * winning group are not all compatible. Keys completed by another key only add their votes to the groups of the keys
	 * completing them.
	 */
	private static Optional<String> elect(List<String> keys) {
		Map<String, Long> votes = keys.stream().collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
		List<String> completed = votes.keySet().stream()
				.filter(key -> votes.keySet().stream().anyMatch(other -> completes(other, key))).toList();
		Map<String, List<String>> groups = new LinkedHashMap<>();
		votes.keySet().stream().filter(key -> !completed.contains(key))
				.sorted(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()))
				.forEach(key -> groups.keySet().stream().filter(root -> compatible(root, key)).findFirst().ifPresentOrElse(
						root -> groups.get(root).add(key), () -> groups.put(key, new ArrayList<>(List.of(key)))));
		Map<String, Long> groupVotes = groups.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
				entry -> entry.getValue().stream().mapToLong(votes::get).sum() + completed.stream()
						.filter(key -> entry.getValue().stream().anyMatch(member -> completes(member, key)))
						.mapToLong(votes::get).sum()));
		long best = groupVotes.values().stream().mapToLong(Long::longValue).max().orElse(0);
		List<String> winners = groupVotes.keySet().stream().filter(root -> groupVotes.get(root) == best).toList();
		if (winners.size() != 1) {
			return Optional.empty();
		}
		List<String> group = groups.get(winners.getFirst());
		long top = group.stream().mapToLong(votes::get).max().orElse(0);
		List<String> mostCited = group.stream().filter(key -> votes.get(key) == top)
				.sorted(Comparator.comparingInt(String::length)).toList();
		boolean allCompatible = mostCited.stream()
				.allMatch(key -> mostCited.stream().allMatch(other -> compatible(key, other)));
		return allCompatible ? Optional.of(mostCited.getFirst()) : Optional.empty();
	}

	/**
	 * Whether {@code precise} completes {@code key} word by word ({@code THINKBOOK 16 G8 IRL} completes
	 * {@code THINKBOOK 16 G8}): only for the texts of one product, never to link a registry token, see
	 * {@link #compatible(String, String)}.
	 */
	private static boolean completes(String precise, String key) {
		return precise.startsWith(key + " ");
	}
}
