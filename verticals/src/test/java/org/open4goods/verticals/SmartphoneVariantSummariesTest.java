package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.LineSummary;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.TwinOffers.Difference;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantList;
import org.open4goods.model.product.VariantList.Variant;
import org.open4goods.model.product.VariantPrices.BestPrice;
import org.open4goods.model.product.VariantSummaries;
import org.open4goods.model.product.VariantSummaries.Summary;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Summary of each line and variants of each model of smartphones (ADR 0031 sections 4 and 5, GOU-5760), computed as the
 * batch and the pass of the api do, on the links of {@link VariantLines} with the real {@code smartphones.yml}.
 */
class SmartphoneVariantSummariesTest {

	private static final long NOW = 1_767_052_800_000L;
	private static final Duration MAX_OFFER_AGE = Duration.ofDays(2);
	private static final long BLACK = 8806095800101L;
	private static final long BLUE = 8806095800102L;
	private static final long GREEN = 8806095800103L;
	private static final long BIG = 8806095800104L;

	private static VerticalConfig smartphones;

	@BeforeAll
	static void setUp() throws Exception {
		smartphones = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver()).getConfigById("smartphones");
	}

	/** Three colours of the 128 GB, one without offer, and a 256 GB: one line summary, four variants on each page. */
	@Test
	void theLineOfThreeColoursAndTheVariantsOfTheModel() {
		Product black = phone(BLACK, 128, "Noir", "Samsung Galaxy S25 128 Go Noir");
		Product blue = phone(BLUE, 128, "Bleu", "Samsung Galaxy S25 5G 128Go Bleu");
		Product green = phone(GREEN, 128, "Vert", "Smartphone Samsung Galaxy S25 128 Go Vert");
		Product big = phone(BIG, 256, "Noir", "Samsung Galaxy S25 256 Go Noir");
		black.getPrice().getOffers().add(offer("shop-a", 799.0, ProductCondition.NEW, 3));
		black.getPrice().getOffers().add(offer("shop-b", 779.0, ProductCondition.NEW, 5));
		blue.getPrice().getOffers().add(offer("shop-a", 789.0, ProductCondition.NEW, 2));
		big.getPrice().getOffers().add(offer("shop-a", 699.0, ProductCondition.NEW, 2));
		List<Product> pages = List.of(black, blue, green, big);

		assign(pages);

		Product head = pages.stream().filter(page -> Boolean.TRUE.equals(page.getModelGroup().getLineHead())
				&& page.getModelGroup().getLineKey().endsWith("|128")).findFirst().orElseThrow();
		assertThat(head.getModelGroup().getName()).as("as a title writes it").isEqualTo("Galaxy S25");
		LineSummary line = head.getModelGroup().getLine();
		assertThat(line.colors()).containsExactly("Bleu", "Noir", "Vert");
		assertThat(line.prices()).containsOnlyKeys(Market.FR);
		assertThat(line.prices().get(Market.FR).newPrice().price()).as("not the 256 GB").isEqualTo(779.0);
		assertThat(line.prices().get(Market.FR).newPrice().offersCount()).isEqualTo(3);
		assertThat(line.prices().get(Market.FR).usedPrice()).isNull();
		assertThat(pages.stream().filter(page -> page.getModelGroup().getLine() != null)).as("on line heads only")
				.hasSize(2);

		for (Product page : pages) {
			VariantList variants = page.getModelGroup().getVariants();
			assertThat(variants.count()).isEqualTo(4);
			assertThat(variants.pages()).extracting(Variant::gtin).containsExactly(String.valueOf(BLUE),
					String.valueOf(BLACK), String.valueOf(GREEN), String.valueOf(BIG));
		}
		Variant greenVariant = black.getModelGroup().getVariants().pages().get(2);
		assertThat(greenVariant.storage()).isEqualTo(128.0);
		assertThat(greenVariant.memory()).isEqualTo(12.0);
		assertThat(greenVariant.color()).isEqualTo("Vert");
		assertThat(greenVariant.url()).containsEntry("fr", GREEN + "-galaxy-s25");
		assertThat(greenVariant.hasOffer()).as("no offer").isFalse();
		assertThat(black.getModelGroup().getVariants().pages().get(1).prices().get(Market.FR).newPrice().price())
				.isEqualTo(779.0);
	}

	@Test
	void newAndUsedPricesAreKeptApart() {
		Product black = phone(BLACK, 128, "Noir", "Samsung Galaxy S25 128 Go Noir");
		black.getPrice().getOffers().add(offer("shop-a", 799.0, ProductCondition.NEW, 3));
		black.getPrice().getOffers().add(offer("back", 520.0, ProductCondition.REFURBISHED, 3));
		black.getPrice().getOffers().add(offer("used", 540.0, ProductCondition.OCCASION, 3));

		assign(List.of(black));

		var prices = black.getModelGroup().getLine().prices().get(Market.FR);
		assertThat(prices.newPrice().price()).isEqualTo(799.0);
		assertThat(prices.newPrice().offersCount()).isEqualTo(1);
		assertThat(prices.usedPrice().price()).as("refurbished counts as used").isEqualTo(520.0);
		assertThat(prices.usedPrice().offersCount()).isEqualTo(2);
	}

	/** An offer older than the maximum age, less the margin of the pass, is ignored; a valid one by its end is kept. */
	@Test
	void aStaleOfferIsIgnored() {
		Product black = phone(BLACK, 128, "Noir", "Samsung Galaxy S25 128 Go Noir");
		black.getPrice().getOffers().add(offer("old", 499.0, ProductCondition.NEW, 48));
		black.getPrice().getOffers().add(offer("shop-a", 799.0, ProductCondition.NEW, 3));
		AggregatedPrice valid = offer("feed", 759.0, ProductCondition.NEW, 72);
		valid.setExpiresAt(NOW + Duration.ofHours(1).toMillis());
		black.getPrice().getOffers().add(valid);

		assign(List.of(black));

		assertThat(black.getModelGroup().getLine().prices().get(Market.FR).newPrice().price()).isEqualTo(759.0);
		assertThat(black.getModelGroup().getLine().prices().get(Market.FR).newPrice().offersCount()).isEqualTo(2);
	}

	/** A page whose storage is not proven shows the others, which leave it out. */
	@Test
	void anUnprovenPageIsLeftOutOfTheOthers() {
		Product black = phone(BLACK, 128, "Noir", "Samsung Galaxy S25 128 Go Noir");
		Product unproven = phone(BLUE, null, "Bleu", "Samsung Galaxy S25 Bleu");

		assign(List.of(black, unproven));

		assertThat(unproven.getModelGroup().getConfidence()).isEqualTo(Confidence.UNPROVEN);
		assertThat(black.getModelGroup().getVariants().pages()).extracting(Variant::gtin)
				.containsExactly(String.valueOf(BLACK));
		assertThat(unproven.getModelGroup().getVariants().pages()).extracting(Variant::gtin)
				.containsExactlyInAnyOrder(String.valueOf(BLACK), String.valueOf(BLUE));
	}

	/** The pass writes nothing when nothing changed, and only what changed. */
	@Test
	void thePassComparesTheStoredSummaries() {
		Product black = phone(BLACK, 128, "Noir", "Samsung Galaxy S25 128 Go Noir");
		Product blue = phone(BLUE, 128, "Bleu", "Samsung Galaxy S25 128 Go Bleu");
		AggregatedPrice offer = offer("shop-a", 799.0, ProductCondition.NEW, 3);
		black.getPrice().getOffers().add(offer);
		List<Product> pages = List.of(black, blue);
		assign(pages);
		long later = NOW + Duration.ofMinutes(10).toMillis();

		assertThat(differences(pages, later)).as("nothing changed").containsOnly(Difference.NONE);

		offer.setTimeStamp(later - Duration.ofMinutes(1).toMillis());
		assertThat(differences(pages, later)).as("seen again, stored 3 hours ago").containsOnly(Difference.NONE);
		assertThat(differences(pages, NOW + Duration.ofHours(10).toMillis())).as("stored date over 12 hours old")
				.containsOnly(Difference.RENEWED);

		offer.setPrice(749.0);
		assertThat(differences(pages, later)).as("a new price").containsOnly(Difference.CHANGED);

		offer.setPrice(799.0);
		blue.setExcluded(true);
		Map<Product, Summary> computed = VariantSummaries.compute(pages, smartphones, later, MAX_OFFER_AGE);
		assertThat(computed).doesNotContainKey(blue);
		assertThat(VariantSummaries.difference(Summary.of(black.getModelGroup()), computed.get(black), later))
				.as("a variant gone").isEqualTo(Difference.CHANGED);
		assertThat(computed.get(black).variants().count()).isEqualTo(1);
	}

	/** Beyond 60 products in a few cells, the page keeps its own and those with an offer first, up to 60. */
	@Test
	void sixtyVariantsWhenTheCellsNeedLess() {
		List<Product> pages = new ArrayList<>();
		for (int i = 0; i < 65; i++) {
			Product page = linked(8806095900000L + i, 512, "Couleur " + i % 5);
			if (i >= 60) {
				page.getPrice().getOffers().add(offer("shop-a", 799.0, ProductCondition.NEW, 3));
			}
			pages.add(page);
		}

		Map<Product, Summary> summaries = VariantSummaries.compute(pages, smartphones, NOW, MAX_OFFER_AGE);

		VariantList first = summaries.get(pages.getFirst()).variants();
		assertThat(first.count()).isEqualTo(65);
		assertThat(first.showsLinesOnly()).isFalse();
		assertThat(first.pages()).hasSize(VariantSummaries.LISTED_VARIANTS);
		assertThat(first.pages()).extracting(Variant::gtin).contains(pages.getFirst().gtin(), pages.get(64).gtin())
				.doesNotContain(pages.get(59).gtin());
		assertThat(summaries.get(pages.get(59)).variants().pages()).extracting(Variant::gtin)
				.contains(pages.get(59).gtin()).doesNotContain(pages.get(54).gtin());
	}

	/**
	 * The Galaxy S25 of the acceptance (GOU-5978): 94 products, 3 capacities, 10 colours. Every page lists every cell,
	 * the lowest new and used price of each, and the grid keeps its colours.
	 */
	@Test
	void everyCellAndItsLowestPricesBeyondSixtyVariants() {
		List<Product> pages = modelOf(94, 10);

		Map<Product, Summary> summaries = VariantSummaries.compute(pages, smartphones, NOW, MAX_OFFER_AGE);

		VariantList all = new VariantList(94, pages.stream().map(page -> own(page, summaries.get(page))).toList());
		assertThat(cells(all)).as("3 capacities, 10 colours").hasSize(30);
		for (Product page : pages) {
			VariantList variants = summaries.get(page).variants();
			assertThat(variants.count()).isEqualTo(94);
			assertThat(variants.pages()).hasSizeBetween(60, 62).contains(own(page, summaries.get(page)));
			assertThat(variants.linesOnly()).as("stored").isFalse();
			assertThat(variants.showsLinesOnly()).isFalse();
			assertThat(cells(variants)).isEqualTo(cells(all));
			assertThat(capacities(variants)).isEqualTo(capacities(all)).hasSize(3);
		}
	}

	/** 150 cells: 120 variants, the lines only, and still the cheapest variant of each capacity, new and used. */
	@Test
	void theLinesOnlyWhenTheCellsNeedMoreThanTheMaximum() {
		List<Product> pages = modelOf(150, 50);

		Map<Product, Summary> summaries = VariantSummaries.compute(pages, smartphones, NOW, MAX_OFFER_AGE);

		VariantList all = new VariantList(150, pages.stream().map(page -> own(page, summaries.get(page))).toList());
		for (Product page : pages) {
			VariantList variants = summaries.get(page).variants();
			assertThat(variants.count()).isEqualTo(150);
			assertThat(variants.pages()).hasSize(VariantSummaries.MAX_VARIANTS)
					.contains(own(page, summaries.get(page)));
			assertThat(variants.showsLinesOnly()).isTrue();
			assertThat(capacities(variants)).isEqualTo(capacities(all)).hasSize(3);
		}
	}

	/** A cut list stored before {@code linesOnly} shows the lines, and the next pass writes it again, once. */
	@Test
	void aCutListStoredBeforeLinesOnlyIsWrittenAgain() {
		List<Product> pages = modelOf(94, 10);
		Summary computed = VariantSummaries.compute(pages, smartphones, NOW, MAX_OFFER_AGE).get(pages.getFirst());
		Summary before = new Summary(computed.line(),
				new VariantList(computed.variants().count(), computed.variants().pages()));

		assertThat(before.variants().showsLinesOnly()).isTrue();
		assertThat(VariantSummaries.difference(before, computed, NOW)).isEqualTo(Difference.CHANGED);
		assertThat(VariantSummaries.difference(computed, computed, NOW)).isEqualTo(Difference.NONE);
	}

	/**
	 * Size of {@code modelGroup.variants} on the largest model measured on beta (S25 Ultra, 57 pages), with a French
	 * slug and new and used prices on every variant: stored, not indexed.
	 */
	@Test
	void sizeOfTheVariantsOfTheLargestModel() throws Exception {
		List<Product> pages = new ArrayList<>();
		for (int i = 0; i < 57; i++) {
			Product page = linked(8806095900000L + i, 512, "Titane gris " + i);
			page.getNames().getUrl().put("fr", page.getId() + "-samsung-galaxy-s25-ultra-512-go-titane-gris-sm-s938b");
			page.getPrice().getOffers().add(offer("shop-a", 1299.0, ProductCondition.NEW, 3));
			page.getPrice().getOffers().add(offer("used", 899.0, ProductCondition.OCCASION, 3));
			pages.add(page);
		}

		VariantList variants = VariantSummaries.compute(pages, smartphones, NOW, MAX_OFFER_AGE).get(pages.getFirst())
				.variants();
		int bytes = new ObjectMapper().writeValueAsBytes(variants).length;

		System.out.println("modelGroup.variants of 57 pages: " + bytes + " bytes");
		assertThat(bytes).isLessThan(32 * 1024);
	}

	private static List<Difference> differences(List<Product> pages, long now) {
		return VariantSummaries.compute(pages, smartphones, now, MAX_OFFER_AGE).entrySet().stream()
				.map(entry -> VariantSummaries.difference(Summary.of(entry.getKey().getModelGroup()), entry.getValue(),
						now))
				.distinct().toList();
	}

	private static void assign(List<Product> pages) {
		VariantLines.assign(pages, smartphones, SameProductCorrections.NONE, NOW, MAX_OFFER_AGE);
		VariantSummaries.assign(pages, smartphones, NOW, MAX_OFFER_AGE);
	}

	/**
	 * Products over 3 capacities and some colours. One in six has no offer; the others are new, used or both, dearer as
	 * the capacity and the GTIN grow smaller: the cheapest of a cell is never the first one in the order of the grid.
	 */
	private static List<Product> modelOf(int size, int colours) {
		List<Product> pages = new ArrayList<>();
		for (int i = 0; i < size; i++) {
			Product page = linked(8806095900000L + i, 128 << i % 3, "Couleur " + (100 + i / 3 % colours));
			if (i % 6 != 5) {
				if (i % 4 != 1) {
					page.getPrice().getOffers().add(offer("shop-a", 1500.0 - i, ProductCondition.NEW, 3));
				}
				if (i % 4 != 2) {
					page.getPrice().getOffers().add(offer("used", 900.0 - i, ProductCondition.OCCASION, 3));
				}
			}
			pages.add(page);
		}
		return pages;
	}

	private static Variant own(Product page, Summary summary) {
		return summary.variants().pages().stream().filter(variant -> variant.gtin().equals(page.gtin())).findFirst()
				.orElseThrow();
	}

	/** Lowest new and used price by capacity and colour, infinite without any. */
	private static Map<List<Object>, List<Double>> cells(VariantList variants) {
		return lowest(variants, variant -> List.of(variant.storage(), variant.color()));
	}

	private static Map<List<Object>, List<Double>> capacities(VariantList variants) {
		return lowest(variants, variant -> List.of(variant.storage()));
	}

	private static Map<List<Object>, List<Double>> lowest(VariantList variants, Function<Variant, List<Object>> key) {
		return variants.pages().stream().collect(Collectors.groupingBy(key,
				Collectors.collectingAndThen(Collectors.toList(), named -> List.of(
						lowest(named, ProductCondition.NEW), lowest(named, ProductCondition.OCCASION)))));
	}

	private static double lowest(List<Variant> variants, ProductCondition condition) {
		return variants.stream().filter(Variant::hasOffer).map(variant -> variant.prices().get(Market.FR).of(condition))
				.filter(Objects::nonNull).mapToDouble(BestPrice::price).min().orElse(Double.POSITIVE_INFINITY);
	}

	/** A certain page of the S25 Ultra linked by hand, its own product. */
	private static Product linked(long id, int storage, String colour) {
		Product page = phone(id, storage, colour);
		ProductModelGroup group = new ProductModelGroup();
		group.setVertical("smartphones");
		group.setCandidateKey("smartphones|SAMSUNG|S25ULTRA");
		group.setLineKey("smartphones|SAMSUNG|S25ULTRA|" + storage);
		group.setConfidence(Confidence.CERTAIN);
		group.setHeadId(id);
		page.setModelGroup(group);
		return page;
	}

	private static AggregatedPrice offer(String datasource, double price, ProductCondition condition, int ageHours) {
		AggregatedPrice offer = new AggregatedPrice();
		offer.setPrice(price);
		offer.setDatasourceName(datasource);
		offer.setProductState(condition);
		offer.setTimeStamp(NOW - Duration.ofHours(ageHours).toMillis());
		return offer;
	}

	private static Product phone(long id, Integer storage, String colour, String... titles) {
		Product product = new Product(id);
		product.setVertical("smartphones");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "SAMSUNG");
		if (storage != null) {
			product.getAttributes().getIndexed().put("STORAGE_CAPACITY",
					new IndexedAttribute("STORAGE_CAPACITY", String.valueOf(storage)));
		}
		product.getAttributes().getIndexed().put("RAM_CAPACITY", new IndexedAttribute("RAM_CAPACITY", "12"));
		product.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", colour));
		product.getNames().getUrl().put("fr", id + "-galaxy-s25");
		product.setOfferNames(new LinkedHashSet<>(List.of(titles)));
		return product;
	}
}
