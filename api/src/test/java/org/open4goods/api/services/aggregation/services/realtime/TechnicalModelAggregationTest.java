package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-4316: the chain the vertical batch runs ({@link StandardAggregator#onProduct(Product)}), with the real
 * {@code laptop} vertical of the classpath, on laptops whose model is a technical token taken from offer titles
 * (beta, 16/12/2026: GTIN 199274649562, 199275293474, 197961500738).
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
	void storedTechnicalModelWithoutRealAlternateLeavesMissingModel() throws Exception {
		Product product = laptop(199275293474L, "802.11BE", "DDR5-SDRAM");

		chain().onProduct(product);

		assertThat(product.model()).isNull();
		assertThat(product.getAkaModels()).isEmpty();
		assertThat(product.getExcludedCauses()).contains(MISSING_MODEL);
	}

	@Test
	void offerTitlesElectTheRealModelOverTechnicalTokens() throws Exception {
		Product product = laptop(197961500738L, null);
		product.getOfferNames().addAll(Set.of(
				"HP 15-FD0047NF Intel Core i7-1355U 16 Go DDR5-SDRAM 512 Go SSD Wi-Fi 6 (802.11ax)",
				"PC portable HP i7-1355U DDR5-SDRAM 802.11AX 15,6 pouces",
				"HP Laptop 15-FD0047NF DDR5-SDRAM 802.11ax"));

		chain().onProduct(product);
		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("15-FD0047NF");
		assertThat(product.getAkaModels()).doesNotContain("DDR5-SDRAM", "802.11AX", "I7-1355U");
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

	/** A laptop with the given stored model and alternate models, as read in beta. */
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
