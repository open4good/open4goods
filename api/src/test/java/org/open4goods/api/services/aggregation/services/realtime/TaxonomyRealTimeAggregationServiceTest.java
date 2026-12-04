package org.open4goods.api.services.aggregation.services.realtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductTexts;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;

/**
 * Unit tests for {@link TaxonomyRealTimeAggregationService}, focused on the
 * regression where correctly-categorized products lost their vertical (causing
 * canonical-URL changes and SEO redirects).
 */
class TaxonomyRealTimeAggregationServiceTest {

	private VerticalsConfigService verticalService;
	private TaxonomyRealTimeAggregationService service;

	@BeforeEach
	void setUp() {
		verticalService = mock(VerticalsConfigService.class);
		service = new TaxonomyRealTimeAggregationService(
				LoggerFactory.getLogger(TaxonomyRealTimeAggregationServiceTest.class), verticalService);
	}

	private VerticalConfig vertical(final String id, final Integer taxonomyId) {
		final VerticalConfig vc = new VerticalConfig();
		vc.setId(id);
		vc.setGoogleTaxonomyId(taxonomyId);
		return vc;
	}

	@Test
	void assignsVerticalAndTaxonomyFromCategories() throws Exception {
		final Product p = new Product();
		p.getCategoriesByDatasources().put("fnac.com", "TV & Home cinema");
		when(verticalService.getVerticalForProduct(anyMap(), any(), any(), any())).thenReturn(vertical("tv", 404));

		service.onProduct(p, mock(VerticalConfig.class));

		assertEquals("tv", p.getVertical());
		assertEquals(Integer.valueOf(404), p.getGoogleTaxonomyId());
	}

	@Test
	void keepsVerticalEvenWhenOfferNamesLackCategoryToken() throws Exception {
		// Regression: the removed name-token "confirmation" step used to strip the
		// vertical because the merchant title contained no French taxonomy word.
		final Product p = new Product();
		p.setVertical("tv");
		p.getOfferNames().add("Samsung QE55 neo qled");
		p.getCategoriesByDatasources().put("fnac.com", "TV & Home cinema");
		when(verticalService.getVerticalForProduct(anyMap(), any(), any(), any())).thenReturn(vertical("tv", 404));

		service.onProduct(p, mock(VerticalConfig.class));

		assertEquals("tv", p.getVertical());
	}

	@Test
	void clearsVerticalAndTaxonomyButKeepsNamesWhenNoCategoryMatches() throws Exception {
		final Product p = new Product();
		p.setVertical("tv");
		p.setGoogleTaxonomyId(404);
		final ProductTexts names = new ProductTexts();
		p.setNames(names);
		when(verticalService.getVerticalForProduct(anyMap(), any(), any(), any())).thenReturn(null);

		service.onProduct(p, mock(VerticalConfig.class));

		assertNull(p.getVertical());
		assertNull(p.getGoogleTaxonomyId());
		// Names are not wiped here; slug (re)generation is delegated downstream to
		// NamesAggregationService.
		assertSame(names, p.getNames());
	}

	@Test
	void migratesToNewVerticalWithoutRevertingToOld() throws Exception {
		final Product p = new Product();
		p.setVertical("washing-machine");
		p.getOfferNames().add("some product");
		p.getCategoriesByDatasources().put("fnac.com", "TV & Home cinema");
		when(verticalService.getVerticalForProduct(anyMap(), any(), any(), any())).thenReturn(vertical("tv", 404));

		service.onProduct(p, mock(VerticalConfig.class));

		assertEquals("tv", p.getVertical());
	}
	private static EprelProduct eprel(final String productGroup) {
		final EprelProduct eprel = new EprelProduct();
		eprel.setProductGroup(productGroup);
		return eprel;
	}

