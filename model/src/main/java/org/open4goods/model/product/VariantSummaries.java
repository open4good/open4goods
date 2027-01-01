package org.open4goods.model.product;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.TwinOffers.Difference;
import org.open4goods.model.product.VariantList.Variant;
import org.open4goods.model.product.VariantPrices.BestPrice;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * Summary of each line on its head and list of the variants of each model on its pages (ADR 0031 sections 4 and 5,
 * GOU-5760), from the links of {@link VariantLines}. Computed by the batch whatever {@code variants.enabled}, and by the
 * pass of the api between two batches when the variants of the vertical are on: both call {@link #compute}.
 *
 * <p>Prices are those of the offers of each page, never of its twins: a page joined as the same product counts its own
 * offers once. An offer counts while it stays active for {@link TwinOffers#EXPIRY_MARGIN}, the rule of the twins, so
 * that a stored price outlives no offer between two passes. An offer without condition is in no bucket.</p>
 *
 * <p>The variants of a model are its {@code CERTAIN} pages, one per product (the head of the pages joined as the same
 * product carries their offers), and, on a page that is not {@code CERTAIN}, the page itself: its storage or its name
 * is not proven, so it is left out of the grid of the other pages.</p>
 */
public final class VariantSummaries {

	/**
	 * Variants a page lists when its model has more, unless its cells need more: the list always holds the cheapest
	 * variants of each cell (ADR 0031 section 5, GOU-5978).
	 */
	public static final int LISTED_VARIANTS = 60;

	/** Variants stored at most on a page; when the cells need more, the page shows the lines only. */
	public static final int MAX_VARIANTS = 120;

	private static final Comparator<Product> BY_ID = Comparator.comparing(Product::getId);

	/** Display order of the variants: storage, memory, colour, shade, GTIN. */
	private static final Comparator<Variant> ORDER = Comparator
			.comparing(Variant::storage, Comparator.nullsLast(Comparator.<Double>naturalOrder()))
			.thenComparing(Variant::memory, Comparator.nullsLast(Comparator.<Double>naturalOrder()))
			.thenComparing(Variant::color, Comparator.nullsLast(Comparator.<String>naturalOrder()))
			.thenComparing(Variant::shade, Comparator.nullsLast(Comparator.<String>naturalOrder()))
			.thenComparing(Variant::gtin, Comparator.nullsLast(Comparator.<String>naturalOrder()));

	private VariantSummaries() {
	}

	/**
	 * What a page carries.
	 *
	 * @param line     summary of its line, on the line head only, {@code null} elsewhere
	 * @param variants the products of its model
	 */
	public record Summary(LineSummary line, VariantList variants) {

		/**
		 * @param group link stored on a page, may be {@code null}
		 * @return what it carries
		 */
		public static Summary of(ProductModelGroup group) {
			return group == null ? new Summary(null, null) : new Summary(group.getLine(), group.getVariants());
		}
	}

	/**
	 * Store the summaries on the pages of a cohort the batch has just linked ({@link VariantLines#assign}).
	 *
	 * @param cohort      the pages of the vertical, not excluded
	 * @param vertical    the vertical
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 */
	public static void assign(Collection<Product> cohort, VerticalConfig vertical, long nowMillis,
			Duration maxOfferAge) {
		compute(cohort, vertical, nowMillis, maxOfferAge).forEach((page, summary) -> {
			page.getModelGroup().setLine(summary.line());
			page.getModelGroup().setVariants(summary.variants());
		});
	}

	/**
	 * Fields of a page the computation reads, for a reader that loads part of the source.
	 *
	 * @param vertical the vertical
	 * @return the paths of the GTIN, the slugs and the axes; offers and {@code modelGroup} are not listed
	 */
	public static List<String> sourceFields(VerticalConfig vertical) {
		VariantLines.Axes axes = VariantLines.axes(vertical);
		List<String> fields = new ArrayList<>(List.of("id", "excluded", "attributes.referentielAttributes.GTIN",
				"names.url"));
		if (axes != null) {
			Stream.of(axes.storage(), axes.memory(), axes.colour()).filter(Objects::nonNull)
					.forEach(key -> fields.add("attributes.indexed." + key));
		}
		return fields;
	}

	/**
	 * The summaries of the named pages of a vertical. Every page of a model must be given: a page left out (excluded,
	 * moved to another vertical) is left out of the lines and variants of the others.
	 *
	 * @param pages       pages of the vertical with the link of the last batch
	 * @param vertical    the vertical
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @return by page with a name of the vertical, not excluded, what it carries; empty for a vertical without variants
	 */
	public static Map<Product, Summary> compute(Collection<Product> pages, VerticalConfig vertical, long nowMillis,
			Duration maxOfferAge) {
		Map<Product, Summary> summaries = new LinkedHashMap<>();
		VariantLines.Axes axes = VariantLines.axes(vertical);
		if (axes == null) {
			return summaries;
		}
		Map<String, List<Product>> models = new TreeMap<>();
		for (Product page : pages) {
			ProductModelGroup group = page.getModelGroup();
			if (!page.isExcluded() && page.getId() != null && group != null && group.getCandidateKey() != null
					&& group.getLineKey() != null && vertical.getId().equals(group.getVertical())) {
				models.computeIfAbsent(group.getCandidateKey(), key -> new ArrayList<>()).add(page);
			}
		}
		Window window = new Window(nowMillis - maxOfferAge.minus(TwinOffers.EXPIRY_MARGIN).toMillis(),
				nowMillis + TwinOffers.EXPIRY_MARGIN.toMillis());
		for (List<Product> model : models.values()) {
			model.sort(BY_ID);
			Map<Long, List<Product>> products = new TreeMap<>();
			Map<String, List<Product>> lines = new TreeMap<>();
			for (Product page : model) {
				ProductModelGroup group = page.getModelGroup();
				if (group.getConfidence() == Confidence.CERTAIN) {
					products.computeIfAbsent(Objects.requireNonNullElse(group.getHeadId(), page.getId()),
							head -> new ArrayList<>()).add(page);
				}
				lines.computeIfAbsent(group.getLineKey(), key -> new ArrayList<>()).add(page);
			}
			Map<Long, Variant> byHead = new LinkedHashMap<>();
			products.forEach((head, joined) -> byHead.put(head, variant(head, joined, axes, window)));
			List<Variant> certain = List.copyOf(byHead.values());
			for (Product page : model) {
				ProductModelGroup group = page.getModelGroup();
				LineSummary line = Boolean.TRUE.equals(group.getLineHead())
						? line(lines.get(group.getLineKey()), axes, window)
						: null;
				List<Variant> variants = certain;
				Variant own;
				if (group.getConfidence() == Confidence.CERTAIN) {
					own = byHead.get(Objects.requireNonNullElse(group.getHeadId(), page.getId()));
				} else {
					own = variant(page.getId(), List.of(page), axes, window);
					variants = new ArrayList<>(certain);
					variants.add(own);
				}
				summaries.put(page, new Summary(line, list(variants, own.gtin())));
			}
		}
		return summaries;
	}

	/**
	 * Tells whether the summaries stored on a page must be written again, as {@link TwinOffers#difference}: a price, a
	 * count, an end of validity or an axis that changed, or a best offer that went back to an older one, is a change; a
	 * best offer seen again whose stored date is older than {@link TwinOffers#RENEWAL_AGE} is a renewal.
	 *
	 * @param stored    what the page carries, may be {@code null}
	 * @param computed  result of {@link #compute}, may be {@code null}
	 * @param nowMillis current instant, epoch milliseconds
	 * @return the difference
	 */
	public static Difference difference(Summary stored, Summary computed, long nowMillis) {
		Summary before = stored == null ? new Summary(null, null) : stored;
		Summary after = computed == null ? new Summary(null, null) : computed;
		if (!map(before, VariantSummaries::undated).equals(map(after, VariantSummaries::undated))) {
			return Difference.CHANGED;
		}
		List<Long> old = new ArrayList<>();
		List<Long> current = new ArrayList<>();
		map(before, price -> collect(price, old));
		map(after, price -> collect(price, current));
		Difference difference = Difference.NONE;
		for (int i = 0; i < current.size(); i++) {
			Long copied = old.get(i);
			Long seen = current.get(i);
			if (copied == null || seen == null) {
				if (!Objects.equals(copied, seen)) {
					return Difference.CHANGED;
				}
				continue;
			}
			if (seen < copied) {
				return Difference.CHANGED;
			}
			if (seen > copied && nowMillis - copied > TwinOffers.RENEWAL_AGE.toMillis()) {
				difference = Difference.RENEWED;
			}
		}
		return difference;
	}

	/** Oldest seen date and instant at which an offer must still be valid to count. */
	private record Window(long seenSince, long validAt) {
	}

	private static LineSummary line(List<Product> pages, VariantLines.Axes axes, Window window) {
		TreeSet<String> colors = new TreeSet<>();
		if (axes.colour() != null) {
			pages.stream().map(page -> value(page, axes.colour())).filter(Objects::nonNull).forEach(colors::add);
		}
		Map<Market, VariantPrices> prices = prices(pages, window);
		return prices == null && colors.isEmpty() ? null
				: new LineSummary(prices, colors.isEmpty() ? null : new ArrayList<>(colors));
	}

	/** The variant of a product: the axes, GTIN and slugs of its head, the offers of all its pages. */
	private static Variant variant(Long headId, List<Product> pages, VariantLines.Axes axes, Window window) {
		Product head = pages.stream().filter(page -> page.getId().equals(headId)).findFirst()
				.orElse(pages.getFirst());
		Map<String, String> url = head.getNames() == null || head.getNames().getUrl() == null
				|| head.getNames().getUrl().isEmpty() ? null : new TreeMap<>(head.getNames().getUrl());
		// The memory of its line, which may come from the titles alone: VariantLines.isInLine compares it with the key
		Double lineMemory = VariantLines.lineMemory(head.getModelGroup());
		return new Variant(head.gtin(), VariantLines.stored(head, axes.storage()),
				axes.memory() == null || lineMemory != null ? lineMemory : VariantLines.stored(head, axes.memory()),
				axes.colour() == null ? null : value(head, axes.colour()), head.getModelGroup().getShade(), url,
				prices(pages, window));
	}

	/** Capacity of a variant: a column of the grid. */
	private record Capacity(Double storage, Double memory) {
	}

	/** What the grid tells apart. */
	private record Cell(Capacity capacity, String color, String shade) {

		static Cell of(Variant variant) {
			return new Cell(capacityOf(variant), variant.color(), variant.shade());
		}
	}

	private static Capacity capacityOf(Variant variant) {
		return new Capacity(variant.storage(), variant.memory());
	}

	/**
	 * The list of a page: all the variants up to {@link #LISTED_VARIANTS}. Beyond, the page's own and the cheapest of
	 * each cell, by market and condition, then the others, those with an offer first. The cheapest of each capacity, then
	 * one variant of each cell, come before the rest: they are the last ones {@link #MAX_VARIANTS} cuts.
	 */
	private static VariantList list(List<Variant> variants, String own) {
		List<Variant> ordered = new ArrayList<>(variants);
		ordered.sort(ORDER);
		if (ordered.size() <= LISTED_VARIANTS) {
			return new VariantList(ordered.size(), ordered);
		}
		ordered.sort(Comparator.comparing((Variant variant) -> !Objects.equals(variant.gtin(), own))
				.thenComparing(variant -> !variant.hasOffer()).thenComparing(ORDER));
		Map<Cell, Set<Variant>> cells = new LinkedHashMap<>();
		ordered.stream().collect(Collectors.groupingBy(Cell::of, LinkedHashMap::new, Collectors.toList()))
				.forEach((cell, named) -> cells.put(cell, cheapest(named)));
		Set<Variant> needed = new LinkedHashSet<>();
		needed.add(ordered.getFirst());
		ordered.stream().collect(Collectors.groupingBy(VariantSummaries::capacityOf, LinkedHashMap::new,
				Collectors.toList())).values().forEach(line -> needed.addAll(cheapest(line)));
		cells.values().forEach(cell -> needed.add(cell.iterator().next()));
		cells.values().forEach(needed::addAll);
		boolean linesOnly = needed.size() > MAX_VARIANTS;
		int size = Math.clamp(needed.size(), LISTED_VARIANTS, MAX_VARIANTS);
		needed.addAll(ordered);
		return new VariantList(ordered.size(), needed.stream().limit(size).sorted(ORDER).toList(), linesOnly);
	}

	/** The cheapest variant of each market and condition, the first of the order given on a tie or without any offer. */
	private static Set<Variant> cheapest(List<Variant> variants) {
		Set<Variant> cheapest = new LinkedHashSet<>();
		for (Market market : Market.values()) {
			for (ProductCondition condition : List.of(ProductCondition.NEW, ProductCondition.OCCASION)) {
				variants.stream().filter(variant -> price(variant, market, condition) != null)
						.min(Comparator.comparing(variant -> price(variant, market, condition)))
						.ifPresent(cheapest::add);
			}
		}
		return cheapest.isEmpty() ? Set.of(variants.getFirst()) : cheapest;
	}

	private static Double price(Variant variant, Market market, ProductCondition condition) {
		VariantPrices prices = variant.prices() == null ? null : variant.prices().get(market);
		BestPrice best = prices == null ? null : prices.of(condition);
		return best == null ? null : best.price();
	}

	/** By market, the best active offer of each bucket over the offers of the pages; {@code null} without any. */
	private static Map<Market, VariantPrices> prices(List<Product> pages, Window window) {
		Map<Market, Map<ProductCondition, List<AggregatedPrice>>> offers = new EnumMap<>(Market.class);
		for (Product page : pages) {
			if (page.getPrice() == null) {
				continue;
			}
			for (Market market : page.getPrice().knownMarkets()) {
				for (AggregatedPrice offer : TwinOffers.activeOffers(page.getPrice().forMarket(market), market,
						window.seenSince(), window.validAt())) {
					if (offer.getProductState() != null) {
						offers.computeIfAbsent(market, key -> new EnumMap<>(ProductCondition.class))
								.computeIfAbsent(offer.getProductState().bucket(), key -> new ArrayList<>()).add(offer);
					}
				}
			}
		}
		Map<Market, VariantPrices> prices = new EnumMap<>(Market.class);
		offers.forEach((market, buckets) -> prices.put(market, new VariantPrices(
				best(buckets.get(ProductCondition.NEW)), best(buckets.get(ProductCondition.OCCASION)))));
		return prices.isEmpty() ? null : prices;
	}

	/** The cheapest offer, ties broken by the display order so that two computations compare. */
	private static BestPrice best(List<AggregatedPrice> offers) {
		if (offers == null || offers.isEmpty()) {
			return null;
		}
		AggregatedPrice best = offers.stream().min(Comparator.comparing(AggregatedPrice::getPrice)
				.thenComparing(AggregatedPrice.DISPLAY_ORDER)).orElseThrow();
		return new BestPrice(best.getPrice(), offers.size(), best.getTimeStamp(), best.getExpiresAt());
	}

	private static String value(Product page, String key) {
		if (page.getAttributes() == null || page.getAttributes().getIndexed() == null) {
			return null;
		}
		IndexedAttribute attribute = page.getAttributes().getIndexed().get(key);
		return attribute == null || StringUtils.isBlank(attribute.getValue()) ? null : attribute.getValue();
	}

	private static BestPrice undated(BestPrice price) {
		return new BestPrice(price.price(), price.offersCount(), null, price.expiresAt());
	}

	private static BestPrice collect(BestPrice price, List<Long> dates) {
		dates.add(price.timeStamp());
		return price;
	}

	/** The summary with each best price replaced, visited in a stable order: line, then variants, by market. */
	private static Summary map(Summary summary, UnaryOperator<BestPrice> operator) {
		LineSummary line = summary.line() == null ? null
				: new LineSummary(map(summary.line().prices(), operator), summary.line().colors());
		VariantList variants = summary.variants() == null ? null
				: new VariantList(summary.variants().count(), summary.variants().pages() == null ? null
						: summary.variants().pages().stream()
								.map(variant -> new Variant(variant.gtin(), variant.storage(), variant.memory(),
										variant.color(), variant.shade(), variant.url(),
										map(variant.prices(), operator)))
								.toList(),
						summary.variants().linesOnly());
		return new Summary(line, variants);
	}

	private static Map<Market, VariantPrices> map(Map<Market, VariantPrices> prices,
			UnaryOperator<BestPrice> operator) {
		if (prices == null) {
			return null;
		}
		Map<Market, VariantPrices> mapped = new EnumMap<>(Market.class);
		for (Market market : Market.values()) {
			VariantPrices price = prices.get(market);
			if (price != null) {
				mapped.put(market, new VariantPrices(price.newPrice() == null ? null : operator.apply(price.newPrice()),
						price.usedPrice() == null ? null : operator.apply(price.usedPrice())));
			}
		}
		return mapped;
	}
}
