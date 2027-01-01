package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.IntToDoubleFunction;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.ImpactScoreGuardProperties;
import org.open4goods.api.services.ImpactScoreBatchGuard.Report;
import org.open4goods.api.services.ImpactScoreBatchGuard.Severity;
import org.open4goods.api.services.ImpactScoreBatchGuard.Violation;
import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.api.services.aggregation.aggregator.ScoringBatchedAggregator;
import org.open4goods.api.services.aggregation.services.batch.scores.Attribute2ScoreAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.BrandScoresAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.CleanScoreAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.DataCompletion2ScoreAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.EcoScoreAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.ParticipatingScoresAggregationService;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.contributor.Status;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Rules of {@link ImpactScoreBatchGuard} (GOU-1895), one test per rule, plus the capped "air conditioners" batch, and
 * the criterion checks of {@code v2.criteriaChecks} on the real vertical configurations (GOU-4773).
 */
class ImpactScoreBatchGuardTest {

	private static final String OVEN_KWH = "OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT";
	private static final String NIKKEI_SN554WE = "8022015020288";
	private static final String BEKO_CSS42014FS = "8690842043529";
	private static final String INDEX = "REPAIRABILITY_OR_DURABILITY_INDEX";
	private static final VerticalsConfigService VERTICALS = new VerticalsConfigService(new SerialisationService(),
			mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());

	private final ImpactScoreBatchGuard guard = new ImpactScoreBatchGuard(new ImpactScoreGuardProperties(), null, null,
			ShippedSourceClasses.RESOLVER);

	@Test
	void healthyBatchRaisesNothing() {
		Report report = guard.verify("tv", cohort(100, i -> i * 0.19, 0.8));
		assertThat(report.violations()).isEmpty();
		assertThat(report.blocking()).isFalse();
	}

	@Test
	void scoreOutsideBoundsBlocks() {
		List<Product> cohort = cohort(100, i -> i * 0.19, 0.8);
		cohort.get(3).ecoscore().setValue(21.0);
		assertThat(rules(guard.verify("tv", cohort))).contains("BOUNDS");
		assertThat(guard.verify("tv", cohort).blocking()).isTrue();
	}

	@Test
	void relativDifferentFromValueOverFourBlocks() {
		List<Product> cohort = cohort(100, i -> i * 0.19, 0.8);
		cohort.get(3).ecoscore().getRelativ().setValue(4.9);
		assertThat(rules(guard.verify("tv", cohort))).contains("RELATIV");
	}

	@Test
	void compositeImpactScoreBlocks() {
		List<Product> cohort = cohort(100, i -> i * 0.19, 0.8);
		cohort.get(0).ecoscore().setAggregates(Map.of("GWP", 1.0));
		Report report = guard.verify("tv", cohort);
		assertThat(rules(report)).contains("COMPOSITE");
		assertThat(report.blocking()).isTrue();
	}

	@Test
	void compressedScaleBlocks() {
		Report report = guard.verify("tv", cohort(100, i -> 4.0 + i * 0.002, 0.8));
		assertThat(rules(report)).contains("SPREAD");
		assertThat(report.blocking()).isTrue();
	}

	@Test
	void smallCohortSkipsTheDistributionCheck() {
		assertThat(guard.verify("tv", cohort(5, i -> 4.0, 0.8)).violations()).isEmpty();
	}

	@Test
	void medianShiftWarnsWithoutBlocking() {
		guard.verify("tv", cohort(100, i -> i * 0.1, 0.8));
		Report report = guard.verify("tv", cohort(100, i -> 5.0 + i * 0.1, 0.8));
		assertThat(rules(report)).containsExactly("MEDIAN_SHIFT");
		assertThat(report.blocking()).isFalse();
	}

	@Test
	void coverageShiftWarns() {
		guard.verify("tv", cohort(100, i -> i * 0.19, 0.8));
		assertThat(rules(guard.verify("tv", cohort(100, i -> i * 0.19, 0.5)))).containsExactly("COVERAGE_SHIFT");
	}

