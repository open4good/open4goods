package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.completion.EprelCompletionService;
import org.open4goods.api.services.uudc.UUDCRegistry;
import org.open4goods.api.util.SpringContextHolder;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.icecat.util.IcecatConstants;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.product.Product;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * GOU-5523: height, width and depth of the shipped refrigerator and wine-cooler configurations, from EPREL then Icecat.
 * The raw values are those of real products (prod, 29/12/2026): both sources send mm without unit, sometimes cm.
 */
class RefrigeratingDimensionsTest {

	private static VerticalsConfigService verticals;

	private AttributeRealtimeAggregationService service;

	@BeforeAll
	static void loadVerticals() {
		verticals = new VerticalsConfigService(new SerialisationService(), Mockito.mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
		// The dimensions parser (UnitAwareNumericParser) reads the unit registry from the Spring context
		UUDCRegistry registry = new UUDCRegistry(new SerialisationService());
		registry.init();
		StaticApplicationContext context = new StaticApplicationContext();
		context.getBeanFactory().registerSingleton("uudcRegistry", registry);
		context.refresh();
		new SpringContextHolder().setApplicationContext(context);
	}

	@AfterAll
	static void clearSpringContext() {
		new SpringContextHolder().setApplicationContext(null);
	}

	@BeforeEach
	void setUp() {
		service = new AttributeRealtimeAggregationService(Mockito.mock(BrandService.class),
				LoggerFactory.getLogger(RefrigeratingDimensionsTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER, new SimpleMeterRegistry());
	}

	/** Usual sizes and both ends of the range, in mm then in cm: the value shown is in cm. */
	@ParameterizedTest(name = "{0}: {1} x {2} x {3}")
	@CsvSource({
			// Built-in column (Miele K 2802 VI height), 10 L mini-fridge, 21 L portable fridge, side-by-side
			"refrigerator, 2127, 595, 630, 212.7, 59.5, 63.0",
			"refrigerator, 340, 230, 280, 34.0, 23.0, 28.0",
			"refrigerator, 289, 322, 453, 28.9, 32.2, 45.3",
			"refrigerator, 2030, 1226, 810, 203.0, 122.6, 81.0",
			// Oceanic OCEAF2D206W3, typed in cm in EPREL
			"refrigerator, 143, 55, 56, 143.0, 55.0, 56.0",
			// Built-in 14.5 cm wide cabinet, table-top, built-in column
			"wine-cooler, 870, 145, 525, 87.0, 14.5, 52.5",
			"wine-cooler, 290, 265, 345, 29.0, 26.5, 34.5",
			"wine-cooler, 2127, 885, 797, 212.7, 88.5, 79.7",
			// La Sommelière ECELLAR150G2, typed in cm in EPREL
			"wine-cooler, 175, 72, 70, 175.0, 72.0, 70.0" })
	void eprelAndIcecatDimensionsAreShownInCentimeters(String vertical, String rawHeight, String rawWidth,
			String rawDepth, double height, double width, double depth) throws Exception {
		for (DataFragment source : List.of(eprel(rawHeight, rawWidth, rawDepth),
				icecat(rawHeight, rawWidth, rawDepth))) {
			Map<String, IndexedAttribute> indexed = aggregate(vertical, source);

			assertThat(indexed).as(source.getDatasourceName()).containsKeys("HEIGHT", "WIDTH", "DEPTH");
			assertThat(indexed.get("HEIGHT").getNumericValue()).isEqualTo(height);
			assertThat(indexed.get("WIDTH").getNumericValue()).isEqualTo(width);
			assertThat(indexed.get("DEPTH").getNumericValue()).isEqualTo(depth);
		}
	}

	/** Out of range in cm and in mm: nothing is shown, and the other measures stay. */
	@ParameterizedTest(name = "{0}: depth {1}")
	@CsvSource({ "refrigerator, 910", "refrigerator, 100", "refrigerator, 0", "wine-cooler, 910", "wine-cooler, 100" })
	void aDepthOutOfRangeIsRejected(String vertical, String rawDepth) throws Exception {
		for (DataFragment source : List.of(eprel("1786", "595", rawDepth), icecat("1786", "595", rawDepth))) {
			Map<String, IndexedAttribute> indexed = aggregate(vertical, source);

			assertThat(indexed).as(source.getDatasourceName()).containsKeys("HEIGHT", "WIDTH")
					.doesNotContainKey("DEPTH");
		}
	}

	/** EPREL first, whatever the order of arrival; Icecat when the EPREL value is out of range. */
	@ParameterizedTest
	@ValueSource(strings = { "refrigerator", "wine-cooler" })
	void eprelIsPreferredThenIcecat(String vertical) throws Exception {
		assertThat(aggregate(vertical, icecat("1800", "600", "650"), eprel("1786", "595", "630")).get("DEPTH")
				.getNumericValue()).isEqualTo(63.0);
		assertThat(aggregate(vertical, eprel("1786", "595", "630"), icecat("1800", "600", "650")).get("DEPTH")
				.getNumericValue()).isEqualTo(63.0);
		assertThat(aggregate(vertical, eprel("1786", "595", "910"), icecat("1800", "600", "650")).get("DEPTH")
				.getNumericValue()).isEqualTo(65.0);
	}

	/** GOU-5535: the site of the brand after EPREL and before Icecat, whatever the order of arrival. */
	@ParameterizedTest
	@ValueSource(strings = { "refrigerator", "wine-cooler" })
	void aBrandDimensionComesAfterEprelAndBeforeIcecat(String vertical) throws Exception {
		DataFragment brand = new DataFragment();
		brand.setDatasourceName("manufacturer");
		brand.addAttribute("DEPTH", "640 mm", "xx", null);

		assertThat(aggregate(vertical, brand).get("DEPTH").getNumericValue()).isEqualTo(64.0);
		assertThat(aggregate(vertical, icecat("1800", "600", "650"), brand).get("DEPTH").getNumericValue()).isEqualTo(64.0);
		assertThat(aggregate(vertical, brand, icecat("1800", "600", "650")).get("DEPTH").getNumericValue()).isEqualTo(64.0);
		assertThat(aggregate(vertical, brand, eprel("1786", "595", "630")).get("DEPTH").getNumericValue()).isEqualTo(63.0);
		assertThat(aggregate(vertical, brand, eprel("1786", "595", "910")).get("DEPTH").getNumericValue()).isEqualTo(64.0);
	}

	/** No ANY in the matrix: a merchant value is never shown, alone or next to EPREL. */
	@ParameterizedTest
	@ValueSource(strings = { "refrigerator", "wine-cooler" })
	void aMerchantDimensionIsNotRead(String vertical) throws Exception {
		assertThat(aggregate(vertical, merchant())).doesNotContainKeys("HEIGHT", "WIDTH", "DEPTH");

		Map<String, IndexedAttribute> indexed = aggregate(vertical, merchant(), eprel("1786", "595", "630"));
		assertThat(indexed.get("HEIGHT").getNumericValue()).isEqualTo(178.6);
		assertThat(indexed.get("WIDTH").getNumericValue()).isEqualTo(59.5);
		assertThat(indexed.get("DEPTH").getNumericValue()).isEqualTo(63.0);
	}

	private Map<String, IndexedAttribute> aggregate(String vertical, DataFragment... fragments) throws Exception {
		Product product = new Product(3541362107633L);
		product.getAttributes().setAll(new LinkedHashMap<>());
		for (DataFragment fragment : fragments) {
			service.onDataFragment(fragment, product, verticals.getConfigById(vertical));
		}
		return product.getAttributes().getIndexed();
	}

	private static DataFragment eprel(String height, String width, String depth) throws Exception {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(EprelCompletionService.EPREL_DS_NAME);
		fragment.addAttribute("DIMENSIONHEIGHT", height, null, null);
		fragment.addAttribute("DIMENSIONWIDTH", width, null, null);
		fragment.addAttribute("DIMENSIONDEPTH", depth, null, null);
		return fragment;
	}

	private static DataFragment icecat(String height, String width, String depth) throws Exception {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(IcecatConstants.DATASOURCE_NAME);
		fragment.addAttribute("Hauteur", height, "fr", "1464");
		fragment.addAttribute("Largeur", width, "fr", "1649");
		fragment.addAttribute("Profondeur", depth, "fr", "1650");
		return fragment;
	}

	private static DataFragment merchant() throws Exception {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName("darty.com");
		fragment.addAttribute("Hauteur", "150 cm", "fr", null);
		fragment.addAttribute("Largeur", "70 cm", "fr", null);
		fragment.addAttribute("Profondeur", "50 cm", "fr", null);
		return fragment;
	}
}
