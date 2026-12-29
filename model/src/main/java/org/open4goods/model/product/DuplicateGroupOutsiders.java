package org.open4goods.model.product;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.price.AggregatedPrice;

/**
 * Finds, among pages that share a group key, those that sell something else than the product of the group (GOU-5381).
 * The key only reads the referential {@code MODEL}, which can be wrong: this class reads the offer titles
 * ({@link Product#getOfferNames()}), the price and the GTIN.
 *
 * <ul>
 * <li><b>Bundle</b>: a quarter of the titles sell several products (pack, set, or a second model code written after
 * the first one: "EH6427 + CERAN60").</li>
 * <li><b>Other product</b>: more titles carry another model code than the code of the group. When the model ends with
 * the finish code shared by a whole range (VALBERG "SBS 532 F X625C"), the code read is the designation written
 * before it, and the finish code alone names nothing.</li>
 * <li><b>Not an appliance</b>: see {@link #notAppliances}.</li>
 * </ul>
 *
 * <p>A page without title, or whose titles carry no model code, stays in its group. A price alone never separates two
 * pages: a refurbished product is much cheaper than the new one.</p>
 */
final class DuplicateGroupOutsiders {

	private static final Pattern NOT_ALPHANUMERIC = Pattern.compile("[^A-Z0-9]+");
	private static final Pattern MODEL_SUFFIX = Pattern.compile("[/.#]");
	/** Finish code of a distributor brand, shared by every model of a range: {@code X625C}, {@code WAD929C}. */
	private static final Pattern FINISH_CODE = Pattern.compile("[A-Z]{1,4}\\d{3}[A-Z]");
	/** Distributor article number, written before the model. */
	private static final Pattern ARTICLE_NUMBER = Pattern.compile("\\d{6,}");
	/** Manufacturer product number, written after the model. */
	private static final Pattern PRODUCT_NUMBER = Pattern.compile("\\d{8,}");
	private static final Pattern DIGIT = Pattern.compile("\\d");
	private static final Pattern LETTER = Pattern.compile("[A-Z]");
	private static final Pattern TWO_DIGITS = Pattern.compile("\\d{2}");
	/** Units that cannot be the letters of a designation, unlike the {@code L} of "CNF 443 L". */
	private static final String UNITS = "KG|CM|MM|DB|DBA|HZ|TRS?|RPM|KWH|GO|GB|TO|MIN|TRMIN|TOURS|LITRES?|POUCES?|INCH"
			+ "|CVTS|COUVERTS|COUV|SETS?|PROGRAMMES?|ANS";
	private static final Pattern MEASURE = Pattern.compile("\\d+(?:" + UNITS + ")");
	/** A volume or a power, when no designation is written before it. */
	private static final Pattern VOLUME_OR_POWER = Pattern.compile("\\d+[LWV]");
	/** Characteristics of an appliance or a TV that look like a model code: {@code 1400TRMIN}, {@code 3840X2160}. */
	private static final Pattern CHARACTERISTIC = Pattern.compile(
			"\\d+(?:" + UNITS + "|L|W|T|V|M3H?|S\\d+DB)\\w*"
					+ "|[LHP]\\d+(?:CM|MM)?|\\d+X\\d+\\w*|\\d+[KDP]\\w{0,3}|\\d+P\\w*|\\d+E(?:ME)?|R\\d{3}A?"
					+ "|(?:HDR|HDMI|USB|DVB|WIFI|WEBOS|QLED|OLED|LED|UHD|FULLHD)\\w*|HD\\d+\\w*|H26\\d|MP[34]");
	/** Start of a TV model, its screen size in inches: {@code 85P8K}, {@code 32LJ510B}. */
	private static final Pattern SCREEN_SIZE = Pattern.compile("(?:[2-9]\\d|1[0-4]\\d)[A-Z]");
	/** TV model that starts like a characteristic: {@code 85P8L}, {@code 50V6D}, {@code 32LK500B}. */
	private static final Pattern SCREEN_CODE = Pattern.compile(
			"(?:[2-9]\\d|1[0-4]\\d)[DKLPTVW][A-Z]{0,3}\\d+[A-Z]\\w*");
	/** Specifications written in one word: {@code 24V230V}, {@code 60W220V50HZ}, {@code 20W2X10W}, {@code 55LED4K}. */
	private static final Pattern SPECIFICATIONS = Pattern.compile("(?:(?:\\d+X)?\\d+(?:" + UNITS + "|L|W|V|A|K|CH))+"
			+ "|\\w*(?:LED|LCD|UHD|HDR|HDMI|USB|CLASSE)\\w*");
	private static final Pattern SET_WORD = Pattern.compile("\\b(?:PACK|SET|ENSEMBLE|LOT)\\b(?! DE COUVERTS)");
	private static final Pattern CONNECTOR = Pattern.compile("\\+| (?:ET|AVEC|AND|MIT|UND) ");
	private static final Pattern CODE_LETTERS = Pattern.compile("[A-Z]{2,5}");
	private static final Pattern CODE_DIGITS = Pattern.compile("\\d{3,5}[A-Z]*");

