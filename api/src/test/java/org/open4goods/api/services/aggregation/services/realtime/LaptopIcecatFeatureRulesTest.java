package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreCoverage;
import org.open4goods.api.services.uudc.UUDCRegistry;
import org.open4goods.api.util.SpringContextHolder;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.model.IcecatLiveApiResponse;
import org.open4goods.icecat.model.IcecatLiveApiResponse.Feature;
import org.open4goods.icecat.model.IcecatLiveApiResponse.FeaturesGroups;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.icecat.util.IcecatConstants;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.databind.ObjectMapper;

/**
 * GOU-3950: rules of the shipped laptop matrix that read an Icecat feature for several keys, or rank the Icecat
 * features of a key, on real Open Icecat fiches (live API, user openIcecat-live, fr, read on 08/12/2026, cut down to
 * the Memory, Graphics and Sustainability groups). Some cases change one raw value of a real fiche: they say so.
 */
class LaptopIcecatFeatureRulesTest {

	/** ASUS Zenbook 14: LPDDR5x-SDRAM "On-board", 9018 "Not available" (27905 = N), Intel Arc 140T. */
	private static final String ZENBOOK = "4711636364959";

	/** ASUS ProArt P16: LPDDR5x-SDRAM "On-board", NVIDIA GeForce RTX 5060 (27905 = Y), AMD Radeon 890M. */
	private static final String PROART = "4711636213226";

	/** ASUS Vivobook 17: DDR4-SDRAM, no memory slot feature (7696), 9018 "Not available", Intel UHD Graphics. */
	private static final String VIVOBOOK = "4711636013680";

	/** The same Vivobook 17 read in German (Open Icecat, de, 18/12/2026), cut down to the same features. */
	private static final String VIVOBOOK_DE = "4711636013680-de";

	private static VerticalConfig laptop;

	private AttributeRealtimeAggregationService service;

	@BeforeAll
	static void loadLaptop() {
		laptop = new VerticalsConfigService(new SerialisationService(), Mockito.mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver()).getConfigById("laptop");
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
				LoggerFactory.getLogger(LaptopIcecatFeatureRulesTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER, new SimpleMeterRegistry());
	}

	/** One feature, two keys: 427 gives the memory type and, being LPDDR, the soldered memory. */
	@ParameterizedTest
	@ValueSource(strings = { ZENBOOK, PROART })
	void theMemoryTypeFeedsRamTypeAndRamUpgradeable(String gtin) throws Exception {
		Map<String, IndexedAttribute> indexed = aggregate(gtin, false, Map.of());

		assertThat(indexed.get("RAM_TYPE").getValue()).isEqualTo("LPDDR5X");
		assertThat(indexed.get("RAM_UPGRADEABLE").getValue()).isEqualTo("NO");
		assertThat(indexed.get("RAM_UPGRADEABLE").getSource()).extracting(SourcedAttribute::getValue)
				.containsExactly("LPDDR5x-SDRAM");
	}

	/** LPDDR wins over a SO-DIMM slot, whatever the order of the raw attributes (7696 changed to "2x SO-DIMM"). */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void lpddrMemoryIsNotUpgradeableEvenWithASlot(boolean reversed) throws Exception {
		Map<String, IndexedAttribute> indexed = aggregate(ZENBOOK, reversed, Map.of("7696", "2x SO-DIMM"));

		assertThat(indexed.get("RAM_UPGRADEABLE").getValue()).isEqualTo("NO");
	}

	@Test
	void lpddrMemoryWithoutSlotFeatureIsNotUpgradeable() throws Exception {
		Map<String, IndexedAttribute> indexed = aggregate(ZENBOOK, false, mapOf("7696", null));

		assertThat(indexed.get("RAM_UPGRADEABLE").getValue()).isEqualTo("NO");
	}

	/** DDR4 is no signal: without 7696 the key stays absent, with a slot (7696 added) it is upgradeable. */
	@Test
	void ddrMemoryLeavesTheSlotsDecide() throws Exception {
		Map<String, IndexedAttribute> ddr4 = aggregate(VIVOBOOK, false, Map.of());
		assertThat(ddr4).doesNotContainKey("RAM_UPGRADEABLE");
		assertThat(ddr4.get("RAM_TYPE").getValue()).isEqualTo("DDR4");
		assertThat(aggregate(ZENBOOK, false, Map.of("427", "DDR5-SDRAM", "7696", "2x SO-DIMM"))
				.get("RAM_UPGRADEABLE").getValue()).isEqualTo("YES");
	}

	@Test
	void withoutMemoryTypeTheSlotsDecide() throws Exception {
		assertThat(aggregate(ZENBOOK, false, mapOf("427", null)).get("RAM_UPGRADEABLE").getValue()).isEqualTo("NO");
		assertThat(aggregate(ZENBOOK, false, mapOf("427", null, "7696", null))).doesNotContainKey("RAM_UPGRADEABLE");
	}