	@Test
	void ratedAndScoredDropWarn() {
		guard.verify("tv", cohort(100, i -> i * 0.19, 0.8));
		Report report = guard.verify("tv", cohort(60, i -> i * 0.19 * 100 / 60, 0.8));
		assertThat(rules(report)).contains("RATED_DROP", "SCORED_DROP");
		assertThat(report.blocking()).isFalse();
	}

	@Test
	void eprelDropWarns() {
		List<Product> first = cohort(100, i -> i * 0.19, 0.8);
		first.forEach(p -> p.setEprelDatas(new EprelProduct()));
		guard.verify("tv", first);
		List<Product> second = cohort(100, i -> i * 0.19, 0.8);
		second.subList(0, 50).forEach(p -> p.setEprelDatas(new EprelProduct()));
		assertThat(rules(guard.verify("tv", second))).containsExactly("EPREL_DROP");
	}

	@Test
	void verticalOverrideReplacesTheDefault() {
		ImpactScoreGuardProperties props = new ImpactScoreGuardProperties();
		ImpactScoreGuardProperties.Thresholds override = new ImpactScoreGuardProperties.Thresholds();
		override.setMaxMedianShift(10.0);
		props.setVerticals(Map.of("tv", override));
		ImpactScoreBatchGuard custom = new ImpactScoreBatchGuard(props, null);
		custom.verify("tv", cohort(100, i -> i * 0.1, 0.8));
		assertThat(custom.verify("tv", cohort(100, i -> 5.0 + i * 0.1, 0.8)).violations()).isEmpty();
	}

	@Test
	void rejectedBatchDoesNotBecomeTheBaseline() {
		guard.verify("tv", cohort(100, i -> i * 0.19, 0.8));
		guard.verify("tv", cohort(100, i -> 4.0, 0.8)); // blocked
		assertThat(guard.verify("tv", cohort(100, i -> i * 0.19, 0.8)).violations()).isEmpty();
	}

	@Test
	void virtualImpactScoreDoesNotBlock() {
		List<Product> cohort = cohort(100, i -> i * 0.19, 0.8);
		Product virtual = cohort.get(7);
		virtual.ecoscore().setVirtual(true);
		virtual.ecoscore().getRelativ().setValue(2.5); // sigma-relativised, not value / 4
		Report report = guard.verify("tv", cohort);
		assertThat(report.violations()).isEmpty();
		assertThat(report.snapshot().rated()).isEqualTo(99);
	}

	@Test
	void referenceSurvivesARestart(@TempDir Path folder) {
		new ImpactScoreBatchGuard(new ImpactScoreGuardProperties(), null, folder).verify("tv",
				cohort(100, i -> i * 0.1, 0.8));
		ImpactScoreBatchGuard restarted = new ImpactScoreBatchGuard(new ImpactScoreGuardProperties(), null, folder);
		assertThat(rules(restarted.verify("tv", cohort(100, i -> 5.0 + i * 0.1, 0.8)))).containsExactly("MEDIAN_SHIFT");
	}

	@Test
	void unreadableReferenceIsIgnored(@TempDir Path folder) throws Exception {
		java.nio.file.Files.writeString(folder.resolve("tv.json"), "{not json");
		ImpactScoreBatchGuard g = new ImpactScoreBatchGuard(new ImpactScoreGuardProperties(), null, folder);
		assertThat(g.verify("tv", cohort(100, i -> i * 0.19, 0.8)).violations()).isEmpty();
	}

	@Test
	void healthExposesTheAlertWithoutBeingDown() {
		guard.verify("tv", cohort(100, i -> 4.0, 0.8));
		assertThat(guard.health().getStatus()).isEqualTo(ImpactScoreBatchGuard.STATUS_ALERT);
		assertThat(guard.health().getStatus()).isNotEqualTo(Status.DOWN);
	}