	private static final int MIN_CODE_LENGTH = 5;
	private static final int MAX_CODE_WORDS = 8;
	private static final int MAX_DESIGNATION_WORDS = 5;
	/** A page is a bundle when one title out of this number, at least, is a bundle title. */
	private static final int BUNDLE_TITLES_RATIO = 4;
	/** A price under the median of the vertical divided by this number is not the price of an appliance. */
	private static final double APPLIANCE_PRICE_RATIO = 10;
	private static final int GTIN_LENGTH = 13;
	/** Digits of a GTIN-13 read as the company prefix. */
	private static final int COMPANY_PREFIX_LENGTH = 7;

	private DuplicateGroupOutsiders() {
	}

	/**
	 * Model read in the group.
	 *
	 * @param code        model without article number nor product number, letters and digits only
	 * @param finish      finish code that ends the model, {@code null} when none
	 * @param designation the code without its finish code, empty when the model is a finish code alone
	 */
	private record Model(String code, String finish, String designation) {

		static Model of(String referentialModel) {
			List<String> words = words(MODEL_SUFFIX.split(upper(referentialModel), 2)[0]);
			if (words.size() > 1 && ARTICLE_NUMBER.matcher(words.getFirst()).matches()) {
				words.removeFirst();
			}
			if (words.size() > 1 && PRODUCT_NUMBER.matcher(words.getLast()).matches()) {
				words.removeLast();
			}
			String code = String.join("", words);
			if (words.isEmpty() || !FINISH_CODE.matcher(words.getLast()).matches()) {
				return new Model(code, null, code);
			}
			return new Model(code, words.getLast(), String.join("", words.subList(0, words.size() - 1)));
		}
	}

	/**
	 * What a title says of the product.
	 *
	 * @param named whether it carries the model of the group
	 * @param codes the other model codes it carries
	 */
	private record Title(boolean named, Set<String> codes) {
	}

	/**
	 * Pages of a group that sell a bundle or another product. When no page names the model of the group, the pages that
	 * share the most widespread code stay together.
	 *
	 * @param members pages sharing a group key, sorted by id
	 * @param brand   normalised brand of the group
	 * @return the pages to take out of the group
	 */
	static Set<Product> of(List<Product> members, String brand) {
		Model model = members.stream()
				.map(member -> Model.of(member.model()))
				.min(Comparator.<Model>comparingInt(candidate -> candidate.code().length()).thenComparing(Model::code))
				.orElseThrow();
		Set<Product> outsiders = new HashSet<>();
		Map<Product, List<Title>> titlesByPage = new LinkedHashMap<>();
		for (Product member : members) {
			Collection<String> names = member.getOfferNames() == null ? List.of() : member.getOfferNames();
			long bundles = names.stream().filter(name -> isBundle(name, model.code())).count();
			if (bundles > 0 && bundles * BUNDLE_TITLES_RATIO >= names.size()) {
				outsiders.add(member);
			} else {
				titlesByPage.put(member, names.stream().map(name -> read(name, model, brand)).toList());
			}
		}

		// Another code written next to the model of the group is an alias of it (commercial and technical names)
		Set<String> aliases = new HashSet<>();
		titlesByPage.values().forEach(titles -> titles.stream().filter(Title::named)
				.forEach(title -> aliases.addAll(title.codes())));
		Map<Product, Set<String>> others = new LinkedHashMap<>();
		boolean modelNamed = false;
		for (Map.Entry<Product, List<Title>> page : titlesByPage.entrySet()) {
			int named = 0;
			int foreign = 0;
			Set<String> codes = new HashSet<>();
			for (Title title : page.getValue()) {
				if (title.named() || title.codes().stream().anyMatch(aliases::contains)) {
					named++;
				} else if (!title.codes().isEmpty()) {
					foreign++;
					codes.addAll(title.codes());
				}
			}
			if (foreign > named) {
				others.put(page.getKey(), codes);
			} else if (named > 0) {
				modelNamed = true;
			}
		}
		outsiders.addAll(others.keySet());
		if (!modelNamed) {
			outsiders.removeAll(largestCluster(others));
		}
		return outsiders;
	}