	/** 9018 ranks before 9016: the dedicated card when Icecat names one, else the integrated graphics. */
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void theGraphicsModelPrefersTheDedicatedCard(boolean reversed) throws Exception {
		assertThat(aggregate(PROART, reversed, Map.of()).get("GPU_MODEL").getValue())
				.isEqualTo("NVIDIA GEFORCE RTX 5060");
		assertThat(aggregate(ZENBOOK, reversed, Map.of()).get("GPU_MODEL").getValue()).isEqualTo("INTEL ARC 140T");
		assertThat(aggregate(VIVOBOOK, reversed, Map.of()).get("GPU_MODEL").getValue())
				.isEqualTo("INTEL UHD GRAPHICS");
	}

	@Test
	void withoutGraphicsFeaturesTheOtherOneOrNothingIsRead() throws Exception {
		assertThat(aggregate(PROART, false, mapOf("9018", null)).get("GPU_MODEL").getValue())
				.isEqualTo("AMD RADEON 890M");
		assertThat(aggregate(PROART, false, mapOf("9018", null, "9016", null))).doesNotContainKey("GPU_MODEL");
	}

	/**
	 * GOU-4167: Icecat sends the dimensions of the Dell Pro 14 PV14255 (5397184976937, beta 12/12/2026) in mm without
	 * unit; they are stored in cm, the unit of attributes/WIDTH.yml shown on the page, not kept as 314 cm.
	 */
	@Test
	void icecatDimensionsWithoutUnitAreStoredInCentimeters() throws Exception {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(IcecatConstants.DATASOURCE_NAME);
		fragment.addAttribute("Largeur", "314", "fr", "1649");
		fragment.addAttribute("Profondeur", "226.15", "fr", "1650");
		fragment.addAttribute("Hauteur (arrière)", "18.07", "fr", "5703");
		Product product = new Product(5397184976937L);
		product.getAttributes().setAll(new LinkedHashMap<>());

		service.onDataFragment(fragment, product, laptop);

		Map<String, IndexedAttribute> indexed = product.getAttributes().getIndexed();
		assertThat(indexed).containsKeys("WIDTH", "DEPTH", "HEIGHT");
		assertThat(indexed.get("WIDTH").getNumericValue()).isEqualTo(31.4);
		assertThat(indexed.get("DEPTH").getNumericValue()).isEqualTo(22.615);
		assertThat(indexed.get("HEIGHT").getNumericValue()).isEqualTo(1.807);
	}

	/**
	 * GOU-4202: Icecat 24993 "Norme Wi-Fi" sends "Wi-Fi 6 (802.11ax)" (HP 199251207075, Open Icecat fr, 13/12/2026)
	 * or "Wi-Fi 6E (802.11ax)"; the value is mapped to the admitted values of the matrix. 3239 "Wifi" (Y) next to it
	 * gives nothing, and an older standard neither.
	 */
	@ParameterizedTest
	@CsvSource({ "Wi-Fi 6 (802.11ax),WIFI_6", "Wi-Fi 6E (802.11ax),WIFI_6E", "Wi-Fi 7 (802.11be),WIFI_7",
			"Wi-Fi 5 (802.11ac),WIFI_5" })
	void theWifiStandardIsMappedToTheAdmittedValues(String raw, String expected) throws Exception {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(IcecatConstants.DATASOURCE_NAME);
		fragment.addAttribute("Wifi", "Y", "fr", "3239");
		fragment.addAttribute("Norme Wi-Fi", raw, "fr", "24993");
		Product product = new Product(199251207075L);
		product.getAttributes().setAll(new LinkedHashMap<>());

		service.onDataFragment(fragment, product, laptop);

		assertThat(product.getAttributes().getIndexed().get("WIFI").getValue()).isEqualTo(expected);
	}

	@Test
	void anOlderWifiStandardGivesNoValue() throws Exception {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(IcecatConstants.DATASOURCE_NAME);
		fragment.addAttribute("Wifi", "Y", "fr", "3239");
		fragment.addAttribute("Norme Wi-Fi", "Wi-Fi 4 (802.11n)", "fr", "24993");
		Product product = new Product(199251207075L);
		product.getAttributes().setAll(new LinkedHashMap<>());

		service.onDataFragment(fragment, product, laptop);

		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("WIFI");
	}

