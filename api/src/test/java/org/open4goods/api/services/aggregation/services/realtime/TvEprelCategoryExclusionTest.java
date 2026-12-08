package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-3573: the chain the vertical batch runs ({@link StandardAggregator#onProduct(Product)}), with the real
 * {@code verticals/impactscores/tv.yml} of the classpath, excludes a tv product whose EPREL category the vertical
 * excludes, and keeps a television.
 */
class TvEprelCategoryExclusionTest {

	private static VerticalsConfigService realVerticals;

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
	}

	@ParameterizedTest
	@ValueSource(strings = { "MONITOR", "PROFESSIONAL_DISPLAY", "SIGNAGE", "OTHER" })
	void batchChainExcludesTheEprelCategoriesOfTheTvVertical(String category) throws Exception {
		Product product = tvProduct(category);

		chain().onProduct(product);

		assertThat(product.isExcluded()).isTrue();
		assertThat(product.getExcludedCauses()).contains("eprel_category_" + category);
	}

	@Test
	void batchChainKeepsATelevision() throws Exception {
		Product product = tvProduct("TELEVISION");

		chain().onProduct(product);

		assertThat(product.getExcludedCauses()).noneMatch(cause -> cause.startsWith("eprel_category_"));
	}

	private static StandardAggregator chain() {
		BrandService brandService = Mockito.mock(BrandService.class);
		Mockito.when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		return new StandardAggregator(List.of(new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(TvEprelCategoryExclusionTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER)),
				realVerticals);
	}

	/** The Philips 65BDL3650QE of the GOU-3545 acceptance, filed by EPREL under the given category. */
	private static Product tvProduct(String category) {
		Product product = new Product(8712581801618L);
		product.setVertical("tv");
		EprelProduct eprel = new EprelProduct();
		eprel.setSupplierOrTrademark("PHILIPS");
		eprel.setModelIdentifier("65BDL3650QE");
		eprel.setEprelCategory(category);
		product.setEprelDatas(eprel);
		return product;
	}
}
