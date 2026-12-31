package org.open4goods.model.product;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToLongFunction;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.vertical.MasterCanonicalConfig;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * The rule grouping the pages of the same product under several GTINs, and electing their master page (SEO lot I.7,
 * GOU-2733, decided on study GOU-2712).
 *
 * <p><b>Group (L1).</b> Same vertical, same normalised brand and same base model ({@link #groupKey}). The brand is
 * upper-cased, the vertical brand aliases ({@code brandsAlias}) are applied, then only letters and digits are kept
 * and the group aliases of {@link #BRAND_ALIASES} are applied. The base model is the referential {@code MODEL} cut at
 * its first {@code /}, {@code .} or {@code #} (distributor or regional suffix such as {@code /EF}, {@code .AEU}),
 * normalised like the brand. The {@code akaModels} never extend a group: they merge different products. The model can
 * be wrong, so the pages of a key that sell a bundle, another product or no appliance at all leave the group and stand
 * alone ({@link DuplicateGroupOutsiders}, GOU-5381); they can then be neither its master nor canonicalised to it.</p>
 *
 * <p><b>Master page.</b> Chosen among the members that are indexable ({@link ProductIndexability}, D2), in this
 * order: the most active offers on the French market; then the ImpactScore (of the vertical's current methodology
 * before another one, then the highest score); then a manufacturer GTIN (not a 36/37 distributor prefix, except 3660);
 * then a slug that contains the model; finally the smallest GTIN. A group without indexable member has no master and
 * falls entirely under D2.</p>
 *
 * <p><b>Stability.</b> The batch computes the group every night and stores it on every member
 * ({@link ProductDuplicateGroup}). A new page replaces the master only after winning two batches in a row; the master
 * changes at once when it left the group or is no longer indexable.</p>
 *
 * <p><b>Single index rule</b>, evaluated in order: a grouped page that is not the master points its canonical to the
 * master page, leaves the sitemap and is never {@code noindex} ({@link #isCanonicalisedDuplicate}); otherwise D2
 * applies. This only happens in a vertical whose {@code masterCanonical.enabled} is {@code true}, and never in
 * {@link #EXCLUDED_VERTICALS}.</p>
 */
public final class ProductDuplicateGroups {

	/**
	 * Market whose offers elect the master page: the group is stored once, for every edition, and follows the rule of
	 * the French site. An offer of another market neither makes a page eligible nor counts among its offers (GOU-4375).
	 */
	private static final Market MASTER_MARKET = Market.FR;

	/**
	 * Verticals never concerned: their groups are true variants (capacity, colour), they wait for a single page with
	 * a variant selector (option b of GOU-2712).
	 */
	public static final Set<String> EXCLUDED_VERTICALS = Set.of("smartphones");

	/**
	 * Aliases between normalised brands (letters and digits only) that the vertical {@code brandsAlias} do not merge,
	 * measured by the study GOU-2712.
	 */
	static final Map<String, String> BRAND_ALIASES = Map.of(
			"HOTPOINTARISTON", "HOTPOINT",
			"MIELECIEKG", "MIELE",
			"MEDIONAG", "MEDION",
			"CCANDY", "CANDY",
			"SEVERINELEKTROGRATEGMBH", "SEVERINELEKTROGERATEGMBH",
			"SHENZHENDOOGEEHENGTONGTECHNOLOGYCOLTD", "DOOGEE");

	/** Separator of the group key parts. */
	static final String KEY_SEPARATOR = "|";

	private static final Pattern NOT_ALPHANUMERIC = Pattern.compile("[^A-Z0-9]");
	private static final Pattern MODEL_SUFFIX = Pattern.compile("[/.#]");
	private static final Pattern LEADING_GTIN = Pattern.compile("^\\d+-");
	private static final int GTIN_LENGTH = 13;

	/** Order of the master page: the first candidate wins. */
	static final Comparator<Candidate> MASTER_ORDER = Comparator
			.comparingInt(Candidate::activeOffers).reversed()
			.thenComparing(Comparator.comparingInt(Candidate::scoreTier).reversed())
			.thenComparing(Comparator.comparingDouble(Candidate::scoreValue).reversed())
			.thenComparing(Candidate::manufacturerGtin, Comparator.reverseOrder())
			.thenComparing(Candidate::slugHasModel, Comparator.reverseOrder())
			.thenComparingLong(Candidate::id);

	private ProductDuplicateGroups() {
	}

	/**
	 * Figures of one vertical computation, logged by the batch.
	 *
	 * @param groups             groups of at least two pages
	 * @param groupedPages       pages in those groups
	 * @param canonicalisedPages pages of those groups that are not the master (canonical to the master once enabled)
	 * @param groupsWithoutMaster groups without indexable member, left to D2
	 * @param masterChanges      groups whose master changed in this computation
	 * @param pendingChallengers groups whose master was beaten once, and changes if beaten again by the next batch
	 * @param outsiders          pages left out of the group of their key ({@link DuplicateGroupOutsiders})
	 */
	public record Report(int groups, int groupedPages, int canonicalisedPages, int groupsWithoutMaster,
			int masterChanges, int pendingChallengers, int outsiders) {

		/** Report of a vertical that is not concerned. */
		public static final Report EMPTY = new Report(0, 0, 0, 0, 0, 0, 0);
	}

	/**
	 * What the master order reads of a page.
	 *
	 * @param product          the page
	 * @param activeOffers     number of active offers
	 * @param scoreTier        2 for an ImpactScore of the vertical's current methodology, 1 for another one, 0 none
	 * @param scoreValue       value of that score, 0 without score
	 * @param manufacturerGtin whether the GTIN is not a distributor one ({@link #isManufacturerGtin})
	 * @param slugHasModel     whether the slug contains the base model
	 * @param id               the GTIN, as a number
	 */
	record Candidate(Product product, int activeOffers, int scoreTier, double scoreValue, boolean manufacturerGtin,
			boolean slugHasModel, long id) {
	}

	/**
	 * Outcome of the stability rule.
	 *
	 * @param masterId     elected master, {@code null} without indexable member
	 * @param challengerId page that won this batch without being elected yet, {@code null} otherwise
	 */
	record Election(Long masterId, Long challengerId) {
	}

	/**
	 * Whether the vertical can hold duplicate groups at all.
	 *
	 * @param vertical vertical, may be {@code null}
	 * @return {@code false} for an unknown vertical and the {@link #EXCLUDED_VERTICALS}
	 */
	public static boolean isConcerned(VerticalConfig vertical) {
		return vertical != null && vertical.getId() != null && !EXCLUDED_VERTICALS.contains(vertical.getId());
	}

	/**
	 * Whether the duplicate pages of a vertical point their canonical to the master page.
	 *
	 * @param vertical              vertical, may be {@code null}
	 * @param extraEnabledVerticals vertical ids enabled in one environment whatever their YAML flag (beta check), may
	 *                              be {@code null}
	 * @return {@code true} when the vertical is concerned and enabled by its flag or by the environment
	 */
	public static boolean isEnabled(VerticalConfig vertical, Set<String> extraEnabledVerticals) {
		if (!isConcerned(vertical)) {
			return false;
		}
		MasterCanonicalConfig config = vertical.getMasterCanonical();
		return (config != null && config.isEnabled())
				|| (extraEnabledVerticals != null && extraEnabledVerticals.contains(vertical.getId()));
	}

	/**
	 * The stored group of a product when it is usable: computed in the product's vertical, with a master and at least
	 * two pages.
	 *
	 * @param product product, may be {@code null}
	 * @return the group, or {@code null}
	 */
	public static ProductDuplicateGroup activeGroup(Product product) {
		ProductDuplicateGroup group = product == null ? null : product.getDuplicateGroup();
		if (group == null || group.getMasterId() == null || group.getGtins() == null || group.getGtins().size() < 2) {
			return null;
		}
		return Objects.equals(group.getVertical(), product.getVertical()) ? group : null;
	}

	/**
	 * First step of the single index rule: whether a page is a grouped page that is not the master, in a vertical that
	 * enables the canonical to the master page. Such a page points its canonical to the master, leaves the sitemap and
	 * is never {@code noindex}.
	 *
	 * @param product               product, may be {@code null}
	 * @param vertical              the product's vertical, may be {@code null}
	 * @param extraEnabledVerticals vertical ids enabled in one environment (beta check), may be {@code null}
	 * @return {@code true} when the page is canonicalised to its master page
	 */
	public static boolean isCanonicalisedDuplicate(Product product, VerticalConfig vertical,
			Set<String> extraEnabledVerticals) {
		ProductDuplicateGroup group = activeGroup(product);
		return group != null && isEnabled(vertical, extraEnabledVerticals)
				&& !group.getMasterId().equals(product.getId());
	}

	/**
	 * Normalise a brand for the group key.
	 *
	 * @param brand           referential brand, may be {@code null}
	 * @param verticalAliases the vertical {@code brandsAlias} (upper-case keys), may be {@code null}
	 * @return letters and digits only, upper-case, aliases applied; empty when no brand
	 */
	public static String normaliseBrand(String brand, Map<String, String> verticalAliases) {
		if (StringUtils.isBlank(brand)) {
			return "";
		}
		String upper = StringUtils.stripAccents(StringUtils.normalizeSpace(brand)).toUpperCase(Locale.ROOT);
		if (verticalAliases != null && verticalAliases.containsKey(upper)) {
			upper = StringUtils.stripAccents(verticalAliases.get(upper)).toUpperCase(Locale.ROOT);
		}
		String normalised = alphanumeric(upper);
		return BRAND_ALIASES.getOrDefault(normalised, normalised);
	}

	/**
	 * Base model of the group key: the model cut at its first {@code /}, {@code .} or {@code #}, letters and digits
	 * only.
	 *
	 * @param model referential model, may be {@code null}
	 * @return the base model, empty when none
	 */
	public static String baseModel(String model) {
		if (StringUtils.isBlank(model)) {
			return "";
		}
		String upper = StringUtils.stripAccents(model).toUpperCase(Locale.ROOT);
		return alphanumeric(MODEL_SUFFIX.split(upper, 2)[0]);
	}

	/**
	 * Group key of a page.
	 *
	 * @param product  product
	 * @param vertical the product's vertical
	 * @return {@code vertical|brand|baseModel}, or {@code null} when the brand or the base model is missing
	 */
	public static String groupKey(Product product, VerticalConfig vertical) {
		if (product == null || vertical == null) {
			return null;
		}
		String brand = normaliseBrand(product.brand(), vertical.getBrandsAlias());
		String base = baseModel(product.model());
		if (brand.isEmpty() || base.isEmpty()) {
			return null;
		}
		return vertical.getId() + KEY_SEPARATOR + brand + KEY_SEPARATOR + base;
	}

	/**
	 * Whether a GTIN is a manufacturer one: GS1 France prefixes 36 and 37 are mostly distributor GTINs, except 3660.
	 *
	 * @param id the GTIN, as a number
	 * @return {@code false} for a 36 or 37 prefix other than 3660
	 */
	static boolean isManufacturerGtin(long id) {
		String gtin = StringUtils.leftPad(String.valueOf(id), GTIN_LENGTH, '0');
		return gtin.startsWith("3660") || !(gtin.startsWith("36") || gtin.startsWith("37"));
	}

	/**
	 * Compute the groups of a vertical and store them on its pages.
	 *
	 * <p>Every page of the cohort gets its group, or {@code null} when it is alone in its group, has no group key or is
	 * not the product of the group.
	 * The previous groups, read on the pages, feed the stability rule. A vertical that is not concerned
	 * ({@link #isConcerned}) gets no group at all.</p>
	 *
	 * @param cohort      the pages of the vertical: in the vertical and not excluded
	 * @param vertical    the vertical
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @return the figures of the computation
	 */
	public static Report assign(Collection<Product> cohort, VerticalConfig vertical, long nowMillis,
			Duration maxOfferAge) {
		if (!isConcerned(vertical)) {
			cohort.forEach(product -> product.setDuplicateGroup(null));
			return Report.EMPTY;
		}
		Map<String, List<Product>> byKey = new LinkedHashMap<>();
		for (Product product : cohort) {
			String key = groupKey(product, vertical);
			if (key == null) {
				product.setDuplicateGroup(null);
			} else {
				byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(product);
			}
		}

		int groups = 0;
		int groupedPages = 0;
		int canonicalised = 0;
		int withoutMaster = 0;
		int masterChanges = 0;
		int pending = 0;
		int outsiders = 0;
		Set<Product> notAppliances = DuplicateGroupOutsiders.notAppliances(cohort);
		for (Map.Entry<String, List<Product>> entry : byKey.entrySet()) {
			List<Product> members = entry.getValue();
			String[] keyParts = StringUtils.split(entry.getKey(), KEY_SEPARATOR);
			String base = keyParts[2];
			if (members.size() > 1) {
				outsiders += removeOutsiders(members, notAppliances, keyParts[1]);
			}
			if (members.size() < 2) {
				members.forEach(product -> product.setDuplicateGroup(null));
				continue;
			}

			List<Product> eligible = members.stream()
					.filter(product -> ProductIndexability.isIndexable(product, vertical, ProductIndexRule.OFFER_OR_SCORE,
							MASTER_MARKET, nowMillis, maxOfferAge))
					.toList();
			Product winner = electWinner(eligible, base, vertical, nowMillis, maxOfferAge);
			ProductDuplicateGroup previous = previousGroup(members, entry.getKey());
			Election election = elect(previous == null ? null : previous.getMasterId(),
					previous == null ? null : previous.getChallengerId(),
					winner == null ? null : winner.getId(),
					eligible.stream().map(Product::getId).collect(Collectors.toSet()));
			Product master = members.stream()
					.filter(product -> Objects.equals(product.getId(), election.masterId()))
					.findFirst().orElse(null);

			groups++;
			groupedPages += members.size();
			if (master == null) {
				withoutMaster++;
			} else {
				canonicalised += members.size() - 1;
			}
			if (previous != null && previous.getMasterId() != null
					&& !Objects.equals(previous.getMasterId(), election.masterId())) {
				masterChanges++;
			}
			if (election.challengerId() != null) {
				pending++;
			}
			List<String> gtins = members.stream().map(Product::gtin).toList();
			for (Product member : members) {
				member.setDuplicateGroup(
						group(entry.getKey(), vertical.getId(), master, election.challengerId(), gtins, member));
			}
		}
		return new Report(groups, groupedPages, canonicalised, withoutMaster, masterChanges, pending, outsiders);
	}

	/**
	 * Sort the pages of a key by id, then take out those that do not sell the product of the group and clear their
	 * stored group.
	 *
	 * @return the number of pages taken out
	 */
	private static int removeOutsiders(List<Product> members, Set<Product> notAppliances, String brand) {
		int before = members.size();
		members.sort(Comparator.comparing(Product::getId, Comparator.nullsLast(Comparator.naturalOrder())));
		List<Product> outsiders = new ArrayList<>(members.stream().filter(notAppliances::contains).toList());
		members.removeAll(outsiders);
		if (members.size() > 1) {
			outsiders.addAll(DuplicateGroupOutsiders.of(members, brand));
			members.removeAll(outsiders);
		}
		outsiders.forEach(product -> product.setDuplicateGroup(null));
		return before - members.size();
	}

	/**
	 * The page the master order puts first.
	 *
	 * @param eligible    indexable pages of the group
	 * @param baseModel   base model of the group
	 * @param vertical    the vertical
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @return the winner, {@code null} when no page is eligible
	 */
	static Product electWinner(Collection<Product> eligible, String baseModel, VerticalConfig vertical,
			long nowMillis, Duration maxOfferAge) {
		return electWinner(eligible, baseModel, vertical, nowMillis, maxOfferAge, product -> 0L);
	}

	/**
	 * The page with the most clicks, then the page the master order puts first (ADR 0031 section 4).
	 *
	 * @param eligible    indexable pages of the group
	 * @param baseModel   base model of the group
	 * @param vertical    the vertical
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @param clicks      clicks of a page, 0 when unknown
	 * @return the winner, {@code null} when no page is eligible
	 */
	static Product electWinner(Collection<Product> eligible, String baseModel, VerticalConfig vertical,
			long nowMillis, Duration maxOfferAge, ToLongFunction<Product> clicks) {
		Comparator<Candidate> order = Comparator.<Candidate>comparingLong(candidate -> clicks.applyAsLong(
				candidate.product())).reversed().thenComparing(MASTER_ORDER);
		return eligible.stream()
				.map(product -> candidate(product, baseModel, vertical, nowMillis, maxOfferAge))
				.min(order)
				.map(Candidate::product)
				.orElse(null);
	}

	/**
	 * Stability rule: the winner of this batch replaces the master only when it already won the previous batch, or
	 * when the previous master is gone or no longer eligible.
	 *
	 * @param previousMaster     master stored by the previous batch, may be {@code null}
	 * @param previousChallenger challenger stored by the previous batch, may be {@code null}
	 * @param winner             winner of this batch, {@code null} without eligible page
	 * @param eligible           ids of the eligible pages of this batch
	 * @return the master and the challenger to store
	 */
	static Election elect(Long previousMaster, Long previousChallenger, Long winner, Set<Long> eligible) {
		if (winner == null) {
			return new Election(null, null);
		}
		if (previousMaster == null || !eligible.contains(previousMaster) || winner.equals(previousMaster)
				|| winner.equals(previousChallenger)) {
			return new Election(winner, null);
		}
		return new Election(previousMaster, winner);
	}

	/**
	 * The group stored by the previous batch: the master most members hold (the smallest id on a tie), with the
	 * challenger most of them hold.
	 */
	static ProductDuplicateGroup previousGroup(List<Product> members, String key) {
		List<ProductDuplicateGroup> stored = members.stream()
				.map(Product::getDuplicateGroup)
				.filter(Objects::nonNull)
				.filter(group -> key.equals(group.getKey()))
				.toList();
		if (stored.isEmpty()) {
			return null;
		}
		Long master = mostFrequent(stored.stream().map(ProductDuplicateGroup::getMasterId).toList());
		Long challenger = mostFrequent(stored.stream()
				.filter(group -> Objects.equals(group.getMasterId(), master))
				.map(ProductDuplicateGroup::getChallengerId)
				.toList());
		ProductDuplicateGroup previous = new ProductDuplicateGroup();
		previous.setKey(key);
		previous.setMasterId(master);
		previous.setChallengerId(challenger);
		return previous;
	}

	private static Long mostFrequent(List<Long> values) {
		Map<Long, Long> counts = values.stream().filter(Objects::nonNull)
				.collect(Collectors.groupingBy(value -> value, Collectors.counting()));
		return counts.entrySet().stream()
				.max(Comparator.<Map.Entry<Long, Long>>comparingLong(Map.Entry::getValue)
						.thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
				.map(Map.Entry::getKey)
				.orElse(null);
	}

	private static Candidate candidate(Product product, String baseModel, VerticalConfig vertical, long nowMillis,
			Duration maxOfferAge) {
		Score shown = ProductIndexability.shownImpactScore(product, vertical);
		Score any = product.getScores() == null ? null : product.ecoscore();
		int tier = shown != null ? 2 : any != null && any.getValue() != null ? 1 : 0;
		Score score = shown != null ? shown : any;
		double value = tier == 0 || score.getValue() == null ? 0 : score.getValue();
		return new Candidate(product, ProductIndexability.activeOffersCount(product, MASTER_MARKET, nowMillis, maxOfferAge), tier,
				value, product.getId() != null && isManufacturerGtin(product.getId()), slugHasModel(product, baseModel),
				product.getId() == null ? Long.MAX_VALUE : product.getId());
	}

	/**
	 * Whether the page slug, without its leading GTIN, contains the base model.
	 */
	static boolean slugHasModel(Product product, String baseModel) {
		String slug = ProductCanonicalUrl.slug(product, Edition.FR_FR);
		if (StringUtils.isBlank(slug) || StringUtils.isBlank(baseModel)) {
			return false;
		}
		String tail = LEADING_GTIN.matcher(slug.trim()).replaceFirst("");
		return alphanumeric(StringUtils.stripAccents(tail).toUpperCase(Locale.ROOT)).contains(baseModel);
	}

	private static ProductDuplicateGroup group(String key, String vertical, Product master, Long challengerId,
			List<String> gtins, Product member) {
		ProductDuplicateGroup group = new ProductDuplicateGroup();
		group.setKey(key);
		group.setVertical(vertical);
		if (master != null) {
			group.setMasterId(master.getId());
			group.setMasterGtin(master.gtin());
			Map<String, String> url = master.getNames() == null || master.getNames().getUrl() == null
					? new HashMap<>()
					: new HashMap<>(master.getNames().getUrl());
			group.setMasterUrl(url);
			group.setChallengerId(challengerId);
			group.setCanonicalised(!Objects.equals(master.getId(), member.getId()));
		}
		group.setGtins(new ArrayList<>(gtins));
		return group;
	}

	private static String alphanumeric(String value) {
		return NOT_ALPHANUMERIC.matcher(value).replaceAll("");
	}
}
