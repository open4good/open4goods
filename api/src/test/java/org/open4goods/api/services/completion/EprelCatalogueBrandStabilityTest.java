package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.matching;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.product;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.record;

import java.util.Collection;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.FrozenEprelSearchService;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import ch.qos.logback.classic.Level;

/**
 * A product sold by one merchant keeps its EPREL record and its brand at each new search (GOU-4964). Its brand fills
 * the referentiel slot without any trace in {@code akaBrands}: once a record of the same brand was attached, the brand
 * looked borrowed from EPREL. The title rules that had found the record no longer ran, and a search without safe result
 * removed the brand with the record. Products and records as in prod (connector, 2026-12-26), lost at the batch of
 * 2026-12-25; real aggregation and verticals.
 */
class EprelCatalogueBrandStabilityTest {

	private static final String OVENS = "ovens";
	private static final String SMARTPHONES = "smartphonestablets20231669";
	/** The Valberg ovens share the finish codes 343C and X343C. */
	private static final List<EprelProduct> RECORDS = List.of(
			record("2620286", "VALBERG", "10017156 IC 60 4MC X343C V2", OVENS, 2620286L),
			record("2620465", "VALBERG", "10017048 IC 60 4MC W343C V2", OVENS, 2620465L),
			record("1182593", "VALBERG", "960273 IC 60 4MC X 343C", OVENS, 1182593L),
			record("2191413", "VALBERG", "10002350 IC 60 3MP X 343C V2", OVENS, 2191413L),
			record("2604848", "VALBERG", "10016581 IC 60 3MP X 343C V3", OVENS, 2604848L),
			record("2453452", "DOOGEE", "V Max Play", SMARTPHONES, 2453452L),
			record("2764482", "OUKITEL", "WP60 4G", SMARTPHONES, 2764482L));

	private static VerticalsConfigService verticals;

	@BeforeAll
	static void loadRealVerticals() {
		verticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	@Test
	void ovenFoundByItsTitleKeepsRecordAndBrand() {
		assertStable(product("3497670171562", "VALBERG", "X343C", "Cuisinière Induction Valberg Ic 60 4mc X343c V2"),
				"oven", "2620286");
	}

	@Test
	void smartphonesFoundByTheirTitleKeepRecordAndBrand() {
		assertStable(product("739483369464", "DOOGEE", "V Max Play",
				"Pack DOOGEE V MAX PLAY, 36 Go (16 Go + 20 Go) / 512 Go, Gris/Noir"), "smartphones", "2453452");
		assertStable(product("6927391704574", "OUKITEL", "WP60 4G", "Oukitel WP60 4G - 8 Go / 512 Go - Jaune"),
				"smartphones", "2764482");
	}

	/** Guard off, as in prod on 2026-12-25: the finish code alone gives several records, none of them safe. */
	@Test
	void unsafeResultRemovesTheRecordButNotTheBrandATitleNames() {
		Product product = searchedWithoutSafeResult("Cuisinière Induction Valberg Ic 60 4mc X343c V2");

		assertThat(product.getExternalIds().getEprel()).isNull();
		assertThat(product.brand()).isEqualTo("VALBERG");
	}

	/** No title names the brand: it leaves with the record, as before (GOU-3106). */
	@Test
	void unsafeResultRemovesABrandNoTitleNames() {
		Product product = searchedWithoutSafeResult("Cuisinière Induction Ic 60 4mc X343c V2");

		assertThat(product.getExternalIds().getEprel()).isNull();
		assertThat(product.brand()).isNull();
	}

	private static Product searchedWithoutSafeResult(String title) {
		Product product = product("3497670171562", "VALBERG", "X343C", title);
		product.setVertical("oven");
		product.setEprelDatas(RECORDS.getFirst());
		product.getExternalIds().setEprel(RECORDS.getFirst().getEprelRegistrationNumber());
		// The contains search of a real index answers the records that share the code.
		EprelSearchService search = new FrozenEprelSearchService(RECORDS) {
			@Override
			public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
				return RECORDS.stream().filter(r -> r.getModelIdentifier().contains("X343C")
						|| r.getModelIdentifier().contains("X 343C")).toList();
			}
		};
		service(search, false).processProduct(verticals.getConfigById("oven"), product);
		return product;
	}

	/** The supplier of the attached record, when no title names it, still proves nothing (GOU-3106). */
	@Test
	void supplierNoTitleNamesGivesNoTitleMatch() {
		Product product = product("6927391704574", "OUKITEL", "WP60 4G", "WP60 4G - 8 Go / 512 Go - Jaune");
		product.setVertical("smartphones");
		product.setEprelDatas(RECORDS.getLast());

		service().processProduct(verticals.getConfigById("smartphones"), product);

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	private static void assertStable(Product product, String vertical, String eprel) {
		product.setVertical(vertical);
		String brand = product.brand();
		EprelCompletionService service = service();
		for (int search = 1; search <= 3; search++) {
			service.processProduct(verticals.getConfigById(vertical), product);
			assertThat(product.getExternalIds().getEprel()).as("record of %s, search %d", product.gtin(), search)
					.isEqualTo(eprel);
			assertThat(product.brand()).as("brand of %s, search %d", product.gtin(), search).isEqualTo(brand);
		}
	}

	private static EprelCompletionService service() {
		return service(new FrozenEprelSearchService(RECORDS), true);
	}

	private static EprelCompletionService service(EprelSearchService search, boolean sharedCodeGuard) {
		ApiProperties apiProperties = mock(ApiProperties.class);
		when(apiProperties.logsFolder()).thenReturn(System.getProperty("java.io.tmpdir"));
		when(apiProperties.aggLogLevel()).thenReturn(Level.WARN);
		when(apiProperties.getEprelMatching()).thenReturn(matching(
				p -> p.setSharedCodeGuard(sharedCodeGuard)));
		StandardAggregator aggregator = new StandardAggregator(
				List.of(EprelCuratedMatchReversibilityTest.aggregation()), verticals);
		AggregationFacadeService aggregationFacade = mock(AggregationFacadeService.class);
		when(aggregationFacade.getStandardAggregator()).thenReturn(aggregator);
		return new EprelCompletionService(verticals, mock(ProductRepository.class), apiProperties,
				search, aggregationFacade);
	}
}
