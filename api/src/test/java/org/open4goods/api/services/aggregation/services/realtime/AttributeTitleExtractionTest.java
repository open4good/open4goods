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

	private String fromTitles(String... titles) {
		IndexedAttribute attribute = service.extractFromOfferNames(List.of(titles), storage, smartphones);
		return attribute == null ? null : attribute.getValue();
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
