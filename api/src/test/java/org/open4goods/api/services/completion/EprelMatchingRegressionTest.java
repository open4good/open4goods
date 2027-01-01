package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.EprelMatchMetrics;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.eprelservice.config.EprelServiceProperties;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Regression set of the EPREL matching (GOU-3278, P3 of the GOU-3271 analysis): the 70 model matches controlled by
 * hand in the annex {@code analyse-echantillons} of GOU-3271 (10 per vertical), replayed without Elasticsearch.
 *
 * <p>Each case freezes the catalogue input of the product (brand, model, alternate models, MPN, SKU, offer titles,
 * GTIN) and the EPREL records the search returned for it; the EPREL records needed by the sibling and version
 * lookups are frozen too. See {@code src/test/resources/eprel-matching-regression/README.md} for the extraction.
 *
 * <ul>
 * <li>with every matching switch off, the set reproduces the EPREL number observed in production on 30/11/2026,
 * the four wrong matches included: the frozen data are faithful;</li>
 * <li>with the switches of {@code application.yml}, every case gives its expected outcome: the 63 correct and the
 * doubtful matches keep their number, but for a documented more exact record ({@code revisedBy}: the French Sharp
 * record of GOU-3282), the wrong ones get the right record or are rejected, and a wrong match a later lever must fix
 * ({@code pendingLever}) keeps its observed number until then;</li>
 * <li>each switch alone changes no correct match, but for a documented more exact record ({@code revisedBy}).</li>
 * </ul>
 */
class EprelMatchingRegressionTest {

	private static final String DATA = "/eprel-matching-regression/";
	private static final ObjectMapper MAPPER = JsonMapper.builder()
			.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
			.build();

	private static List<RegressionCase> cases;
	private static List<RegressionCase> brandEquivalenceCases;
	private static Map<String, EprelProduct> records;
	private static VerticalsConfigService verticals;

	/** Catalogue input of a product, as frozen from {@code products-moustik}. */
	record FrozenProduct(String gtin, String brand, String model, List<String> akaModels, List<String> mpn,
			List<String> sku, List<String> offerNames) {
	}

	/**
	 * One controlled match.
	 *
	 * @param verdict     verdict of the GOU-3271 control: correct, faux (wrong) or douteux (doubtful)
	 * @param observed    EPREL number attached in production on 30/11/2026
	 * @param expected    EPREL number expected once the levers apply, {@code null} for a rejection
	 * @param pendingLever lever expected to fix a wrong match (its outcome stays {@code observed} until then)
	 * @param revisedBy   issue and reason when a correct match gets a more exact record ({@code expected})
	 * @param candidates  EPREL numbers returned by the search, in order
	 */
	record RegressionCase(String vertical, int pick, String verdict, String observed, String expected,
			String pendingLever, String revisedBy, String note, FrozenProduct product, String searchTier, List<String> candidates) {

		@Override
		public String toString() {
			return vertical + " #" + pick + " " + product.brand() + " " + product.model() + " (" + verdict + ")";
		}
	}

