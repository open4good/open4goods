package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.matching;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.FrozenEprelSearchService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper.ModelCandidateSource;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import ch.qos.logback.classic.Level;

/**
 * A product whose EPREL record is replaced keeps no value of the former record (GOU-4943): the completion runs with the
 * real aggregation and the {@code washing-machine} vertical of the classpath, on the EPREL values of 3497670126517
 * (eprel-products prod, 23/12/2026).
 */
class EprelReplacedRecordAggregationTest {

	private static final String GTIN = "3497670126517";
	private static final String MERCHANT = "electrodepot.fr";

	private static VerticalsConfigService verticals;
	private static VerticalConfig washers;

	@BeforeAll
	static void loadRealVerticals() {
		verticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
		washers = verticals.getConfigById("washing-machine");
	}

	@Test
	void replacedRecordLeavesNoValueOfTheFormerAppliance() {
		Product product = matchedToTheFormerRecord();

		complete(product, matching(p -> {
		}), washer(), washerDrier());

		assertOnlyWasherDrierValues(product);
	}

	@Test
	void productReplacedBeforeTheFixIsCleanedByTheNextSearch() {
		Product product = matchedToTheFormerRecord();
		// What a replacement left before the fix: the new record beside the attributes of the former one.
		product.setEprelDatas(washerDrier());
		product.getExternalIds().setEprel("2459082");

		complete(product, matching(p -> {
		}), washer(), washerDrier());

		assertOnlyWasherDrierValues(product);
	}

	@Test
	void sameRecordSearchedAgainKeepsItsValuesAndTheMerchantOnes() {
		Product product = matchedToTheFormerRecord();
		addMerchantAttribute(product, "NOISE", "80");
		Map<String, String> before = indexedValues(product);

		complete(product, matching(p -> p.setSharedCodeGuard(false)), washer(), washerDrier());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("1450128");
		assertThat(indexedValues(product)).isEqualTo(before);
		assertThat(sources(product.getAttributes().getAll().get("NOISE"))).contains(MERCHANT, "eprel");
	}

	@Test
	void brandFromEprelAloneIsWrittenBack() {
		Product product = matchedToTheFormerRecord();
		product.getAkaBrands().clear();
		assertThat(product.isBrandOnlyFromEprel()).isTrue();

		complete(product, matching(p -> p.setSharedCodeGuard(false)), washer(), washerDrier());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("1450128");
		assertThat(product.brand()).isEqualTo("VALBERG");
		assertThat(product.getDatasourceCodes()).containsKey(EprelCompletionService.EPREL_DS_NAME);
	}

	private static void assertOnlyWasherDrierValues(Product product) {
		assertThat(product.getExternalIds().getEprel()).isEqualTo("2459082");
		assertThat(product.brand()).isEqualTo("VALBERG");
		assertThat(product.getDatasourceCodes()).containsKey(EprelCompletionService.EPREL_DS_NAME);

		// The matrix does not read the key of the washer-driers for this one.
		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("WASHING_CAPACITY");
		// The energy of the washing cycle (GOU-5611), not the 44 kWh of the former washer nor the 453 of wash and dry.
		assertThat(product.getAttributes().getIndexed().get("ENERGY_CONSUMPTION_100_CYCLES").getValue()).isEqualTo("54");
		// The water of the washing cycle (GOU-5390), not the 45 L of the former washer.
		assertThat(product.getAttributes().getIndexed().get("WATER_CONSUMPTION").getValue()).isEqualTo("57");
		assertThat(product.getAttributes().getIndexed().get("CLASSE_ENERGY").getValue()).isEqualTo("E");

		// Same product as if the former record had never been attached.
		Product fresh = product();
		complete(fresh, matching(p -> {
		}), washer(), washerDrier());
		assertThat(fresh.getExternalIds().getEprel()).isEqualTo("2459082");
		assertThat(indexedValues(product)).isEqualTo(indexedValues(fresh));
		assertThat(product.getAttributes().getAll().keySet())
				.isEqualTo(fresh.getAttributes().getAll().keySet());
	}