	@Test
	void cappedAirConditionersBatchIsNotIndexed() {
		// Defect B1: every score squashed under 5/20
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("air-conditioners");
		List<Product> capped = cohort(100, i -> 4.9 + i * 0.0005, 0.8);
		// The batch scores the products of the vertical only (GOU-2273)
		capped.forEach(p -> p.setVertical(vertical.getId()));
		ProductRepository repository = mock(ProductRepository.class);
		when(repository.getProductsMatchingVerticalId(vertical)).thenAnswer(i -> capped.stream());
		AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
		BatchService batch = new BatchService(aggregation, mock(CompletionFacadeService.class),
				mock(VerticalsConfigService.class), repository, mock(FeedIndexingService.class),
				mock(FeedService.class), mock(SerialisationService.class), mock(ResourceService.class),
				new ApiProperties());
		batch.batch(vertical);
		verify(repository, never()).addToFullindexationQueue(anyCollection());
		verify(repository, never()).newerOfferStates(anyCollection(), any());
	}

	@Test
	void healthyBatchIsIndexed() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("tv");
		List<Product> healthy = cohort(100, i -> i * 0.19, 0.8);
		ProductRepository repository = mock(ProductRepository.class);
		when(repository.getProductsMatchingVerticalId(vertical)).thenAnswer(i -> healthy.stream());
		BatchService batch = new BatchService(mock(AggregationFacadeService.class), mock(CompletionFacadeService.class),
				mock(VerticalsConfigService.class), repository, mock(FeedIndexingService.class),
				mock(FeedService.class), mock(SerialisationService.class), mock(ResourceService.class),
				new ApiProperties());
		batch.batch(vertical);
		verify(repository).addToFullindexationQueue(anyCollection());
	}

	/**
	 * GOU-4589, data of 19/12/2026: the NIKKEI SN554WE and the BEKO CSS42014FS, electric cookers of class A, were
	 * rated 20/20 on 0.01 kWh per cycle. Scored by the real chain on the real oven configuration (an electric oven
	 * keeps its kWh as electric equivalent), they are reported by the range of {@code v2.criteriaChecks}: a warning
	 * with the count and their GTINs, the batch is not blocked and no score changes.
	 */
	@Test
	void theCookersRatedOnOneHundredthOfAKilowattHourOn19DecemberAreReported() {
		VerticalConfig oven = VERTICALS.getConfigById("oven");
		List<Product> ovens = new ArrayList<>();
		ovens.add(oven(Long.parseLong(NIKKEI_SN554WE), "0.01", "A"));
		ovens.add(oven(Long.parseLong(BEKO_CSS42014FS), "0.01", "A"));
		for (int i = 0; i < 30; i++) {
			ovens.add(oven(3_000_000_000_000L + i, String.valueOf(0.52 + i * 0.02), i % 2 == 0 ? "A+" : "A"));
		}
		score(oven, ovens);
		Map<Long, Double> before = new HashMap<>();
		ovens.forEach(p -> before.put(p.getId(), p.ecoscore().getValue()));
		assertThat(ovens.get(0).getScores().get(OVEN_KWH).getValue()).isEqualTo(0.01);

		Report report = guard.verify(oven, ovens);

		assertThat(report.violations()).filteredOn(v -> v.rule().equals("IMPLAUSIBLE_VALUE")).singleElement()
				.satisfies(v -> {
					assertThat(v.severity()).isEqualTo(Severity.WARNING);
					assertThat(v.message()).startsWith(OVEN_KWH + ": 2 rated products outside [0.2, 3.0], e.g. ")
							.contains(NIKKEI_SN554WE + "=0.01", BEKO_CSS42014FS + "=0.01");
				});
		assertThat(report.blocking()).isFalse();
		assertThat(ovens).allSatisfy(p -> assertThat(p.ecoscore().getValue()).isEqualTo(before.get(p.getId())));
		assertThat(guard.health().getStatus()).isEqualTo(ImpactScoreBatchGuard.STATUS_WARN);
	}

	@Test
	void theExamplesStopAtFiveGtinsAndSkipVirtualOrUnratedScores() {
		VerticalConfig oven = VERTICALS.getConfigById("oven");
		List<Product> cohort = cohort(100, i -> i * 0.19, 0.8);
		for (int i = 0; i < cohort.size(); i++) {
			withCriterion(cohort.get(i), OVEN_KWH, i < 7 ? 9.1 : 0.9);
		}
		cohort.get(7).getScores().get(OVEN_KWH).setValue(0.01);
		cohort.get(7).getScores().get(OVEN_KWH).getAbsolute().setValue(0.01);
		cohort.get(7).getScores().get(OVEN_KWH).setVirtual(true);
		withCriterion(cohort.get(8), OVEN_KWH, 0.01).getScores().remove("ECOSCORE");

		Violation violation = guard.verify(oven, cohort).violations().stream()
				.filter(v -> v.rule().equals("IMPLAUSIBLE_VALUE")).findFirst().orElseThrow();

		assertThat(violation.message()).startsWith(OVEN_KWH + ": 7 rated products outside [0.2, 3.0], e.g. ")
				.contains("1000=9.1", "1004=9.1").doesNotContain("1005=", "1006=", "=0.01");
		assertThat(violation.message().split("=9\\.1", -1)).hasSize(ImpactScoreBatchGuard.MAX_EXAMPLES + 1);
	}

	@Test
	void anAbsurdValueStillLetsTheBatchIndex() {
		VerticalConfig oven = VERTICALS.getConfigById("oven");
		List<Product> cohort = cohort(100, i -> i * 0.19, 0.8);
		cohort.forEach(p -> withCriterion(p, OVEN_KWH, p.getId() == 1000L ? 0.01 : 0.9).setVertical("oven"));
		ProductRepository repository = mock(ProductRepository.class);
		when(repository.getProductsMatchingVerticalId(oven)).thenAnswer(i -> cohort.stream());
		BatchService batch = new BatchService(mock(AggregationFacadeService.class), mock(CompletionFacadeService.class),
				mock(VerticalsConfigService.class), repository, mock(FeedIndexingService.class),
				mock(FeedService.class), mock(SerialisationService.class), mock(ResourceService.class),
				new ApiProperties());
		ImpactScoreBatchGuard batchGuard = new ImpactScoreBatchGuard(new ImpactScoreGuardProperties(), null);
		batch.setImpactScoreGuard(batchGuard);

		batch.batch(oven);

		verify(repository).addToFullindexationQueue(anyCollection());
		assertThat(batchGuard.health().getDetails().get("oven")).asString().contains("WARNING IMPLAUSIBLE_VALUE");
	}

	/**
	 * GOU-4614 on a washing-machine that expects an official index (the shipped one no longer does, GOU-5385): the
	 * criterion read from a merchant durability index while the product holds the official repairability index is
	 * reported; a registry durability index, or a merchant one without any official index, is not.
	 */
	@Test
	void aMerchantDurabilityIndexOverTheOfficialRepairabilityIndexIsReported() {
		VerticalConfig washingMachine = washingMachineExpectingAnOfficialIndex();
		List<Product> cohort = cohort(100, i -> i * 0.19, 0.8);
		Product merchant = indexDerived(cohort.get(0), "DURABILITY_INDEX", "9", "some-merchant.com");
		indexed(merchant, "REPAIRABILITY_INDEX", "6", "fr-indice-reparabilite");
		Product registry = indexDerived(cohort.get(1), "DURABILITY_INDEX", "9", "fr-indice-durabilite");
		indexed(registry, "REPAIRABILITY_INDEX", "6", "fr-indice-reparabilite");
		indexDerived(cohort.get(2), "DURABILITY_INDEX", "9", "some-merchant.com");

		Report report = guard.verify(washingMachine, cohort);

		assertThat(report.violations()).filteredOn(v -> v.rule().equals("OFFICIAL_OVERRIDDEN")).singleElement()
				.satisfies(v -> assertThat(v.message()).isEqualTo(INDEX + ": 1 rated products scored from a "
						+ "non-official source over an EPREL or registry value, e.g. " + merchant.gtin() + " ("
						+ "DURABILITY_INDEX=MERCHANT over REPAIRABILITY_INDEX=REGISTRY:fr-indice-reparabilite)"));
		assertThat(report.blocking()).isFalse();
	}

	@Test
	void anEprelValueBeatenByAMerchantValueIsReported() {
		VerticalConfig washingMachine = VERTICALS.getConfigById("washing-machine");
		List<Product> cohort = cohort(100, i -> i * 0.19, 0.8);
		IndexedAttribute merchantWins = indexed(withCriterion(cohort.get(0), "ENERGY_EFFICIENCY_INDEX", 48.0),
				"ENERGY_EFFICIENCY_INDEX", "48", "some-merchant.com");
		merchantWins.getSource().add(new SourcedAttribute(new Attribute("energyEfficiencyIndex", "52"), "eprel"));
		IndexedAttribute eprelWins = indexed(withCriterion(cohort.get(1), "ENERGY_EFFICIENCY_INDEX", 52.0),
				"ENERGY_EFFICIENCY_INDEX", "52", "eprel");
		eprelWins.getSource().add(new SourcedAttribute(new Attribute("EEI", "48"), "some-merchant.com"));

		assertThat(guard.verify(washingMachine, cohort).violations()).extracting(Violation::message)
				.containsExactly("ENERGY_EFFICIENCY_INDEX: 1 rated products scored from a non-official source over an "
						+ "EPREL or registry value, e.g. " + cohort.get(0).gtin() + " (ENERGY_EFFICIENCY_INDEX=MERCHANT over EPREL)");

		// GOU-5878: scored on the value of another page of its model, whose sources are not those of this page
		cohort.get(0).getScores().get("ENERGY_EFFICIENCY_INDEX").getMetadatas().put(Score.TWIN_GTIN_METADATA,
				cohort.get(1).gtin());
		assertThat(guard.verify(washingMachine, cohort).violations()).isEmpty();
	}

	/**
	 * Review of #4527: an electric oven scored on an Icecat kWh, EPREL giving its volume and energy type but no kWh
	 * (dropped when incoherent, GOU-4622), is not reported: the volume and the type are inputs of the electric
	 * equivalent, not other values of it. An Icecat kWh retained over a parsed EPREL kWh still is.
	 */
	@Test
	void anIcecatKilowattHourBesideAnEprelVolumeAndTypeIsNotReported() {
		VerticalConfig oven = VERTICALS.getConfigById("oven");
		List<Product> ovens = new ArrayList<>();
		for (int i = 0; i < 30; i++) {
			Product p = oven(3_000_000_000_000L + i, String.valueOf(0.52 + i * 0.02), i % 2 == 0 ? "A+" : "A");
			sourced(p, "OVEN_ENERGY_CONSUMPTION_CYCLE", "icecat.biz", "ICECAT");
			sourced(p, "OVEN_CAPACITY", "eprel", "EPREL");
			sourced(p, "OVEN_ENERGY_TYPE", "eprel", "EPREL");
			ovens.add(p);
		}
		Product beaten = ovens.get(1);
		beaten.getAttributes().getIndexed().get("OVEN_ENERGY_CONSUMPTION_CYCLE").getSource()
				.add(new SourcedAttribute(new Attribute("energyConsumption", "0.95"), "eprel"));
		score(oven, ovens);
		assertThat(ovens.get(0).getScores().get(OVEN_KWH).getMetadatas())
				.containsEntry(Attribute2ScoreAggregationService.SCORE_SOURCE_METADATA, "OVEN_ENERGY_CONSUMPTION_CYCLE");

		assertThat(guard.verify(oven, ovens).violations()).filteredOn(v -> v.rule().equals("OFFICIAL_OVERRIDDEN"))
				.singleElement().satisfies(v -> assertThat(v.message()).startsWith(OVEN_KWH + ": 1 rated products ")
						.contains(beaten.gtin()).doesNotContain(ovens.get(0).gtin()));
	}

	/**
	 * The production path (review of #4527): raw attributes aggregated by the real
	 * {@link AttributeRealtimeAggregationService}, which records the provenance of each elected value, then the real
	 * scoring chain. On washing-machine the order kept by GOU-4614 reads the merchant durability index before the registry
	 * repairability index: the guard no longer reports it (GOU-5385).
	 */
	@Test
	void aMerchantDurabilityIndexAggregatedForRealIsNotReportedOnWashingMachine() throws Exception {
		VerticalConfig washingMachine = VERTICALS.getConfigById("washing-machine");
		Properties fixtures = new Properties();
		try (InputStream input = getClass().getClassLoader()
				.getResourceAsStream("impactscore/repairability-or-durability-products.properties")) {
			fixtures.load(new InputStreamReader(input, StandardCharsets.UTF_8));
		}
		AttributeRealtimeAggregationService aggregation = new AttributeRealtimeAggregationService(mock(BrandService.class),
				LoggerFactory.getLogger(ImpactScoreBatchGuardTest.class), mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER);
		List<Product> machines = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			Product p = new Product(4_000_000_000_000L + i);
			addRaw(p, "Indice de réparabilité", String.valueOf(5 + i % 4), "fr-indice-reparabilite");
			if (i == 0) {
				addRaw(p, "Indice de durabilité", "9", "some-merchant.com");
			}
			aggregation.onProduct(p, washingMachine);
			fixtures.stringPropertyNames().stream().filter(n -> n.startsWith("washing-machine.") && !n.endsWith(".gtin"))
					.map(n -> n.substring("washing-machine.".length())).forEach(key -> p.getAttributes().getIndexed()
							.putIfAbsent(key, new IndexedAttribute(key, fixtures.getProperty("washing-machine." + key))));
			machines.add(p);
		}
		Map<String, IndexedAttribute> merchant = machines.get(0).getAttributes().getIndexed();
		assertThat(merchant.get("DURABILITY_INDEX").getProvenance().sourceClass()).isEqualTo("MERCHANT");
		assertThat(merchant.get("REPAIRABILITY_INDEX").getProvenance().sourceClass())
				.isEqualTo("REGISTRY:fr-indice-reparabilite");
		score(washingMachine, machines);

		assertThat(machines.get(0).getScores().get(INDEX).getMetadatas())
				.containsEntry(Attribute2ScoreAggregationService.SCORE_SOURCE_METADATA, "DURABILITY_INDEX");
		assertThat(guard.verify(washingMachine, machines).violations()).extracting(Violation::rule)
				.doesNotContain("OFFICIAL_OVERRIDDEN");
	}

	/**
	 * The class of the provenance is read first: a merchant one is reported even when no contribution holds the value.
	 * An unreadable class falls back to the datasources holding the value; without either, nothing is reported.
	 */
	@Test
	void theProvenanceClassIsReadFirstAndAnUnreadableOneFallsBackToTheDatasources() {
		VerticalConfig washingMachine = washingMachineExpectingAnOfficialIndex();
		List<Product> cohort = cohort(100, i -> i * 0.19, 0.8);
		for (int i = 0; i < 3; i++) {
			indexDerived(cohort.get(i), "DURABILITY_INDEX", "9", "some-merchant.com");
			indexed(cohort.get(i), "REPAIRABILITY_INDEX", "6", "fr-indice-reparabilite");
		}
		IndexedAttribute unreadable = cohort.get(0).getAttributes().getIndexed().get("DURABILITY_INDEX");
		unreadable.setProvenance(new ValueProvenance("NOT_A_CLASS", "some-merchant.com", null, null, null, null));
		IndexedAttribute fromProvenance = cohort.get(1).getAttributes().getIndexed().get("DURABILITY_INDEX");
		fromProvenance.getSource().clear();
		fromProvenance.setProvenance(new ValueProvenance("MERCHANT", "some-merchant.com", null, null, null, null));
		cohort.get(2).getAttributes().getIndexed().get("DURABILITY_INDEX").getSource().clear();

		assertThat(guard.verify(washingMachine, cohort).violations()).extracting(Violation::message).singleElement()
				.asString().startsWith(INDEX + ": 2 rated products ")
				.contains(cohort.get(0).gtin() + " (DURABILITY_INDEX=MERCHANT", cohort.get(1).gtin() + " (")
				.doesNotContain(cohort.get(2).gtin());
	}

	/** A copy of its own, so that the shared {@link #VERTICALS} keep the shipped check. */
	private static VerticalConfig washingMachineExpectingAnOfficialIndex() {
		VerticalConfig config = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver()).getConfigById("washing-machine");
		config.getImpactScoreConfig().getV2().getCriteriaChecks().get(INDEX).setOfficialSource(true);
		return config;
	}

	private static void addRaw(Product product, String name, String value, String datasource) {
		ProductAttribute attribute = new ProductAttribute();
		attribute.setName(name);
		attribute.addSourceAttribute(new SourcedAttribute(new Attribute(name, value), datasource));
		product.getAttributes().getAll().put(name, attribute);
	}

	private static Product withCriterion(Product product, String criterion, double value) {
		Score score = new Score(criterion, value);
		score.setAbsolute(new Cardinality());
		score.getAbsolute().setValue(value);
		product.getScores().put(criterion, score);
		return product;
	}

	/** The derived index criterion read from the given attribute, as the scoring records it. */
	private static Product indexDerived(Product product, String key, String value, String datasource) {
		withCriterion(product, INDEX, Double.parseDouble(value)).getScores().get(INDEX).getMetadatas()
				.put(Attribute2ScoreAggregationService.SCORE_SOURCE_METADATA, key);
		indexed(product, key, value, datasource);
		return product;
	}

	private static IndexedAttribute indexed(Product product, String key, String value, String datasource) {
		IndexedAttribute attribute = new IndexedAttribute(key, value);
		attribute.getSource().add(new SourcedAttribute(new Attribute(key, value), datasource));
		product.getAttributes().getIndexed().put(key, attribute);
		return attribute;
	}

	/** One contribution of the datasource holding the indexed value, and the provenance the aggregation records. */
	private static IndexedAttribute sourced(Product product, String key, String datasource, String sourceClass) {
		IndexedAttribute attribute = product.getAttributes().getIndexed().get(key);
		attribute.getSource().add(new SourcedAttribute(new Attribute(key, attribute.getValue()), datasource));
		attribute.setProvenance(new ValueProvenance(sourceClass, datasource, key, null, null, null));
		return attribute;
	}

	/** An electric oven whose indexed values are those of its EPREL record. */
	private static Product oven(long gtin, String kwh, String energyClass) {
		Product product = new Product(gtin);
		product.setVertical("oven");
		product.setOffersCount(1);
		Map<String, IndexedAttribute> indexed = product.getAttributes().getIndexed();
		indexed.put("OVEN_ENERGY_CONSUMPTION_CYCLE", new IndexedAttribute("OVEN_ENERGY_CONSUMPTION_CYCLE", kwh));
		indexed.put("OVEN_ENERGY_TYPE", new IndexedAttribute("OVEN_ENERGY_TYPE", "ELECTRIC"));
		indexed.put("OVEN_CAPACITY", new IndexedAttribute("OVEN_CAPACITY", "48"));
		indexed.put("CLASSE_ENERGY", new IndexedAttribute("CLASSE_ENERGY", energyClass));
		return product;
	}

	/** The scoring chain of the batch, in production order. */
	private static void score(VerticalConfig vertical, List<Product> products) {
		org.slf4j.Logger logger = LoggerFactory.getLogger(ImpactScoreBatchGuardTest.class);
		List<AbstractAggregationService> services = new ArrayList<>();
		services.add(new CleanScoreAggregationService(logger));
		services.add(new Attribute2ScoreAggregationService(logger));
		services.add(new BrandScoresAggregationService(logger, mock(BrandService.class)));
		services.add(new DataCompletion2ScoreAggregationService(logger));
		services.add(new EcoScoreAggregationService(logger));
		services.add(new ParticipatingScoresAggregationService(logger));
		new ScoringBatchedAggregator(services).score(products, vertical);
	}

	private static List<String> rules(Report report) {
		return report.violations().stream().map(Violation::rule).toList();
	}

	private static List<Product> cohort(int size, IntToDoubleFunction value, double coverage) {
		List<Product> out = new ArrayList<>();
		for (int i = 0; i < size; i++) {
			Product p = new Product(1000L + i);
			p.setVertical("tv");
			p.setOffersCount(1);
			double v = value.applyAsDouble(i);
			Score score = new Score("ECOSCORE", v);
			Cardinality relativ = new Cardinality();
			relativ.setValue(v / 4.0);
			score.setRelativ(relativ);
			p.getScores().put("ECOSCORE", score);
			ImpactScoreMeta meta = new ImpactScoreMeta();
			meta.setStatus(ImpactScoreMeta.Status.RATED.name());
			meta.setRealWeightCoverage(coverage);
			p.setImpactScoreMeta(meta);
			out.add(p);
		}
		return out;
	}
}
