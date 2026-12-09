package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-3033: {@code STORAGE_CAPACITY} of the smartphones, as shipped in the {@code verticals} module, read in Go from
 * the datasources (terabytes, plausible range) and, when none gives it, from the offer titles.
 */
class AttributeTitleExtractionTest {

	/** The 50 offer titles of 195949821967 in prod (connector, 2026-12-08), in their indexed order. */
	private static final List<String> IPHONE_16_OFFER_NAMES = List.of(
			"Apple - iPhone 17 - 256 Go - Reconditionné - Premium - Brume",
			"Apple - iPhone 17 - 256 Go - Reconditionné - Correct - Sauge",
			"Apple - iPhone 17 - 256 Go - Reconditionné - Très bon état - Sauge",
			"Apple - iPhone 17 - 256 Go - Reconditionné - Parfait état - Sauge",
			"Apple - iPhone 17 - 256 Go - Reconditionné - Premium - Sauge",
			"Apple - iPhone 17 - 256 Go - Reconditionné - Correct - Noir",
			"Apple - iPhone 17 - 256 Go - Reconditionné - Très bon état - Noir",
			"Apple - iPhone 17 - 256 Go - Reconditionné - Parfait état - Noir",
			"Apple - iPhone 17 - 256 Go - Reconditionné - Premium - Noir",
			"Apple - iPhone 17 - 512 Go - Reconditionné - Premium - Noir",
			"Apple - iPhone 17 - 256 Go - Reconditionné - Correct - Brume",
			"Apple - iPhone 17 - 256 Go - Reconditionné - Très bon état - Brume",
			"Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Parfait état - Argent",
			"Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Très bon état - Bleu intense",
			"Apple - iPhone Air - 256 Go - Reconditionné - Premium - Blanc nuage",
			"Apple - iPhone Air - 256 Go - Reconditionné - Parfait état - Blanc nuage",
			"APPLE iPhone 16 Noir - 128Go",
			"Apple iPhone 16 6,1\" 5G 128 Go Double SIM Noir",
			"iPhone Apple iPhone 16 128Go Noir",
			"Apple iPhone 16 128 Go Noir",
			"iPhone 16 128 Go Noir",
			"APPLE iPhone 16 128GB Black",
			"Apple - Smartphone Iphone 16 5g 128go Noir",
			"iPhone 16 128 Go - Noir - Débloqué",
			"iPhone 16 - 128Go - État quasi-parfait",
			"Apple - iPhone 17 Pro - 256 Go - Reconditionné - Premium - Orange cosmique",
			"Apple - iPhone 17 Pro - 256 Go - Reconditionné - Parfait état - Orange cosmique",
			"Apple - iPhone 17 Pro - 256 Go - Reconditionné - Très bon état - Orange cosmique",
			"Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Argent",
			"Apple - iPhone 17 Pro - 256 Go - Reconditionné - Très bon état - Argent",
			"Apple - iPhone 17 Pro - 256 Go - Reconditionné - Très bon état - Bleu intense",
			"Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense",
			"Apple - iPhone 17 Pro - 256 Go - Reconditionné - Parfait état - Bleu intense",
			"Apple - iPhone 17 Pro - 256 Go - Reconditionné - Premium - Argent",
			"Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Premium - Argent",
			"Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Parfait état - Orange cosmique",
			"Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Premium - Bleu intense",
			"Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Parfait état - Bleu intense",
			"Apple - iPhone 17 Pro Max - 512 Go - Reconditionné - Correct - Bleu intense",
			"Apple - iPhone 17 Pro - 256 Go - Reconditionné - Parfait état - Argent",
			"Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Très bon état - Orange cosmique",
			"Apple - iPhone 17 Pro - 256 Go - Reconditionné - Premium - Bleu intense",
			"Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Premium - Orange cosmique",
			"APPLE - MYE73ZD/A",
			"iPhone 16 128Go Noir",
			"Apple iPhone 16 15,5 cm (6.1\") Double SIM iOS 18 5G USB Type-C 128 Go Noir",
			"APPLE iPhone 16 128GB Black (2024) - Reconditionné - Excellent état",
			"APPLE iPhone 16 128GB Black (2024) - Reconditionné - Très bon état",
			"APPLE iPhone 16 128GB Black (2024) - Reconditionné - Etat correct",
			"APPLE iPhone 16 128GB Black - eSIM (2024) - Reconditionné - Excellent état");

	private static VerticalsConfigService realVerticals;