	/**
	 * Pages of a vertical that are not one of its appliances: a CD or a spare part whose GTIN was matched to an
	 * appliance, with the titles of the appliance. Two signs together: the best price is under a tenth of the median of
	 * the vertical, and no page at a normal price has the same GTIN company prefix, so that company sells no appliance
	 * there. The price alone does not separate a page.
	 *
	 * @param cohort the pages of the vertical
	 * @return the pages to leave out of the groups
	 */
	static Set<Product> notAppliances(Collection<Product> cohort) {
		double[] prices = cohort.stream().mapToDouble(DuplicateGroupOutsiders::price).filter(price -> price > 0).sorted()
				.toArray();
		if (prices.length == 0) {
			return Set.of();
		}
		double floor = prices[prices.length / 2] / APPLIANCE_PRICE_RATIO;
		Set<String> companies = new HashSet<>();
		List<Product> cheap = new ArrayList<>();
		for (Product product : cohort) {
			double price = price(product);
			if (product.getId() == null || price <= 0) {
				continue;
			}
			if (price < floor) {
				cheap.add(product);
			} else {
				companies.add(companyPrefix(product));
			}
		}
		cheap.removeIf(product -> companies.contains(companyPrefix(product)));
		return new HashSet<>(cheap);
	}

	private static double price(Product product) {
		AggregatedPrice best = product.bestPrice();
		return best == null || best.getPrice() == null ? 0 : best.getPrice();
	}

	private static String companyPrefix(Product product) {
		return StringUtils.leftPad(String.valueOf(product.getId()), GTIN_LENGTH, '0').substring(0, COMPANY_PREFIX_LENGTH);
	}

	/** The largest set of pages linked by a shared code; on a tie, the one that holds the first page. */
	private static Set<Product> largestCluster(Map<Product, Set<String>> codesByPage) {
		Map<Set<Product>, Set<String>> clusters = new LinkedHashMap<>();
		for (Map.Entry<Product, Set<String>> page : codesByPage.entrySet()) {
			Set<Product> pages = new HashSet<>(Set.of(page.getKey()));
			Set<String> codes = new HashSet<>(page.getValue());
			for (Map.Entry<Set<Product>, Set<String>> cluster : new HashMap<>(clusters).entrySet()) {
				if (cluster.getValue().stream().anyMatch(page.getValue()::contains)) {
					pages.addAll(cluster.getKey());
					codes.addAll(cluster.getValue());
					clusters.remove(cluster.getKey());
				}
			}
			clusters.put(pages, codes);
		}
		List<Product> order = List.copyOf(codesByPage.keySet());
		return clusters.keySet().stream()
				.max(Comparator.<Set<Product>>comparingInt(Set::size).thenComparing(
						pages -> pages.stream().mapToInt(order::indexOf).min().orElse(0), Comparator.reverseOrder()))
				.orElse(Set.of());
	}

	private static Title read(String name, Model model, String brand) {
		List<String> words = words(upper(name));
		if (model.finish() != null) {
			String designation = designation(words, model, brand);
			if (designation != null) {
				boolean same = !model.designation().isEmpty()
						&& (designation.startsWith(model.designation()) || model.designation().startsWith(designation));
				return new Title(same, Set.of(designation));
			}
		}
		Set<String> codes = new HashSet<>();
		for (String word : words) {
			if (isOtherCode(word, model.code()) && !FINISH_CODE.matcher(word).matches()) {
				codes.add(word);
			}
		}
		// The finish code alone names every model of the range
		boolean named = !model.code().equals(model.finish()) && names(words, model.code());
		return new Title(named, codes);
	}