	@Test
	void keepsEprelConfirmedVerticalWhenNoCategoryMatchesAnyMore() throws Exception {
		// GOU-1700, Leisure PR90F560K (8690842382758): EPREL "ovens", categories that
		// no longer resolve to a vertical; the product fell back to a root URL.
		final VerticalConfig oven = vertical("oven", 683);
		oven.setEprelGroupNames(List.of("ovens"));
		final Product p = new Product();
		p.setVertical("oven");
		p.setGoogleTaxonomyId(683);
		p.setEprelDatas(eprel("ovens"));
		p.getCategoriesByDatasources().put("cdiscount.com", "ELECTROMENAGER | CUISINIERE");
		when(verticalService.getVerticalForProduct(anyMap(), any(), any(), any())).thenReturn(null);
		when(verticalService.getConfigById("oven")).thenReturn(oven);
		when(verticalService.isConfirmedByEprel(any(), any(), any())).thenCallRealMethod();

		service.onProduct(p, mock(VerticalConfig.class));

		assertEquals("oven", p.getVertical());
		assertEquals(Integer.valueOf(683), p.getGoogleTaxonomyId());
	}

	@Test
	void clearsVerticalWhenEprelGroupBelongsToAnotherVertical() throws Exception {
		final VerticalConfig oven = vertical("oven", 683);
		oven.setEprelGroupNames(List.of("ovens"));
		final Product p = new Product();
		p.setVertical("oven");
		p.setEprelDatas(eprel("washingmachines2019"));
		when(verticalService.getVerticalForProduct(anyMap(), any(), any(), any())).thenReturn(null);
		when(verticalService.getConfigById("oven")).thenReturn(oven);
		when(verticalService.isConfirmedByEprel(any(), any(), any())).thenCallRealMethod();

		service.onProduct(p, mock(VerticalConfig.class));

		assertNull(p.getVertical());
	}

	@Test
	void combiDoesNotKeepFreezerVertical() throws Exception {
		// GOU-3538, Ravanson LKK-120ERB (5902230902817): a refrigerator-freezer in the freezer vertical
		final Product p = freezerProduct("COMBI");
		when(verticalService.isConfirmedByEprel(any(), any(), any())).thenCallRealMethod();

		service.onProduct(p, mock(VerticalConfig.class));

		assertNull(p.getVertical());
	}

	@Test
	void oneCompartmentFreezerKeepsFreezerVertical() throws Exception {
		final Product p = freezerProduct("ONE_COMPARTMENT");
		when(verticalService.isConfirmedByEprel(any(), any(), any())).thenCallRealMethod();

		service.onProduct(p, mock(VerticalConfig.class));

		assertEquals("freezer", p.getVertical());
	}

	@Test
	void passesEprelApplianceTypeToVerticalResolution() throws Exception {
		final Product p = freezerProduct("COMBI");
		when(verticalService.getVerticalForProduct(anyMap(), any(), any(), any()))
				.thenReturn(vertical("refrigerator", 686));

		service.onProduct(p, mock(VerticalConfig.class));

		verify(verticalService).getVerticalForProduct(p.getCategoriesByDatasources(), p.getOfferNames(),
				"refrigeratingappliances2019", "COMBI");
		assertEquals("refrigerator", p.getVertical());
	}

	/** A product in the freezer vertical, no category resolving to a vertical, with an EPREL appliance type. */
	private Product freezerProduct(final String applianceType) {
		final VerticalConfig freezer = vertical("freezer", 681);
		freezer.setEprelGroupNames(List.of("refrigeratingappliances2019"));
		freezer.setEprelExcludedApplianceTypes(List.of("COMBI"));
		final Product p = new Product();
		p.setVertical("freezer");
		final EprelProduct eprel = eprel("refrigeratingappliances2019");
		eprel.getCategorySpecificAttributes().put("applianceType", applianceType);
		p.setEprelDatas(eprel);
		when(verticalService.getVerticalForProduct(anyMap(), any(), any(), any())).thenReturn(null);
		when(verticalService.getConfigById("freezer")).thenReturn(freezer);
		return p;
	}

	@Test
	void passesEprelGroupAndOfferNamesToVerticalResolution() throws Exception {
		final Product p = new Product();
		p.setEprelDatas(eprel("washingmachines2019"));
		p.getCategoriesByDatasources().put("darty.com", "GROS ELECTROMENAGER | LAVE-LINGE");
		p.getOfferNames().add("Lave-linge hublot 9 kg");
		when(verticalService.getVerticalForProduct(anyMap(), any(), any(), any())).thenReturn(vertical("washing-machine", 2549));

		service.onProduct(p, mock(VerticalConfig.class));

		verify(verticalService).getVerticalForProduct(p.getCategoriesByDatasources(), p.getOfferNames(),
				"washingmachines2019", null);
		assertEquals("washing-machine", p.getVertical());
	}
}