	/**
	 * GOU-4202: the shipped laptop vertical never excludes a laptop with brand and model for missing_eprel. Its scoring
	 * layer (GOU-4311) would exclude a laptop that the V2 thresholds do not rate for missing_eprel_low_coverage; while
	 * the vertical is hidden, {@code lowCoverageExclusion: false} keeps it (GOU-4532), and it stays not rated below 3
	 * real criteria.
	 */
	@Test
	void aLaptopWithoutEprelIsKeptAndRatedOnlyFromThreeRealCriteria() {
		Product product = new Product(199251207075L);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "HP");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "15-FD0000");

		assertThat(laptop.getLowCoverageExclusion()).isFalse();
		assertThat(ExclusionRules.evaluate(product, laptop).excludedCauses()).isEmpty();
		assertThat(ImpactScoreCoverage.notRatedReasonFromAttributes(product, laptop))
				.isEqualTo(ImpactScoreMeta.NotRatedReason.NO_REAL_CRITERIA);

		product.getAttributes().getIndexed().put("TCO_CERTIFIED", new IndexedAttribute("TCO_CERTIFIED", "10"));
		product.getAttributes().getIndexed().put("RAM_UPGRADEABLE", new IndexedAttribute("RAM_UPGRADEABLE", "YES"));
		assertThat(ExclusionRules.evaluate(product, laptop).excludedCauses()).isEmpty();
		assertThat(ImpactScoreCoverage.notRatedReasonFromAttributes(product, laptop))
				.as("two real criteria, fewer than minRealCriteriaCount")
				.isEqualTo(ImpactScoreMeta.NotRatedReason.FEW_CRITERIA);

		product.getAttributes().getIndexed().put("WEIGHT", new IndexedAttribute("WEIGHT", "1.5"));
		assertThat(ExclusionRules.evaluate(product, laptop).excludedCauses()).isEmpty();
		assertThat(ImpactScoreCoverage.notRatedReasonFromAttributes(product, laptop)).isNull();

		product.getAttributes().getReferentielAttributes().remove(ReferentielKey.MODEL);
		assertThat(ExclusionRules.evaluate(product, laptop).excludedCauses())
				.containsExactly(ExclusionRules.MISSING_MODEL);
		assertThat(laptop.isEnabled()).isFalse();
	}

	/**
	 * GOU-4401: a German fiche gives the keys of the French one, read by feature id, and keeps its raw attributes
	 * under their German names, in German; the French fiche keeps its French names, in French.
	 */
	@Test
	void aGermanFicheGivesTheFrenchKeysAndKeepsItsGermanNames() throws Exception {
		Product french = aggregateProduct(VIVOBOOK, false, Map.of());
		Product german = aggregateProduct(VIVOBOOK_DE, false, Map.of());

		for (String key : List.of("RAM_TYPE", "GPU_MODEL")) {
			assertThat(german.getAttributes().getIndexed().get(key).getValue()).as(key)
					.isEqualTo(french.getAttributes().getIndexed().get(key).getValue());
		}
		assertThat(german.getAttributes().getAll().get("SPEICHERKAPAZITAT").getLanguage()).isEqualTo("de");
		assertThat(german.getAttributes().getAll()).doesNotContainKey("MEMOIRE INTERNE");
		assertThat(french.getAttributes().getAll().get("MEMOIRE INTERNE").getLanguage()).isEqualTo("fr");
	}

	/**
	 * Aggregates the features of a fiche, see {@link #aggregateProduct}.
	 *
	 * @return the indexed attributes
	 */
	private Map<String, IndexedAttribute> aggregate(String gtin, boolean reversed, Map<String, String> replaced)
			throws Exception {
		Product product = aggregateProduct(gtin, reversed, replaced);
		assertThat(product.getAttributes().getIndexed()).as("indexed attributes of %s", gtin).isNotEmpty();
		return product.getAttributes().getIndexed();
	}

	/**
	 * Aggregates the features of a fiche as {@code IcecatCompletionService.completeFeaturesGroup} gives them (name,
	 * raw value, language, feature id), through the shipped laptop configuration.
	 *
	 * @param gtin     fixture under {@code /icecat/live}, its GTIN followed by {@code -de} for a German fiche
	 * @param reversed whether the raw attributes come in the reverse order of the fiche
	 * @param replaced raw value by feature id, {@code null} to remove the feature
	 * @return the aggregated product
	 */
	private Product aggregateProduct(String gtin, boolean reversed, Map<String, String> replaced)
			throws Exception {
		IcecatLiveApiResponse response;
		try (InputStream in = getClass().getResourceAsStream("/icecat/live/" + gtin + ".json")) {
			response = new ObjectMapper().readValue(in, IcecatLiveApiResponse.class);
		}
		List<Feature> features = new ArrayList<>();
		for (FeaturesGroups group : response.data.featuresGroups) {
			features.addAll(group.features);
		}
		if (reversed) {
			Collections.reverse(features);
		}
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(IcecatConstants.DATASOURCE_NAME);
		for (Feature f : features) {
			String id = f.featureDetail.id;
			String value = replaced.containsKey(id) ? replaced.get(id) : f.rawValue;
			if (value != null) {
				fragment.addAttribute(f.featureDetail.name.value, value, f.featureDetail.name.language, id);
			}
		}
		Product product = new Product(Long.valueOf(gtin.split("-")[0]));
		product.getAttributes().setAll(new LinkedHashMap<>());
		service.onDataFragment(fragment, product, laptop);
		return product;
	}

	/** @return a map that admits {@code null} values, from key/value pairs */
	private static Map<String, String> mapOf(String... keysAndValues) {
		Map<String, String> map = new LinkedHashMap<>();
		for (int i = 0; i < keysAndValues.length; i += 2) {
			map.put(keysAndValues[i], keysAndValues[i + 1]);
		}
		return map;
	}
}
