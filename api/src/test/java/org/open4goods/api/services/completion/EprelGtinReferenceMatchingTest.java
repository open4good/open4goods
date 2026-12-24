package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.eprelservice.config.EprelServiceProperties;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;

import ch.qos.logback.classic.Level;

/**
 * GOU-5071: Cecotec registers its article number as EPREL model and writes it in its GTINs
 * ({@code 8435484 02142 5}), while the offers give a commercial name only. Products and records are frozen from the
 * prod index on 24/12/2026, unless said otherwise.
 */
class EprelGtinReferenceMatchingTest {

	private static final String FRIDGES = "refrigeratingappliances2019";
	private static final String WASHERS = "washingmachines2019";
	private static final long COMBI_250 = 8435484021425L;
	private static final String COMBI_250_TITLE = "Cecotec Réfrigérateur Bolero CoolMarket Combi 250 White Glass D";

	private static final List<EprelProduct> RECORDS = List.of(
			record("1", "Cecotec", "02142", FRIDGES, 1L),
			record("2", "Cecotec", "01409", WASHERS, 2L),
			record("3", "Cecotec", "00129", WASHERS, 3L),
			record("4", "Cecotec", "02766", WASHERS, 4L),
			record("5", "Cecotec", "00992", FRIDGES, 5L),
			// Synthetic: the article number of a Cecotec GTIN registered by another supplier only.
			record("6", "Beko", "02816", FRIDGES, 6L),
			// Synthetic: one article number registered as two models.
			record("7", "Cecotec", "09998", FRIDGES, 7L),
			record("8", "Cecotec", "09998", FRIDGES, 8L));

	@Test
	void theRuleIsOffByDefault() {
		Product product = combi250();

		service(RECORDS, new EprelMatchingProperties()).processProduct(vertical(FRIDGES), product);

		assertThat(product.getExternalIds().getEprel()).isNull();
		assertThat(product.model()).isNull();
	}