	/**
	 * The model written before the finish code: {@code SBS532F} in "Réfrigérateur américain VALBERG SBS 532 F X625C".
	 * When the model of the group has the shape of a finish code and nothing before it ({@code STL262D}), it can be the
	 * whole model: the characteristics written before it ("60 cm", "44dB") are then not a designation (GOU-5494).
	 *
	 * @return the designation, {@code null} when the title has no finish code or no model before it
	 */
	private static String designation(List<String> words, Model model, String brand) {
		String finish = model.finish();
		boolean finishAlone = model.designation().isEmpty();
		for (int end = 0; end < words.size(); end++) {
			String word = words.get(end);
			if (!word.endsWith(finish) && !FINISH_CODE.matcher(word).matches()) {
				continue;
			}
			List<String> before = new ArrayList<>(words.subList(0, end));
			if (word.endsWith(finish) && !word.equals(finish)) {
				before.add(word.substring(0, word.length() - finish.length()));
			}
			List<String> parts = new ArrayList<>();
			for (int i = before.size() - 1; i >= 0 && parts.size() < MAX_DESIGNATION_WORDS; i--) {
				String part = before.get(i);
				if (finishAlone && MEASURE.matcher(part).matches()) {
					continue;
				}
				if (finishAlone && i > 0 && MEASURE.matcher(before.get(i - 1) + part).matches()) {
					i--;
					continue;
				}
				boolean partOfCode = (DIGIT.matcher(part).find() || part.length() <= 3)
						&& !ARTICLE_NUMBER.matcher(part).matches() && !(part.length() > 2 && brand.contains(part));
				if (!partOfCode) {
					break;
				}
				parts.addFirst(part);
			}
			String designation = String.join("", parts);
			if (finishAlone && (VOLUME_OR_POWER.matcher(designation).matches()
					|| parts.size() == 1 && CHARACTERISTIC.matcher(designation).matches())) {
				return null;
			}
			return TWO_DIGITS.matcher(designation).find() ? designation : null;
		}
		return null;
	}

	/**
	 * Whether a title sells several products: a set word, or the model of the group, a connector, then at once another
	 * model code.
	 */
	private static boolean isBundle(String name, String model) {
		String title = upper(name);
		if (SET_WORD.matcher(title).find()) {
			return true;
		}
		Matcher connector = CONNECTOR.matcher(title);
		while (connector.find()) {
			List<String> next = words(title.substring(connector.end()));
			next = next.subList(0, Math.min(2, next.size()));
			boolean otherCode = next.stream().anyMatch(word -> isOtherCode(word, model))
					|| next.size() == 2 && CODE_LETTERS.matcher(next.getFirst()).matches()
							&& CODE_DIGITS.matcher(next.getLast()).matches()
							&& isOtherCode(next.getFirst() + next.getLast(), model);
			if (otherCode && names(words(title.substring(0, connector.start())), model)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Whether words carry a model, whole, with a suffix, or shortened: its first half, or 60 % of it anywhere. The model
	 * may be split over several words ("EH 6427 ELFAD").
	 */
	private static boolean names(List<String> words, String model) {
		if (model.length() > MIN_CODE_LENGTH && words.stream().anyMatch(word -> word.contains(model))) {
			return true;
		}
		int half = Math.max(MIN_CODE_LENGTH, (model.length() + 1) / 2);
		int mostOfIt = Math.max(MIN_CODE_LENGTH, (model.length() * 6 + 9) / 10);
		for (int from = 0; from < words.size(); from++) {
			String run = "";
			for (String word : words.subList(from, Math.min(from + MAX_CODE_WORDS, words.size()))) {
				run += word;
				if (run.startsWith(model)) {
					return true;
				}
				if (DIGIT.matcher(run).find() && (run.length() >= half && model.startsWith(run)
						|| run.length() >= mostOfIt && model.contains(run))) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean isOtherCode(String word, String model) {
		return word.length() >= MIN_CODE_LENGTH && LETTER.matcher(word).find() && TWO_DIGITS.matcher(word).find()
				&& (!CHARACTERISTIC.matcher(word).matches() || isScreenCode(word, model)) && !model.contains(word);
	}

	/** Whether a word that starts like a characteristic is the model of a TV, read only in the group of a TV model. */
	private static boolean isScreenCode(String word, String model) {
		return SCREEN_SIZE.matcher(model).lookingAt() && SCREEN_CODE.matcher(word).matches()
				&& !SPECIFICATIONS.matcher(word).matches();
	}

	private static String upper(String value) {
		return StringUtils.stripAccents(StringUtils.defaultString(value)).toUpperCase(Locale.ROOT);
	}

	private static List<String> words(String upper) {
		List<String> words = new ArrayList<>(List.of(NOT_ALPHANUMERIC.split(upper)));
		words.removeIf(String::isEmpty);
		return words;
	}
}
