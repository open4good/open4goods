package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-4045: {@code excludeMismatchedOffers} of {@code STORAGE_CAPACITY} (smartphones, as shipped in the
 * {@code verticals} module), which drops from the prices an offer whose title gives another capacity than the product.
 * Turned on by GOU-4057.
 */
class MismatchedOfferExclusionTest {

	private static final String CERTIDEAL = "certideal.com";

	private static VerticalsConfigService realVerticals;

	private AttributeRealtimeAggregationService attributes;
	private PriceAggregationService prices;
	private VerticalConfig smartphones;
	private AttributeConfig storage;

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
	}

	@BeforeEach
	void setUp() {
		BrandService brandService = Mockito.mock(BrandService.class);
		Mockito.when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		attributes = new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(MismatchedOfferExclusionTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER);
		prices = new PriceAggregationService(LoggerFactory.getLogger(MismatchedOfferExclusionTest.class), attributes);
		smartphones = realVerticals.getConfigById("smartphones");
		storage = smartphones.getAttributesConfig().getAttributeConfigByKey("STORAGE_CAPACITY");
	}

	@AfterEach
	void shippedFlag() {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
	}

	/**
	 * GOU-4057: the shipped configuration turns the flag on for STORAGE_CAPACITY only. laptop (hidden) shares the
	 * attribute, so it gets the flag too: to turn off or check before laptop opens ({@code verticals/AGENTS.md}).
	 */
	@Test
	void onlyStorageCapacityExcludesMismatchedOffers() {
		assertThat(storage.getTitleExtraction().isExcludeMismatchedOffers()).isTrue();
		AttributeConfig laptopStorage = realVerticals.getConfigById("laptop").getAttributesConfig()
				.getAttributeConfigByKey("STORAGE_CAPACITY");
		assertThat(laptopStorage.getTitleExtraction().isExcludeMismatchedOffers()).isTrue();
		List<AttributeConfig> shipped = Stream
				.concat(realVerticals.getConfigs().values().stream(), Stream.of(realVerticals.getDefaultConfig()))
				.flatMap(vertical -> vertical.getAttributesConfig().getConfigs().stream()).toList();
		assertThat(shipped).isNotEmpty()
				.filteredOn(attr -> attr.getTitleExtraction() != null
						&& attr.getTitleExtraction().isExcludeMismatchedOffers())
				.extracting(AttributeConfig::getKey).containsOnly("STORAGE_CAPACITY");
	}

	/**
	 * Criterion 1: iPhone 16 128 Go 195949821967 in prod (connector, 2026-12-08), the 15 offers of
	 * {@code AttributeTitleExtractionTest#certidealIphone17TitlesDoNotOutvoteTheOtherMerchants}. Ten merchants elect
	 * 128; the Certideal "iPhone 17 Pro 256 Go" offer is dropped, the 14 others stay.
	 */
	@Test
	void theCertidealIphone17OfferIsDroppedFromTheIphone16() throws Exception {
		Product product = iphone16();
		attributes.onProduct(product, smartphones);
		assertThat(product.getAttributes().getIndexed().get("STORAGE_CAPACITY").getValue()).isEqualTo("128");
		List<AggregatedPrice> before = new ArrayList<>(product.getPrice().getOffers());
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);

		prices.dropMismatchedOffers(product, smartphones);

		assertThat(product.getPrice().getOffers()).hasSize(14).noneMatch(offer -> CERTIDEAL.equals(offer.getDatasourceName()))
				.containsExactlyInAnyOrderElementsOf(
						before.stream().filter(offer -> !CERTIDEAL.equals(offer.getDatasourceName())).toList());
	}

	/** Criterion 1: with the flag off, the offers are the same as before GOU-4045. */
	@Test
	void theFlagOffKeepsEveryOffer() throws Exception {
		Product product = iphone16();
		attributes.onProduct(product, smartphones);
		List<AggregatedPrice> before = new ArrayList<>(product.getPrice().getOffers());
		storage.getTitleExtraction().setExcludeMismatchedOffers(false);

		prices.dropMismatchedOffers(product, smartphones);

		assertThat(product.getPrice().getOffers()).hasSize(15).containsExactlyInAnyOrderElementsOf(before);
	}

	/** The whole price aggregation: Certideal loses its offer, so 11 merchants instead of 12. */
	@Test
	void theDroppedOfferIsNotCounted() throws Exception {
		Product off = iphone16();
		Product on = iphone16();
		attributes.onProduct(off, smartphones);
		attributes.onProduct(on, smartphones);

		storage.getTitleExtraction().setExcludeMismatchedOffers(false);
		prices.onProduct(off, smartphones);
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		prices.onProduct(on, smartphones);

		assertThat(off.getOffersCount()).isEqualTo(12);
		assertThat(on.getOffersCount()).isEqualTo(11);
		assertThat(on.getPrice().getOffers()).noneMatch(offer -> CERTIDEAL.equals(offer.getDatasourceName()));
	}

	/** Criterion 2: an offer whose title gives no capacity stays, next to a mismatched one that is dropped. */
	@Test
	void anOfferWithoutCapacityInItsTitleStays() {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		Product product = product("128");
		offer(product, "fnac.com", "Apple iPhone 16 128 Go Noir", 1);
		offer(product, "darty.com", "iPhone 16 128Go Noir", 2);
		offer(product, "villatech.fr", "APPLE - MYE73ZD/A", 3);
		offer(product, CERTIDEAL, "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense", 4);

		prices.dropMismatchedOffers(product, smartphones);

		assertThat(datasources(product)).containsExactlyInAnyOrder("fnac.com", "darty.com", "villatech.fr");
	}

	/**
	 * GOU-4059: joom.com titles that offer two capacities ("256 Go/512 Go") give none, their offers stay; the iPhone 17
	 * Pro 256 Go of Certideal on a 128 Go product is still dropped.
	 */
	@Test
	void anOfferWithCapacitiesAsAlternativesStays() {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		Product s26 = product("256", "eprel");
		offer(s26, "joom.com",
				"SAMSUNG Galaxy S26 Smartphone IA 12 Go RAM + 256 Go/512 Go SIM+eSIM 12+256GB blanc", 1);
		offer(s26, "fnac.com", "Samsung Galaxy S26 256 Go Blanc", 2);
		Product a128 = product("128", "eprel");
		offer(a128, "joom.com",
				"Samsung Galaxy Smartphone IA 12 Go de RAM + 128 Go/256 Go Débloqué eSIM+SIM 12/128GB argenté", 1);
		offer(a128, CERTIDEAL, "Apple - iPhone 17 Pro 256 Go", 2);

		prices.dropMismatchedOffers(s26, smartphones);
		prices.dropMismatchedOffers(a128, smartphones);

		assertThat(datasources(s26)).containsExactlyInAnyOrder("joom.com", "fnac.com");
		assertThat(datasources(a128)).containsExactly("joom.com");
	}

	/**
	 * GOU-4682: the entries of the dropped offer leave the best price and merchant histories (same datasource, same
	 * price); the entries of the other merchants and of the other Certideal prices stay.
	 */
	@Test
	void theDroppedOfferLeavesTheHistory() {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		Product product = product("128");
		offer(product, "fnac.com", "Apple iPhone 16 128 Go Noir", 699);
		offer(product, CERTIDEAL, "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense", 549);
		long yesterday = System.currentTimeMillis() - 86_400_000L;
		PriceHistory mismatched = new PriceHistory(yesterday, 549.0, CERTIDEAL);
		PriceHistory certidealOwn = new PriceHistory(yesterday - 86_400_000L, 619.0, CERTIDEAL);
		PriceHistory fnac = new PriceHistory(yesterday, 699.0, "fnac.com");
		product.getPrice().setNewPricehistory(List.of(certidealOwn, mismatched));
		product.getPrice().setNewMerchantPricehistory(List.of(certidealOwn, fnac, mismatched));

		prices.dropMismatchedOffers(product, smartphones);

		assertThat(product.getPrice().getNewPricehistory()).containsExactly(certidealOwn);
		assertThat(product.getPrice().getNewMerchantPricehistory()).containsExactly(certidealOwn, fnac);
	}

	/** Criterion 2: a product without an indexed capacity keeps all its offers. */
	@Test
	void aProductWithoutCapacityKeepsAllItsOffers() {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		Product product = product(null);
		offer(product, "fnac.com", "Apple iPhone 16 128 Go Noir", 1);
		offer(product, CERTIDEAL, "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense", 2);

		prices.dropMismatchedOffers(product, smartphones);

		assertThat(datasources(product)).containsExactlyInAnyOrder("fnac.com", CERTIDEAL);
	}

	/**
	 * Criterion 3: a single merchant carries the elected capacity and its own offers disagree. None of them is dropped
	 * on the strength of a value it elected alone.
	 */
	@Test
	void aMerchantAloneDoesNotDropItsOwnOffers() throws Exception {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		Product product = product(null);
		offer(product, CERTIDEAL, "iPhone 16 128 Go Noir", 1);
		offer(product, CERTIDEAL, "iPhone 16 128Go Noir (2024)", 2);
		offer(product, CERTIDEAL, "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense", 3);
		attributes.onProduct(product, smartphones);
		assertThat(product.getAttributes().getIndexed().get("STORAGE_CAPACITY").getValue()).isEqualTo("128");

		prices.dropMismatchedOffers(product, smartphones);

		assertThat(product.getPrice().getOffers()).hasSize(3);
	}

	/** Criterion 3, the other way: once another merchant carries the capacity, the disagreeing offer is dropped. */
	@Test
	void anotherMerchantCarryingTheCapacityDropsTheDisagreeingOffer() throws Exception {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		Product product = product(null);
		offer(product, CERTIDEAL, "iPhone 16 128 Go Noir", 1);
		offer(product, CERTIDEAL, "iPhone 16 128Go Noir (2024)", 2);
		offer(product, CERTIDEAL, "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense", 3);
		offer(product, "fnac.com", "Apple iPhone 16 128 Go Noir", 4);
		attributes.onProduct(product, smartphones);

		prices.dropMismatchedOffers(product, smartphones);

		assertThat(product.getPrice().getOffers()).hasSize(3)
				.noneMatch(offer -> offer.getOfferName().contains("iPhone 17"));
	}

	/** A capacity given by a datasource (EPREL, a feed) is carried by that datasource. */
	@Test
	void aCapacityGivenByAnotherDatasourceDropsTheDisagreeingOffer() {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		Product product = product("128", "eprel");
		offer(product, CERTIDEAL, "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense", 1);

		prices.dropMismatchedOffers(product, smartphones);

		assertThat(product.getPrice().getOffers()).isEmpty();
	}

	/** The datasource that gave the capacity alone does not drop its own offers. */
	@Test
	void theDatasourceThatGaveTheCapacityAloneKeepsItsOffers() {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		Product product = product("128", CERTIDEAL);
		offer(product, CERTIDEAL, "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense", 1);

		prices.dropMismatchedOffers(product, smartphones);

		assertThat(product.getPrice().getOffers()).hasSize(1);
	}

	/** The past titles of offerNames carry no merchant: a capacity read from them alone drops no offer. */
	@Test
	void aCapacityReadFromPastTitlesAloneDropsNoOffer() {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		Product product = product("128", AttributeRealtimeAggregationService.OFFER_NAMES_DATASOURCE);
		offer(product, CERTIDEAL, "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense", 1);

		prices.dropMismatchedOffers(product, smartphones);

		assertThat(product.getPrice().getOffers()).hasSize(1);
	}

	/** "1 To" in a title is 1024 Go, the same capacity as the product. */
	@Test
	void capacitiesAreComparedAsNumbers() {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		Product product = product("1024", "eprel");
		offer(product, "fnac.com", "Apple iPhone 16 Pro 1 To Titane", 1);

		prices.dropMismatchedOffers(product, smartphones);

		assertThat(product.getPrice().getOffers()).hasSize(1);
	}

	/** Without its vertical (expired price sweep, Amazon batch merge), no offer is dropped. */
	@Test
	void noVerticalDropsNoOffer() {
		storage.getTitleExtraction().setExcludeMismatchedOffers(true);
		Product product = product("128", "eprel");
		offer(product, CERTIDEAL, "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense", 1);

		prices.dropMismatchedOffers(product, null);
		new PriceAggregationService(LoggerFactory.getLogger(MismatchedOfferExclusionTest.class))
				.dropMismatchedOffers(product, smartphones);

		assertThat(product.getPrice().getOffers()).hasSize(1);
	}

	private static Product iphone16() {
		Product product = product(null);
		offer(product, "Villatech", "APPLE - MYE73ZD/A", 969.61);
		offer(product, "cdiscount.com", "APPLE iPhone 16 128GB Black", 979);
		offer(product, CERTIDEAL, "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense", 997.99);
		offer(product, "rueducommerce.fr", "iPhone 16 128 Go Noir", 699);
		offer(product, "e.leclerc", "Apple iPhone 16 15,5 cm (6.1\") Double SIM iOS 18 5G USB Type-C 128 Go Noir", 979.5);
		offer(product, "Carrefour - marketplace", "iPhone 16 128 Go Noir (MYE73ZD/A) APPLE", 745);
		offer(product, "mobile24.fr", "iPhone 16 - 128Go - État quasi-parfait", 534.58);
		offer(product, "fnac.com", "Apple iPhone 16 6,1\" 5G 128 Go Double SIM Noir", 1019.98);
		offer(product, "Boulanger", "Apple - Smartphone Iphone 16 5g 128go Noir", 679.99);
		offer(product, "cdiscount.com", "APPLE iPhone 16 128GB Black (2024) - Reconditionné - Excellent état", 577.43);
		offer(product, "backmarket.fr", "iPhone 16 128 Go - Noir - Débloqué", 589);
		offer(product, "MDA Electromenager ", "APPLE iPhone 16 Noir - 128Go", 979.01);
		offer(product, "fnac.com", "Apple iPhone 16 6,1\" 5G 128 Go Double SIM Noir", 599);
		offer(product, "darty.com", "iPhone 16 128Go Noir", 619);
		offer(product, "darty.com", "iPhone 16 128Go Noir", 1019.99);
		return product;
	}

	/**
	 * @param capacity    indexed STORAGE_CAPACITY, {@code null} for none
	 * @param datasources datasources of the indexed value, {@code offerNames} when none is given
	 */
	private static Product product(String capacity, String... datasources) {
		Product product = new Product(195949821967L);
		product.getAttributes().setAll(new LinkedHashMap<>());
		product.setOfferNames(new LinkedHashSet<>());
		if (capacity != null) {
			IndexedAttribute indexed = new IndexedAttribute("STORAGE_CAPACITY", capacity);
			for (String datasource : datasources.length == 0
					? new String[] { AttributeRealtimeAggregationService.OFFER_NAMES_DATASOURCE } : datasources) {
				SourcedAttribute source = new SourcedAttribute();
				source.setDataSourcename(datasource);
				source.setName("STORAGE_CAPACITY");
				source.setValue(capacity + " Go");
				source.setCleanedValue(capacity);
				indexed.getSource().add(source);
			}
			product.getAttributes().getIndexed().put("STORAGE_CAPACITY", indexed);
		}
		return product;
	}

	private static void offer(Product product, String datasourceName, String offerName, double price) {
		AggregatedPrice offer = new AggregatedPrice(price, Currency.EUR);
		offer.setDatasourceName(datasourceName);
		offer.setOfferName(offerName);
		offer.setTimeStamp(System.currentTimeMillis());
		offer.setProductState(ProductCondition.NEW);
		product.getPrice().getOffers().add(offer);
	}

	private static List<String> datasources(Product product) {
		return product.getPrice().getOffers().stream().map(AggregatedPrice::getDatasourceName).toList();
	}
}