	/** The product as in prod before the guard: it holds the model learned from the washer 1450128. */
	private static Product matchedToTheFormerRecord() {
		Product product = product();
		product.promoteModel("978931 WF 714 A W566C", ModelCandidateSource.EPREL);
		complete(product, matching(p -> p.setSharedCodeGuard(false)), washer());
		assertThat(product.getExternalIds().getEprel()).isEqualTo("1450128");
		assertThat(indexedValues(product)).containsEntry("CLASSE_ENERGY", "A")
				.containsKeys("WASHING_CAPACITY", "WATER_CONSUMPTION", "ENERGY_CONSUMPTION_100_CYCLES");
		return product;
	}

	private static Product product() {
		Product product = EprelTitleReferenceMatchingTest.product(GTIN, "VALBERG", "W566C",
				"Lave-linge Sechant 12 Kg / 8 Kg Valberg Wd 12814 A/e W566c");
		product.getAkaBrands().put(MERCHANT, "VALBERG");
		product.setVertical(washers.getId());
		return product;
	}

	private static void addMerchantAttribute(Product product, String name, String value) {
		SourcedAttribute source = new SourcedAttribute();
		source.setDataSourcename(MERCHANT);
		source.setName(name);
		source.setValue(value);
		product.getAttributes().getAll().get(name).addSourceAttribute(source);
	}

	private static List<String> sources(ProductAttribute attribute) {
		return attribute.getSource().stream().map(SourcedAttribute::getDataSourcename).toList();
	}

	private static Map<String, String> indexedValues(Product product) {
		Map<String, String> values = new LinkedHashMap<>();
		for (Map.Entry<String, IndexedAttribute> entry : product.getAttributes().getIndexed().entrySet()) {
			values.put(entry.getKey(), entry.getValue().getValue());
		}
		return values;
	}

	private static void complete(Product product, EprelMatchingProperties matching, EprelProduct... records) {
		ApiProperties apiProperties = mock(ApiProperties.class);
		when(apiProperties.logsFolder()).thenReturn(System.getProperty("java.io.tmpdir"));
		when(apiProperties.aggLogLevel()).thenReturn(Level.WARN);
		when(apiProperties.getEprelMatching()).thenReturn(matching);
		StandardAggregator aggregator = new StandardAggregator(
				List.of(EprelCuratedMatchReversibilityTest.aggregation()), verticals);
		AggregationFacadeService aggregationFacade = mock(AggregationFacadeService.class);
		when(aggregationFacade.getStandardAggregator()).thenReturn(aggregator);
		new EprelCompletionService(verticals, mock(ProductRepository.class), apiProperties,
				new FrozenEprelSearchService(List.of(records)), aggregationFacade).processProduct(washers, product);
	}

	private static EprelProduct washer() {
		return record("1450128", "978931 WF 714 A W566C", "washingmachines2019", "A", Map.of("ratedCapacity", 7,
				"waterCons", 45, "energyConsPer100Cycle", 44, "energyConsPerCycle", 0.444, "noise", 72, "noiseClass",
				"A", "spinSpeedRated", 1350, "dimensionDepth", 48, "energyEfficiencyIndex", 51.5));
	}

	private static EprelProduct washerDrier() {
		return record("2459082", "10012651 WD 12814 A/E W566C", "washerdriers2019", "E", Map.of("ratedCapacityWash",
				12, "waterConsumptionWash", 57, "energyConsumption100Wash", 54, "energyConsumption100WashAndDry", 453,
				"noise", 78, "noiseClass", "C", "spinSpeedRated", 1351, "dimensionDepth", 60, "energyClassWash", "A"));
	}

	private static EprelProduct record(String number, String model, String group, String energyClass,
			Map<String, Object> attributes) {
		EprelProduct record = EprelTitleReferenceMatchingTest.record(number, "VALBERG", model, group,
				Long.valueOf(number));
		record.setEnergyClass(energyClass);
		record.setCategorySpecificAttributes(attributes);
		return record;
	}
}
