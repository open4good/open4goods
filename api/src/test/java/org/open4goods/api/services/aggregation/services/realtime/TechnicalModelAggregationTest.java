package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-4316: the chain the vertical batch runs ({@link StandardAggregator#onProduct(Product)}), with the real
 * {@code laptop} vertical of the classpath, on laptops whose model is a technical token taken from offer titles.
 *
 * <p>The stored models and alternate models follow what beta held on 16/12/2026 (GTIN 199274649562), but the titles
 * and the brand ({@code LENOVO}, set by {@link #laptop(long, String, String...)}) are synthetic: the GTIN only name
 * the products. The cases of {@code laptop-samples.tsv} use its real offer titles.</p>
 */
class TechnicalModelAggregationTest {

	private static final String MISSING_MODEL = "missing_model";

	private static VerticalsConfigService realVerticals;

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
	}

	@Test
	void storedTechnicalModelGivesWayToTheRealAlternateModel() throws Exception {
		Product product = laptop(199274649562L, "802.11AX", "DDR5-SDRAM", "I5-13420H", "83GW00HUFR");

		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("83GW00HUFR");
		assertThat(product.getAkaModels()).isEmpty();
		assertThat(product.getExcludedCauses()).doesNotContain(MISSING_MODEL);
	}

	@Test
	void storedCategoryWordsGiveWayToTheReferenceTheyCarry() throws Exception {
		Product product = laptop(2L, "ORDINATEUR PORTABLE T460");

		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("T460");
		assertThat(product.getExcludedCauses()).doesNotContain(MISSING_MODEL);
	}

	@ParameterizedTest
	@CsvSource({ "PC PORTABLE", "ULTRABOOK", "PORTABLE-15.6", "123CONSOMMABLES" })
	void storedCategoryWordOrShopNameLeavesTheProductWithoutModel(String stored) throws Exception {
		Product product = laptop(3L, stored);

		chain().onProduct(product);

		assertThat(product.model()).isNull();
		assertThat(product.getExcludedCauses()).contains(MISSING_MODEL);
	}

	@Test
	void technicalAlternateModelIsNeverElectedInsteadOfTheReference() throws Exception {
		Product product = laptop(199274256449L, "DDR5-SDRAM", "83UU001CFR", "DDR4-3200MHZ");

		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("83UU001CFR");
		assertThat(product.getAkaModels()).isEmpty();
	}

	@Test
	void storedProcessorModelGivesWayToTheReferenceNotToTheGraphicsCard() throws Exception {
		Product product = laptop(1L, "I5-6300U", "T470S", "RTX3050TI");

		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("T470S");
		assertThat(product.getAkaModels()).isEmpty();
	}

	/** GOU-4687: a processor with the HQ suffix or a bare graphics card stored as model on beta. */
	@ParameterizedTest
	@CsvSource({ "7700HQ, 83GW00HUFR", "7820HQ, 7J0V2EA", "5070TI, FA608UMI" })
	void storedHqProcessorOrBareGraphicsCardGivesWayToTheReference(String stored, String reference) throws Exception {
		Product product = laptop(4L, stored, reference, "RTX5070TI");

		chain().onProduct(product);

		assertThat(product.model()).isEqualTo(reference);
		assertThat(product.getAkaModels()).isEmpty();
	}

	@Test
	void storedTechnicalModelWithoutAlternateLeavesMissingModel() throws Exception {
		Product product = laptop(2L, "802.11BE", "DDR5-SDRAM");

		chain().onProduct(product);

		assertThat(product.model()).isNull();
		assertThat(product.getAkaModels()).isEmpty();
		assertThat(product.getExcludedCauses()).contains(MISSING_MODEL);
	}

	/** Real offer titles of {@code laptop-samples.tsv}: the bare processor number they repeat is never elected. */
	@ParameterizedTest
	@CsvSource({ "04711387946688, 7535HS", "04711636018678, 8940HX" })
	void laptopSampleTitlesNeverElectTheBareProcessor(String gtin, String processor) throws Exception {
		Product product = laptop(Long.parseLong(gtin), null);
		product.getOfferNames().addAll(sampleTitles(gtin));

		chain().onProduct(product);
		chain().onProduct(product);

		assertThat(product.model()).isNotEqualTo(processor);
		assertThat(product.getAkaModels()).doesNotContain(processor);
	}

	@Test
	void offerTitlesElectTheRealModelOverTechnicalTokens() throws Exception {
		Product product = laptop(3L, null);
		product.getOfferNames().addAll(Set.of(
				"HP 15-FD0047NF Intel Core i7-1355U 16 Go DDR5-SDRAM 512 Go SSD Wi-Fi 6 (802.11ax)",
				"PC portable HP i7-1355U DDR5-SDRAM 802.11AX 15,6 pouces",
				"HP Laptop 15-FD0047NF DDR5-SDRAM 802.11ax"));

		chain().onProduct(product);
		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("15-FD0047NF");
		assertThat(product.getAkaModels()).doesNotContain("DDR5-SDRAM", "802.11AX", "I7-1355U");
	}

	/**
	 * GOU-4531: three laptops of the beta recipe of 19/12/2026 (connector, {@code _source}), with their stored model,
	 * alternate models, merchant brand and real offer titles. The chain gives each its reference: the technical tokens
	 * stayed on beta because the batch could not write these products (index field limit, fixed by GOU-4461), not
	 * because the aggregation kept them.
	 */
	@ParameterizedTest
	@MethodSource("betaRecipeLaptops")
	void betaRecipeLaptopsGetTheirReference(long gtin, String brand, String model, List<String> akaModels,
			List<String> titles, String expected) throws Exception {
		Product product = laptop(gtin, model, akaModels.toArray(String[]::new));
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
		product.getAkaBrands().put("Carrefour - marketplace", brand);
		product.getOfferNames().addAll(titles);

		chain().onProduct(product);

		assertThat(product.model()).isEqualTo(expected);
		assertThat(product.getAkaModels()).noneMatch(ProductModelCandidateHelper::isTechnicalSpecToken);
		assertThat(product.getExcludedCauses()).doesNotContain(MISSING_MODEL);
	}

	static Stream<Arguments> betaRecipeLaptops() {
		return Stream.of(
				Arguments.of(199274094270L, "LENOVO", "DDR5-SDRAM", List.of("83V4002FIX", "802.11AX"), List.of(
						"Ordinateur Portable Lenovo V15 G6 170 Ryzen 7 15.6\" Full Hd 16 Go 512 Go Noir",
						"Lenovo V15 G6 Arp Amd Ryzen™ 7 170 Computer Portatile 39,6 Cm (15.6\") Full Hd 16 Gb Ddr5-sdram 512 Gb Ssd Wi-fi 6",
						"Lenovo V15 G6 ARP",
						"Lenovo V15 G6 ARP AMD Ryzen™ 7 170 Ordinateur portable 39,6 cm (15.6\") Full HD 16 Go DDR5-SDRAM 512 Go SSD Wi-Fi 6 (802.11ax) Windows 11 Pro Noir Italien",
						"V15 G6 ARP"), "83V4002FIX"),
				Arguments.of(5397184806036L, "DELL", "I5-1335U", List.of("H8W39", "802.11AX", "DDR4-SDRAM"), List.of(
						"Pc Portable Dell Latitude 5000 15.6\" 5540 16gb 256gb Intel® Core™ I5 I5-1335u",
						"5540",
						"DELL Latitude 5540 Intel® Core™ i5 i5-1335U Ordinateur portable 39,6 cm (15.6\") Full HD 16 Go DDR4-SDRAM 256 Go SSD Wi-Fi 6E (802.11ax) Windows 11 Pro Gris Français",
						"DELL Latitude 5540"), "H8W39"),
				Arguments.of(4711636522465L, "ASUS", "8840HS",
						List.of("DDR5-SDRAM", "PM3406CHA-LY0217X", "90NX09U2-M00810", "802.11BE"), List.of(
						"Asus Expertbook Pm3406cha-ly0217x Amd Ryzen™ 7 8840hs Computer Portatile 35,6 Cm (14\") Wuxga 16 Gb Ddr5-sdram 512 Gb Ssd",
						"Asus Expertbook Pm3406cha-ly0217x Amd Ryzen 7 8840hs Computer Portatile 35,6 Cm (14\") Wuxga 16 Gb Ddr5-sdram 512 Gb Ssd",
						"PM3406CHA-LY0217X",
						"ASUS ExpertBook PM3406CHA-LY0217X AMD Ryzen™ 7 8840HS Ordinateur portable 35,6 cm (14\") WUXGA 16 Go DDR5-SDRAM 512 Go SSD Wi-Fi 7 (802.11be) Windows 11 Pro Gris",
						"ASUS ExpertBook PM3406CHA-LY0217X"), "PM3406CHA-LY0217X"));
	}


	private static StandardAggregator chain() {
		BrandService brandService = Mockito.mock(BrandService.class);
		Mockito.when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		return new StandardAggregator(List.of(new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(TechnicalModelAggregationTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER)),
				realVerticals);
	}

	private static List<String> sampleTitles(String gtin) throws IOException {
		try (InputStream in = TechnicalModelAggregationTest.class.getResourceAsStream("/model-family/laptop-samples.tsv")) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
					.map(line -> line.split("\t"))
					.filter(columns -> columns.length > 8 && gtin.equals(columns[2]))
					.findFirst()
					.map(columns -> List.of(columns[8].split(" \\|\\| ")))
					.orElseThrow();
		}
	}

	/** A laptop with the given stored model and alternate models; the brand is synthetic. */
	private static Product laptop(long gtin, String model, String... akaModels) {
		Product product = new Product(gtin);
		product.setVertical("laptop");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "LENOVO");
		if (model != null) {
			product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, model);
		}
		product.getAkaModels().addAll(List.of(akaModels));
		return product;
	}
}