	@BeforeAll
	static void load() throws IOException {
		try (InputStream casesStream = EprelMatchingRegressionTest.class.getResourceAsStream(DATA + "cases.json");
				InputStream recordsStream = EprelMatchingRegressionTest.class
						.getResourceAsStream(DATA + "eprel-records.json")) {
			cases = List.of(MAPPER.readValue(casesStream, RegressionCase[].class));
			try (InputStream brandStream = EprelMatchingRegressionTest.class
					.getResourceAsStream(DATA + "brand-equivalence-cases.json")) {
				brandEquivalenceCases = List.of(MAPPER.readValue(brandStream, RegressionCase[].class));
			}
			records = new LinkedHashMap<>();
			for (EprelProduct record : MAPPER.readValue(recordsStream, EprelProduct[].class)) {
				records.put(record.getEprelRegistrationNumber(), record);
			}
		}
		verticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	static Stream<RegressionCase> cases() throws IOException {
		if (cases == null) {
			load();
		}
		return cases.stream();
	}

	static Stream<RegressionCase> brandEquivalenceCases() throws IOException {
		if (brandEquivalenceCases == null) {
			load();
		}
		return brandEquivalenceCases.stream();
	}

	@Test
	void setHoldsTheSeventyControlledMatches() {
		assertThat(cases).hasSize(70);
		assertThat(cases).filteredOn(c -> "correct".equals(c.verdict())).hasSize(63);
		assertThat(cases).filteredOn(c -> "faux".equals(c.verdict())).hasSize(4);
		assertThat(cases).filteredOn(c -> "douteux".equals(c.verdict())).hasSize(3);
		assertThat(cases).filteredOn(c -> "correct".equals(c.verdict()) && c.revisedBy() == null)
				.hasSize(62)
				.allSatisfy(c -> assertThat(c.expected()).isEqualTo(c.observed()));
		assertThat(cases).filteredOn(c -> c.revisedBy() != null)
				.extracting(c -> c.vertical() + " #" + c.pick())
				.containsExactly("washing-machine #7", "dishwasher #8", "air-conditioner #3");
		assertThat(cases).allSatisfy(c -> assertThat(c.candidates())
				.allSatisfy(number -> assertThat(records).containsKey(number)));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cases")
	void frozenDataReproduceTheProductionMatchWithEverySwitchOff(RegressionCase regressionCase) {
		Product product = complete(regressionCase, allOffExcept(-1));

		assertThat(product.getExternalIds().getEprel()).isEqualTo(regressionCase.observed());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cases")
	void matchGivesTheExpectedOutcome(RegressionCase regressionCase) {
		Product product = complete(regressionCase, new EprelMatchingProperties());

		String outcome = product.getExternalIds().getEprel();
		if (regressionCase.pendingLever() != null) {
			assertThat(outcome).as("wrong match left to lever %s", regressionCase.pendingLever())
					.isEqualTo(regressionCase.observed());
		} else {
			assertThat(outcome).isEqualTo(regressionCase.expected());
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cases")
	void eachSwitchAloneKeepsTheCorrectMatches(RegressionCase regressionCase) {
		if (!"correct".equals(regressionCase.verdict())) {
			return;
		}
		for (int kept = 0; kept < SWITCHES.size(); kept++) {
			assertThat(complete(regressionCase, allOffExcept(kept)).getExternalIds().getEprel())
					.as("switch %d alone", kept)
					.isIn(regressionCase.observed(), regressionCase.expected());
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cases")
	void modelIsReplacedOnlyOnEqualModelOrGtin(RegressionCase regressionCase) {
		Product product = complete(regressionCase, new EprelMatchingProperties());

		if (product.getEprelDatas() != null && !Objects.equals(product.model(), regressionCase.product().model())) {
			String eprelModel = product.getEprelDatas().getModelIdentifier();
			assertThat(compact(product.model())).isEqualTo(compact(eprelModel));
			assertThat(modelLabels(regressionCase.product()))
					.as("an equal catalogue model proves the EPREL model %s", eprelModel)
					.contains(compact(eprelModel));
		}
	}

	@Test
	void valbergTakesTheModelItsTitleNamesNotTheIntegratedSibling() {
		RegressionCase valberg = byPick("dishwasher", 8);

		Product product = complete(valberg, new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2411709").isEqualTo(valberg.expected());
		assertThat(product.model()).isEqualTo(valberg.product().model());
	}

	@Test
	void doogeeTakesTheUltraEnergySiblingNamedByItsTitles() {
		RegressionCase doogee = byPick("smartphones", 2);

		Product product = complete(doogee, new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2391819");
		assertThat(product.model()).isEqualTo("BLADE10");
	}

	@Test
	void whirlpoolKeepsItsMatchWhenOnlySomeTitlesNameTheUkSibling() {
		RegressionCase whirlpool = byPick("dishwasher", 4);

		Product product = complete(whirlpool, new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("298607");
	}

	/**
	 * D1 cases of the GOU-3271 annex (brand rejected although the record is found, GOU-3280): an equivalent brand
	 * gives the right record on an equal model, or equal once its product code is removed (GOU-3639); a record that
	 * only contains the model stays rejected.
	 */
	@ParameterizedTest(name = "{0}")
	@MethodSource("brandEquivalenceCases")
	void equivalentBrandGivesTheRecordOnAnEqualModel(RegressionCase regressionCase) {
		Product product = complete(regressionCase, new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo(regressionCase.expected());
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("brandEquivalenceCases")
	void brandEquivalenceSwitchOffReproducesTheProductionRejection(RegressionCase regressionCase) {
		Product product = complete(regressionCase, properties(p -> p.setBrandEquivalenceOnEqualModel(false)));

		assertThat(product.getExternalIds().getEprel()).isNull();
	}

	/**
	 * GOU-3629: an equivalence accepted for a placeholder brand ({@code OEM}) is logged by the brand equivalence
	 * logger, whose lines go to {@code eprel-match.log}, with the EPREL record and the vertical.
	 */
	@Test
	void acceptedEquivalenceIsLoggedForTheEprelMatchLog() {
		RegressionCase oem = brandEquivalenceCases.stream()
				.filter(c -> c.vertical().equals("dishwasher") && c.pick() == 44)
				.findFirst()
				.orElseThrow();
		Logger metricsLogger = (Logger) LoggerFactory.getLogger(EprelMatchMetrics.class);
		Logger brandLogger = (Logger) LoggerFactory.getLogger(EprelMatchMetrics.BRAND_EQUIVALENCE_LOGGER);
		Level previous = metricsLogger.getLevel();
		metricsLogger.setLevel(Level.INFO);
		ListAppender<ILoggingEvent> events = new ListAppender<>();
		events.start();
		brandLogger.addAppender(events);
		try {
			assertThat(complete(oem, new EprelMatchingProperties()).getExternalIds().getEprel())
					.isEqualTo(oem.expected());

			assertThat(events.list).extracting(ILoggingEvent::getFormattedMessage)
					.anyMatch(line -> line.contains(" of " + oem.expected() + " accepted for brand OEM on an equal model")
							&& line.endsWith("vertical dishwasher"));
		} finally {
			brandLogger.detachAppender(events);
			metricsLogger.setLevel(previous);
		}
	}

	@Test
	void unrelatedBrandStaysRejectedOnAnEqualModel() {
		RegressionCase bosch = brandEquivalenceCases.stream()
				.filter(c -> c.vertical().equals("dishwasher") && c.pick() == 34)
				.findFirst()
				.orElseThrow();
		FrozenProduct frozen = bosch.product();
		RegressionCase samsung = new RegressionCase(bosch.vertical(), bosch.pick(), bosch.verdict(), null, null, null,
				null, bosch.note(), new FrozenProduct(frozen.gtin(), "SAMSUNG", frozen.model(), frozen.akaModels(),
						frozen.mpn(), frozen.sku(), frozen.offerNames()),
				bosch.searchTier(), bosch.candidates());

		assertThat(complete(samsung, new EprelMatchingProperties()).getExternalIds().getEprel()).isNull();
	}

	@Test
	void toshibaHaoriTakesTheRecordHoldingBothItsUnits() {
		RegressionCase toshiba = byPick("air-conditioner", 9);

		Product product = complete(toshiba, new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("1446850");
		assertThat(product.model()).isEqualTo("RAS-10J2AVSG-E1");
	}

	@Test
	void mitsubishiTakesTheExactSplitRecordOverTheVfkVariant() {
		RegressionCase mitsubishi = byPick("air-conditioner", 15);

		Product product = complete(mitsubishi, new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("75439");
		assertThat(product.getEprelDatas().getModelIdentifier()).isEqualTo("MSZ-HR25VF / MUZ-HR25VF");
	}

	@Test
	void unitsSoldAloneAreNotMatchedToTheSystemRecord() {
		for (RegressionCase unit : List.of(byPick("air-conditioner", 2), byPick("air-conditioner", 6))) {
			Product product = complete(unit, new EprelMatchingProperties());

			assertThat(product.getExternalIds().getEprel()).as(unit.toString()).isNull();
			assertThat(product.model()).isEqualTo(unit.product().model());
		}
	}

	@Test
	void dualSplitTakesTheRecordNamingItsOutdoorUnit() {
		RegressionCase mitsubishi = byPick("air-conditioner", 3);

		Product product = complete(mitsubishi, new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("19917");
	}

	/**
	 * Haier 7427255001829 as in bêta (connector, 14/12/2026) after a batch: its MODEL is the learned EPREL model
	 * {@code AS25S2SF1FA-BH / 1U25S2SM1FA}, whose outdoor unit is also registered alone (60698, 15414). A unit of
	 * the selected record is not the code of another model (GOU-4229).
	 */
	@Test
	void splitKeepsItsRecordOnceItsLearnedModelNamesTheOutdoorUnit() {
		Product product = complete(haierAsInBeta(List.of("AS25S2SF1FA-BH")), new EprelMatchingProperties());

		assertThat(product.getExternalIds().getEprel()).isEqualTo("734350");
	}

	/** The code of another indoor unit (60690, white) beside a split record still conflicts (GOU-4229). */
	@Test
	void splitWithTheCodeOfAnotherIndoorUnitLeavesNoMatch() {
		RegressionCase twoColours = haierAsInBeta(List.of("AS25S2SF1FA-BH", "AS25S2SF1FA-CW"));

		assertThat(complete(twoColours, new EprelMatchingProperties()).getExternalIds().getEprel()).isNull();
		assertThat(complete(twoColours, properties(p -> p.setConflictingCodeGuard(false))).getExternalIds().getEprel())
				.as("the guard rejects it").isEqualTo("734350");
	}

	/** Haier air-conditioner #1 with the learned EPREL model as MODEL and the given alternate models. */
	private static RegressionCase haierAsInBeta(List<String> akaModels) {
		RegressionCase haier = byPick("air-conditioner", 1);
		FrozenProduct frozen = haier.product();
		return new RegressionCase(haier.vertical(), haier.pick(), haier.verdict(), haier.observed(), haier.expected(),
				null, null, haier.note(), new FrozenProduct(frozen.gtin(), frozen.brand(),
						"AS25S2SF1FA-BH / 1U25S2SM1FA", akaModels, frozen.mpn(), frozen.sku(), frozen.offerNames()),
				haier.searchTier(), haier.candidates());
	}

	private static RegressionCase byPick(String vertical, int pick) {
		return cases.stream()
				.filter(c -> c.vertical().equals(vertical) && c.pick() == pick)
				.findFirst()
				.orElseThrow();
	}

	/** Turns each matching switch off, in the order of {@code application.yml}. */
	private static final List<Consumer<EprelMatchingProperties>> SWITCHES = List.of(
			p -> p.setShortWordEvidenceGuard(false),
			p -> p.setPromoteModelOnStrongEvidenceOnly(false),
			p -> p.setPreferTitledSibling(false),
			p -> p.setBrandEquivalenceOnEqualModel(false),
			p -> p.setSplitSystemReferences(false),
			p -> p.setSameBrandNumericModel(false),
			p -> p.setEmbeddedReferenceModel(false),
			p -> p.setReferenceSuffixes(false),
			p -> p.setMarketSuffixPreference(false),
			p -> p.setProductCodeSuffixes(false),
			p -> p.setDotAndParenthesisSeparators(false),
			p -> p.setSuffixedRecordSearch(false),
			p -> p.setTitleReferences(false),
			p -> p.setConflictingCodeGuard(false),
			p -> p.setSharedCodeGuard(false),
			p -> p.setPlusSignGuard(false));

	private static EprelMatchingProperties properties(Consumer<EprelMatchingProperties> customizer) {
		EprelMatchingProperties properties = new EprelMatchingProperties();
		customizer.accept(properties);
		return properties;
	}

	/** Every switch off but the one at index {@code kept} (-1: every switch off). */
	private static EprelMatchingProperties allOffExcept(int kept) {
		EprelMatchingProperties properties = new EprelMatchingProperties();
		for (int i = 0; i < SWITCHES.size(); i++) {
			if (i != kept) {
				SWITCHES.get(i).accept(properties);
			}
		}
		return properties;
	}

	/** GOU-5071: the rule reads listed prefixes only and changes none of the frozen cases. */
	@Test
	void gtinReferencesChangeNoFrozenCase() {
		for (RegressionCase regressionCase : cases) {
			assertThat(complete(regressionCase, properties(p -> p.setGtinReferences(true))).getExternalIds().getEprel())
					.as(regressionCase.toString())
					.isEqualTo(complete(regressionCase, new EprelMatchingProperties()).getExternalIds().getEprel());
		}
	}

	/** GOU-5914: no frozen case holds two models that only a "+" tells apart. */
	@Test
	void plusSignGuardChangesNoFrozenCase() {
		for (RegressionCase regressionCase : cases) {
			assertThat(complete(regressionCase, new EprelMatchingProperties()).getExternalIds().getEprel())
					.as(regressionCase.toString())
					.isEqualTo(complete(regressionCase, properties(p -> p.setPlusSignGuard(false))).getExternalIds()
							.getEprel());
		}
	}

	private static List<String> modelLabels(FrozenProduct product) {
		List<String> labels = new ArrayList<>();
		labels.add(product.model());
		labels.addAll(product.akaModels());
		labels.addAll(product.mpn());
		labels.addAll(product.sku());
		return labels.stream().map(EprelMatchingRegressionTest::compact).filter(Objects::nonNull).toList();
	}

	private static String compact(String value) {
		return value == null ? null : value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{Alnum}]", "");
	}

	private static Product complete(RegressionCase regressionCase, EprelMatchingProperties matching) {
		ApiProperties apiProperties = mock(ApiProperties.class);
		when(apiProperties.logsFolder()).thenReturn(System.getProperty("java.io.tmpdir"));
		when(apiProperties.aggLogLevel()).thenReturn(Level.WARN);
		when(apiProperties.getEprelMatching()).thenReturn(matching);
		AggregationFacadeService aggregationFacade = mock(AggregationFacadeService.class);
		when(aggregationFacade.getStandardAggregator()).thenReturn(mock(StandardAggregator.class));

		EprelCompletionService service = new EprelCompletionService(mock(VerticalsConfigService.class),
				mock(ProductRepository.class), apiProperties, new FrozenEprelSearchService(regressionCase),
				aggregationFacade);
		VerticalConfig vertical = verticals.getConfigById(regressionCase.vertical());
		Product product = toProduct(regressionCase.product());
		service.processProduct(vertical, product);
		return product;
	}

	private static Product toProduct(FrozenProduct frozen) {
		Product product = new Product(Long.valueOf(frozen.gtin()));
		product.getAttributes().addReferentielAttribute(ReferentielKey.GTIN, frozen.gtin());
		if (frozen.brand() != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, frozen.brand());
		}
		if (frozen.model() != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, frozen.model());
		}
		product.getAkaModels().addAll(frozen.akaModels());
		product.getExternalIds().getMpn().addAll(frozen.mpn());
		product.getExternalIds().getSku().addAll(frozen.sku());
		product.getOfferNames().addAll(frozen.offerNames());
		return product;
	}

	/**
	 * EPREL search answering from the frozen data: the search returns the frozen candidates of the case; the prefix
	 * and model core lookups read the frozen records of the vertical groups.
	 */
	private static final class FrozenEprelSearchService extends EprelSearchService {

		private final RegressionCase regressionCase;

		FrozenEprelSearchService(RegressionCase regressionCase) {
			super(null, new EprelServiceProperties());
			this.regressionCase = regressionCase;
		}

		@Override
		public List<EprelProduct> search(String gtin, List<String> models, Collection<String> eprelCategories) {
			return regressionCase.candidates().stream().map(records::get).toList();
		}

		@Override
		public List<EprelProduct> searchByModelPrefix(String modelPrefix, Collection<String> eprelCategories) {
			String prefix = modelPrefix.trim().toLowerCase(Locale.ROOT);
			return inGroups(eprelCategories)
					.filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).startsWith(prefix))
					.toList();
		}

		@Override
		public List<EprelProduct> searchBySpaceInsensitiveModelWithCode(List<String> models,
				Collection<String> eprelCategories) {
			return models.stream().map(model -> EprelSearchService.spaceInsensitiveRegex(model, true))
					.filter(Objects::nonNull)
					.flatMap(regex -> inGroups(eprelCategories)
							.filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).matches(regex)))
					.distinct().toList();
		}

		@Override
		public List<EprelProduct> searchByModelRegexp(String regex, Collection<String> eprelCategories) {
			return inGroups(eprelCategories)
					.filter(r -> r.getModelIdentifier().toLowerCase(Locale.ROOT).matches(regex))
					.toList();
		}

		@Override
		public List<EprelProduct> searchByExactModel(String model, Collection<String> eprelCategories) {
			return inGroups(eprelCategories)
					.filter(r -> r.getModelIdentifier().equalsIgnoreCase(model.trim()))
					.toList();
		}

		@Override
		public Optional<List<EprelProduct>> searchModelsBySupplier(Collection<String> suppliers,
				Collection<String> eprelCategories, int limit) {
			return Optional.of(inGroups(eprelCategories)
					.filter(r -> r.getSupplierOrTrademark() != null && suppliers.stream()
							.anyMatch(supplier -> supplier.trim().equalsIgnoreCase(r.getSupplierOrTrademark().trim())))
					.toList());
		}

		@Override
		public List<EprelProduct> searchByProductModelCoreId(Long modelCoreId, Collection<String> eprelCategories) {
			return inGroups(eprelCategories)
					.filter(r -> Objects.equals(r.getProductModelCoreId(), modelCoreId))
					.toList();
		}

		private static Stream<EprelProduct> inGroups(Collection<String> eprelCategories) {
			return records.values().stream()
					.filter(r -> eprelCategories == null || eprelCategories.contains(r.getProductGroup()))
					.filter(r -> !r.isWithdrawn());
		}
	}
}