	private AttributeRealtimeAggregationService service;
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
		service = new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(AttributeTitleExtractionTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER);
		smartphones = realVerticals.getConfigById("smartphones");
		storage = smartphones.getAttributesConfig().getAttributeConfigByKey("STORAGE_CAPACITY");
		assertThat(storage.getTitleExtraction()).isNotNull();
	}

	@ParameterizedTest
	@CsvSource({ "128 Go, 128", "128GB, 128", "1 To, 1024", "1TB, 1024", "2 To, 2048", "4 TB, 4096", "512, 512", "1000 Go, 1024" })
	void parserReadsTheCapacityInGo(String raw, String expected) throws Exception {
		assertThat(service.parseValue(raw, storage, smartphones)).isEqualTo(expected);
	}

	@ParameterizedTest
	@ValueSource(strings = { "0", "1", "1 Go", "512 Mo", "8 TB", "5000", "PRD_PM307339056" })
	void parserRejectsAnImplausibleCapacity(String raw) {
		assertThatThrownBy(() -> service.parseValue(raw, storage, smartphones))
				.isInstanceOf(ValidationException.class);
	}

	/** iPhone 15 Plus 0195949041020: EPREL and Back Market give no storage, the titles do. */
	@Test
	void iphoneTitlesGiveTheCapacityWhenNoSourceHasIt() throws Exception {
		Product product = product("iPhone 15 Plus 128 Go - Jaune - Débloqué", "APPLE iPhone 15 Plus 128GB Yellow",
				"Apple iPhone 15 Plus 6Go/128Go - Jaune");

		service.onProduct(product, smartphones);

		IndexedAttribute capacity = product.getAttributes().getIndexed().get("STORAGE_CAPACITY");
		assertThat(capacity.getNumericValue()).isEqualTo(128.0);
		assertThat(capacity.getValue()).isEqualTo("128");
		assertThat(capacity.getSource()).singleElement().satisfies(source -> {
			assertThat(source.getDataSourcename()).isEqualTo(AttributeRealtimeAggregationService.OFFER_NAMES_DATASOURCE);
			assertThat(source.getValue()).isEqualTo("128 Go");
			assertThat(source.getCleanedValue()).isEqualTo("128");
		});
	}

	@Test
	void crosscallTitlesKeepTheStorageNotTheRam() throws Exception {
		Product product = product("Crosscall CORE-X5 4Go/64Go Noir", "CROSSCALL Core-X5 64 Go - Double SIM",
				"Smartphone durci Crosscall Core-X5 4 Go RAM 64 Go");

		service.onProduct(product, smartphones);

		assertThat(numeric(product)).isEqualTo(64.0);
	}

	@Test
	void ramNamedBeforeOrAfterItsValueDoesNotVote() {
		assertThat(fromTitles("Huawei P20 Pro - RAM 6 Go / Mémoire interne 128 Go", "Huawei P20 Pro - 128Go, 6Go RAM",
				"Huawei P20 Pro 6 Go RAM - 128 Go")).isEqualTo("128");
		assertThat(fromTitles("Smartphone durci Crosscall Core-X5 4 Go RAM 64 Go")).isEqualTo("64");
		assertThat(fromTitles("Galaxy A15 4 Go RAM")).isNull();
		assertThat(fromTitles("Nokia 2720 Flip - RAM 512 Mo - 4 Go")).isEqualTo("4");
	}

	/** GOU-3206: titles of the GOU-3038 acceptance where the RAM was indexed as the storage. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "Galaxy S24+ 512Go RAM 12 Go | 512",
			"Smartphone 12 Go de RAM + 512 Go de stockage | 512", "Smartphone 6 Go de RAM + 256 Go de stockage | 256",
			"Smartphone 6go de ram / 128go | 128", "Smartphone 3 Go de RAM 16 Go de ROM | 16",
			"Smartphone 6GB128GB | 128", "Smartphone 6Go128Go Noir | 128", "Smartphone 8 GB of RAM 256 GB | 256",
			"Smartphone 128 Go - 8 Go d'RAM | 128", "Smartphone 1000 Go Noir | 1024" })
	void theRamIsNotReadAsTheStorage(String title, String expected) {
		assertThat(fromTitles(title)).isEqualTo(expected);
	}

	/** A value qualified by RAM through a linking word, with no other value, does not vote. */
	@Test
	void aLoneRamValueDoesNotVoteThroughALinkingWord() {
		assertThat(fromTitles("Galaxy A15 4 Go de RAM")).isNull();
		assertThat(fromTitles("Galaxy A15 RAM de 4 Go")).isNull();
		assertThat(fromTitles("Galaxy A15 4 GB of RAM - SD 1 To")).isNull();
	}

	@Test
	void terabytesInTitlesAreReadInGo() {
		assertThat(fromTitles("Samsung Galaxy S25 Ultra Noir Titane (12 Go / 1 To)", "SAMSUNG GALAXY S25ULTRA (12+1TO) NOIR",
				"Smartphone Samsung Galaxy S25 Ultra 1 Toit Jade", "Samsung Galaxy S25 Ultra 1TB 12GB RAM"))
				.isEqualTo("1024");
		assertThat(fromTitles("iPhone 17 Pro Max 2 To Argent cosmique")).isEqualTo("2048");
	}

	@Test
	void aMemoryCardCapacityDoesNotVote() {
		assertThat(fromTitles("Oscal Tiger 10 6,56 pouces 16Go+256Go/SD 1To 50MP 5180mAh",
				"Smartphone Tiger 10 16Go+256Go-SD 1To Gris")).isEqualTo("256");
	}

	/** joom.com, 8806097827801 (256 Go). */
	private static final String JOOM_S26_256 = "SAMSUNG Galaxy S26 Smartphone IA 12 Go RAM + 256 Go/512 Go SIM+eSIM "
			+ "12+256GB blanc";
	/** joom.com, 8806090887116 (128 Go). */
	private static final String JOOM_128 = "Samsung Galaxy Smartphone IA 12 Go de RAM + 128 Go/256 Go Débloqué "
			+ "eSIM+SIM 12/128GB argenté";

	/** GOU-4059: joom.com titles that offer two capacities give no value, for the exclusion nor for the vote. */
	@Test
	void capacitiesOfferedAsAlternativesGiveNoValue() {
		assertThat(service.titleValue(JOOM_S26_256, storage, smartphones)).isNull();
		assertThat(service.titleValue(JOOM_128, storage, smartphones)).isNull();
		assertThat(fromTitles(JOOM_S26_256)).isNull();
		assertThat(fromTitles(JOOM_S26_256, "Galaxy S26 256 Go Blanc")).isEqualTo("256");
		assertThat(fromTitles(JOOM_128, "Galaxy S26 128 Go Argent")).isEqualTo("128");
	}

	/** GOU-4059: the slash alternative, its separators and the ratio that tells it from a RAM/storage pair. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "NONE", value = { "iPhone 17 Pro 256 Go | 256",
			"iPhone 17 128 Go / 256 Go | NONE", "iPhone 17 128Go/256Go/512Go | NONE", "iPhone 17 256 Go/1 To | NONE",
			"Galaxy 12 Go RAM + 256 Go/512 Go | NONE", "Apple iPhone 15 Plus 6Go/128Go - Jaune | 128",
			"Crosscall CORE-X5 4Go/64Go Noir | 64", "Galaxy S25 Ultra (12 Go / 1 To) | 1024",
			"Galaxy 128 Go/128 Go | 128", "Galaxy 128 Go - 256 Go | 256", "Galaxy 12+256GB | 256",
			"Galaxy 12/128GB | 128", "Smartphone 6go de ram / 128go | 128", "Tiger 10 16Go+256Go/SD 1To | 256" })
	void aSlashBetweenCloseCapacitiesIsAnAlternative(String title, String expected) {
		assertThat(service.titleValue(title, storage, smartphones)).isEqualTo(expected);
	}

	/** GOU-4059: without alternativeMaxRatio, the largest value of the slash pair still votes. */
	@Test
	void noAlternativeWithoutTheRatio() {
		Double shipped = storage.getTitleExtraction().getAlternativeMaxRatio();
		try {
			storage.getTitleExtraction().setAlternativeMaxRatio(null);
			assertThat(service.titleValue(JOOM_S26_256, storage, smartphones)).isEqualTo("512");
		} finally {
			storage.getTitleExtraction().setAlternativeMaxRatio(shipped);
		}
	}

	@Test
	void contradictoryTitlesGiveNoValue() {
		assertThat(fromTitles("Galaxy A15 128 Go Noir", "Galaxy A15 256 Go Noir")).isNull();
		assertThat(fromTitles("Galaxy A15 128 Go Noir", "Galaxy A15 256 Go Noir", "Galaxy A15 512 Go Noir")).isNull();
		assertThat(fromTitles("Galaxy A15 128 Go Noir", "Galaxy A15 128GB Black", "Galaxy A15 256 Go Noir"))
				.isEqualTo("128");
	}

	/** A title repeated with another case votes once, and a title without capacity does not vote. */
	@Test
	void eachDistinctTitleVotesOnce() {
		assertThat(fromTitles("Galaxy A15 128 Go Noir", "galaxy a15 128 go noir", "Galaxy A15 256 Go Noir")).isNull();
		assertThat(fromTitles("Galaxy A15 128 Go Noir", "Galaxy A15 Noir", "Samsung Galaxy A15")).isEqualTo("128");
		assertThat(fromTitles("Samsung E1150 - Rouge", "Téléphone 5G 6,5\" 5000 mAh")).isNull();
	}

	@Test
	void aSourceValueWinsOverTheTitles() throws Exception {
		Product product = product("CORE-X5 128 Go", "CORE-X5 128 Go Noir");
		addSource(product, "MEMOIRE INTERNE", "64 Go", "mda.com");

		service.onProduct(product, smartphones);

		assertThat(numeric(product)).isEqualTo(64.0);
		assertThat(product.getAttributes().getIndexed().get("STORAGE_CAPACITY").getSource())
				.extracting(SourcedAttribute::getDataSourcename).containsExactly("mda.com");
	}

	/** Rakuten "1" (1 To without unit) and an identifier pushed under the key are rejected: the titles are read. */
	@Test
	void titlesAreReadWhenEverySourceValueIsRejected() throws Exception {
		Product bareOne = product("Apple iPhone 17 Pro Max 1 To Argent", "iPhone 17 Pro Max 1To Argent");
		addSource(bareOne, "MEMOIRE DE SMARTPHONE", "1", "rakuten.com");
		Product identifier = product("NOKIA C2 32GB BLUE", "Nokia C2 2e édition (32 Go, 2 Go RAM) Bleu");
		addSource(identifier, "DISQUE DUR / CAPACITE", "PRD_PM307339056", "rakuten.com");

		service.onProduct(bareOne, smartphones);
		service.onProduct(identifier, smartphones);

		assertThat(numeric(bareOne)).isEqualTo(1024.0);
		assertThat(numeric(identifier)).isEqualTo(32.0);
	}

	@Test
	void aSourceInTerabytesIsIndexedInGo() throws Exception {
		Product product = product();
		addSource(product, "DISQUE DUR / CAPACITE", "1 To", "rakuten.com");

		service.onProduct(product, smartphones);

		assertThat(numeric(product)).isEqualTo(1024.0);
	}

	@Test
	void anAttributeWithoutTitleExtractionIsNotReadFromTitles() throws Exception {
		Product product = product("Galaxy A15 6,5 pouces 128 Go");

		service.onProduct(product, smartphones);

		assertThat(product.getAttributes().getIndexed()).containsOnlyKeys("STORAGE_CAPACITY");
	}

	/**
	 * GOU-4036: iPhone 16 128 Go 195949821967 in prod (connector, 2026-12-08). Certideal gives its GTIN to rows of
	 * the iPhone 17, 17 Pro, 17 Pro Max and Air: 34 distinct "256 Go" or "512 Go" titles against 15 "128 Go" titles of
	 * ten other merchants. Each title voting once elected 256; each merchant voting once elects 128, ten to one.
	 */
	@Test
	void certidealIphone17TitlesDoNotOutvoteTheOtherMerchants() throws Exception {
		Product product = product(IPHONE_16_OFFER_NAMES.toArray(String[]::new));
		offer(product, "Villatech", "APPLE - MYE73ZD/A", 969.61);
		offer(product, "cdiscount.com", "APPLE iPhone 16 128GB Black", 979);
		offer(product, "certideal.com", "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense", 997.99);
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

		assertThat(fromTitles(IPHONE_16_OFFER_NAMES.toArray(String[]::new))).as("one vote per title").isEqualTo("256");

		service.onProduct(product, smartphones);

		IndexedAttribute capacity = product.getAttributes().getIndexed().get("STORAGE_CAPACITY");
		assertThat(capacity.getNumericValue()).isEqualTo(128.0);
		assertThat(capacity.getSource()).singleElement().satisfies(source -> {
			assertThat(source.getDataSourcename()).isEqualTo(AttributeRealtimeAggregationService.OFFER_NAMES_DATASOURCE);
			assertThat(source.getCleanedValue()).isEqualTo("128");
		});
	}

	/** A merchant in the minority does not win, whatever the number of its titles. */
	@Test
	void aMerchantInTheMinorityDoesNotWin() {
		Product product = product();
		offer(product, "certideal.com", "Apple - iPhone 17 - 256 Go - Reconditionné - Premium - Noir", 1);
		offer(product, "certideal.com", "Apple - iPhone 17 - 256 Go - Reconditionné - Correct - Sauge", 2);
		offer(product, "certideal.com", "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Premium - Argent", 3);
		offer(product, "fnac.com", "Apple iPhone 16 128 Go Noir", 4);
		offer(product, "darty.com", "iPhone 16 128Go Noir", 5);

		assertThat(fromOffers(product)).isEqualTo("128");
	}

	/** As many merchants on each side: no value, and the offer titles of the past are not read instead. */
	@Test
	void merchantsTiedGiveNoValue() {
		Product product = product("iPhone 16 128 Go Noir", "Apple iPhone 16 128GB Black", "iPhone 16 128Go Noir 2024");
		offer(product, "fnac.com", "Apple iPhone 16 128 Go Noir", 1);
		offer(product, "certideal.com", "Apple - iPhone 17 - 256 Go - Reconditionné - Premium - Noir", 2);

		assertThat(fromOffers(product)).isNull();
	}

	@Test
	void theMajorityOfTheMerchantsWins() {
		Product product = product("Galaxy A15 128 Go Noir", "Galaxy A15 128GB Black");
		offer(product, "fnac.com", "Galaxy A15 256 Go Noir", 1);
		offer(product, "darty.com", "Samsung Galaxy A15 256Go", 2);
		offer(product, "boulanger.com", "Galaxy A15 128 Go Noir", 3);

		assertThat(fromOffers(product)).isEqualTo("256");
	}

	/** A merchant whose own titles contradict each other does not vote. */
	@Test
	void aMerchantWithoutItsOwnMajorityDoesNotVote() {
		Product product = product();
		offer(product, "cdiscount.com", "Galaxy A15 256 Go Noir", 1);
		offer(product, "cdiscount.com", "Galaxy A15 512 Go Noir", 2);
		offer(product, "fnac.com", "Galaxy A15 128 Go Noir", 3);

		assertThat(fromOffers(product)).isEqualTo("128");
	}

	/** Without a current offer that names the capacity, the titles of offerNames vote as before. */
	@Test
	void offerNamesVoteWhenNoCurrentOfferNamesTheCapacity() {
		Product noOffer = product("Galaxy A15 128 Go Noir", "Galaxy A15 128GB Black", "Galaxy A15 256 Go Noir");
		Product silentOffers = product("Galaxy A15 128 Go Noir", "Galaxy A15 128GB Black", "Galaxy A15 256 Go Noir");
		offer(silentOffers, "villatech.fr", "SAMSUNG - SM-A155FZKDEUB", 1);

		assertThat(fromOffers(noOffer)).isEqualTo("128");
		assertThat(fromOffers(silentOffers)).isEqualTo("128");
	}

	/** Non-regression: coherent offers keep the capacity of their titles. */
	@Test
	void coherentOffersKeepTheirCapacity() throws Exception {
		Product product = product("iPhone 15 Plus 128 Go - Jaune - Débloqué", "APPLE iPhone 15 Plus 128GB Yellow");
		offer(product, "backmarket.fr", "iPhone 15 Plus 128 Go - Jaune - Débloqué", 1);
		offer(product, "cdiscount.com", "APPLE iPhone 15 Plus 128GB Yellow", 2);

		service.onProduct(product, smartphones);

		assertThat(numeric(product)).isEqualTo(128.0);
	}

	private String fromTitles(String... titles) {
		IndexedAttribute attribute = service.extractFromOfferNames(List.of(titles), storage, smartphones);
		return attribute == null ? null : attribute.getValue();
	}

	private String fromOffers(Product product) {
		IndexedAttribute attribute = service.extractFromTitles(product, storage, smartphones);
		return attribute == null ? null : attribute.getValue();
	}

	private static void offer(Product product, String datasourceName, String offerName, double price) {
		AggregatedPrice offer = new AggregatedPrice(price, Currency.EUR);
		offer.setDatasourceName(datasourceName);
		offer.setOfferName(offerName);
		product.getPrice().getOffers().add(offer);
	}

	private static Double numeric(Product product) {
		IndexedAttribute capacity = product.getAttributes().getIndexed().get("STORAGE_CAPACITY");
		assertThat(capacity).isNotNull();
		return capacity.getNumericValue();
	}

	private static Product product(String... offerNames) {
		Product product = new Product(195949041020L);
		product.getAttributes().setAll(new LinkedHashMap<>());
		product.setOfferNames(new LinkedHashSet<>(List.of(offerNames)));
		return product;
	}

	private static void addSource(Product product, String name, String value, String datasourceName) {
		ProductAttribute attribute = new ProductAttribute();
		attribute.setName(name);
		attribute.addSourceAttribute(new SourcedAttribute(new Attribute(name, value), datasourceName));
		product.getAttributes().getAll().put(name, attribute);
	}
}