	@Test
	void theReferenceOfTheGtinGivesTheRecordAndTheMissingModel() {
		Product product = combi250();

		service(RECORDS, on()).processProduct(vertical(FRIDGES), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("1");
		assertThat(product.model()).isEqualTo("02142");
		assertThat(product.getDatasourceCodes()).containsEntry(Product.EPREL_GTIN_REFERENCE_CODE, 1L);
	}

	@Test
	void theModelOfTheCatalogueIsKept() {
		Product product = product(8435484014090L, "CECOTEC", "1400RPM", "Cecotec – Lave-linge 10kg À Chargement Frontal");

		service(RECORDS, on()).processProduct(vertical(WASHERS), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2");
		assertThat(product.model()).isEqualTo("1400RPM");
	}

	@ParameterizedTest(name = "{0} {1}: {2}")
	@CsvSource({
			"8435484021425, KLARSTEIN, another brand",
			"8435484021425, , no brand",
			"8435743021424, CECOTEC, a prefix that is not listed",
			"757120009924, CECOTEC, a UPC holding a Cecotec model",
			"8435484028165, CECOTEC, a reference only another supplier registers",
			"8435484099981, CECOTEC, a reference registered as two models",
			"8435484077774, CECOTEC, a reference nobody registers" })
	void noOtherGtinGivesAMatch(long gtin, String brand, String reason) {
		Product product = product(gtin, brand, null, COMBI_250_TITLE);

		service(RECORDS, on()).processProduct(vertical(FRIDGES), product);

		assertThat(product.getExternalIds().getEprel()).as(reason).isNull();
		assertThat(product.model()).isNull();
		assertThat(product.getDatasourceCodes()).doesNotContainKey(Product.EPREL_GTIN_REFERENCE_CODE);
	}

	@Test
	void aRecordOfAnotherGroupIsNotTaken() {
		Product product = combi250();

		service(RECORDS, on()).processProduct(vertical(WASHERS), product);

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void aRecordNamingAnotherGtinIsNotTaken() {
		EprelProduct other = record("9", "Cecotec", "02142", FRIDGES, 9L);
		other.setGtinIdentifier("8435484099998");
		Product product = combi250();

		service(List.of(other), on()).processProduct(vertical(FRIDGES), product);

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void aTitleNamingAnotherModelOfTheBrandLeavesNoMatch() {
		Product contradicted = product(8435484001298L, "CECOTEC", null,
				"Cecotec - Lave-linge Encastrables Bolero Dresscode 750 Bi Inverter Steel A",
				"Cecotec 02766 machine à laver chargement frontal 7 kg 1200 tr/min Gris");
		// Synthetic: a number of the title that no Cecotec record holds.
		Product otherNumber = product(8435484001298L, "CECOTEC", null, "Cecotec Lave-linge Bolero 12000");

		EprelCompletionService service = service(RECORDS, on());
		service.processProduct(vertical(WASHERS), contradicted);
		service.processProduct(vertical(WASHERS), otherNumber);

		assertThat(contradicted.getExternalIds().getEprel()).isNull();
		assertThat(contradicted.model()).isNull();
		assertThat(otherNumber.getExternalIds().getEprel()).isEqualTo("3");
	}

	@Test
	void aBrandKnownFromEprelOnlyGivesNoMatch() {
		Product product = combi250();
		product.getAkaBrands().clear();
		EprelProduct attached = record("1", "Cecotec", "02142", FRIDGES, 1L);
		product.setEprelDatas(attached);

		service(RECORDS, on()).processProduct(vertical(FRIDGES), product);

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void aRefreshKeepsTheMatchAndItsModel() {
		Product product = combi250();
		EprelCompletionService service = service(RECORDS, on());

		service.processProduct(vertical(FRIDGES), product);
		service.processProduct(vertical(FRIDGES), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("1");
		assertThat(product.model()).isEqualTo("02142");
		assertThat(product.getDatasourceCodes()).containsKey(Product.EPREL_GTIN_REFERENCE_CODE);
	}

	@Test
	void turningTheRuleOnSearchesAnUnmatchedProductAgainOnce() {
		Product product = combi250();
		VerticalConfig vertical = vertical(FRIDGES);
		service(RECORDS, new EprelMatchingProperties()).processProduct(vertical, product);

		assertThat(service(RECORDS, new EprelMatchingProperties()).shouldProcess(vertical, product)).isFalse();
		EprelCompletionService on = service(RECORDS, on());
		assertThat(on.shouldProcess(vertical, product)).isTrue();
		on.processProduct(vertical, product);
		assertThat(on.shouldProcess(vertical, product)).isFalse();
	}

	@Test
	void turningTheRuleOnLeavesTheProductsOfOtherPrefixesAlone() {
		Product product = product(8435743021424L, "CECOTEC", null, COMBI_250_TITLE);
		VerticalConfig vertical = vertical(FRIDGES);
		service(RECORDS, new EprelMatchingProperties()).processProduct(vertical, product);

		assertThat(service(RECORDS, on()).shouldProcess(vertical, product)).isFalse();
	}

	@Test
	void turningTheRuleOffOrDelistingTheBrandRemovesTheMatchAndItsModel() {
		EprelMatchingProperties delisted = on();
		delisted.setGtinReferencePrefixes(Map.of());
		for (EprelMatchingProperties without : List.of(new EprelMatchingProperties(), delisted)) {
			Product product = combi250();
			VerticalConfig vertical = vertical(FRIDGES);
			service(RECORDS, on()).processProduct(vertical, product);

			EprelCompletionService service = service(RECORDS, without);
			assertThat(service.shouldProcess(vertical, product)).isTrue();
			service.processProduct(vertical, product);

			assertThat(product.getExternalIds().getEprel()).isNull();
			assertThat(product.getEprelDatas()).isNull();
			assertThat(product.model()).isNull();
			assertThat(product.getDatasourceCodes()).doesNotContainKey(Product.EPREL_GTIN_REFERENCE_CODE);
			assertThat(service.shouldProcess(vertical, product)).isFalse();
		}
	}

	@Test
	void aModelGivenByTheCatalogueSurvivesTheRuleTurnedOff() {
		Product product = product(8435484014090L, "CECOTEC", "1400RPM", "Cecotec – Lave-linge 10kg À Chargement Frontal");
		VerticalConfig vertical = vertical(WASHERS);
		service(RECORDS, on()).processProduct(vertical, product);

		service(RECORDS, new EprelMatchingProperties()).processProduct(vertical, product);

		assertThat(product.getExternalIds().getEprel()).isNull();
		assertThat(product.model()).isEqualTo("1400RPM");
	}

	private static Product combi250() {
		return product(COMBI_250, "CECOTEC", null, COMBI_250_TITLE);
	}

	static EprelMatchingProperties on() {
		EprelMatchingProperties matching = new EprelMatchingProperties();
		matching.setGtinReferences(true);
		return matching;
	}

	static Product product(long gtin, String brand, String model, String... titles) {
		Product product = new Product(gtin);
		product.getAttributes().addReferentielAttribute(ReferentielKey.GTIN, String.valueOf(gtin));
		if (brand != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
			product.getAkaBrands().put("cdiscount.com", brand);
		}
		if (model != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
		}
		product.getOfferNames().addAll(List.of(titles));
		return product;
	}

	static EprelProduct record(String number, String supplier, String model, String group, Long modelCoreId) {
		EprelProduct record = new EprelProduct();
		record.setEprelRegistrationNumber(number);
		record.setSupplierOrTrademark(supplier);
		record.setModelIdentifier(model);
		record.setProductGroup(group);
		record.setProductModelCoreId(modelCoreId);
		record.setVersionId(modelCoreId);
		record.setLastVersion(false);
		return record;
	}

	private static VerticalConfig vertical(String group) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setEprelGroupNames(List.of(group));
		return vertical;
	}

	static EprelCompletionService service(List<EprelProduct> records, EprelMatchingProperties matching) {
		ApiProperties apiProperties = mock(ApiProperties.class);
		when(apiProperties.logsFolder()).thenReturn(System.getProperty("java.io.tmpdir"));
		when(apiProperties.aggLogLevel()).thenReturn(Level.WARN);
		when(apiProperties.getEprelMatching()).thenReturn(matching);
		ApiProperties defaults = new ApiProperties();
		when(apiProperties.getEprelRefreshDays()).thenReturn(defaults.getEprelRefreshDays());
		when(apiProperties.getEprelMissRefreshDays()).thenReturn(defaults.getEprelMissRefreshDays());
		when(apiProperties.getEprelRefreshMarginHours()).thenReturn(defaults.getEprelRefreshMarginHours());
		AggregationFacadeService aggregationFacade = mock(AggregationFacadeService.class);
		when(aggregationFacade.getStandardAggregator()).thenReturn(mock(StandardAggregator.class));
		return new EprelCompletionService(mock(VerticalsConfigService.class), mock(ProductRepository.class),
				apiProperties, new FrozenEprelSearchService(records), aggregationFacade);
	}

	/** EPREL search over frozen records: exact, then space-insensitive model, as the production search starts. */
	private static final class FrozenEprelSearchService extends EprelSearchService {

		private static final EprelServiceProperties PROPERTIES = new EprelServiceProperties();

		private final List<EprelProduct> records;

		FrozenEprelSearchService(List<EprelProduct> records) {
			super(null, PROPERTIES);
			this.records = records;
		}

		@Override
		public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
			for (String model : ProductModelCandidateHelper.sanitise(models, PROPERTIES.getExcludeIfSpaces(),
					PROPERTIES.getMinAlnumLength())) {
				String compact = ProductModelCandidateHelper.compactModel(model);
				List<EprelProduct> results = inGroups(eprelCategories)
						.filter(r -> Objects.equals(ProductModelCandidateHelper.compactModel(r.getModelIdentifier()),
								compact))
						.toList();
				if (!results.isEmpty()) {
					return results;
				}
			}
			return new ArrayList<>();
		}

		@Override
		public List<EprelProduct> searchByModelRegexp(String regex, Collection<String> eprelCategories) {
			return inGroups(eprelCategories)
					.filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).matches(regex)).toList();
		}

		@Override
		public List<EprelProduct> searchByExactModel(String model, Collection<String> eprelCategories) {
			return inGroups(eprelCategories).filter(r -> r.getModelIdentifier().equalsIgnoreCase(model.trim()))
					.toList();
		}

		@Override
		public List<EprelProduct> searchByModelPrefix(String modelPrefix, Collection<String> eprelCategories) {
			String prefix = modelPrefix.trim().toLowerCase(Locale.ROOT);
			return inGroups(eprelCategories)
					.filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
		}

		@Override
		public List<EprelProduct> searchByProductModelCoreId(Long modelCoreId, Collection<String> eprelCategories) {
			return inGroups(eprelCategories).filter(r -> Objects.equals(r.getProductModelCoreId(), modelCoreId))
					.toList();
		}

		@Override
		public Optional<List<EprelProduct>> searchModelsBySupplier(Collection<String> suppliers,
				Collection<String> eprelCategories, int limit) {
			return Optional.of(inGroups(eprelCategories)
					.filter(r -> suppliers.stream().anyMatch(s -> s.equalsIgnoreCase(r.getSupplierOrTrademark())))
					.toList());
		}

		private Stream<EprelProduct> inGroups(Collection<String> eprelCategories) {
			return records.stream()
					.filter(r -> eprelCategories == null || eprelCategories.contains(r.getProductGroup()));
		}
	}
}
