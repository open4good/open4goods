package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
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
 * Cases of the EPREL lever 4 (GOU-3281, GOU-3271 annex {@code analyse-echantillons}): purely numeric references of
 * the same brand, EPREL models embedded in a prefixed reference, and the {@code TV} category word.
 *
 * <p>Catalogue inputs and EPREL records are frozen from {@code products-moustik} and {@code eprel-products} on
 * 01/12/2026. The search answers from these records with the exact and space-insensitive tiers of
 * {@link EprelSearchService#search(String, List, Collection)}, on the sanitised candidates, without Elasticsearch.
 */
class EprelNumericReferenceMatchingTest {

	private static final List<EprelProduct> RECORDS = List.of(
			record("1946626", "Cecotec", "01928", "washingmachines2019", 1948695L, 4540528L),
			record("944803", "Salora", "50QLEDTV", "electronicdisplays", 946188L, 5806767L),
			record("2422973", "Cecotec", "EU01_117901", "washingmachines2019", 2425395L, 4905669L),
			// Synthetic: the same numeric model under another supplier name, which must not prove a Cecotec product.
			record("900001", "Cecotec Innovaciones", "01928", "washingmachines2019", 900001L, 1L),
			record("900002", "Beko", "02816", "washingmachines2019", 900002L, 1L),
			// Synthetic: one numeric model registered as two different models of the same supplier.
			record("900003", "Silver", "412904", "washingmachines2019", 900003L, 1L),
			record("900004", "Silver", "412904", "washingmachines2019", 900004L, 1L));

	@Test
	void cecotecNumericModelMatchesTheSameBrandRecord() {
		Product product = complete(cecotec01928(), "washingmachines2019", new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("1946626");
		assertThat(product.model()).isEqualTo("01928");
	}

	@Test
	void numericModelStaysUnmatchedWithTheRuleOff() {
		EprelMatchingProperties matching = new EprelMatchingProperties();
		matching.setSameBrandNumericModel(false);

		Product product = complete(cecotec01928(), "washingmachines2019", matching);

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void numericModelNeedsTheIdenticalBrand() {
		Product beko = product("8690842000000", "CECOTEC", "02816", List.of(), List.of(), List.of());

		Product product = complete(beko, "washingmachines2019", new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void numericModelTakesOnlyTheRecordOfTheExactSupplierName() {
		Product cecotec = product("8435484019286", "CECOTEC INNOVACIONES", "01928", List.of(), List.of(), List.of());

		Product product = complete(cecotec, "washingmachines2019", new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("900001");
	}

	@Test
	void numericModelIsRejectedWhenTwoSameBrandModelsAnswer() {
		Product silver = product("5602084129049", "SILVER", "412904", List.of(), List.of(), List.of());

		Product product = complete(silver, "washingmachines2019", new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void numericModelOfFourDigitsIsNotSearched() {
		Product cecotec = product("8435484019286", "CECOTEC", "1928", List.of(), List.of(), List.of());

		Product product = complete(cecotec, "washingmachines2019", new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void numericModelWithoutCatalogueBrandIsNotSearched() {
		Product cecotec = product("8435484019286", null, "01928", List.of(), List.of(), List.of());

		Product product = complete(cecotec, "washingmachines2019", new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	@Test
	void saloraModelEndingWithTvIsACandidate() {
		Product salora = product("8720085001779", "SALORA", "50QLEDTV", List.of(), List.of("50QLEDTV"),
				List.of("43030956429", "MKR00013363436", "42996000893", "46003287869"));
		salora.getOfferNames().addAll(List.of("50QLEDTV",
				"Salora QLEDTV series 50QLEDTV TV 127 cm (50\") 4K Ultra HD Smart TV Wifi Noir 250 cd/m²",
				"Salora QLEDTV series 50QLEDTV TV", "Salora 50QLEDTV"));

		Product product = complete(salora, "electronicdisplays", new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("944803");
	}

	@Test
	void categoryWordTvStillRejectsATitle() {
		assertThat(ProductModelCandidateHelper.isPersistableModelCandidate("50QLEDTV")).isTrue();
		assertThat(ProductModelCandidateHelper.isPersistableModelCandidate("TV 50Q7")).isFalse();
		assertThat(ProductModelCandidateHelper.isPersistableModelCandidate("QLED 50 TV")).isFalse();
	}

	/**
	 * Side effect of {@code \bTV}: other glued models with a digit become candidates too ({@code SMARTTV} stays
	 * rejected, it has no digit). They attach only on an exact EPREL model, so none of the frozen records answers.
	 */
	@Test
	void otherGluedTvModelsAreCandidatesWithoutMatch() {
		assertThat(ProductModelCandidateHelper.isPersistableModelCandidate("4KTV")).isTrue();
		assertThat(ProductModelCandidateHelper.isPersistableModelCandidate("SMARTTV")).isFalse();

		for (String model : List.of("4KTV", "SMARTTV")) {
			Product salora = product("8720085001779", "SALORA", model, List.of(), List.of(model), List.of());

			Product product = complete(salora, "electronicdisplays", new EprelMatchingProperties());

			assertThat(product.getExternalIds().getEprel()).as(model).isNull();
		}
	}

	@Test
	void cecotecPrefixedReferenceGivesTheEmbeddedEprelModel() {
		Product cecotec = product("8447420865826", "CECOTEC", "A01_EU01_117901", List.of("1400RPM"),
				List.of("Stock Electronique", "Mega store"), List.of("e0cb44da-668d-40d6-a176-cac1a886e893"));

		Product product = complete(cecotec, "washingmachines2019", new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2422973");
	}

	@Test
	void prefixedReferenceStaysUnmatchedWithTheRuleOff() {
		EprelMatchingProperties matching = new EprelMatchingProperties();
		matching.setEmbeddedReferenceModel(false);
		Product cecotec = product("8447420865826", "CECOTEC", "A01_EU01_117901", List.of("1400RPM"),
				List.of("Stock Electronique", "Mega store"), List.of("e0cb44da-668d-40d6-a176-cac1a886e893"));

		Product product = complete(cecotec, "washingmachines2019", matching);

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	/** Frozen catalogue input of 8435484019286 (washing-machine). */
	private static Product cecotec01928() {
		Product product = product("8435484019286", "CECOTEC", "01928", List.of(),
				List.of("Stock Electronique", "BigHub Store", "Mega store"),
				List.of("0ed134f1-614b-4fbb-b609-8aca7ea55ec8", "45691581962", "MKR00009559942", "46003644762"));
		product.getOfferNames().addAll(List.of(
				"Cecotec Lave-linge Frontal 9kg Bolero Dresscode 9610 Inverter Steel A. 2000w, 1400 Rpm, Fonction Vapeur, Moteur Inverter",
				"Cecotec - Lave-linge À Chargement Frontal Bolero Dresscode 9610 Inverter Steel A",
				"Cecotec Bolero DressCode 9610 Inverter Steel A"));
		return product;
	}

	private static Product product(String gtin, String brand, String model, List<String> akaModels,
			List<String> mpn, List<String> sku) {
		Product product = new Product(Long.valueOf(gtin));
		product.getAttributes().addReferentielAttribute(ReferentielKey.GTIN, gtin);
		if (brand != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
		}
		product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
		product.getAkaModels().addAll(akaModels);
		product.getExternalIds().getMpn().addAll(mpn);
		product.getExternalIds().getSku().addAll(sku);
		return product;
	}

	private static EprelProduct record(String number, String supplier, String model, String group, Long modelCoreId,
			Long versionId) {
		EprelProduct record = new EprelProduct();
		record.setEprelRegistrationNumber(number);
		record.setSupplierOrTrademark(supplier);
		record.setModelIdentifier(model);
		record.setProductGroup(group);
		record.setProductModelCoreId(modelCoreId);
		record.setVersionId(versionId);
		record.setLastVersion(false);
		return record;
	}

	private static Product complete(Product product, String eprelGroup, EprelMatchingProperties matching) {
		ApiProperties apiProperties = mock(ApiProperties.class);
		when(apiProperties.logsFolder()).thenReturn(System.getProperty("java.io.tmpdir"));
		when(apiProperties.aggLogLevel()).thenReturn(Level.WARN);
		when(apiProperties.getEprelMatching()).thenReturn(matching);
		AggregationFacadeService aggregationFacade = mock(AggregationFacadeService.class);
		when(aggregationFacade.getStandardAggregator()).thenReturn(mock(StandardAggregator.class));
		EprelCompletionService service = new EprelCompletionService(mock(VerticalsConfigService.class),
				mock(ProductRepository.class), apiProperties, new FrozenEprelSearchService(), aggregationFacade);
		VerticalConfig vertical = new VerticalConfig();
		vertical.setEprelGroupNames(List.of(eprelGroup));

		service.processProduct(vertical, product);
		return product;
	}

	/**
	 * EPREL search over {@link #RECORDS}: GTIN, then exact, then space-insensitive model on the sanitised
	 * candidates, as the production search does before its prefix tiers.
	 */
	private static final class FrozenEprelSearchService extends EprelSearchService {

		private static final EprelServiceProperties PROPERTIES = new EprelServiceProperties();

		FrozenEprelSearchService() {
			super(null, PROPERTIES);
		}

		@Override
		public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
			List<String> candidates = ProductModelCandidateHelper.sanitise(models, PROPERTIES.getExcludeIfSpaces(),
					PROPERTIES.getMinAlnumLength());
			for (String model : candidates) {
				List<EprelProduct> results = searchByExactModel(model, eprelCategories);
				if (!results.isEmpty()) {
					return results;
				}
			}
			for (String model : candidates) {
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
					.filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).matches(regex))
					.toList();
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
					.filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).startsWith(prefix))
					.toList();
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

		private static Stream<EprelProduct> inGroups(Collection<String> eprelCategories) {
			return RECORDS.stream().filter(r -> eprelCategories == null || eprelCategories.contains(r.getProductGroup()));
		}
	}
}
