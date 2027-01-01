package org.open4goods.model.product;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.LongPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.localization.Market;
import org.open4goods.model.product.ProductDuplicateGroups.Election;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections.Correction;
import org.open4goods.model.product.SameProductCorrections.Decision;
import org.open4goods.model.product.SameProductCorrections.NameCorrection;
import org.open4goods.model.product.VariantTitles.Reading;
import org.open4goods.model.product.VariantTitles.Vocabulary;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VariantsConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.VariantAxis;
import org.open4goods.model.vertical.matrix.VariantAxis.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Commercial names, proof and lines of a vertical with variants (ADR 0031, GOU-5759), stored on each page with a name
 * ({@link ProductModelGroup}). Computed by the batch whatever {@code variants.enabled}, so that they are measured before
 * a vertical is turned on.
 *
 * <p>The candidate key is the vertical, the brand and the name read in the titles ({@link VariantTitles}), or set by
 * the corrections table ({@link SameProductCorrections#findName}), which changes no other page's name. A page is
 * {@code CERTAIN} when its titles agree on the name and on the stored storage and memory; it then joins the line of its
 * name and capacities. Inside a line, pages of the same memory and of one known, equal shade are the same product.
 * Heads are the pages with the most Google clicks, then follow {@link ProductDuplicateGroups#MASTER_ORDER}, with its
 * stability rule. {@code duplicateGroup}, the offers
 * and the scores are only read.</p>
 */
public final class VariantLines {

	private static final Logger LOGGER = LoggerFactory.getLogger(VariantLines.class);

	/** Most virtual memory a maker adds to a memory, in times of it: {@code 12 + 36 Go}. */
	private static final int MAX_VIRTUAL_RATIO = 3;

	/**
	 * Comma-separated vertical ids whose variants are enabled in one environment whatever their YAML flag. Read by the
	 * api and front-api, which must receive the same value.
	 */
	public static final String ENABLED_VERTICALS_PROPERTY = "variants.enabled-verticals";

	/** Same, for {@code variants.google}. */
	public static final String GOOGLE_VERTICALS_PROPERTY = "variants.google-verticals";

	/** Evidence name of a title that gives the name through the code table. */
	static final String CODE = "CODE";

	/** Evidence name of a word after the name that the vocabulary does not know: maybe another model. */
	static final String UNKNOWN_WORD = "UNKNOWN_WORD";

	/** Evidence name of a word that names another product, wherever it is in the title. */
	static final String OTHER_PRODUCT = "OTHER_PRODUCT";

	private static final Market MASTER_MARKET = Market.FR;

	private static final Comparator<Product> BY_ID = Comparator.comparing(Product::getId,
			Comparator.nullsLast(Comparator.naturalOrder()));

	private VariantLines() {
	}

	/**
	 * Figures of one vertical computation, logged by the batch.
	 *
	 * @param named        pages with a name
	 * @param certain      pages proven, on their line
	 * @param unproven     pages on a line of their own, not proven
	 * @param contradicted pages on a line of their own, contradicted by a stored attribute
	 * @param corrected    pages whose name or same product comes from the corrections table, also counted in their
	 *                     confidence
	 * @param lines        lines of at least two pages
	 * @param linedPages   pages in those lines
	 * @param samePages    pages joined as the same product as another one
	 * @param unknownWords pages by unknown word after their name, the most frequent first
	 */
	public record Report(int named, int certain, int unproven, int contradicted, int corrected, int lines,
			int linedPages, int samePages, Map<String, Integer> unknownWords) {

		private Report(int named, int certain, int unproven, int contradicted, int corrected, int lines,
				int linedPages, int samePages) {
			this(named, certain, unproven, contradicted, corrected, lines, linedPages, samePages, Map.of());
		}

		/** Pages with an unknown word after their name. */
		public int unknownWordPages() {
			return unknownWords.values().stream().mapToInt(Integer::intValue).sum();
		}

		private Report withUnknownWords(Map<String, Integer> words) {
			return new Report(named, certain, unproven, contradicted, corrected, lines, linedPages, samePages, words);
		}

		/** Report of a vertical that is not concerned. */
		public static final Report EMPTY = new Report(0, 0, 0, 0, 0, 0, 0, 0);
	}

	/** The axes of the vertical matrix: storage, memory when declared, colour with shades when declared. */
	record Axes(String storage, String memory, boolean memoryWhenSeveral, String colour) {
	}

	/**
	 * Name of a page, read in its titles or set by the corrections table; {@code disputed} when a title gives another
	 * one.
	 */
	private record Named(String key, String name, boolean disputed, List<Evidence> evidence) {
	}

	/**
	 * One page read: its name and verdict before the lines are known; {@code pack} when at least half of its titles sell
	 * the phone with something else; {@code extended} when its titles only give a memory with its virtual part
	 * ({@code 36 Go}).
	 */
	private record Page(Product product, String candidateKey, String name, Confidence confidence,
			List<Evidence> evidence, Double storage, Double memory, Double extended, String shade, boolean pack) {

		/** The page with the memory that tells its line. */
		Page withMemory(Double value) {
			return new Page(product, candidateKey, name, confidence, evidence, storage, value, extended, shade, pack);
		}
	}

	/**
	 * Whether the vertical has variants: its matrix declares a primary {@code variantAxis}.
	 *
	 * @param vertical vertical, may be {@code null}
	 * @return {@code true} when lines are computed for the vertical
	 */
	public static boolean isConcerned(VerticalConfig vertical) {
		return axes(vertical) != null;
	}

	/**
	 * Whether the readers use the lines of a vertical (lists, swatches, grid) and join its exact duplicates.
	 *
	 * @param vertical              vertical, may be {@code null}
	 * @param extraEnabledVerticals vertical ids enabled in one environment whatever their YAML flag, may be
	 *                              {@code null}
	 * @return {@code true} when the vertical has variants and is enabled by its flag or by the environment
	 */
	public static boolean isEnabled(VerticalConfig vertical, Set<String> extraEnabledVerticals) {
		return isConcerned(vertical) && ((vertical.getVariants() != null && vertical.getVariants().isEnabled())
				|| (extraEnabledVerticals != null && extraEnabledVerticals.contains(vertical.getId())));
	}

	/**
	 * Whether the readers send the variants of a vertical to Google.
	 *
	 * @param vertical             vertical, may be {@code null}
	 * @param extraGoogleVerticals vertical ids enabled in one environment whatever their YAML flag, may be {@code null}
	 * @return {@code true} when the vertical has variants and is enabled by its flag or by the environment
	 */
	public static boolean isGoogleEnabled(VerticalConfig vertical, Set<String> extraGoogleVerticals) {
		return isConcerned(vertical) && ((vertical.getVariants() != null && vertical.getVariants().isGoogle())
				|| (extraGoogleVerticals != null && extraGoogleVerticals.contains(vertical.getId())));
	}

	/**
	 * Length of {@link #productGroupId(String)}: under the 50 characters Merchant Center accepts for
	 * {@code item_group_id}.
	 */
	public static final int PRODUCT_GROUP_ID_LENGTH = 32;

	/**
	 * ID of the Google product group of a line ({@code productGroupID} of the JSON-LD, {@code item_group_id} of the
	 * CSS feed): the first hexadecimal characters of the SHA-256 of the line key. Same key, same ID, from one pass to
	 * the next and from one reader to the other.
	 *
	 * @param lineKey {@link ProductModelGroup#getLineKey()}, may be {@code null}
	 * @return the ID, {@value #PRODUCT_GROUP_ID_LENGTH} characters; {@code null} without key
	 */
	public static String productGroupId(String lineKey) {
		if (StringUtils.isBlank(lineKey)) {
			return null;
		}
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(lineKey.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest).substring(0, PRODUCT_GROUP_ID_LENGTH);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is missing from the JVM", e);
		}
	}

	/**
	 * Fields of a page {@link #lineName} reads on the other pages of its line, for a reader that loads part of the
	 * source (GOU-5783).
	 */
	public static final String[] LINE_NAME_FIELDS = { "id", "vertical", "modelGroup.lineKey", "modelGroup.name" };

	/**
	 * Fields of a page joined as the same product that the Google CSS feed reads to send its offers with its head
	 * (GOU-5783): those of {@link #variantHead} and of {@link TwinOffers#of}.
	 */
	public static final String[] DUPLICATE_OFFER_FIELDS = { "id", "vertical", "excluded",
			"attributes.referentielAttributes.GTIN", "price", "modelGroup.vertical", "modelGroup.relation",
			"modelGroup.headId", "modelGroup.gtins", "modelGroup.variants" };

	/**
	 * The variant head of a page joined as {@link Relation#SAME_PRODUCT} (ADR 0031, § 6): the page is not the head of
	 * its joined pages, its vertical sends its variants to Google and is still that of the batch, and the variants
	 * stored on the page give the slugs of the head. Whatever the indexability of the head: the CSS feed reads this
	 * rule, the canonical {@link #canonicalHead}.
	 *
	 * <p>The batch keeps the head of a page in its list when it cuts the list ({@link VariantSummaries#LISTED_VARIANTS};
	 * the variant of the page is its head). A head missing from a cut list is logged at {@code WARN} with the
	 * model.</p>
	 *
	 * @param product              page, may be {@code null}
	 * @param vertical             vertical of the page, may be {@code null}
	 * @param extraGoogleVerticals vertical ids enabled in one environment whatever their YAML flag, may be {@code null}
	 * @return the head as stored in {@link ProductModelGroup#getVariants()}, {@code null} when the page is its own
	 *         head or has none to point to
	 */
	public static VariantList.Variant variantHead(Product product, VerticalConfig vertical,
			Set<String> extraGoogleVerticals) {
		ProductModelGroup group = product == null ? null : product.getModelGroup();
		if (group == null || group.getRelation() != Relation.SAME_PRODUCT || group.getHeadId() == null
				|| product.getId() == null || group.getHeadId().equals(product.getId()) || vertical == null
				|| !vertical.getId().equals(product.getVertical()) || !vertical.getId().equals(group.getVertical())
				|| !isGoogleEnabled(vertical, extraGoogleVerticals) || group.getVariants() == null
				|| group.getVariants().pages() == null) {
			return null;
		}
		long headId = group.getHeadId();
		VariantList.Variant head = group.getVariants().pages().stream()
				.filter(variant -> isGtinOf(variant.gtin(), headId) && variant.url() != null
						&& !variant.url().isEmpty())
				.findFirst().orElse(null);
		if (head == null && group.getVariants().count() > group.getVariants().pages().size()) {
			LOGGER.warn("Variant head {} of page {} is not in its list cut at {} variants, model {}: the page keeps "
					+ "its own canonical", headId, product.getId(), group.getVariants().pages().size(),
					group.getCandidateKey());
		}
		return head;
	}

	/**
	 * The variant head a page points its canonical to (ADR 0031, § 6, GOU-5783): its {@link #variantHead}, when that
	 * head is indexable in the edition read. Otherwise the page keeps its own canonical and stays in the sitemap.
	 *
	 * @param product              page, may be {@code null}
	 * @param vertical             vertical of the page, may be {@code null}
	 * @param extraGoogleVerticals vertical ids enabled in one environment whatever their YAML flag, may be {@code null}
	 * @param indexableHead        whether the page of an id is indexable in the edition read, the rule of the sitemap
	 * @return the head as stored in {@link ProductModelGroup#getVariants()}, {@code null} when the page keeps its own
	 *         canonical
	 */
	public static VariantList.Variant canonicalHead(Product product, VerticalConfig vertical,
			Set<String> extraGoogleVerticals, LongPredicate indexableHead) {
		VariantList.Variant head = variantHead(product, vertical, extraGoogleVerticals);
		return head != null && indexableHead.test(product.getModelGroup().getHeadId()) ? head : null;
	}

	/** Whether a GTIN is that of a page id: compared as numbers, the id has lost the leading zeros of the GTIN. */
	private static boolean isGtinOf(String gtin, long id) {
		try {
			return gtin != null && Long.parseLong(gtin.trim()) == id;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	/**
	 * Whether a page points its canonical to its variant head, and so leaves the sitemap.
	 *
	 * @see #canonicalHead(Product, VerticalConfig, Set, LongPredicate)
	 */
	public static boolean isCanonicalisedVariant(Product product, VerticalConfig vertical,
			Set<String> extraGoogleVerticals, LongPredicate indexableHead) {
		return canonicalHead(product, vertical, extraGoogleVerticals, indexableHead) != null;
	}

	/**
	 * Whether a page is the head of pages joined as the same product, in a vertical whose variants go to Google: the
	 * Google CSS feed sends it with the offers of these pages ({@link #variantHead}, ADR 0031, § 6, GOU-5783).
	 *
	 * @param product              page, may be {@code null}
	 * @param vertical             vertical of the page, may be {@code null}
	 * @param extraGoogleVerticals vertical ids enabled in one environment whatever their YAML flag, may be {@code null}
	 * @return {@code true} for the head of two GTINs at least, its vertical still that of the batch
	 */
	public static boolean isDuplicateHead(Product product, VerticalConfig vertical, Set<String> extraGoogleVerticals) {
		ProductModelGroup group = product == null ? null : product.getModelGroup();
		return group != null && group.getRelation() == Relation.SAME_PRODUCT && product.getId() != null
				&& product.getId().equals(group.getHeadId()) && group.getGtins() != null && group.getGtins().size() > 1
				&& vertical != null && vertical.getId().equals(product.getVertical())
				&& vertical.getId().equals(group.getVertical()) && isGoogleEnabled(vertical, extraGoogleVerticals);
	}

	/**
	 * The name of the Google product group of a line (GOU-5783): one source for every page of the line, so that all
	 * of them publish the same {@code ProductGroup.name}. The name of the line head ({@link
	 * ProductModelGroup#getLineHeadId()}); without it (the head left the line or the vertical since the batch), the
	 * name of the first of the variants, in the order given.
	 *
	 * @param lineHeadId head of the line, may be {@code null}
	 * @param variantIds ids of the variant heads of the line, in the order of the grid
	 * @param names      name of a page of the line by id, {@code null} for a page not read or of another line
	 * @return the name, {@code null} without any
	 */
	public static String lineName(Long lineHeadId, List<Long> variantIds, Function<Long, String> names) {
		String name = lineHeadId == null ? null : names.apply(lineHeadId);
		if (StringUtils.isNotBlank(name)) {
			return name;
		}
		return variantIds.stream().map(names).filter(StringUtils::isNotBlank).findFirst().orElse(null);
	}

	/**
	 * Start of the line keys of the proven pages of a vertical; the key of a page alone on its line is its GTIN.
	 *
	 * @param verticalId vertical id
	 * @return the prefix, to tell in Elasticsearch the lines of the vertical from those a page brought from another one
	 */
	public static String lineKeyPrefix(String verticalId) {
		return verticalId + ProductDuplicateGroups.KEY_SEPARATOR;
	}

	/**
	 * Memory that tells the line of a page from another one of the same model and storage: the stored one, else the one
	 * its titles agree on.
	 *
	 * @param group link of the page
	 * @return the memory of its line key, in the unit of the axis; {@code null} when the key holds none
	 */
	public static Double lineMemory(ProductModelGroup group) {
		String model = group.getCandidateKey() + ProductDuplicateGroups.KEY_SEPARATOR;
		String key = group.getLineKey();
		String memory = key == null || !key.startsWith(model) ? ""
				: StringUtils.substringAfter(key.substring(model.length()), ProductDuplicateGroups.KEY_SEPARATOR);
		return memory.isEmpty() ? null : Double.valueOf(memory);
	}

	/**
	 * Whether a variant stored on a page is a product of the line of that page.
	 *
	 * @param group   link of the page
	 * @param variant one of its {@link ProductModelGroup#getVariants()}
	 * @return {@code true} for the variants of the same line, or for the page itself when it is alone on its line
	 */
	public static boolean isInLine(ProductModelGroup group, VariantList.Variant variant) {
		String key = group.getLineKey();
		if (key == null || group.getConfidence() != Confidence.CERTAIN || variant.storage() == null
				|| !key.startsWith(group.getCandidateKey() + ProductDuplicateGroups.KEY_SEPARATOR)) {
			// A barcode may have lost its leading zeros on one side only
			return key != null && variant.gtin() != null
					&& StringUtils.stripStart(key, "0").equals(StringUtils.stripStart(variant.gtin(), "0"));
		}
		String storage = group.getCandidateKey() + ProductDuplicateGroups.KEY_SEPARATOR + format(variant.storage());
		return key.equals(storage) || variant.memory() != null
				&& key.equals(storage + ProductDuplicateGroups.KEY_SEPARATOR + format(variant.memory()));
	}

	/**
	 * @param vertical vertical, may be {@code null}
	 * @return the key of the colour attribute that {@link LineSummary#colors()} holds, {@code null} without one
	 */
	public static String colourAttribute(VerticalConfig vertical) {
		Axes axes = axes(vertical);
		return axes == null ? null : axes.colour();
	}

	/** The axes of the vertical, {@code null} without a primary axis. */
	static Axes axes(VerticalConfig vertical) {
		if (vertical == null || vertical.getAttributesConfig() == null) {
			return null;
		}
		Map<Integer, String> primary = new TreeMap<>();
		boolean memoryWhenSeveral = false;
		String colour = null;
		for (AttributeConfig attribute : vertical.getAttributesConfig().getConfigs()) {
			AttributeGovernance governance = attribute.getGovernance();
			VariantAxis axis = governance == null ? null : governance.variantAxis();
			if (axis == null || axis.role() == null) {
				continue;
			}
			if (axis.role() == Role.PRIMARY && axis.order() != null) {
				primary.put(axis.order(), attribute.getKey());
				if (axis.order() > 1) {
					memoryWhenSeveral = axis.onlyWhenSeveral();
				}
			} else if (axis.role() == Role.SECONDARY && axis.shade()) {
				colour = attribute.getKey();
			}
		}
		if (primary.isEmpty()) {
			return null;
		}
		List<String> keys = new ArrayList<>(primary.values());
		return new Axes(keys.getFirst(), keys.size() > 1 ? keys.get(1) : null, memoryWhenSeveral, colour);
	}

	/**
	 * Read the names, judge each page and store its line. Every page of the cohort loses its previous link first; a page
	 * without name, and every page of a vertical without variants, keeps none.
	 *
	 * @param cohort      the pages of the vertical, not excluded, with the link stored by the previous batch
	 * @param vertical    the vertical
	 * @param corrections human corrections ({@code SAME}, {@code SEPARATE}, {@code NAME})
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @return the figures of the computation
	 */
	public static Report assign(Collection<Product> cohort, VerticalConfig vertical,
			SameProductCorrections corrections, long nowMillis, Duration maxOfferAge) {
		return assign(cohort, vertical, corrections, nowMillis, maxOfferAge, null);
	}

	/**
	 * Same, the heads being the pages with the most Google clicks before the master order (ADR 0031 section 4).
	 *
	 * @param cohort      the pages of the vertical, not excluded, with the link stored by the previous batch
	 * @param vertical    the vertical
	 * @param corrections human corrections ({@code SAME}, {@code SEPARATE})
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @param clicks      Google clicks by product id over the window, a page absent having none; {@code null} when
	 *                    they could not be read: the master order alone then elects the heads
	 * @return the figures of the computation
	 */
	public static Report assign(Collection<Product> cohort, VerticalConfig vertical,
			SameProductCorrections corrections, long nowMillis, Duration maxOfferAge, Map<Long, Long> clicks) {
		Map<Long, ProductModelGroup> previous = new HashMap<>();
		for (Product product : cohort) {
			if (product.getModelGroup() != null && product.getId() != null) {
				previous.put(product.getId(), product.getModelGroup());
			}
			product.setModelGroup(null);
		}
		Axes axes = axes(vertical);
		if (axes == null) {
			return Report.EMPTY;
		}
		VariantsConfig config = vertical.getVariants() == null ? new VariantsConfig() : vertical.getVariants();
		Vocabulary vocabulary = Vocabulary.of(config);
		Map<Product, String> brands = new LinkedHashMap<>();
		Map<Product, List<Reading>> readings = new LinkedHashMap<>();
		for (Product product : cohort.stream().sorted(BY_ID).toList()) {
			String brand = ProductDuplicateGroups.normaliseBrand(product.brand(), vertical.getBrandsAlias());
			if (brand.isEmpty() || product.getId() == null) {
				continue;
			}
			brands.put(product, brand);
			readings.put(product, product.getOfferNames() == null ? List.of()
					: product.getOfferNames().stream().filter(StringUtils::isNotBlank).sorted()
							.map(title -> VariantTitles.read(title, brand, vocabulary)).toList());
		}
		Map<String, Set<String>> networks = networks(brands, readings);
		Set<String> splitByNetwork = networks.entrySet().stream().filter(entry -> entry.getValue().size() > 1)
				.map(Map.Entry::getKey).collect(Collectors.toSet());
		Map<String, String> codeNames = codeNames(brands, readings, splitByNetwork, vocabulary);

		List<Page> pages = new ArrayList<>();
		for (Map.Entry<Product, List<Reading>> entry : readings.entrySet()) {
			Product product = entry.getKey();
			String brand = brands.get(product);
			Named named = corrections.findName(vertical.getId(), product.getId())
					.map(correction -> setName(correction, brand, networks, vocabulary))
					.orElseGet(() -> readName(product, brand, entry.getValue(), splitByNetwork, codeNames));
			Page page = named == null ? null
					: read(product, brand, entry.getValue(), named, vertical, axes, vocabulary);
			if (page != null) {
				pages.add(page);
			}
		}
		return lines(pages, vertical, axes, corrections, previous, nowMillis, maxOfferAge, clicks)
				.withUnknownWords(unknownWords(pages));
	}

	/** Pages by unknown word after their name, the most frequent first. */
	private static Map<String, Integer> unknownWords(List<Page> pages) {
		Map<String, Integer> counts = new HashMap<>();
		pages.stream().flatMap(page -> page.evidence().stream())
				.filter(evidence -> UNKNOWN_WORD.equals(evidence.name()))
				.forEach(evidence -> counts.merge(evidence.otherValue(), 1, Integer::sum));
		Map<String, Integer> ordered = new LinkedHashMap<>();
		mostRepeated(counts).forEach(word -> ordered.put(word, counts.get(word)));
		return ordered;
	}

	/** Network words of the titles, by brand and name key: two of them split the name (Redmi Note 14 4G and 5G). */
	private static Map<String, Set<String>> networks(Map<Product, String> brands,
			Map<Product, List<Reading>> readings) {
		Map<String, Set<String>> networks = new HashMap<>();
		readings.forEach((product, titles) -> {
			for (Reading title : titles) {
				if (title.key() != null && title.network() != null) {
					networks.computeIfAbsent(brands.get(product) + "|" + title.key(), key -> new HashSet<>())
							.add(title.network());
				}
			}
		});
		return networks;
	}

	/** The name key a title gives once the network rule applies, {@code null} without one. */
	private static String nameKey(Reading title, String brand, Set<String> splitByNetwork) {
		if (title.key() == null || !splitByNetwork.contains(brand + "|" + title.key())) {
			return title.key();
		}
		return title.network() == null ? null : title.key() + title.network();
	}

	/**
	 * Clean codes linked to exactly one name, by brand and code, from the pages whose titles all agree on a name: the
	 * code of their titles and of their stored model.
	 */
	private static Map<String, String> codeNames(Map<Product, String> brands, Map<Product, List<Reading>> readings,
			Set<String> splitByNetwork, Vocabulary vocabulary) {
		Map<String, Set<String>> names = new HashMap<>();
		readings.forEach((product, titles) -> {
			String brand = brands.get(product);
			Set<String> keys = titles.stream().map(title -> nameKey(title, brand, splitByNetwork))
					.filter(Objects::nonNull).collect(Collectors.toSet());
			if (keys.size() != 1) {
				return;
			}
			Set<String> codes = titles.stream().map(Reading::code).filter(Objects::nonNull)
					.collect(Collectors.toCollection(HashSet::new));
			if (StringUtils.isNotBlank(product.model())) {
				String code = VariantTitles.read(product.model(), brand, vocabulary).code();
				if (code != null) {
					codes.add(code);
				}
			}
			for (String code : codes) {
				names.computeIfAbsent(brand + "|" + code, key -> new HashSet<>()).add(keys.iterator().next());
			}
		});
		Map<String, String> unique = new HashMap<>();
		names.forEach((code, keys) -> {
			if (keys.size() == 1) {
				unique.put(code, keys.iterator().next());
			}
		});
		return unique;
	}

	/**
	 * Name set by the corrections table, whatever the titles say; {@code null} when it holds no word of a name. Its
	 * network word counts as in a title, and also where the titles of that name only give the other network.
	 */
	private static Named setName(NameCorrection correction, String brand, Map<String, Set<String>> networks,
			Vocabulary vocabulary) {
		Reading set = VariantTitles.readSetName(correction.name(), brand, vocabulary);
		if (set.key() == null) {
			return null;
		}
		Set<String> others = networks.getOrDefault(brand + "|" + set.key(), Set.of());
		boolean split = set.network() != null && others.stream().anyMatch(other -> !other.equals(set.network()));
		String name = split ? set.name() + " " + set.network() : set.name();
		String asWritten = asWritten(correction.name(), name);
		return new Named(split ? set.key() + set.network() : set.key(), asWritten == null ? name : asWritten, false,
				List.of(new Evidence(EvidenceKind.CORRECTION, Decision.NAME.name(), correction.proof(), null, null)));
	}

	/** Name most titles give, {@code null} when none gives one. */
	private static Named readName(Product product, String brand, List<Reading> titles, Set<String> splitByNetwork,
			Map<String, String> codeNames) {
		List<String> rawTitles = product.getOfferNames() == null ? List.of()
				: product.getOfferNames().stream().filter(StringUtils::isNotBlank).sorted().toList();
		Map<String, Integer> counts = new TreeMap<>();
		Map<String, String> written = new HashMap<>();
		Map<String, String> cased = new HashMap<>();
		Map<String, String> citing = new HashMap<>();
		boolean byCode = false;
		for (int i = 0; i < titles.size(); i++) {
			Reading title = titles.get(i);
			String key = nameKey(title, brand, splitByNetwork);
			boolean fromCode = false;
			if (key == null && title.key() == null && title.code() != null) {
				key = codeNames.get(brand + "|" + title.code());
				fromCode = key != null;
			}
			if (key == null) {
				continue;
			}
			counts.merge(key, 1, Integer::sum);
			if (!fromCode) {
				String name = title.name();
				if (title.network() != null && !key.equals(title.key())) {
					name = name + " " + title.network();
				}
				written.merge(key, name, (a, b) -> a.length() >= b.length() ? a : b);
				String asWritten = asWritten(rawTitles.get(i), name);
				if (asWritten != null) {
					cased.merge(key, asWritten, VariantLines::betterWritten);
				}
			}
			citing.putIfAbsent(key, rawTitles.get(i));
			byCode |= fromCode;
		}
		if (counts.isEmpty()) {
			return null;
		}
		String key = counts.entrySet().stream()
				.max(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue)
						.thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
				.map(Map.Entry::getKey).orElseThrow();
		List<Evidence> evidence = new ArrayList<>();
		evidence.add(new Evidence(EvidenceKind.TITLE, byCode && !written.containsKey(key) ? CODE : null,
				citing.get(key), null, null));
		boolean disputed = false;
		for (String other : counts.keySet()) {
			if (!other.equals(key)) {
				evidence.add(new Evidence(EvidenceKind.TITLE, SameProductProof.OTHER_MODEL, citing.get(other), other,
						null));
				disputed = true;
			}
		}
		Evidence unknown = unknownWord(titles, rawTitles);
		if (unknown != null) {
			evidence.add(unknown);
			disputed = true;
		}
		Evidence otherProduct = otherProduct(titles, rawTitles);
		if (otherProduct != null) {
			evidence.add(otherProduct);
			disputed = true;
		}
		return new Named(key, cased.getOrDefault(key, written.getOrDefault(key, key)), disputed, evidence);
	}

	/**
	 * A word the vocabulary does not know, after the name in at least half of the titles that give a name: maybe a
	 * suffix that makes another model ({@code Reno15 FS}). The most repeated one, {@code null} without one.
	 */
	private static Evidence unknownWord(List<Reading> titles, List<String> rawTitles) {
		long naming = titles.stream().filter(title -> title.key() != null).count();
		Map<String, Integer> counts = new TreeMap<>();
		titles.stream().map(Reading::unknown).filter(Objects::nonNull).forEach(word -> counts.merge(word, 1, Integer::sum));
		String word = mostRepeated(counts).stream().findFirst().orElse(null);
		if (word == null || counts.get(word) * 2 < naming) {
			return null;
		}
		String citing = IntStream.range(0, titles.size()).filter(i -> word.equals(titles.get(i).unknown()))
				.mapToObj(rawTitles::get).findFirst().orElseThrow();
		return new Evidence(EvidenceKind.TITLE, UNKNOWN_WORD, citing, word, null);
	}

	/**
	 * A word that names another product ({@code Leitzphone}, {@code Factice}) in at least half of the titles of the
	 * page; {@code null} otherwise.
	 */
	private static Evidence otherProduct(List<Reading> titles, List<String> rawTitles) {
		List<Integer> citing = IntStream.range(0, titles.size()).filter(i -> titles.get(i).other() != null).boxed()
				.toList();
		if (citing.isEmpty() || citing.size() * 2 < titles.size()) {
			return null;
		}
		int first = citing.getFirst();
		return new Evidence(EvidenceKind.TITLE, OTHER_PRODUCT, rawTitles.get(first), titles.get(first).other(), null);
	}

	/** Words by decreasing count, then in alphabetical order. */
	private static List<String> mostRepeated(Map<String, Integer> counts) {
		return counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
				.thenComparing(Map.Entry.comparingByKey())).map(Map.Entry::getKey).toList();
	}

	/** Verdict of one page whose name is known, from the capacities of its titles. */
	private static Page read(Product product, String brand, List<Reading> titles, Named named, VerticalConfig vertical,
			Axes axes, Vocabulary vocabulary) {
		List<Evidence> evidence = new ArrayList<>(named.evidence());
		boolean unproven = named.disputed();
		boolean contradicted = false;

		Set<Double> storages = new TreeSet<>();
		Set<Double> memories = new TreeSet<>();
		Set<Double> extended = new TreeSet<>();
		Set<String> shades = new TreeSet<>();
		titles.forEach(title -> {
			storages.addAll(title.storages());
			memories.addAll(title.memories());
			extended.addAll(title.extended());
			shades.addAll(title.shades());
		});
		// "24 Go (12+12)": the memory with its virtual part is not a second memory
		if (!extended.containsAll(memories)) {
			memories.removeAll(extended);
		}
		Double storage = stored(product, axes.storage());
		if (storage == null) {
			unproven = true;
			evidence.add(new Evidence(EvidenceKind.MEASURE, axes.storage(), null, null, product.gtin()));
		} else if (!vocabulary.plausible().contains(storage)) {
			contradicted = true;
			evidence.add(new Evidence(EvidenceKind.MEASURE, axes.storage(), format(storage), null, product.gtin()));
		}
		contradicted |= differs(storages, storage, axes.storage(), evidence);
		unproven |= storages.size() != 1;
		Double memory = axes.memory() == null ? null : stored(product, axes.memory());
		Double extendedOnly = null;
		if (axes.memory() != null) {
			contradicted |= differs(memories, memory, axes.memory(), evidence);
			unproven |= memories.size() > 1;
			if (memory == null && memories.size() == 1) {
				memory = memories.iterator().next();
			}
			if (memory == null && memories.isEmpty()) {
				unproven |= extended.size() > 1;
				extendedOnly = extended.size() == 1 ? extended.iterator().next() : null;
			}
		}
		if (storages.size() > 1) {
			List<String> values = storages.stream().map(VariantLines::format).toList();
			evidence.add(new Evidence(EvidenceKind.MEASURE, axes.storage(), values.get(0), values.get(1),
					product.gtin()));
		}
		Confidence confidence = contradicted ? Confidence.CONTRADICTED
				: unproven ? Confidence.UNPROVEN : Confidence.CERTAIN;
		String shade = axes.colour() == null ? null : shade(shades, vocabulary);
		if (shade != null && colourContradicts(product, axes.colour(), vocabulary.color(shade))) {
			shade = null;
		}
		boolean pack = titles.stream().filter(Reading::pack).count() * 2 >= Math.max(1, titles.size());
		return new Page(product, vertical.getId() + ProductDuplicateGroups.KEY_SEPARATOR + brand
				+ ProductDuplicateGroups.KEY_SEPARATOR + named.key(), named.name(), confidence, evidence, storage, memory,
				extendedOnly, shade, pack);
	}

	/** Whether the page stores another colour than the one its titles give; {@code false} without a stored colour. */
	private static boolean colourContradicts(Product product, String key, String colour) {
		IndexedAttribute stored = product.getAttributes() == null || product.getAttributes().getIndexed() == null ? null
				: product.getAttributes().getIndexed().get(key);
		return stored != null && StringUtils.isNotBlank(stored.getValue()) && !stored.getValue().equals(colour);
	}

	/**
	 * The name as a title writes it, so that a page shows « Galaxy S25 » and not the normalized « GALAXY S25 »: the
	 * words of the name in that order, whatever their case and accents, spaces or hyphens between them.
	 *
	 * @param title raw title of an offer
	 * @param name  name read in the normalized title
	 * @return the part of the title, {@code null} when it is not found
	 */
	static String asWritten(String title, String name) {
		String plain = StringUtils.stripAccents(title);
		if (plain.length() != title.length()) {
			return null;
		}
		String letters = StringUtils.stripAccents(name).strip();
		if (letters.isEmpty()) {
			return null;
		}
		StringBuilder regex = new StringBuilder("(?<![\\p{Alnum}])");
		boolean first = true;
		for (int i = 0; i < letters.length(); i++) {
			char c = letters.charAt(i);
			if (Character.isWhitespace(c) || c == '-') {
				continue;
			}
			if (!first) {
				regex.append("[\\s\\-]*");
			}
			first = false;
			regex.append(Pattern.quote(String.valueOf(c)));
		}
		regex.append("(?![\\p{Alnum}+])");
		Matcher matcher = Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
				.matcher(plain);
		return matcher.find() ? title.substring(matcher.start(), matcher.end()) : null;
	}

	/** Of two writings of a name, the one with lower case letters, then the longest, then the first. */
	private static String betterWritten(String a, String b) {
		boolean lowerA = !a.equals(a.toUpperCase());
		boolean lowerB = !b.equals(b.toUpperCase());
		if (lowerA != lowerB) {
			return lowerA ? a : b;
		}
		return a.length() >= b.length() ? a : b;
	}

	/** Whether a capacity read in the titles differs from the stored one, with the evidence of the first that does. */
	private static boolean differs(Set<Double> read, Double stored, String attribute, List<Evidence> evidence) {
		if (stored == null) {
			return false;
		}
		Optional<Double> other = read.stream().filter(value -> !value.equals(stored)).findFirst();
		other.ifPresent(value -> evidence.add(new Evidence(EvidenceKind.MEASURE, attribute, format(value),
				format(stored), null)));
		return other.isPresent();
	}

	/** The shade of a page: the longest phrase when every other one starts it and gives its colour. */
	private static String shade(Set<String> phrases, Vocabulary vocabulary) {
		if (phrases.isEmpty()) {
			return null;
		}
		Map<String, String> colours = vocabulary.shades().stream()
				.collect(Collectors.toMap(VariantTitles.Shade::phrase, VariantTitles.Shade::color, (a, b) -> a));
		String longest = phrases.stream().max(Comparator.comparingInt(String::length)).orElseThrow();
		for (String phrase : phrases) {
			if (!(longest + " ").startsWith(phrase + " ") || !Objects.equals(colours.get(phrase), colours.get(longest))) {
				return null;
			}
		}
		return longest;
	}

	/** The stored value of a capacity axis, in the unit of the axis; {@code null} when absent. */
	static Double stored(Product product, String key) {
		if (product.getAttributes() == null || product.getAttributes().getIndexed() == null) {
			return null;
		}
		IndexedAttribute attribute = product.getAttributes().getIndexed().get(key);
		Double value = attribute == null ? null : attribute.getNumericValue();
		return value == null ? null : VariantTitles.capacity(value);
	}

	private static String format(double value) {
		return value == Math.rint(value) ? String.valueOf((long) value) : String.valueOf(value);
	}

	/** Group the pages in lines, then in same products, and store their link. */
	private static Report lines(List<Page> read, VerticalConfig vertical, Axes axes,
			SameProductCorrections corrections, Map<Long, ProductModelGroup> previous, long nowMillis,
			Duration maxOfferAge, Map<Long, Long> clicks) {
		List<Page> pages = withExtendedMemory(read);
		// Several memories for one model and storage: memory joins the key, a page without one goes apart
		Map<String, Set<Double>> memories = new HashMap<>();
		for (Page page : pages) {
			if (page.confidence() == Confidence.CERTAIN && page.memory() != null) {
				memories.computeIfAbsent(modelStorage(page), key -> new HashSet<>()).add(page.memory());
			}
		}
		Map<String, List<Page>> lines = new TreeMap<>();
		for (Page page : pages) {
			String key = page.product().gtin();
			if (page.confidence() == Confidence.CERTAIN) {
				boolean several = !axes.memoryWhenSeveral()
						|| memories.getOrDefault(modelStorage(page), Set.of()).size() > 1;
				if (axes.memory() == null || !several) {
					key = modelStorage(page);
				} else if (page.memory() != null) {
					key = modelStorage(page) + ProductDuplicateGroups.KEY_SEPARATOR + format(page.memory());
				}
			}
			lines.computeIfAbsent(key, k -> new ArrayList<>()).add(page);
		}
		Report report = Report.EMPTY;
		for (Map.Entry<String, List<Page>> line : lines.entrySet()) {
			report = sum(report, line(line.getKey(), line.getValue(), vertical, corrections, previous, nowMillis,
					maxOfferAge, clicks));
		}
		return report;
	}

	/**
	 * Give a page that only names an extended memory ("36 Go") the one memory of its model and storage it can come from:
	 * a whole part of it, with at most {@link #MAX_VIRTUAL_RATIO} times as much virtual memory. Without exactly one, the
	 * extended memory itself tells the line: 36 GB and 48 GB of one storage may be two phones.
	 */
	private static List<Page> withExtendedMemory(List<Page> pages) {
		Map<String, Set<Double>> memories = new HashMap<>();
		pages.stream().filter(page -> page.confidence() == Confidence.CERTAIN && page.memory() != null)
				.forEach(page -> memories.computeIfAbsent(modelStorage(page), key -> new HashSet<>()).add(page.memory()));
		return pages.stream().map(page -> {
			if (page.extended() == null || page.storage() == null) {
				return page;
			}
			List<Double> sources = memories.getOrDefault(modelStorage(page), Set.of()).stream()
					.filter(memory -> page.extended() % memory == 0
							&& page.extended() <= memory * (1 + MAX_VIRTUAL_RATIO))
					.toList();
			return page.withMemory(sources.size() == 1 ? sources.getFirst() : page.extended());
		}).toList();
	}

	private static String modelStorage(Page page) {
		return page.candidateKey() + ProductDuplicateGroups.KEY_SEPARATOR + format(page.storage());
	}

	private static Report line(String lineKey, List<Page> members, VerticalConfig vertical,
			SameProductCorrections corrections, Map<Long, ProductModelGroup> previous, long nowMillis,
			Duration maxOfferAge, Map<Long, Long> clicks) {
		String baseModel = StringUtils.substringAfterLast(members.getFirst().candidateKey(),
				ProductDuplicateGroups.KEY_SEPARATOR);
		Election lineElection = elect(members.stream().map(Page::product).toList(), baseModel, vertical, previous,
				group -> lineKey.equals(group.getLineKey()), ProductModelGroup::getLineHeadId,
				ProductModelGroup::getLineChallengerId, nowMillis, maxOfferAge, clicks);

		// Same products: the line head first, then by GTIN
		List<Page> ordered = new ArrayList<>(members);
		ordered.sort(Comparator.comparing((Page page) -> !page.product().getId().equals(lineElection.masterId()))
				.thenComparing(Page::product, BY_ID));
		List<List<Page>> same = new ArrayList<>();
		for (Page page : ordered) {
			List<Page> joined = same.stream().filter(group -> joins(page, group, corrections)).findFirst().orElse(null);
			if (joined == null) {
				same.add(new ArrayList<>(List.of(page)));
			} else {
				joined.add(page);
			}
		}

		Report report = Report.EMPTY;
		for (List<Page> group : same) {
			List<Product> products = group.stream().map(Page::product).sorted(BY_ID).toList();
			Set<Long> ids = products.stream().map(Product::getId).collect(Collectors.toSet());
			Election election = elect(products, baseModel, vertical, previous,
					stored -> stored.getGtins() != null && stored.getGtins().size() > 1
							&& ids.contains(stored.getHeadId()),
					ProductModelGroup::getHeadId, ProductModelGroup::getChallengerId, nowMillis, maxOfferAge, clicks);
			List<String> gtins = products.stream().map(Product::gtin).toList();
			for (Page page : group) {
				Relation relation = group.size() > 1 ? Relation.SAME_PRODUCT
						: members.size() > 1 ? Relation.VARIANT : Relation.UNCERTAIN;
				store(page, lineKey, relation, gtins, election, lineElection, group, corrections, vertical, clicks);
				report = sum(report, new Report(1, page.confidence() == Confidence.CERTAIN ? 1 : 0,
						page.confidence() == Confidence.UNPROVEN ? 1 : 0,
						page.confidence() == Confidence.CONTRADICTED ? 1 : 0, isCorrected(page) ? 1 : 0, 0, 0,
						group.size() > 1 ? 1 : 0));
			}
		}
		if (members.size() > 1) {
			report = sum(report, new Report(0, 0, 0, 0, 0, 1, members.size(), 0));
		}
		return report;
	}

	/**
	 * Whether a page of a line is the same product as a group of it: same memory, written the same way ("36 Go" is not
	 * proof of a "12 Go" phone), one known, equal shade and no pack, or the table says {@code SAME} with one of them;
	 * never when the table says {@code SEPARATE} with one of them.
	 */
	private static boolean joins(Page page, List<Page> group, SameProductCorrections corrections) {
		if (group.stream().anyMatch(other -> correction(page, other, corrections, Decision.SEPARATE) != null)) {
			return false;
		}
		Page first = group.getFirst();
		boolean equal = !page.pack() && !first.pack() && page.shade() != null && page.memory() != null
				&& page.shade().equals(first.shade()) && page.memory().equals(first.memory())
				&& Objects.equals(page.extended(), first.extended());
		return equal || group.stream().anyMatch(other -> correction(page, other, corrections, Decision.SAME) != null);
	}

	private static Correction correction(Page page, Page other, SameProductCorrections corrections,
			Decision decision) {
		return corrections.find(page.product().getId(), other.product().getId())
				.filter(found -> found.decision() == decision).orElse(null);
	}

	/**
	 * Head of some pages among the indexable ones (all of them when none is): the most clicks, then the master order,
	 * with the stability rule over the head and challenger the previous batch stored on them.
	 */
	private static Election elect(List<Product> products, String baseModel, VerticalConfig vertical,
			Map<Long, ProductModelGroup> previous, Predicate<ProductModelGroup> same,
			Function<ProductModelGroup, Long> head, Function<ProductModelGroup, Long> challenger, long nowMillis,
			Duration maxOfferAge, Map<Long, Long> clicks) {
		List<Product> eligible = products.stream()
				.filter(product -> ProductIndexability.isIndexable(product, vertical, ProductIndexRule.OFFER_OR_SCORE,
						MASTER_MARKET, nowMillis, maxOfferAge))
				.toList();
		if (eligible.isEmpty()) {
			eligible = products;
		}
		Product winner = ProductDuplicateGroups.electWinner(eligible, baseModel, vertical, nowMillis, maxOfferAge,
				product -> clicks == null ? 0L : clicks.getOrDefault(product.getId(), 0L));
		List<ProductModelGroup> stored = products.stream().map(product -> previous.get(product.getId()))
				.filter(Objects::nonNull).filter(same).toList();
		Long previousHead = mostFrequent(stored.stream().map(head).toList());
		Long previousChallenger = mostFrequent(stored.stream()
				.filter(group -> Objects.equals(head.apply(group), previousHead)).map(challenger).toList());
		return ProductDuplicateGroups.elect(previousHead, previousChallenger, winner.getId(),
				eligible.stream().map(Product::getId).collect(Collectors.toSet()));
	}

	private static Long mostFrequent(List<Long> values) {
		Map<Long, Long> counts = values.stream().filter(Objects::nonNull)
				.collect(Collectors.groupingBy(value -> value, Collectors.counting()));
		return counts.entrySet().stream()
				.max(Comparator.<Map.Entry<Long, Long>>comparingLong(Map.Entry::getValue)
						.thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
				.map(Map.Entry::getKey).orElse(null);
	}

	private static void store(Page page, String lineKey, Relation relation, List<String> gtins, Election election,
			Election lineElection, List<Page> group, SameProductCorrections corrections, VerticalConfig vertical,
			Map<Long, Long> clicks) {
		Product product = page.product();
		List<Evidence> evidence = new ArrayList<>(page.evidence());
		for (Page other : group) {
			Correction same = other == page ? null : correction(page, other, corrections, Decision.SAME);
			if (same != null) {
				evidence.add(new Evidence(EvidenceKind.CORRECTION, Decision.SAME.name(), same.proof(), null,
						other.product().gtin()));
			}
		}
		ProductModelGroup link = new ProductModelGroup();
		link.setCandidateKey(page.candidateKey());
		link.setVertical(vertical.getId());
		link.setRelation(relation);
		link.setConfidence(page.confidence());
		link.setEvidence(evidence);
		link.setGtins(new ArrayList<>(gtins));
		link.setHeadId(election.masterId());
		link.setChallengerId(election.challengerId());
		link.setHead(product.getId().equals(election.masterId()));
		link.setName(page.name());
		link.setLineKey(lineKey);
		link.setLineHeadId(lineElection.masterId());
		link.setLineChallengerId(lineElection.challengerId());
		link.setLineHead(product.getId().equals(lineElection.masterId()));
		link.setShade(page.shade());
		link.setClicks(clicks == null ? null : clicks.getOrDefault(product.getId(), 0L));
		product.setModelGroup(link);
	}

	private static Report sum(Report a, Report b) {
		return new Report(a.named() + b.named(), a.certain() + b.certain(), a.unproven() + b.unproven(),
				a.contradicted() + b.contradicted(), a.corrected() + b.corrected(), a.lines() + b.lines(),
				a.linedPages() + b.linedPages(), a.samePages() + b.samePages());
	}

	/** Whether the link stored on the page comes from the corrections table. */
	private static boolean isCorrected(Page page) {
		return page.product().getModelGroup().getEvidence().stream()
				.anyMatch(item -> item.kind() == EvidenceKind.CORRECTION);
	}
}
