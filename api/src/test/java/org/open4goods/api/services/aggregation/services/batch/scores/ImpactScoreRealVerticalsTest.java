package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.BrandReliabilityFlag;
import org.open4goods.api.config.yml.ImpactScoreGuardProperties;
import org.open4goods.api.config.yml.SameProductSettings;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.BatchService;
import org.open4goods.api.services.CompletionFacadeService;
import org.open4goods.api.services.ImpactScoreBatchGuard;
import org.open4goods.api.services.ImpactScoreHistoryIndexer;
import org.open4goods.api.services.ImpactScoreHistoryWriter;
import org.open4goods.api.services.completion.SameProductCorrectionTable;
import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.api.services.aggregation.aggregator.ScoringBatchedAggregator;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.api.services.completion.EprelCompletionService;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.model.Company;
import org.open4goods.brand.model.CompanyScore;
import org.open4goods.brand.model.ScoreScale;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.services.BarcodeForensicsService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.commons.services.Gs1PrefixService;
import org.open4goods.commons.services.textgen.BlablaService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.impactscore.ImpactScoreHistory;
import org.open4goods.model.impactscore.ImpactScoreSnapshot;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.Score;
import org.open4goods.model.product.TwinAttribute;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreBreakdown;
import org.open4goods.model.vertical.ImpactScoreCriterionValueTable;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.scoring.ScoreDerivationMethod;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.productrepository.impactscore.ImpactScoreHistoryRepository;
import org.open4goods.services.productrepository.impactscore.ImpactScoreSnapshotRepository;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.ImpactScoreMethodology;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.test.util.ReflectionTestUtils;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the real scoring chain on every real vertical configuration, in production service order.
 *
 * <p>Service order and vertical YAML are what make these invariants fail in practice: a composite
 * declared under the name {@code ECOSCORE} replaced the weighted 0-20 score of air conditioners with
 * a 0-5 sub-score, while every unit test built on synthetic configurations stayed green.
 */
class ImpactScoreRealVerticalsTest {

    private static final int PRODUCT_COUNT = 5;

    private static final String DATA_QUALITY = "DATA_QUALITY";

    /** Coverage threshold of a V2 test while the vertical has none yet (design, section 7). */
    private static final double DEFAULT_V2_THRESHOLD = 0.5;

    /** Ids of the designed V2 products: two tied products, then the one just below and just above the threshold. */
    private static final long TIED = 1000L;
    private static final long JUST_BELOW = 2003L;
    private static final long JUST_ABOVE = 2004L;
    private static final long FEW = 2007L;

    /** Ids of the version 3 products that are not simply rated. */
    private static final long V3_ONE_CRITERION = 3200L;
    private static final long V3_EXCLUDED = 3201L;
    private static final long V3_OTHER_TYPE = 3202L;
    /** Added to the ids of {@link #v3Products} for the same products without offers, never rated or rated. */
    private static final long V3_WITHOUT_OFFERS = 10_000L;
    private static final long V3_RATED_WITHOUT_OFFERS = 20_000L;
    private static final long V3_EXTREME = 9999L;
    /** First id of the pages of {@link #modelPage}, ten per model. */
    private static final long MODEL = 4_000_000_000_000L;

    /**
     * ImpactScore, rank and position of {@link #products(VerticalConfig)} on every real vertical, recorded with the
     * code before GOU-1882. Record again with {@code -Dimpactscore.snapshot.record=true} only for an intended V1
     * change.
     */
    private static final String V1_SNAPSHOT = "impactscore/v1-snapshot.properties";

    private static VerticalsConfigService verticalsConfigService() throws Exception {
        return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
    }

    private static VerticalConfig realVertical(String id) throws Exception {
        return realVerticals().filter(vertical -> id.equals(vertical.getId())).findFirst().orElseThrow();
    }

    static Stream<VerticalConfig> realVerticals() throws Exception {
        VerticalsConfigService service = verticalsConfigService();
        // A vertical without ImpactScore weights rates nothing (laptop, hidden launch of GOU-3834).
        List<VerticalConfig> verticals = new ArrayList<>(service.getConfigsWithoutDefault().stream()
                .filter(v -> !v.getImpactScoreConfig().getCriteriasPonderation().isEmpty()).toList());
        assertThat(verticals).isNotEmpty();
        // The V1 tests (snapshot, metadata) run every vertical in V1, including those switched to V2 by the
        // configuration (GOU-1889 wave 1); the V2 tests force version 2 and restore this override.
        verticals.forEach(v -> v.getImpactScoreConfig().setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V1));
        return verticals.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void impactScoreIsTheWeightedSumOnTheTwentyPointScale(VerticalConfig vertical, @TempDir Path logs)
            throws Exception {
        List<Product> products = products(vertical);

        aggregationFacadeService(logs).getScoringAggregator().score(products, vertical);

        for (Product product : products) {
            Score impactScore = product.ecoscore();
            assertThat(impactScore).as("ImpactScore of product %s", product.getId()).isNotNull();
            assertThat(impactScore.getVirtual()).isFalse();
            assertThat(impactScore.getAggregates()).as("ImpactScore must not be a composite").isEmpty();
            assertThat(impactScore.getMetadatas()).as("no scale revision before version 3").isEmpty();
            assertThat(impactScore.getValue()).isBetween(0.0, 20.0);
            assertThat(impactScore.getAbsolute().getValue()).isEqualTo(impactScore.getValue());
            assertThat(impactScore.getRelativ().getValue()).isCloseTo(impactScore.getValue() / 4.0, within(1e-9));
        }
    }

    /**
     * GOU-1882: in methodology version 1 too, the batch records how it assessed each product (design
     * {@code docs/impactscore/v2-design.md}, 1.1): version 1, revision of the matrix, date and coverage C of the V1
     * matrix, for information.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void v1AssessmentMetadataIsRecorded(VerticalConfig vertical, @TempDir Path logs) throws Exception {
        List<Product> products = products(vertical);
        long before = System.currentTimeMillis();

        aggregationFacadeService(logs).getScoringAggregator().score(products, vertical);

        Map<String, Double> weights = vertical.getImpactScoreConfig().activeCriteriasPonderation();
        long weighted = weights.values().stream().filter(weight -> weight != null && weight > 0).count();
        for (Product product : products) {
            ImpactScoreMeta meta = product.getImpactScoreMeta();
            assertThat(meta).as("impactScoreMeta of product %s", product.getId()).isNotNull();
            assertThat(meta.getMethodologyVersion()).isEqualTo(1);
            assertThat(meta.getMethodologyRevision()).isEqualTo(vertical.getImpactScoreConfig().getMethodologyRevision())
                    .matches("[0-9a-f]{8}");
            assertThat(meta.getScoredAt()).isBetween(before, System.currentTimeMillis());
            assertThat(meta.getStatus()).isEqualTo(ImpactScoreMeta.Status.RATED.name());
            assertThat(meta.getNotRatedReason()).isNull();
            assertThat(meta.getTotalCriteriaCount()).isEqualTo((int) weighted);
            assertThat(meta.getRealCriteriaCount()).isBetween(1, meta.getTotalCriteriaCount());

            double total = 0;
            double real = 0;
            for (Map.Entry<String, Double> weight : weights.entrySet()) {
                if (weight.getValue() == null || weight.getValue() <= 0) {
                    continue;
                }
                total += weight.getValue();
                Score score = product.getScores().get(weight.getKey());
                if (score != null && !Boolean.TRUE.equals(score.getVirtual()) && score.getRelativ() != null
                        && score.getRelativ().getValue() != null) {
                    real += weight.getValue();
                }
            }
            assertThat(meta.getRealWeightCoverage()).as("C of product %s", product.getId())
                    .isCloseTo(real / total, within(1e-9));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void bestProductHasTheHighestRankAndTheFirstPosition(VerticalConfig vertical, @TempDir Path logs)
            throws Exception {
        List<Product> products = products(vertical);

        aggregationFacadeService(logs).getScoringAggregator().score(products, vertical);

        Product best = products.stream().max(Comparator.comparingDouble(p -> p.ecoscore().getValue())).orElseThrow();
        assertThat(best.ecoscore().getRanking()).isEqualTo(PRODUCT_COUNT - 1);
        assertThat(best.getRanking().getGlobalPosition()).isEqualTo(1);
    }

    /**
     * GOU-1882: in methodology version 1, the scores are those of the code before the V2 foundation.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void v1ScoresMatchTheSnapshot(VerticalConfig vertical, @TempDir Path logs) throws Exception {
        List<Product> products = products(vertical);

        aggregationFacadeService(logs).getScoringAggregator().score(products, vertical);

        Map<String, String> actual = new TreeMap<>();
        for (Product product : products) {
            Score impactScore = product.ecoscore();
            actual.put(vertical.getId() + "." + product.getId(), impactScore.getValue() + "|" + impactScore.getRanking()
                    + "|" + product.getRanking().getGlobalPosition() + "|" + product.getRanking().getGlobalCount());
        }

        if (Boolean.getBoolean("impactscore.snapshot.record")) {
            Path file = Path.of("src/test/resources", V1_SNAPSHOT);
            Properties recorded = new Properties();
            if (Files.exists(file)) {
                try (InputStream in = Files.newInputStream(file)) {
                    recorded.load(in);
                }
            }
            recorded.putAll(actual);
            Files.createDirectories(file.getParent());
            try (Writer out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                new TreeMap<>(recorded).forEach((key, value) -> {
                    try {
                        out.write(key + "=" + value + "\n");
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                });
            }
            return;
        }

        Properties expected = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(V1_SNAPSHOT)) {
            assertThat(in).as("snapshot %s", V1_SNAPSHOT).isNotNull();
            expected.load(in);
        }
        actual.forEach((key, value) -> assertThat(value).as("ImpactScore|rank|position|count of %s", key)
                .isEqualTo(expected.getProperty(key)));
    }

    /**
     * GOU-1897 point 5: products with the same ImpactScore must keep the same position whatever the order in which
     * the batch received them. Ties are broken by GTIN.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void tiedProductsKeepTheSamePositionWhateverTheBatchOrder(VerticalConfig vertical, @TempDir Path logs)
            throws Exception {
        List<Product> forward = tiedProducts(vertical);
        List<Product> backward = tiedProducts(vertical);
        java.util.Collections.reverse(backward);

        aggregationFacadeService(logs).getScoringAggregator().score(forward, vertical);
        aggregationFacadeService(logs).getScoringAggregator().score(backward, vertical);

        for (Product product : forward) {
            Product twin = backward.stream().filter(p -> p.getId().equals(product.getId())).findFirst().orElseThrow();
            assertThat(twin.getRanking().getGlobalPosition()).as("position of %s", product.getId())
                    .isEqualTo(product.getRanking().getGlobalPosition());
            assertThat(twin.ecoscore().getRanking()).isEqualTo(product.ecoscore().getRanking());
        }
        assertThat(forward.stream().map(p -> p.getRanking().getGlobalPosition()).distinct().count())
                .as("every tied product gets its own position").isEqualTo(PRODUCT_COUNT);
    }

    /**
     * GOU-1880: in V2, {@code DATA_QUALITY} is out of the ImpactScore (design {@code docs/impactscore/v2-design.md},
     * 2.3). Forcing every product's {@code DATA_QUALITY} to the worst value between its computation and the
     * ImpactScore leaves the V2 score unchanged, while it does change the V1 score (proof that the change bites).
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void v2DataQualityDoesNotChangeTheImpactScore(VerticalConfig vertical) {
        assertThat(vertical.getImpactScoreConfig().getV2()).as("v2 block of %s", vertical.getId()).isNotNull();
        assertThat(vertical.getImpactScoreConfig().getV2().getCriteriasPonderation()).doesNotContainKey(DATA_QUALITY);

        try {
            vertical.getImpactScoreConfig().setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V2);
            assertThat(impactScores(vertical, false)).as("V2 ImpactScores of %s with DATA_QUALITY at worst", vertical.getId())
                    .isEqualTo(impactScores(vertical, true));
        } finally {
            vertical.getImpactScoreConfig().setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V1);
        }
        assertThat(impactScores(vertical, false)).as("V1 ImpactScores of %s with DATA_QUALITY at worst", vertical.getId())
                .isNotEqualTo(impactScores(vertical, true));
    }

    /**
     * GOU-5454: in V2 the batch writes, on a product with every criterion, the composites of the criteria the V2 matrix
     * weights, even those {@code availableImpactScoreCriterias} (V1) does not hold: smartphones get REPARABILITY from
     * {@code EU_REPAIRABILITY_INDEX}, air conditioners have none. The front-api offers the same list
     * ({@code CategoryMappingServiceFullDtoTest}).
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void v2CompositesComeFromTheWeightedCriteria(VerticalConfig vertical, @TempDir Path logs) throws Exception {
        withV2(vertical, threshold -> {
            Map<String, Double> weights = vertical.getImpactScoreConfig().activeCriteriasPonderation();
            Set<String> expected = new TreeSet<>();
            vertical.getAttributesConfig().getConfigs().stream()
                    .filter(attribute -> attribute.isAsScore() && weights.containsKey(attribute.getKey()))
                    .forEach(attribute -> expected.addAll(attribute.getParticipateInScores()));
            List<Product> products = products(vertical);

            aggregationFacadeService(logs).getScoringAggregator().score(products, vertical);

            for (Product product : products) {
                Set<String> composites = new TreeSet<>(product.getScores().keySet());
                composites.retainAll(vertical.getCompositeScores());
                composites.remove("ECOSCORE");
                assertThat(composites).as("composites of product %s", product.getId()).isEqualTo(expected);
            }
            if ("smartphones".equals(vertical.getId())) {
                assertThat(products).allSatisfy(product -> {
                    Score repairability = product.getScores().get("REPARABILITY");
                    assertThat(repairability.getAggregates()).isEqualTo(Map.of("EU_REPAIRABILITY_INDEX", 1.0));
                    assertThat(repairability.getValue()).isCloseTo(
                            product.getScores().get("EU_REPAIRABILITY_INDEX").getRelativ().getValue(), within(1e-9));
                    assertThat(repairability.getRanking()).as("read by the wizard filter").isNotNull();
                });
            } else if ("air-conditioner".equals(vertical.getId())) {
                assertThat(expected).doesNotContain("REPARABILITY");
            }
        });
    }

    /**
     * GOU-4405: with the {@code BRAND_RELIABILITY} flag empty, the scoring chain writes exactly what the chain without
     * the service writes, for products of a brand the barometer rates in the vertical: no new field, same ImpactScore.
     * Active, in V1 as in V2, it only adds the score: the criterion is in no matrix yet.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void brandReliabilityFlagOffChangesNoDocumentAndOnOnlyAddsTheScore(VerticalConfig vertical, @TempDir Path logs)
            throws Exception {
        assertBrandReliabilityOnlyAddsTheScore(vertical, logs);
        withV2(vertical, threshold -> assertBrandReliabilityOnlyAddsTheScore(vertical, logs));
    }

    private static void assertBrandReliabilityOnlyAddsTheScore(VerticalConfig vertical, Path logs) throws Exception {
        BrandService brandService = barometerBrandService(vertical.getId());
        Logger logger = LoggerFactory.getLogger(ImpactScoreRealVerticalsTest.class);
        List<Product> before = brandedProducts(vertical);
        new ScoringBatchedAggregator(List.of(new CleanScoreAggregationService(logger),
                new Attribute2ScoreAggregationService(logger), new BrandScoresAggregationService(logger, brandService),
                new DataCompletion2ScoreAggregationService(logger), new EcoScoreAggregationService(logger),
                new ParticipatingScoresAggregationService(logger))).score(before, vertical);
        List<Product> flagOff = brandedProducts(vertical);
        aggregationFacadeService(logs, brandService, BrandReliabilityFlag.parse("", "PROLINE", id -> true))
                .getScoringAggregator().score(flagOff, vertical);
        List<Product> flagOn = brandedProducts(vertical);
        aggregationFacadeService(logs, brandService, BrandReliabilityFlag.parse(vertical.getId(), "PROLINE", id -> true))
                .getScoringAggregator().score(flagOn, vertical);

        SerialisationService json = new SerialisationService();
        for (int i = 0; i < PRODUCT_COUNT; i++) {
            Score reliability = flagOn.get(i).getScores().remove(BrandReliabilityAggregationService.SCORE_NAME);
            assertThat(reliability).as("BRAND_RELIABILITY of product %s", flagOn.get(i).getId()).isNotNull();
            assertThat(reliability.getValue()).isEqualTo(150.0);
            for (Product product : List.of(before.get(i), flagOff.get(i), flagOn.get(i))) {
                product.getImpactScoreMeta().setScoredAt(0);
            }
            // Compared as JSON trees: the order of the score map entries does not matter
            JsonNode expected = json.jsonMapper().readTree(json.toJson(before.get(i)));
            assertThat(json.jsonMapper().readTree(json.toJson(flagOff.get(i))))
                    .as("flag off, product %s", before.get(i).getId()).isEqualTo(expected);
            assertThat(json.jsonMapper().readTree(json.toJson(flagOn.get(i))))
                    .as("flag on without the score, product %s", before.get(i).getId()).isEqualTo(expected);
        }
    }

    /**
     * GOU-4406, rule R1 of the study GOU-3874. Flag off: the V2 matrix and its revision are those of the file. Flag
     * on: {@code BRAND_RELIABILITY} enters the score of a rated product with the V2 pro rata, {@code S' = (1 - w) S +
     * w R} at full coverage; a product without value keeps its score; status, reason, coverage, counts and
     * {@code DATA_QUALITY} do not change, nor does the exclusion's prediction.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void brandReliabilityEntersTheV2ScoreOutOfTheCoverage(VerticalConfig vertical, @TempDir Path logs) throws Exception {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        double w = config.getV2().getBrandCriteriasPonderation().getOrDefault(BrandReliabilityAggregationService.SCORE_NAME, 0.0);
        double fileWeight = v2Weights(vertical).values().stream().mapToDouble(Double::doubleValue).sum();
        withV2(vertical, threshold -> {
            String fileRevision = config.getMethodologyRevision();
            assertThat(config.activeCriteriasPonderation()).isSameAs(config.getV2().getCriteriasPonderation());
            BrandService brandService = barometerBrandService(vertical.getId());
            List<Product> off = v2Products(vertical, threshold, new TreeMap<>());
            List<Product> on = v2Products(vertical, threshold, new TreeMap<>());
            for (List<Product> products : List.of(off, on)) {
                // 2001: a brand without note, so without value
                products.forEach(product -> product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND,
                        product.getId() == 2001L ? "OTHER" : "ACME"));
            }
            aggregationFacadeService(logs, brandService, BrandReliabilityFlag.DISABLED).getScoringAggregator()
                    .score(off, vertical);
            List<ImpactScoreMeta.NotRatedReason> predicted = new ArrayList<>();
            off.forEach(product -> predicted.add(ImpactScoreCoverage.notRatedReasonFromAttributes(product, vertical)));
            try {
                config.setBrandCriteriaEnabled(true);
                // air-conditioner: weight 0, the matrix stays the file's
                assertThat(config.getMethodologyRevision().equals(fileRevision)).as("same revision").isEqualTo(w == 0.0);
                aggregationFacadeService(logs, brandService, BrandReliabilityFlag.parse(vertical.getId(), "PROLINE", id -> true))
                        .getScoringAggregator().score(on, vertical);
                for (int i = 0; i < off.size(); i++) {
                    ImpactScoreMeta before = off.get(i).getImpactScoreMeta();
                    ImpactScoreMeta after = on.get(i).getImpactScoreMeta();
                    long id = off.get(i).getId();
                    assertThat(after).as("metadata of product %s", id).usingRecursiveComparison()
                            .ignoringFields("methodologyRevision", "scoredAt", "realWeightCoverage").isEqualTo(before);
                    assertThat(after.getRealWeightCoverage()).as("C of product %s", id)
                            .isCloseTo(before.getRealWeightCoverage(), within(1e-9));
                    assertThat(ImpactScoreCoverage.notRatedReasonFromAttributes(on.get(i), vertical))
                            .as("exclusion's prediction for product %s", id).isEqualTo(predicted.get(i));
                    assertThat(on.get(i).getScores().get(DATA_QUALITY).getValue())
                            .isEqualTo(off.get(i).getScores().get(DATA_QUALITY).getValue());
                    if (off.get(i).ecoscore() == null) {
                        assertThat(on.get(i).ecoscore()).as("ImpactScore of product %s", id).isNull();
                        continue;
                    }
                    double s = off.get(i).ecoscore().getValue();
                    double realWeight = before.getRealWeightCoverage() * fileWeight;
                    // R = 150 / 200 on the 0-20 scale
                    double expected = id == 2001L ? s : ((1 - w) * realWeight * s + w * 15.0) / ((1 - w) * realWeight + w);
                    assertThat(on.get(i).ecoscore().getValue()).as("ImpactScore of product %s", id)
                            .isCloseTo(expected, within(1e-9));
                    if (id == 2000L) {
                        // Every criterion: the formula of the card, up to the rounding of the file's weights (1e-6)
                        assertThat(on.get(i).ecoscore().getValue()).isCloseTo((1 - w) * s + w * 15.0, within(1e-5));
                    }
                }
            } finally {
                config.setBrandCriteriaEnabled(false);
            }
        });
    }

    /**
     * GOU-1880: in V2, {@code DATA_QUALITY} counts only the real scores of the ImpactScore criteria
     * (keys of the V2 matrix, {@code asScore}), without the brand scores, itself or composites. V1
     * keeps counting every real score, brand scores included.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void v2DataQualityDoesNotCountBrandScores(VerticalConfig vertical, @TempDir Path logs) throws Exception {
        BrandService brandService = brandServiceWithTwoScores();

        List<Product> v2Products = brandedProducts(vertical);
        try {
            vertical.getImpactScoreConfig().setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V2);
            aggregationFacadeService(logs, brandService).getScoringAggregator().score(v2Products, vertical);
        } finally {
            vertical.getImpactScoreConfig().setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V1);
        }
        List<Product> v1Products = brandedProducts(vertical);
        aggregationFacadeService(logs, brandService).getScoringAggregator().score(v1Products, vertical);

        for (int i = 0; i < PRODUCT_COUNT; i++) {
            Product v2 = v2Products.get(i);
            long brandScores = v2.getScores().values().stream()
                    .filter(score -> !Boolean.TRUE.equals(score.getVirtual()))
                    .filter(score -> score.getName().startsWith("BRAND_"))
                    .count();
            // The two company scores, plus those built from the BRAND_* attributes of the test products
            assertThat(v2.getScores()).containsKeys("BRAND_CDP_SCORING", "BRAND_GOOD_ON_YOU_SCORING");
            assertThat(brandScores).as("real brand scores of product %s", v2.getId()).isGreaterThanOrEqualTo(2);

            long criteria = v2.getScores().values().stream()
                    .filter(score -> !Boolean.TRUE.equals(score.getVirtual()))
                    .filter(score -> isV2DataQualityCriterion(vertical, score.getName()))
                    .count();
            assertThat(v2.getScores().get(DATA_QUALITY).getAbsolute().getValue())
                    .as("V2 DATA_QUALITY count of product %s", v2.getId()).isEqualTo((double) criteria);

            Product v1 = v1Products.get(i);
            // ECOSCORE and the other composites are computed after DATA_QUALITY
            long everyRealScore = v1.getScores().values().stream()
                    .filter(score -> !Boolean.TRUE.equals(score.getVirtual()))
                    .filter(score -> !DATA_QUALITY.equals(score.getName()))
                    .filter(score -> !vertical.getCompositeScores().contains(score.getName()))
                    .count();
            assertThat(v1.getScores().get(DATA_QUALITY).getAbsolute().getValue())
                    .as("V1 DATA_QUALITY count of product %s", v1.getId()).isEqualTo((double) everyRealScore);
        }
    }

    /**
     * GOU-2165: the exclusion reads C from the attributes ({@link ImpactScoreCoverage}), before any score exists. On
     * the designed cohort it predicts the batch outcome of every product: rated, or not rated with the same reason.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void v2CoverageFromAttributesPredictsTheBatchOutcome(VerticalConfig vertical, @TempDir Path logs)
            throws Exception {
        withV2(vertical, threshold -> {
            List<Product> products = v2Products(vertical, threshold, new TreeMap<>());
            Map<Long, String> predicted = new TreeMap<>();
            for (Product product : products) {
                ImpactScoreMeta.NotRatedReason reason = ImpactScoreCoverage.notRatedReasonFromAttributes(product, vertical);
                predicted.put(product.getId(), reason == null ? "RATED/null" : "NOT_RATED/" + reason.name());
            }

            aggregationFacadeService(logs).getScoringAggregator().score(products, vertical);

            for (Product product : products) {
                assertThat(product.getImpactScoreMeta().getStatus() + "/" + product.getImpactScoreMeta().getNotRatedReason())
                        .as("outcome of product %s", product.getId()).isEqualTo(predicted.get(product.getId()));
            }
            assertThat(predicted.values()).containsAll(designedOutcomes(vertical, threshold));
        });
    }

    /**
     * GOU-1879, invariants 1 to 3 of the design (section 7): in V2, no score is imputed, C is exact, the score is
     * {@code 4 x sum(w x rel) / sum(w)} over the real criteria and a product below the threshold has no ImpactScore,
     * with the right reason.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void v2ScoresTheRealCriteriaAboveTheCoverageThreshold(VerticalConfig vertical, @TempDir Path logs)
            throws Exception {
        withV2(vertical, threshold -> {
            Map<Long, Set<String>> designed = new TreeMap<>();
            List<Product> products = v2Products(vertical, threshold, designed);
            long before = System.currentTimeMillis();

            aggregationFacadeService(logs).getScoringAggregator().score(products, vertical);

            Map<String, Double> weights = v2Weights(vertical);
            double totalWeight = weights.values().stream().mapToDouble(Double::doubleValue).sum();
            for (Product product : products) {
                assertThat(product.getScores().values()).as("scores of product %s", product.getId())
                        .noneMatch(score -> Boolean.TRUE.equals(score.getVirtual()));

                Set<String> real = new TreeSet<>();
                double realWeight = 0;
                double weightedSum = 0;
                for (Map.Entry<String, Double> weight : weights.entrySet()) {
                    Score score = product.getScores().get(weight.getKey());
                    if (score != null && score.getRelativ() != null && score.getRelativ().getValue() != null) {
                        real.add(weight.getKey());
                        realWeight += weight.getValue();
                        weightedSum += weight.getValue() * score.getRelativ().getValue();
                    }
                }
                assertThat(real).as("real criteria of product %s", product.getId())
                        .isEqualTo(designed.get(product.getId()));

                ImpactScoreMeta meta = product.getImpactScoreMeta();
                assertThat(meta.getMethodologyVersion()).isEqualTo(2);
                assertThat(meta.getMethodologyRevision())
                        .isEqualTo(vertical.getImpactScoreConfig().getMethodologyRevision());
                assertThat(meta.getScoredAt()).isBetween(before, System.currentTimeMillis());
                assertThat(meta.getRealWeightCoverage()).as("C of product %s", product.getId())
                        .isCloseTo(realWeight / totalWeight, within(1e-9));
                assertThat(meta.getRealCriteriaCount()).isEqualTo(real.size());
                assertThat(meta.getRealCriteria()).as("real criteria of product %s, even not rated", product.getId())
                        .containsExactlyInAnyOrderElementsOf(real);
                assertThat(meta.getTotalCriteriaCount()).isEqualTo(weights.size());

                Score impactScore = product.ecoscore();
                Integer minCount = vertical.getImpactScoreConfig().minRealCriteriaCount();
                if (real.isEmpty()) {
                    assertNotRated(product, ImpactScoreMeta.NotRatedReason.NO_REAL_CRITERIA);
                } else if (minCount != null && real.size() < minCount) {
                    assertNotRated(product, ImpactScoreMeta.NotRatedReason.FEW_CRITERIA);
                } else if (realWeight / totalWeight < threshold - EcoScoreAggregationService.COVERAGE_TOLERANCE) {
                    assertNotRated(product, ImpactScoreMeta.NotRatedReason.LOW_COVERAGE);
                } else {
                    assertThat(meta.getStatus()).isEqualTo(ImpactScoreMeta.Status.RATED.name());
                    assertThat(meta.getNotRatedReason()).isNull();
                    assertThat(impactScore).as("ImpactScore of product %s", product.getId()).isNotNull();
                    assertThat(impactScore.getValue()).as("ImpactScore of product %s", product.getId())
                            .isCloseTo(4.0 * weightedSum / realWeight, within(1e-9));
                    assertThat(impactScore.getValue()).isBetween(0.0, 20.0);
                    assertThat(impactScore.getAbsolute().getValue()).isEqualTo(impactScore.getValue());
                    assertThat(impactScore.getRelativ().getValue()).isCloseTo(impactScore.getValue() / 4.0,
                            within(1e-9));
                }
            }

            // The designed cohort reaches every outcome
            assertThat(products).extracting(product -> product.getImpactScoreMeta().getStatus() + "/"
                    + product.getImpactScoreMeta().getNotRatedReason())
                    .containsAll(designedOutcomes(vertical, threshold));
            assertThat(status(products, JUST_BELOW)).isEqualTo("NOT_RATED");
            assertThat(status(products, JUST_ABOVE)).isEqualTo("RATED");
        });
    }

    /**
     * GOU-1879, invariant 3 of the design: the threshold is inclusive. With the threshold set to the coverage of a
     * product, that product is rated.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void v2CoverageThresholdIsInclusive(VerticalConfig vertical, @TempDir Path logs) throws Exception {
        withV2(vertical, threshold -> {
            Map<Long, Set<String>> designed = new TreeMap<>();
            List<Product> products = v2Products(vertical, threshold, designed);
            Map<String, Double> weights = v2Weights(vertical);
            double total = weights.values().stream().mapToDouble(Double::doubleValue).sum();
            double atThreshold = designed.get(JUST_ABOVE).stream().mapToDouble(weights::get).sum() / total;

            vertical.getImpactScoreConfig().getV2().setMinRealWeightCoverage(atThreshold);
            aggregationFacadeService(logs).getScoringAggregator().score(products, vertical);

            Product product = products.stream().filter(p -> p.getId() == JUST_ABOVE).findFirst().orElseThrow();
            assertThat(product.getImpactScoreMeta().getStatus()).as("C %s at threshold %s",
                    product.getImpactScoreMeta().getRealWeightCoverage(), atThreshold)
                    .isEqualTo(ImpactScoreMeta.Status.RATED.name());
            assertThat(product.ecoscore()).isNotNull();
        });
    }

    /**
     * GOU-1879, invariant 4 of the design: only rated products are ranked; {@code count} is their number, the best one
     * has {@code ranking = count - 1} and position 1, and tied products share a rank.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void v2RanksOnlyRatedProductsAndTiesShareARank(VerticalConfig vertical, @TempDir Path logs) throws Exception {
        withV2(vertical, threshold -> {
            List<Product> products = v2Products(vertical, threshold, new TreeMap<>());

            aggregationFacadeService(logs).getScoringAggregator().score(products, vertical);

            List<Product> rated = products.stream().filter(product -> product.ecoscore() != null).toList();
            int count = rated.size();
            assertThat(count).isGreaterThan(2).isLessThan(products.size());
            for (Product product : rated) {
                double value = product.ecoscore().getValue();
                long worse = rated.stream().filter(other -> other.ecoscore().getValue() < value).count();
                long better = rated.stream().filter(other -> other.ecoscore().getValue() > value).count();
                assertThat(product.ecoscore().getRanking()).as("ranking of %s", product.getId()).isEqualTo((int) worse);
                assertThat(product.getRanking().getGlobalPosition()).as("position of %s", product.getId())
                        .isEqualTo(1 + better);
                assertThat(product.getRanking().getGlobalCount()).isEqualTo(count);
                assertThat(product.ecoscore().getAbsolute().getCount()).isEqualTo(count);
            }
            Product best = rated.stream().max(Comparator.comparingDouble(p -> p.ecoscore().getValue())).orElseThrow();
            // count - 1 when the best product is alone at the top; products tied with it share its rank
            long tiedWithBest = rated.stream()
                    .filter(other -> other.ecoscore().getValue().equals(best.ecoscore().getValue())).count();
            assertThat(best.ecoscore().getRanking()).isEqualTo((int) (count - tiedWithBest));
            assertThat(best.getRanking().getGlobalPosition()).isEqualTo(1);

            Product tie = products.stream().filter(p -> p.getId() == TIED).findFirst().orElseThrow();
            Product twin = products.stream().filter(p -> p.getId() == TIED + 1).findFirst().orElseThrow();
            assertThat(twin.ecoscore().getRanking()).isEqualTo(tie.ecoscore().getRanking());
            assertThat(twin.getRanking().getGlobalPosition()).isEqualTo(tie.getRanking().getGlobalPosition());

            products.stream().filter(product -> product.ecoscore() == null).forEach(product -> {
                assertThat(product.getRanking().getGlobalPosition()).as("position of %s", product.getId()).isZero();
                assertThat(product.getRanking().getGlobalCount()).isZero();
            });
        });
    }

    /**
     * GOU-5523: the dimensions of refrigerators and wine coolers are shown, not scored. In V1 and in V2, products that
     * carry them get the same scores as without: {@code DATA_QUALITY}, ImpactScore, coverage and position.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("refrigeratingVerticals")
    void dimensionsChangeNoScore(VerticalConfig vertical, @TempDir Path logs) throws Exception {
        assertDimensionsChangeNoScore(vertical, products(vertical), products(vertical), logs);
        withV2(vertical, threshold -> assertDimensionsChangeNoScore(vertical,
                v2Products(vertical, threshold, new TreeMap<>()), v2Products(vertical, threshold, new TreeMap<>()), logs));
    }

    static Stream<VerticalConfig> refrigeratingVerticals() throws Exception {
        return realVerticals().filter(v -> Set.of("refrigerator", "wine-cooler").contains(v.getId()));
    }

    private static void assertDimensionsChangeNoScore(VerticalConfig vertical, List<Product> without,
            List<Product> with, Path logs) throws Exception {
        List<String> dimensions = List.of("HEIGHT", "WIDTH", "DEPTH");
        for (int i = 0; i < with.size(); i++) {
            for (String key : dimensions) {
                assertThat(vertical.getAttributesConfig().getAttributeConfigByKey(key)).as(key).isNotNull();
                // Not on every product: a criterion counted by mistake would change DATA_QUALITY and its ranking
                if (i % 2 == 0) {
                    with.get(i).getAttributes().getIndexed().put(key, new IndexedAttribute(key, "6" + i));
                }
            }
        }

        aggregationFacadeService(logs).getScoringAggregator().score(without, vertical);
        aggregationFacadeService(logs).getScoringAggregator().score(with, vertical);

        SerialisationService json = new SerialisationService();
        for (int i = 0; i < with.size(); i++) {
            Product expected = without.get(i);
            Product actual = with.get(i);
            assertThat(actual.getScores()).containsKey(DATA_QUALITY).doesNotContainKeys("HEIGHT", "WIDTH", "DEPTH");
            assertThat(actual.getScores().get(DATA_QUALITY).getValue()).as("DATA_QUALITY of product %s", actual.getId())
                    .isEqualTo(expected.getScores().get(DATA_QUALITY).getValue());
            dimensions.forEach(actual.getAttributes().getIndexed()::remove);
            expected.getImpactScoreMeta().setScoredAt(0);
            actual.getImpactScoreMeta().setScoredAt(0);
            assertThat(json.jsonMapper().readTree(json.toJson(actual))).as("product %s", actual.getId())
                    .isEqualTo(json.jsonMapper().readTree(json.toJson(expected)));
        }
    }

    /**
     * GOU-5821: the battery endurance and the free-fall class of smartphones are scored without weight. Products that
     * carry them only gain these two scores: same ImpactScore, position, coverage, counts, {@code DATA_QUALITY} and
     * composites ({@code DURABILITY} included, in which both declare to participate).
     */
    @Test
    void unweightedSmartphoneCriteriaOnlyAddTheirScore(@TempDir Path logs) throws Exception {
        VerticalConfig vertical = realVertical("smartphones");
        List<String> unweighted = List.of("BATTERY_ENDURANCE_CYCLES", "FREE_FALL_RELIABILITY_CLASS");
        withV2(vertical, threshold -> {
            assertThat(vertical.getImpactScoreConfig().activeCriteriasPonderation()).doesNotContainKeys(
                    unweighted.toArray(String[]::new));
            List<Product> without = v2Products(vertical, threshold, new TreeMap<>());
            List<Product> with = v2Products(vertical, threshold, new TreeMap<>());
            for (int i = 0; i < with.size(); i += 2) {
                Map<String, IndexedAttribute> indexed = with.get(i).getAttributes().getIndexed();
                indexed.put("BATTERY_ENDURANCE_CYCLES", new IndexedAttribute("BATTERY_ENDURANCE_CYCLES", "" + (800 + 200 * i)));
                indexed.put("FREE_FALL_RELIABILITY_CLASS", new IndexedAttribute("FREE_FALL_RELIABILITY_CLASS", i == 0 ? "E" : "A"));
            }

            aggregationFacadeService(logs).getScoringAggregator().score(without, vertical);
            aggregationFacadeService(logs).getScoringAggregator().score(with, vertical);

            // Higher is better for both
            for (String key : unweighted) {
                assertThat(with.get(2).getScores().get(key).getRelativ().getValue()).as(key)
                        .isGreaterThan(with.get(0).getScores().get(key).getRelativ().getValue());
            }
            assertThat(with.get(0).getScores().get("DURABILITY").getAggregates()).isEqualTo(Map.of("WARRANTY", 1.0));
            SerialisationService json = new SerialisationService();
            for (int i = 0; i < with.size(); i++) {
                Product expected = without.get(i);
                Product actual = with.get(i);
                assertThat(actual.getScores().keySet().containsAll(unweighted)).isEqualTo(i % 2 == 0);
                unweighted.forEach(actual.getScores()::remove);
                unweighted.forEach(actual.getAttributes().getIndexed()::remove);
                expected.getImpactScoreMeta().setScoredAt(0);
                actual.getImpactScoreMeta().setScoredAt(0);
                assertThat(json.jsonMapper().readTree(json.toJson(actual))).as("product %s", actual.getId())
                        .isEqualTo(json.jsonMapper().readTree(json.toJson(expected)));
            }
        });
    }

    /**
     * GOU-5821: the panel family (LCD or OLED) is a criterion of the catalogue that no matrix lists, so TVs get no score
     * from their display technology. A version that weights it needs its key in the matrix, its weight and its value
     * table, and no code: LCD is then better than OLED, and a Micro LED panel is unknown.
     */
    @Test
    void panelFamilyIsScoredOnlyOnceAVersionWeightsIt(@TempDir Path logs) throws Exception {
        VerticalConfig vertical = realVertical("tv");
        AttributeConfig family = verticalsConfigService().getCatalogAttributeConfig("DISPLAY_PANEL_FAMILY");
        Map<String, Double> table = new TreeMap<>();
        List.of("LCD", "LED", "QLED", "NEO_QLED", "QNED", "MINI_LED", "NANOCELL").forEach(code -> table.put(code, 1.0));
        List.of("OLED", "QD_OLED").forEach(code -> table.put(code, 0.0));
        List<String> technologies = List.of("LED", "OLED", "QLED", "MICRO_LED", "OLED EVO");
        withV2(vertical, threshold -> {
            List<Product> today = products(vertical);
            List<Product> weighted = products(vertical);
            for (int i = 0; i < PRODUCT_COUNT; i++) {
                for (Product product : List.of(today.get(i), weighted.get(i))) {
                    product.getAttributes().getIndexed().put("DISPLAY_TECHNOLOGY",
                            new IndexedAttribute("DISPLAY_TECHNOLOGY", technologies.get(i)));
                }
            }
            aggregationFacadeService(logs).getScoringAggregator().score(today, vertical);
            assertThat(today).allSatisfy(product -> assertThat(product.getScores())
                    .doesNotContainKeys("DISPLAY_TECHNOLOGY", "DISPLAY_PANEL_FAMILY"));

            // The three lines of a version, in memory
            List<AttributeConfig> attributes = new ArrayList<>(vertical.getAttributesConfig().getConfigs());
            attributes.add(family);
            vertical.setAttributesConfig(new AttributesConfig(attributes));
            Map<String, Double> weights = vertical.getImpactScoreConfig().getV2().getCriteriasPonderation();
            weights.replaceAll((key, weight) -> weight * 0.9);
            weights.put("DISPLAY_PANEL_FAMILY", 0.1);
            ImpactScoreCriterionValueTable values = new ImpactScoreCriterionValueTable();
            values.setSource("DISPLAY_TECHNOLOGY");
            values.setValues(table);
            vertical.getImpactScoreConfig().getV2().getCriteriaValueTables().put("DISPLAY_PANEL_FAMILY", values);
            assertThat(ImpactScoreMethodology.validate(vertical.getImpactScoreConfig(), vertical)).isEmpty();

            aggregationFacadeService(logs).getScoringAggregator().score(weighted, vertical);
            List<Double> relative = weighted.stream().map(product -> product.getScores().get("DISPLAY_PANEL_FAMILY"))
                    .map(score -> score == null ? null : score.getRelativ().getValue()).toList();
            assertThat(relative).containsExactly(5.0, 0.0, 5.0, null, 0.0);
            assertThat(weighted.get(3).getImpactScoreMeta().getRealCriteriaCount())
                    .isEqualTo(weighted.get(0).getImpactScoreMeta().getRealCriteriaCount() - 1);
        });
    }

    /**
     * GOU-5506 (ADR 0027, section 5): a page that lacks a weighted criterion, and carries the value of a twin for it as
     * the previous batch stored it, gets the same scores, ranks and coverage as without, in V1 and in V2. The same value
     * in its own attributes does change them: the test can fail.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void theValuesOfTheTwinsChangeNoScore(VerticalConfig vertical, @TempDir Path logs) throws Exception {
        assertTwinsChangeNoScore(vertical, logs);
        withV2(vertical, threshold -> assertTwinsChangeNoScore(vertical, logs));
    }

    private static void assertTwinsChangeNoScore(VerticalConfig vertical, Path logs) throws Exception {
        List<Product> without = products(vertical);
        List<Product> with = products(vertical);
        List<Product> own = products(vertical);
        Set<String> missing = new TreeSet<>(vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet());
        missing.retainAll(without.getFirst().getAttributes().getIndexed().keySet());
        assertThat(missing).as("weighted criteria of %s read on an attribute", vertical.getId()).isNotEmpty();
        Map<String, TwinAttribute> values = new TreeMap<>();
        for (String key : missing) {
            IndexedAttribute value = with.getLast().getAttributes().getIndexed().get(key);
            values.put(key, new TwinAttribute("4000000000002", value.getValue(), value.getNumericValue(), null));
            without.getFirst().getAttributes().getIndexed().remove(key);
            with.getFirst().getAttributes().getIndexed().remove(key);
            own.getFirst().getAttributes().getIndexed().put(key, new IndexedAttribute(key, value.getValue()));
        }
        ProductModelGroup joined = new ProductModelGroup();
        joined.setTwinAttributes(values);
        with.getFirst().setModelGroup(joined);

        List<String> expected = scored(without, vertical, logs);
        assertThat(scored(with, vertical, logs)).isEqualTo(expected);
        assertThat(scored(own, vertical, logs)).isNotEqualTo(expected);
    }

    /**
     * GOU-5818: a batch of a real vertical writes its ImpactScore history, dated on the Paris day: one line per product
     * of the cohort with the score, position and rated count of the product, and the scale of the run.
     */
    @Test
    void batchWritesTheImpactScoreHistoryOfTheVertical(@TempDir Path folder) throws Exception {
        VerticalConfig vertical = realVerticals().filter(v -> "tv".equals(v.getId())).findFirst().orElseThrow();
        withV2(vertical, threshold -> {
            List<Product> products = batchProducts(vertical);
            ProductRepository repository = mock(ProductRepository.class);
            when(repository.getProductsMatchingVerticalId(vertical)).thenReturn(products.stream());
            BatchService batch = batchService(vertical, folder.resolve("logs"), repository);
            // 23:30 UTC on 31/12 is already 01/01 in Paris
            batch.setImpactScoreHistoryWriter(new ImpactScoreHistoryWriter(folder.resolve("history"), "v1.2.3", "abc1234",
                    Clock.fixed(Instant.parse("2026-12-31T23:30:00Z"), ZoneOffset.UTC)));

            batch.batch(vertical);

            verify(repository, atLeastOnce()).addToFullindexationQueue(anyCollection());
            Path scores = folder.resolve("history/tv/2027-01-01.csv.gz");
            Path scale = folder.resolve("history/tv/2027-01-01.scale.json");
            assertThat(scores).isRegularFile();
            assertThat(scale).isRegularFile();

            List<String> lines;
            try (InputStream in = new GZIPInputStream(Files.newInputStream(scores))) {
                lines = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
            }
            assertThat(lines.getFirst()).isEqualTo("gtin,status,notRatedReason,score,position,ratedCount,coverage,"
                    + "methodologyVersion,methodologyRevision,scaleId,modelGroup");
            Map<String, String[]> rows = new TreeMap<>();
            lines.stream().skip(1).forEach(line -> rows.put(line.split(",", -1)[0], line.split(",", -1)));
            assertThat(rows).hasSize(products.size());

            JsonNode json = tools.jackson.databind.json.JsonMapper.builder().build().readTree(scale.toFile());
            String scaleId = json.get("scaleId").asString();
            assertThat(scaleId).hasSize(8);
            assertThat(json.get("applicationVersion").asString()).isEqualTo("v1.2.3");
            assertThat(json.get("methodologyRevision").asString())
                    .isEqualTo(vertical.getImpactScoreConfig().getMethodologyRevision());
            assertThat(json.get("medianScore").isNumber()).isTrue();
            Set<String> criteria = new TreeSet<>(json.get("criteria").propertyNames());
            assertThat(criteria).isEqualTo(vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet());
            for (String criterion : criteria) {
                JsonNode applied = json.get("criteria").get(criterion);
                assertThat(applied.get("method").isNull()).as("method of %s", criterion).isFalse();
                assertThat(applied.get("p25Relative").asDouble()).as("p25 of %s", criterion).isBetween(0.0, 5.0);
            }

            long rated = 0;
            for (Product product : products) {
                String[] row = rows.get(product.gtin());
                assertThat(row).as("line of %s", product.getId()).hasSize(11);
                assertThat(row[9]).isEqualTo(scaleId);
                assertThat(row[10]).as("modelGroup, GOU-5603").isEmpty();
                if (product.isExcluded()) {
                    assertThat(row[1]).isEqualTo("EXCLUDED");
                    assertThat(row[2]).isEqualTo("NO_OFFER_IN_FRANCE|REFURBISHED");
                    assertThat(row[3]).isEmpty();
                    continue;
                }
                ImpactScoreMeta meta = product.getImpactScoreMeta();
                assertThat(row[1]).isEqualTo(meta.getStatus());
                assertThat(row[7]).isEqualTo("2");
                assertThat(row[8]).isEqualTo(meta.getMethodologyRevision());
                if (!ImpactScoreMeta.Status.RATED.name().equals(meta.getStatus())) {
                    assertThat(row[2]).isEqualTo(meta.getNotRatedReason());
                    assertThat(row[3]).isEmpty();
                    assertThat(row[4]).isEmpty();
                    continue;
                }
                rated++;
                assertThat(Double.parseDouble(row[3])).as("score of %s", product.getId())
                        .isCloseTo(product.ecoscore().getRelativ().getValue() * 4.0, within(1e-4));
                assertThat(Long.parseLong(row[4])).isEqualTo(product.getRanking().getGlobalPosition());
                assertThat(Long.parseLong(row[5])).isEqualTo(product.getRanking().getGlobalCount());
                assertThat(Double.parseDouble(row[6])).isCloseTo(meta.getRealWeightCoverage(), within(1e-4));
            }
            assertThat(rated).isEqualTo(PRODUCT_COUNT);
            assertThat(rows.values()).extracting(row -> row[1]).contains("NOT_RATED", "EXCLUDED");
            assertThat(json.get("ratedCount").asLong()).isEqualTo(rated);
            assertThat(json.get("cohortCount").asInt()).isEqualTo(products.size());
        });
    }

    /**
     * GOU-5912: products without offers, rated by an older method, leave the scoring with the score, status and revision
     * of their twins of the cohort, which carry the same attributes, and without any rank.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void productsOutsideTheCohortGetTheScoreOfTheirTwinsWithoutRank(VerticalConfig vertical, @TempDir Path logs)
            throws Exception {
        withV2(vertical, threshold -> {
            List<Product> cohort = branded(v2Products(vertical, threshold, new TreeMap<>()));
            List<Product> outside = branded(ratedByAnOlderMethod(v2Products(vertical, threshold, new TreeMap<>())));
            ScoringBatchedAggregator aggregator =
                    aggregationFacadeService(logs, brandServiceWithTwoScores()).getScoringAggregator();

            aggregator.score(cohort, vertical);
            aggregator.scoreOutsideCohort(outside, vertical);

            for (int i = 0; i < cohort.size(); i++) {
                Product twin = cohort.get(i);
                Product product = outside.get(i);
                assertThat(values(product)).as("scores of %s", product.getId()).isEqualTo(values(twin));
                assertThat(product.getScores().values()).as("ranks of %s", product.getId())
                        .allSatisfy(score -> assertThat(score.getRanking()).isNull());
                assertThat(product.getRanking().getGlobalPosition()).isZero();
                assertThat(product.getRanking().getGlobalCount()).isZero();

                ImpactScoreMeta meta = product.getImpactScoreMeta();
                assertThat(meta.getMethodologyRevision())
                        .isEqualTo(vertical.getImpactScoreConfig().getMethodologyRevision()).isNotEqualTo("old");
                assertThat(meta.getStatus()).isEqualTo(twin.getImpactScoreMeta().getStatus());
                assertThat(meta.getNotRatedReason()).isEqualTo(twin.getImpactScoreMeta().getNotRatedReason());
                assertThat(meta.getRealWeightCoverage()).isEqualTo(twin.getImpactScoreMeta().getRealWeightCoverage());
            }
            assertThat(outside).extracting(product -> product.ecoscore() != null).contains(true, false);
        });
    }

    /**
     * GOU-5912: whatever the products without offers rescored afterwards, extreme values included, every product of the
     * cohort is written the same (scores, bounds, means, ranks) and the scales of the day are the same.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("realVerticals")
    void productsOutsideTheCohortChangeNothingInTheCohort(VerticalConfig vertical, @TempDir Path logs) throws Exception {
        assertOutsideChangesNoCohort(vertical, products(vertical), products(vertical), logs);
        withV2(vertical, threshold -> assertOutsideChangesNoCohort(vertical,
                v2Products(vertical, threshold, new TreeMap<>()), v2Products(vertical, threshold, new TreeMap<>()), logs));
    }

    private static void assertOutsideChangesNoCohort(VerticalConfig vertical, List<Product> alone, List<Product> cohort,
            Path logs) throws Exception {
        List<Product> outside = ratedByAnOlderMethod(products(vertical));
        outside.forEach(product -> product.getAttributes().getIndexed().replaceAll((key, attribute) -> {
            AttributeConfig config = vertical.getAttributesConfig().getAttributeConfigByKey(key);
            return config != null && AttributeType.NUMERIC.equals(config.getFilteringType())
                    ? new IndexedAttribute(key, value(config, 400 + product.getId().intValue() % 10)) : attribute;
        }));
        VerticalsConfigService configs = mock(VerticalsConfigService.class);
        when(configs.getConfigByIdOrDefault(vertical.getId())).thenReturn(vertical);
        AggregationFacadeService facade = aggregationFacadeService(logs, mock(BrandService.class),
                mock(ProductRepository.class), configs);

        Map<String, AppliedScale> scalesAlone = facade.score(vertical, new LinkedHashSet<>(alone), Set.of());
        Map<String, AppliedScale> scales = facade.score(vertical, new LinkedHashSet<>(cohort),
                new LinkedHashSet<>(outside));

        assertThat(scales).isEqualTo(scalesAlone);
        SerialisationService json = new SerialisationService();
        for (int i = 0; i < cohort.size(); i++) {
            alone.get(i).getImpactScoreMeta().setScoredAt(0);
            cohort.get(i).getImpactScoreMeta().setScoredAt(0);
            assertThat(json.jsonMapper().readTree(json.toJson(cohort.get(i)))).as("product %s", cohort.get(i).getId())
                    .isEqualTo(json.jsonMapper().readTree(json.toJson(alone.get(i))));
        }
    }

    /** GOU-5912: a whole batch indexes the product without offers with the current revision, score and no rank. */
    @Test
    void batchRescoresTheRatedProductWithoutOffers(@TempDir Path folder) throws Exception {
        VerticalConfig vertical = realVerticals().filter(v -> "oven".equals(v.getId())).findFirst().orElseThrow();
        withV2(vertical, threshold -> {
            List<Product> products = batchProducts(vertical);
            Product twin = products.getFirst();
            Product withoutOffers = ratedByAnOlderMethod(products(vertical)).getFirst();
            withoutOffers.setVertical(vertical.getId());
            withoutOffers.setOffersCount(0);
            products.add(withoutOffers);
            ProductRepository repository = mock(ProductRepository.class);
            when(repository.getProductsMatchingVerticalId(vertical)).thenReturn(products.stream());

            batchService(vertical, folder.resolve("logs"), repository).batch(vertical);

            verify(repository, atLeastOnce()).addToFullindexationQueue(anyCollection());
            assertThat(withoutOffers.ecoscore().getValue()).isEqualTo(twin.ecoscore().getValue()).isNotEqualTo(18.4);
            assertThat(withoutOffers.ecoscore().getRanking()).isNull();
            assertThat(withoutOffers.getRanking().getGlobalPosition()).isZero();
            assertThat(withoutOffers.getImpactScoreMeta().getMethodologyRevision())
                    .isEqualTo(vertical.getImpactScoreConfig().getMethodologyRevision());
            assertThat(twin.getRanking().getGlobalCount()).isEqualTo(PRODUCT_COUNT);
        });
    }

    /** The products with other ids, and the score, rank and assessment an older method left on them. */
    private static List<Product> ratedByAnOlderMethod(List<Product> products) {
        products.forEach(product -> {
            product.setId(product.getId() + 10_000L);
            Score impactScore = new Score("ECOSCORE", 18.4);
            impactScore.setRanking(3);
            product.getScores().put("ECOSCORE", impactScore);
            Score retired = new Score("RETIRED_CRITERION", 2.0);
            product.getScores().put(retired.getName(), retired);
            ImpactScoreMeta meta = new ImpactScoreMeta();
            meta.setStatus(ImpactScoreMeta.Status.RATED.name());
            meta.setMethodologyRevision("old");
            product.setImpactScoreMeta(meta);
            product.getRanking().setGlobalPosition(7);
            product.getRanking().setGlobalCount(50);
        });
        return products;
    }

    private static List<Product> branded(List<Product> products) {
        products.forEach(product -> product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "ACME"));
        return products;
    }

    /** The value, normalised value and cohort statistics of each score. */
    private static Map<String, String> values(Product product) {
        Map<String, String> values = new TreeMap<>();
        product.getScores().forEach((name, score) -> values.put(name, score.getValue() + " " + score.getVirtual() + " "
                + statistics(score.getAbsolute()) + " " + statistics(score.getRelativ())));
        return values;
    }

    private static String statistics(Cardinality cardinality) {
        return cardinality == null ? "none" : "%s [%s, %s] avg %s".formatted(cardinality.getValue(),
                cardinality.getMin(), cardinality.getMax(), cardinality.getAvg());
    }

    /** GOU-5818: a history folder that cannot be written is logged and the batch still indexes the vertical. */
    @Test
    void anUnwritableHistoryFolderNeverStopsTheBatch(@TempDir Path folder) throws Exception {
        VerticalConfig vertical = realVerticals().filter(v -> "tv".equals(v.getId())).findFirst().orElseThrow();
        withV2(vertical, threshold -> {
            ProductRepository repository = mock(ProductRepository.class);
            when(repository.getProductsMatchingVerticalId(vertical)).thenReturn(batchProducts(vertical).stream());
            BatchService batch = batchService(vertical, folder.resolve("logs"), repository);
            // A regular file where the folder should be: nothing can be created below it
            Path notAFolder = Files.createFile(folder.resolve("history"));
            batch.setImpactScoreHistoryWriter(new ImpactScoreHistoryWriter(notAFolder, null, null, Clock.systemUTC()));

            batch.batch(vertical);

            verify(repository, atLeastOnce()).addToFullindexationQueue(anyCollection());
            assertThat(notAFolder).isRegularFile().isEmptyFile();
        });
    }

    /** The nine rated verticals started in version 3, each with its provisional scale. */
    static Stream<VerticalConfig> version3Verticals() throws Exception {
        List<String> ids = realVerticals().map(VerticalConfig::getId).filter(id -> ImpactScoreRealVerticalsTest.class
                .getResource("/verticals/impactscores/scales/" + id + ".v3.yml") != null).toList();
        assertThat(ids).hasSize(9);
        VerticalsConfigService service = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver(),
                ids.stream().map(id -> id + ":3").collect(java.util.stream.Collectors.joining(",")), Set.of(), Set.of(), true);
        return ids.stream().map(service::getConfigById);
    }

    /**
     * GOU-5820: a vertical started in version 3, from its shipped block and scale to the history of the day. The score is
     * the published formula on known values and low values; a criterion that does not apply leaves it; an excluded
     * product and one below the thresholds have none; a second batch gives the same scores.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("version3Verticals")
    void version3RatesAVerticalFromItsFrozenScale(VerticalConfig vertical, @TempDir Path folder) throws Exception {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        assertThat(config.isV3Active()).isTrue();
        Map<String, Double> weights = new TreeMap<>(config.activeCriteriasPonderation());
        List<Product> products = v3Products(vertical);
        ProductRepository repository = mock(ProductRepository.class);
        when(repository.getProductsMatchingVerticalId(vertical)).thenAnswer(call -> products.stream());
        BatchService batch = batchService(vertical, folder.resolve("logs"), repository);
        batch.setImpactScoreHistoryWriter(new ImpactScoreHistoryWriter(folder.resolve("history"), null, null,
                Clock.fixed(Instant.parse("2027-01-15T10:00:00Z"), ZoneOffset.UTC)));

        batch.batch(vertical);

        int rated = 0;
        Set<String> unknown = new TreeSet<>();
        for (Product product : products) {
            if (product.getId() == V3_EXCLUDED) {
                assertThat(product.ecoscore()).as("excluded").isNull();
                assertThat(product.getImpactScoreMeta()).as("excluded: the former assessment is cleared").isNull();
                continue;
            }
            ImpactScoreMeta meta = product.getImpactScoreMeta();
            assertThat(meta.getMethodologyVersion()).isEqualTo(3);
            assertThat(meta.getMethodologyRevision()).isEqualTo(config.getMethodologyRevision());
            ImpactScoreMeta.NotRatedReason predicted = ImpactScoreCoverage.notRatedReasonFromAttributes(product, vertical);
            assertThat(predicted == null ? null : predicted.name()).as("read by the exclusion before any score")
                    .isEqualTo(meta.getNotRatedReason());
            if (product.getId() == V3_ONE_CRITERION) {
                assertThat(product.ecoscore()).as("one known criterion").isNull();
                assertThat(meta.getStatus()).isEqualTo(ImpactScoreMeta.Status.NOT_RATED.name());
                continue;
            }
            double total = 0;
            double known = 0;
            double sum = 0;
            for (Map.Entry<String, Double> weight : weights.entrySet()) {
                String criterion = weight.getKey();
                Score score = product.getScores().get(criterion);
                if (product.getId() == V3_OTHER_TYPE && config.isNotApplicable(criterion, product)) {
                    assertThat(score).as("%s does not apply, although declared", criterion).isNull();
                    continue;
                }
                total += weight.getValue();
                if (score == null) {
                    unknown.add(criterion);
                    sum += weight.getValue() * config.getScale().getCriteria().get(criterion).getLowValue();
                } else {
                    known += weight.getValue();
                    sum += weight.getValue() * score.getRelativ().getValue();
                    assertThat(config.relative(vertical.getAttributesConfig().getAttributeConfigByKey(criterion), score.getValue()))
                            .as("%s, the note a reader finds again", criterion).isEqualTo(score.getRelativ().getValue());
                }
            }
            assertThat(meta.getRealWeightCoverage()).isCloseTo(known / total, within(1e-9));
            if (known / total < config.minRealWeightCoverage()) {
                // Without its heaviest criterion: the low value does not make it rated
                assertThat(product.ecoscore()).as("below the threshold, product %s", product.getId()).isNull();
                assertThat(meta.getNotRatedReason()).isEqualTo(ImpactScoreMeta.NotRatedReason.LOW_COVERAGE.name());
                continue;
            }
            rated++;
            assertThat(product.ecoscore()).as("ImpactScore of product %s", product.getId()).isNotNull();
            assertThat(product.ecoscore().getValue()).as("ImpactScore of product %s", product.getId())
                    .isCloseTo(4.0 * sum / total, within(1e-9));
            assertThat(ImpactScoreBreakdown.ofStored(product, config))
                    .as("the batch stores what a reader needs to explain product %s", product.getId()).isPresent();
            assertThat(product.ecoscore().getMetadatas())
                    .containsExactly(Map.entry("scaleRevision", config.getScaleRevision()));
        }
        assertThat(rated).as("the three complete products and at least one with an unknown criterion").isGreaterThan(3);
        // CLASSE_ENERGY_HDR of a television among them: unknown, never "not applicable" nor the best value
        assertThat(unknown).as("each criterion is unknown on one product").containsExactlyElementsOf(weights.keySet());
        assertThat(products.stream().anyMatch(p -> p.getId() == V3_OTHER_TYPE))
                .isEqualTo("air-conditioner".equals(vertical.getId()));

        JsonNode scale = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(folder.resolve("history/" + vertical.getId() + "/2027-01-15.scale.json").toFile());
        assertThat(scale.get("scaleId").asString()).isEqualTo(config.getScaleRevision());
        assertThat(scale.get("methodologyRevision").asString()).isEqualTo(config.getMethodologyRevision());
        weights.keySet().forEach(criterion -> {
            ImpactScoreScale.Criterion frozen = config.getScale().getCriteria().get(criterion);
            JsonNode applied = scale.get("criteria").get(criterion);
            // scaleRevision hashes the bounds, not the method: version 3 has only one
            assertThat(applied.get("method").asString()).as(criterion).isEqualTo("MINMAX_FIXED");
            assertThat(applied.get("lowerBound").asDouble()).as(criterion).isEqualTo(frozen.getMin());
            assertThat(applied.get("upperBound").asDouble()).as(criterion).isEqualTo(frozen.getMax());
            assertThat(applied.get("lowValue").asDouble()).as(criterion).isEqualTo(frozen.getLowValue());
        });

        List<String> first = v3Notes(products, vertical);
        batch.batch(vertical);
        assertThat(v3Notes(products, vertical)).as("a second batch").isEqualTo(first);

        // An EPREL completion run outside the batch changes the type, not the score
        products.stream().filter(product -> product.getId() == V3_OTHER_TYPE).forEach(product -> {
            assertThat(ImpactScoreBreakdown.ofStored(product, config)).isPresent();
            product.getAttributes().getAll().get("DUCTEDTYPE").setValue("SINGLE_DUCT");
            assertThat(ImpactScoreBreakdown.ofStored(product, config)).as("the detail is no longer the one of the score")
                    .isEmpty();
        });
    }

    /** GOU-5820: with a frozen scale, neither an extreme product nor a missing one changes the score of the others. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("version3Verticals")
    void aProductMoreOrLessChangesNoOtherScoreInVersion3(VerticalConfig vertical, @TempDir Path logs) throws Exception {
        List<Product> cohort = v3Products(vertical);
        assertThat(scaleIdOfTheDay(vertical, cohort, logs, 15)).isEqualTo(vertical.getImpactScoreConfig().getScaleRevision());
        List<String> expected = v3Notes(cohort, vertical);

        List<Product> more = v3Products(vertical);
        Product extreme = new Product(9999L);
        vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet()
                .forEach(criterion -> giveValue(extreme, vertical, criterion, 400));
        more.add(extreme);
        assertThat(scaleIdOfTheDay(vertical, more, logs, 16)).as("same scale the day a product enters")
                .isEqualTo(vertical.getImpactScoreConfig().getScaleRevision());
        assertThat(extreme.ecoscore()).as("rated between the frozen bounds").isNotNull();
        assertThat(extreme.ecoscore().getValue()).isBetween(0.0, 20.0);
        assertThat(v3Notes(more.subList(0, more.size() - 1), vertical)).as("one extreme product more").isEqualTo(expected);

        List<Product> less = new ArrayList<>(v3Products(vertical));
        less.removeFirst();
        assertThat(scaleIdOfTheDay(vertical, less, logs, 17)).as("same scale the day a product leaves")
                .isEqualTo(vertical.getImpactScoreConfig().getScaleRevision());
        assertThat(v3Notes(less, vertical)).as("one product less").isEqualTo(expected.subList(1, expected.size()));
    }

    /** Scores a cohort, writes its history of January {@code day} and reads the {@code scaleId} of the scale file. */
    private static String scaleIdOfTheDay(VerticalConfig vertical, List<Product> cohort, Path folder, int day)
            throws Exception {
        Map<String, AppliedScale> scales = aggregationFacadeService(folder).getScoringAggregator().score(cohort, vertical);
        new ImpactScoreHistoryWriter(folder.resolve("history"), null, null,
                Clock.fixed(Instant.parse("2027-01-" + day + "T10:00:00Z"), ZoneOffset.UTC)).write(vertical, cohort, scales,
                ImpactScoreModels.NONE);
        return JsonMapper.builder().build()
                .readTree(folder.resolve("history/" + vertical.getId() + "/2027-01-" + day + ".scale.json").toFile())
                .get("scaleId").asString();
    }

    /**
     * GOU-5820: a vertical of {@code impactscore.score-without-offers-verticals}. A product without offers that holds no
     * score gets the criteria, the score and the assessment of the same product with offers, the statistics of the cohort
     * and no rank. Nothing else changes: neither the cohort, nor the rated products without offers (GOU-5912), nor the
     * history and the snapshot, nor what the batch reads and writes.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("version3Verticals")
    void theProductsWithoutOffersAreScoredOutOfTheRanking(VerticalConfig vertical, @TempDir Path folder) throws Exception {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        SerialisationService json = new SerialisationService();
        BatchRun off = batchWithoutOffers(vertical, v3Products(vertical), folder.resolve("off"));
        config.setScoredWithoutOffers(true);
        BatchRun on = batchWithoutOffers(vertical, v3Products(vertical), folder.resolve("on"));

        for (int i = 0; i < off.cohort().size(); i++) {
            assertSameContent("a product with offers", stored(on.cohort().get(i)), stored(off.cohort().get(i)));
        }
        assertThat(on.cohort()).hasSameSizeAs(off.cohort());
        assertThat(v3Notes(on.cohort(), vertical)).as("their scores, to the last digit")
                .isEqualTo(v3Notes(off.cohort(), vertical));
        assertSameContent("the history and the scale of the day", on.history(), off.history());
        assertSameContent("the snapshot of the month", on.snapshot(), off.snapshot());
        assertThat(on.repositoryCalls()).as("the batch reads and writes nothing more").isEqualTo(off.repositoryCalls());
        assertThat(stored(on.elsewhere())).as("a product moved to another vertical")
                .isEqualTo(stored(off.elsewhere()));
        for (int i = 0; i < off.rated().size(); i++) {
            assertSameContent("a rated product without offers", stored(on.rated().get(i)), stored(off.rated().get(i)));
        }
        assertThat(off.rated().getFirst().ecoscore().getValue()).as("rescored without the setting")
                .isEqualTo(off.cohort().getFirst().ecoscore().getValue());

        Map<Long, Product> twins = on.cohort().stream()
                .collect(java.util.stream.Collectors.toMap(Product::getId, product -> product));
        Set<String> frozen = new TreeSet<>(config.activeCriteriasPonderation().keySet());
        frozen.add(Product.ECOSCORE_NAME);
        String noRanking = json.toJson(new EcoScoreRanking());
        int rated = 0;
        for (int i = 0; i < on.withoutOffers().size(); i++) {
            Product product = on.withoutOffers().get(i);
            Product before = off.withoutOffers().get(i);
            assertThat(json.toJson(product.getRanking())).isEqualTo(noRanking);
            if (product.isExcluded()) {
                assertThat(stored(product)).as("excluded: no score, as without the setting")
                        .isEqualTo(stored(before));
                continue;
            }
            assertThat(before.ecoscore()).as("without the setting, no score").isNull();
            assertThat(before.getImpactScoreMeta().getMethodologyVersion()).isEqualTo(2);

            assertThat(product.getImpactScoreMeta().getMethodologyVersion()).isEqualTo(3);
            assertThat(ImpactScoreBreakdown.ofStored(product, config).isPresent())
                    .as("the score of product %s is explained", product.getId()).isEqualTo(product.ecoscore() != null);
            assertThat(product.getScores().values()).as("no rank").allSatisfy(score -> {
                assertThat(score.getRanking()).isNull();
                assertThat(score.getLowestScoreId()).isNull();
                assertThat(score.getHighestScoreId()).isNull();
            });
            // Out of the frozen scale: the stored score stays, a composite of the former criteria goes
            assertThat(product.getScores().get(DATA_QUALITY).getValue()).isEqualTo(7.0);
            assertThat(vertical.getCompositeScores()).contains("DURABILITY");
            assertThat(product.getScores()).doesNotContainKey("DURABILITY");
            assertThat(product.getScores().keySet()).isSubsetOf(Stream.concat(frozen.stream(), Stream.of(DATA_QUALITY)).toList());

            if (product.getId() == V3_EXTREME) {
                assertThat(product.ecoscore().getValue()).isBetween(0.0, 20.0);
                Score reference = twins.get(3000L).ecoscore();
                assertThat(product.ecoscore().getAbsolute().getMin()).isEqualTo(reference.getAbsolute().getMin());
                assertThat(product.ecoscore().getAbsolute().getMax()).isEqualTo(reference.getAbsolute().getMax());
                assertThat(product.ecoscore().getAbsolute().getCount()).isEqualTo(reference.getAbsolute().getCount());
                continue;
            }
            Product twin = twins.get(product.getId() - V3_WITHOUT_OFFERS);
            assertThat(json.toJson(product.getImpactScoreMeta())).as("assessment of %s", product.getId())
                    .isEqualTo(json.toJson(twin.getImpactScoreMeta()));
            for (String name : frozen) {
                Score score = product.getScores().get(name);
                Score reference = twin.getScores().get(name);
                assertThat(score == null).as("%s of %s", name, product.getId()).isEqualTo(reference == null);
                if (score != null) {
                    // The value of the product and the count, minimum, maximum and average of the cohort
                    assertThat(json.toJson(score.getAbsolute())).as("%s of %s", name, product.getId())
                            .isEqualTo(json.toJson(reference.getAbsolute()));
                    assertThat(json.toJson(score.getRelativ())).as("%s of %s", name, product.getId())
                            .isEqualTo(json.toJson(reference.getRelativ()));
                    assertThat(score.getValue()).isEqualTo(reference.getValue());
                    assertThat(score.getMetadatas()).isEqualTo(reference.getMetadatas());
                }
            }
            rated += product.ecoscore() == null ? 0 : 1;

            product.setScores(new java.util.HashMap<>(before.getScores()));
            product.setImpactScoreMeta(before.getImpactScoreMeta());
            assertThat(stored(product)).as("nothing but the scores, the assessment and the ranks")
                    .isEqualTo(stored(before));
        }
        assertThat(rated).isGreaterThan(3);

        // No product with offers in the whole vertical: the same scores, without statistics, for the rated ones too
        BatchRun alone = batchWithoutOffers(vertical, List.of(), folder.resolve("alone"));
        for (Product complete : List.of(alone.withoutOffers().getFirst(), alone.rated().getFirst())) {
            assertThat(complete.ecoscore().getValue()).isEqualTo(twins.get(3000L).ecoscore().getValue());
            assertThat(complete.ecoscore().getAbsolute().getCount()).isZero();
            assertThat(complete.ecoscore().getAbsolute().getMin()).isNull();
            assertThat(json.toJson(complete.getRanking())).isEqualTo(noRanking);
        }
    }

    /** What a batch leaves with and without the setting, {@link #theProductsWithoutOffersAreScoredOutOfTheRanking}. */
    private record BatchRun(List<Product> cohort, List<Product> withoutOffers, List<Product> rated, Product elsewhere,
            String history, String snapshot, List<String> repositoryCalls) {
    }

    /**
     * Batches {@code cohort}, the products of {@link #v3Products} without offers nor ImpactScore and with an extreme one,
     * the same ones rated, and one product moved to another vertical. Each product without offers holds the other scores
     * and the ranks of an older batch in version 2.
     */
    private static BatchRun batchWithoutOffers(VerticalConfig vertical, List<Product> cohort, Path folder)
            throws Exception {
        List<Product> withoutOffers = v3Products(vertical);
        withoutOffers.forEach(product -> product.setId(product.getId() + V3_WITHOUT_OFFERS));
        Product extreme = new Product(V3_EXTREME);
        extreme.setVertical(vertical.getId());
        vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet()
                .forEach(criterion -> giveValue(extreme, vertical, criterion, 400));
        withoutOffers.add(extreme);
        List<Product> rated = v3Products(vertical);
        rated.forEach(product -> product.setId(product.getId() + V3_RATED_WITHOUT_OFFERS));
        Product elsewhere = new Product(V3_EXTREME + 1);
        elsewhere.setVertical("elsewhere");
        List<Product> all = new ArrayList<>(cohort);
        all.addAll(withoutOffers);
        all.addAll(rated);
        all.add(elsewhere);
        for (Product product : all.subList(cohort.size(), all.size())) {
            product.setOffersCount(0);
            for (String name : List.of(Product.ECOSCORE_NAME, DATA_QUALITY, "DURABILITY")) {
                if (Product.ECOSCORE_NAME.equals(name) && withoutOffers.contains(product)) {
                    continue;
                }
                Score score = new Score(name, Product.ECOSCORE_NAME.equals(name) ? 19.0 : 7.0);
                score.setRanking(12);
                score.setHighestScoreId(1L);
                product.getScores().put(name, score);
            }
            product.getRanking().setGlobalPosition(3);
            product.getRanking().setGlobalCount(12);
            ImpactScoreMeta meta = new ImpactScoreMeta();
            meta.setMethodologyVersion(2);
            product.setImpactScoreMeta(meta);
        }

        ProductRepository repository = mock(ProductRepository.class);
        when(repository.getProductsMatchingVerticalId(vertical)).thenAnswer(call -> all.stream());
        BatchService batch = batchService(vertical, folder.resolve("logs"), repository);
        batch.setImpactScoreHistoryWriter(new ImpactScoreHistoryWriter(folder.resolve("history"), null, null,
                Clock.fixed(Instant.parse("2027-01-15T10:00:00Z"), ZoneOffset.UTC)));
        ImpactScoreSnapshotRepository snapshots = mock(ImpactScoreSnapshotRepository.class);
        batch.setImpactScoreSnapshotRepository(snapshots);

        batch.batch(vertical);

        SerialisationService json = new SerialisationService();
        all.stream().filter(product -> product.getImpactScoreMeta() != null)
                .forEach(product -> product.getImpactScoreMeta().setScoredAt(0));
        ArgumentCaptor<ImpactScoreSnapshot> snapshot = ArgumentCaptor.forClass(ImpactScoreSnapshot.class);
        verify(snapshots).save(snapshot.capture());
        String history;
        try (InputStream in = new GZIPInputStream(
                Files.newInputStream(folder.resolve("history/" + vertical.getId() + "/2027-01-15.csv.gz")))) {
            history = new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    + Files.readString(folder.resolve("history/" + vertical.getId() + "/2027-01-15.scale.json"));
        }
        return new BatchRun(cohort, withoutOffers, rated, elsewhere, history,
                json.toJson(snapshot.getValue()).replaceAll("\"[a-zA-Z]*At\":\\d+", ""),
                org.mockito.Mockito.mockingDetails(repository).getInvocations().stream()
                        .map(call -> call.getMethod().getName() + call.getArguments().length
                                + (call.getArguments().length == 1 && call.getArgument(0) instanceof java.util.Collection<?> page
                                        ? " " + page.size() : ""))
                        .toList());
    }

    /** The whole product, or a part of it, as the batch queues it for indexation, whatever the order of its maps. */
    private static String stored(Object product) {
        JsonMapper json = JsonMapper.builder()
                .enable(tools.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();
        try {
            return json.writeValueAsString(json.readValue(new SerialisationService().toJson(product), Object.class));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Same text and same decimal numbers. The batch sums over a set of products, whose order changes from one run to the
     * next: only the last digits of a sum, an average or a deviation may differ.
     */
    private static void assertSameContent(String what, String actual, String expected) {
        java.util.regex.Pattern decimal = java.util.regex.Pattern.compile("-?\\d+\\.\\d+(E-?\\d+)?");
        assertThat(decimal.matcher(actual).replaceAll("#")).as(what).isEqualTo(decimal.matcher(expected).replaceAll("#"));
        double[] numbers = decimal.matcher(expected).results().mapToDouble(number -> Double.parseDouble(number.group())).toArray();
        double[] actuals = decimal.matcher(actual).results().mapToDouble(number -> Double.parseDouble(number.group())).toArray();
        for (int i = 0; i < numbers.length; i++) {
            assertThat(actuals[i]).as(what)
                    .isCloseTo(numbers[i], org.assertj.core.data.Offset.offset(1e-9 * Math.max(1, Math.abs(numbers[i]))));
        }
    }

    /**
     * GOU-5912 and GOU-5820: a vertical goes from version 2 to version 3 and back, with a batch after each switch. A rated
     * product without offers gets the score of its twin with offers each time, without a rank; the batch gives nothing to
     * one that holds no score, except with {@code impactscore.score-without-offers-verticals}. Before the batch,
     * both keep their score of version 2 under version 3, and neither keeps its score of version 3 under version 2.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("version3Verticals")
    void aRatedProductWithoutOffersFollowsTheVersionOfItsVertical(VerticalConfig vertical, @TempDir Path logs)
            throws Exception {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        List<Product> offered = v3Products(vertical);
        List<Product> withoutOffers = ratedByAnOlderMethod(v3Products(vertical));
        withoutOffers.forEach(product -> product.setOffersCount(0));
        List<Product> all = Stream.concat(offered.stream(), withoutOffers.stream()).toList();
        ProductRepository repository = mock(ProductRepository.class);
        when(repository.getProductsMatchingVerticalId(vertical)).thenAnswer(call -> all.stream());
        BatchService batch = batchService(vertical, logs, repository);

        for (int version : List.of(2, 3, 2)) {
            List<Boolean> rated = withoutOffers.stream().map(product -> product.ecoscore() != null).toList();
            boolean firstRun = withoutOffers.getFirst().getImpactScoreMeta().getMethodologyVersion() == null;
            config.setMethodologyVersionOverride(version);
            if (!firstRun) {
                assertThat(ImpactScoreConfig.isCurrentMethodology(config, offered.getFirst())).isEqualTo(version == 3);
                assertThat(ImpactScoreConfig.isCurrentMethodology(config, withoutOffers.getFirst()))
                        .isEqualTo(version == 3);
            }

            batch.batch(vertical);

            int scored = 0;
            for (int i = 0; i < offered.size(); i++) {
                Product product = withoutOffers.get(i);
                Product twin = offered.get(i);
                String what = "version %s, product %s".formatted(version, product.getId());
                assertThat(product.getRanking().getGlobalPosition()).as(what).isZero();
                assertThat(product.getScores().values()).as(what)
                        .allSatisfy(score -> assertThat(score.getRanking()).isNull());
                if (twin.isExcluded() || twin.ecoscore() == null || !rated.get(i)) {
                    assertThat(product.ecoscore()).as(what).isNull();
                    continue;
                }
                assertThat(product.ecoscore().getValue()).as(what).isEqualTo(twin.ecoscore().getValue());
                assertThat(product.getImpactScoreMeta().getMethodologyVersion()).as(what).isEqualTo(version);
                assertThat(product.getImpactScoreMeta().getMethodologyRevision()).as(what)
                        .isEqualTo(config.getMethodologyRevision());
                assertThat(ImpactScoreConfig.isCurrentMethodology(config, product)).as(what).isTrue();
                scored++;
            }
            assertThat(scored).as("version %s", version).isGreaterThan(2);
        }

        // With the setting, the first batch scores the others apart, the second one like any rated product
        config.setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V3);
        config.setScoredWithoutOffers(true);
        withoutOffers.forEach(product -> product.getScores().clear());
        for (String run : List.of("first batch", "second batch")) {
            batch.batch(vertical);
            withoutOffers.forEach(product -> {
                assertThat(product.getRanking().getGlobalPosition()).as(run).isZero();
                assertThat(product.getScores().values()).as(run)
                        .allSatisfy(score -> assertThat(score.getRanking()).isNull());
                product.setId(product.getId() - 10_000L);
            });
            assertThat(v3Notes(withoutOffers, vertical)).as(run).isEqualTo(v3Notes(offered, vertical));
            withoutOffers.forEach(product -> product.setId(product.getId() + 10_000L));
        }
    }

    /**
     * GOU-5820 and GOU-5912: a rated product without offers gets in V3 the score it would have with offers, even when no
     * product of the cohort holds its criteria nor has its brand criterion, and no rank.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("version3Verticals")
    void aProductOutsideTheCohortIsScoredOnTheFrozenScaleWhateverTheCohort(VerticalConfig vertical, @TempDir Path logs)
            throws Exception {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        List<Product> offered = branded(v3Products(vertical));
        List<Product> cohort = v3Products(vertical).stream().filter(p -> p.getId() == V3_ONE_CRITERION).toList();
        List<Product> outside = branded(v3Products(vertical));
        outside.forEach(product -> product.getScores().put("ECOSCORE", new Score("ECOSCORE", 18.4)));
        config.setBrandCriteriaEnabled(true);
        AggregationFacadeService scoring = aggregationFacadeService(logs, barometerBrandService(vertical.getId()),
                BrandReliabilityFlag.parse(vertical.getId(), "PROLINE", id -> true));
        scoring.getScoringAggregator().score(offered, vertical);

        ScoringBatchedAggregator aggregator = scoring.getScoringAggregator();
        aggregator.score(cohort, vertical);
        aggregator.scoreOutsideCohort(outside, vertical);

        assertThat(v3Notes(outside, vertical)).isEqualTo(v3Notes(offered, vertical));
        assertThat(outside).extracting(product -> product.ecoscore() != null).contains(true, false);
        assertThat(outside).allSatisfy(product -> assertThat(product.getScores()).containsKey("BRAND_RELIABILITY"));
        assertThat(outside).allSatisfy(product -> {
            assertThat(product.getImpactScoreMeta().getMethodologyVersion()).isEqualTo(3);
            assertThat(product.getScores().values()).allSatisfy(score -> assertThat(score.getRanking()).isNull());
            if (product.ecoscore() != null) {
                assertThat(product.ecoscore().getMetadatas())
                        .containsExactly(Map.entry("scaleRevision", config.getScaleRevision()));
                assertThat(ImpactScoreBreakdown.ofStored(product, config)).as("explained to a reader").isPresent();
            }
        });
    }

    /** The verticals that {@code impactscore.score-by-model-verticals} accepts, in version 3. */
    static Stream<VerticalConfig> modelScoreVerticals() throws Exception {
        List<VerticalConfig> accepted = version3Verticals()
                .filter(vertical -> !Set.of("air-conditioner", "smartphones").contains(vertical.getId())).toList();
        assertThat(accepted).hasSize(7);
        return accepted.stream();
    }

    /**
     * GOU-5878: a model per criterion, whose first page lacks it and whose second page knows everything. In a vertical
     * scored by model, each page gets the score of a page that knows everything, all pages of a model hold one position
     * and count once, and the other products keep their score. The joined view, the attributes and the proof are those
     * of a batch that scores page by page; a second batch changes nothing.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("modelScoreVerticals")
    void thePagesOfOneModelShareOneScoreAndOnePosition(VerticalConfig vertical, @TempDir Path folder) throws Exception {
        List<String> criteria = new ArrayList<>(
                new TreeSet<>(vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet()));
        List<Product> alone = modelsPerCriterion(vertical, criteria);
        List<Product> byModel = modelsPerCriterion(vertical, criteria);

        batchModels(vertical, folder.resolve("alone"), alone, Set.of(), Set.of());
        batchModels(vertical, folder.resolve("by-model"), byModel, Set.of(vertical.getId()), Set.of());

        for (int i = 0; i < alone.size(); i++) {
            assertThat(proof(byModel.get(i))).as("the proof of %s", alone.get(i).getId()).isEqualTo(proof(alone.get(i)));
        }
        Map<Long, Product> on = byId(byModel);
        Map<Long, Product> off = byId(alone);
        double complete = on.get(3000L).ecoscore().getValue();
        assertThat(complete).isEqualTo(off.get(3000L).ecoscore().getValue());
        int changed = 0;
        for (int i = 0; i < criteria.size(); i++) {
            String criterion = criteria.get(i);
            Product without = on.get(MODEL + 10L * i);
            Product knowing = on.get(MODEL + 10L * i + 1);
            assertThat(without.getModelGroup().getGtins()).as(criterion)
                    .containsExactly(without.gtin(), knowing.gtin());
            assertThat(without.ecoscore().getValue()).as("score without %s", criterion).isEqualTo(complete);
            assertThat(knowing.ecoscore().getValue()).as("score with %s", criterion).isEqualTo(complete);
            assertThat(stored(without.getRanking())).as(criterion).isEqualTo(stored(knowing.getRanking()));
            assertThat(without.ecoscore().getRanking()).isEqualTo(knowing.ecoscore().getRanking());
            assertThat(without.getScores().get(criterion).getMetadatas()).as(criterion)
                    .containsEntry(Score.TWIN_GTIN_METADATA, knowing.gtin());
            assertThat(knowing.getScores().values()).allSatisfy(
                    score -> assertThat(score.getMetadatas()).doesNotContainKey(Score.TWIN_GTIN_METADATA));
            assertThat(without.getImpactScoreMeta().getRealWeightCoverage()).isEqualTo(1.0);
            assertThat(ImpactScoreBreakdown.ofStored(without, vertical.getImpactScoreConfig())).isPresent();
            Score alonePage = off.get(without.getId()).ecoscore();
            changed += alonePage == null || !alonePage.getValue().equals(complete) ? 1 : 0;
        }
        assertThat(changed).as("models whose first page has another score, or none, page by page").isGreaterThan(1);

        assertThat(brokenRules(vertical, alone)).as("no check breaks by model only")
                .containsAll(brokenRules(vertical, byModel));

        List<Product> others = byModel.stream().filter(page -> page.getId() < MODEL).toList();
        assertThat(v3Notes(others, vertical)).isEqualTo(
                v3Notes(alone.stream().filter(page -> page.getId() < MODEL).toList(), vertical));
        int counted = (int) others.stream().filter(page -> page.ecoscore() != null).count() + criteria.size();
        assertThat(on.get(3000L).getRanking().getGlobalCount()).as("each model counts once").isEqualTo(counted);
        assertThat(off.get(3000L).getRanking().getGlobalCount()).as("page by page, each page counts")
                .isEqualTo(alone.stream().filter(page -> page.ecoscore() != null).count()).isGreaterThan(counted);
        assertThat(on.get(3000L).ecoscore().getAbsolute().getCount()).isEqualTo(counted);
        assertThat(byModel).allSatisfy(
                page -> assertThat(page.getRanking().getGlobalPosition()).isLessThanOrEqualTo(counted));

        List<String> first = byModel.stream().map(ImpactScoreRealVerticalsTest::undated).toList();
        batchModels(vertical, folder.resolve("again"), byModel, Set.of(vertical.getId()), Set.of());
        for (int i = 0; i < first.size(); i++) {
            assertSameContent("second batch", undated(byModel.get(i)), first.get(i));
        }

        // Out of the list, or back in version 2, each page has its own score again and no trace of its twin
        batchModels(vertical, folder.resolve("back"), byModel, Set.of(), Set.of());
        assertThat(v3Notes(byModel, vertical)).isEqualTo(v3Notes(alone, vertical));
        assertThat(byModel).allSatisfy(page -> assertThat(page.getScores().values()).allSatisfy(
                score -> assertThat(score.getMetadatas()).doesNotContainKey(Score.TWIN_GTIN_METADATA)));
        vertical.getImpactScoreConfig().setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V2);
        batchModels(vertical, folder.resolve("v2"), alone, Set.of(), Set.of());
        batchModels(vertical, folder.resolve("v2-listed"), byModel, Set.of(vertical.getId()), Set.of());
        for (int i = 0; i < alone.size(); i++) {
            assertSameContent("listed in version 2", undated(byModel.get(i)), undated(alone.get(i)));
        }
    }

    /**
     * GOU-5878: a page without offers gives its values, and the joined view does not. The twin of an offered page keeps
     * from one batch to the next the score it only has thanks to its model, never a rank, and loses it with the model; an
     * excluded page and an unproven one give nothing. Without {@code impactscore.score-without-offers-verticals}, a page
     * without offers that was never rated stays so, and still gives its values.
     */
    @Test
    void aTwinWithoutOffersGivesItsValuesAndNeverEntersTheRanking(@TempDir Path folder) throws Exception {
        VerticalConfig vertical = modelScoreVerticals().filter(v -> "dishwasher".equals(v.getId())).findFirst().orElseThrow();
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        Set<String> all = config.activeCriteriasPonderation().keySet();
        List<Map<Long, Product>> runs = new ArrayList<>();
        for (Set<String> joined : List.of(Set.<String>of(), Set.of(vertical.getId()))) {
            List<Product> pages = new ArrayList<>(v3Products(vertical));
            // Offered, without its warranty nor its noise: known by a page without offers never rated
            pages.add(modelPage(vertical, 1, 0, "WFQP901418VM", true, without(without(all, "WARRANTY"), "NOISE_LEVEL")));
            pages.add(sourced(sourced(modelPage(vertical, 1, 1, "WFQP901418VM", false, Set.of()), "WARRANTY", "2",
                    "shop-a", "shop-b"), "NOISE_LEVEL", "44", "shop-a"));
            // Only known by an excluded page, then by a page whose titles prove nothing
            pages.add(modelPage(vertical, 2, 0, "KDX4100AXB", true, without(all, "WARRANTY")));
            Product excluded = modelPage(vertical, 2, 1, "KDX4100AXB", true, all);
            excluded.setExcluded(true);
            excluded.setExcludedCauses(new java.util.HashSet<>(Set.of("REFURBISHED")));
            pages.add(excluded);
            pages.add(modelPage(vertical, 3, 0, "RTZ7300GLU", true, without(all, "WARRANTY")));
            Product unproven = modelPage(vertical, 3, 1, "RTZ7300GLU", true, all);
            unproven.setOfferNames(new LinkedHashSet<>(List.of("Lave-vaisselle Hisense")));
            pages.add(unproven);
            // Rated by an older batch, without offers since, and nothing but its warranty left
            pages.add(modelPage(vertical, 4, 0, "MNP5200HQS", true, all));
            Product former = modelPage(vertical, 4, 1, "MNP5200HQS", false, Set.of("WARRANTY"));
            former.getScores().put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, 11.0));
            pages.add(former);
            Map<Long, Product> byId = byId(pages);
            runs.add(byId);
            Product offered = byId.get(MODEL + 10);
            Product twin = byId.get(MODEL + 11);

            List<String> first = null;
            for (String run : List.of("first batch", "second batch")) {
                List<String> lines = batchModels(vertical, folder.resolve(run + joined), pages, Set.of(vertical.getId()), joined);

                assertThat(lines).as(run).contains("Batch of vertical dishwasher : scored again with one value per model, "
                        + "2 models of 4 pages, 0 groups where another order of the pages would join others");
                assertThat(offered.getScores().get("WARRANTY").getValue()).as(run).isEqualTo(2.0);
                assertThat(offered.getScores().get("WARRANTY").getMetadatas()).as(run)
                        .containsEntry(Score.TWIN_GTIN_METADATA, twin.gtin()).containsEntry(Score.TWIN_SOURCE_METADATA, "shop-a")
                        .containsEntry(Attribute2ScoreAggregationService.SCORE_SOURCE_METADATA, "shop-a,shop-b");
                assertThat(offered.getAttributes().getIndexed()).as("no attribute moves").doesNotContainKey("WARRANTY");
                assertThat(twin.ecoscore()).as("%s: never rated, without the setting of the pages without offers", run).isNull();
                for (long alone : List.of(MODEL + 20, MODEL + 30)) {
                    assertThat(byId.get(alone).ecoscore()).as(run).isNotNull();
                    assertThat(byId.get(alone).getScores()).as("%s: unknown, hence the low value", run)
                            .doesNotContainKey("WARRANTY");
                }
                assertThat(byId.get(MODEL + 21).ecoscore()).as("excluded").isNull();
                assertThat(former.ecoscore().getValue()).as("%s: rated by its model alone", run)
                        .isEqualTo(byId.get(MODEL + 40).ecoscore().getValue());
                assertThat(List.of(twin, former)).as(run).allSatisfy(page -> {
                    assertThat(page.getRanking().getGlobalPosition()).isZero();
                    assertThat(page.getScores().values()).allSatisfy(score -> assertThat(score.getRanking()).isNull());
                });
                // The cohort holds no model of two offered pages: the count is the one of the offered rated pages
                assertThat(offered.getRanking().getGlobalCount()).as(run).isEqualTo(pages.stream()
                        .filter(page -> page.getOffersCount() > 0 && page.ecoscore() != null).count());
                assertThat(twin.getModelGroup().getTwins() != null).as("joined view").isEqualTo(!joined.isEmpty());
                assertThat(offered.getModelGroup().getTwinAttributes() == null ? Set.of()
                        : offered.getModelGroup().getTwinAttributes().keySet()).as("joined view, without the warranty")
                        .isEqualTo(joined.isEmpty() ? Set.of() : Set.of("NOISE_LEVEL"));
                assertThat(offered.getScores().get("NOISE_LEVEL").getValue()).as(run).isEqualTo(44.0);
                List<String> scores = pages.stream().map(ImpactScoreRealVerticalsTest::scores).toList();
                assertSameContent(run, String.join("\n", scores), String.join("\n", first == null ? scores : first));
                first = scores;
            }
        }
        // The joined view writes the offers and the attributes of the twins, which the second run found stored
        runs.getFirst().forEach((id, page) -> assertSameContent("joined view, page " + id, scores(runs.getLast().get(id)),
                scores(page)));

        List<Product> pages = new ArrayList<>(runs.getLast().values());
        Product offered = runs.getLast().get(MODEL + 10);
        Product twin = runs.getLast().get(MODEL + 11);
        Product former = runs.getLast().get(MODEL + 41);
        config.setScoredWithoutOffers(true);
        batchModels(vertical, folder.resolve("without-offers"), pages, Set.of(vertical.getId()), Set.of());
        assertThat(twin.ecoscore().getValue()).as("rated with the values of its model").isEqualTo(offered.ecoscore().getValue());
        assertThat(twin.getRanking().getGlobalPosition()).isZero();
        assertThat(twin.getImpactScoreMeta().getRealWeightCoverage()).isEqualTo(1.0);
        config.setScoredWithoutOffers(false);

        // The title of the former page no longer proves anything: its own score at the next batch, here none
        former.setOfferNames(new LinkedHashSet<>(List.of("Lave-vaisselle Hisense")));
        batchModels(vertical, folder.resolve("left"), pages, Set.of(vertical.getId()), Set.of());
        assertNotRated(former, ImpactScoreMeta.NotRatedReason.FEW_CRITERIA);
        assertThat(former.getScores().values()).allSatisfy(
                score -> assertThat(score.getMetadatas()).doesNotContainKey(Score.TWIN_GTIN_METADATA));
    }

    /**
     * GOU-5878: when the whole model no longer knows enough, its page without offers loses its score for good: no batch
     * scores it again. It must then hold what it has alone, and nothing of a model it can leave unnoticed.
     */
    @Test
    void aPageWithoutOffersThatItsModelNoLongerRatesKeepsNothingOfIt(@TempDir Path folder) throws Exception {
        VerticalConfig vertical = modelScoreVerticals().filter(v -> "dishwasher".equals(v.getId())).findFirst().orElseThrow();
        List<Product> pages = new ArrayList<>(v3Products(vertical));
        Product offered = modelPage(vertical, 1, 0, "WFQP901418VM", true,
                vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet());
        Product former = sourced(modelPage(vertical, 1, 1, "WFQP901418VM", false, Set.of()), "WARRANTY", "2", "shop-a");
        former.getScores().put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, 11.0));
        pages.addAll(List.of(offered, former));
        Set<String> byModel = Set.of(vertical.getId());
        batchModels(vertical, folder.resolve("rated"), pages, byModel, Set.of());
        assertThat(former.ecoscore().getValue()).isEqualTo(offered.ecoscore().getValue());

        // EPREL withdraws the record: a noise level is left, and a warranty from a better source
        offered.getAttributes().getIndexed().clear();
        sourced(sourced(offered, "WARRANTY", "1", "eprel"), "NOISE_LEVEL", "44", "shop-a");
        for (String run : List.of("lost", "next")) {
            batchModels(vertical, folder.resolve(run), pages, byModel, Set.of());

            assertThat(offered.getScores().keySet()).as("%s: the offered page is still scored with its model", run)
                    .contains("WARRANTY", "NOISE_LEVEL");
            assertNotRated(offered, ImpactScoreMeta.NotRatedReason.LOW_COVERAGE);
            assertNotRated(former, ImpactScoreMeta.NotRatedReason.FEW_CRITERIA);
            assertThat(former.getScores().get("WARRANTY").getValue()).as("%s: its own warranty", run).isEqualTo(2.0);
            assertThat(former.getScores()).as(run).doesNotContainKey("NOISE_LEVEL");
            assertThat(former.getImpactScoreMeta().getRealCriteria()).as(run).containsExactly("WARRANTY");
            assertThat(former.getScores().values()).as(run).allSatisfy(
                    score -> assertThat(score.getMetadatas()).doesNotContainKey(Score.TWIN_GTIN_METADATA));
        }

        // With an offer it is not rated either, on the values of its model. Then the offer goes, and the setting too
        String alone = scores(former);
        former.setOffersCount(1);
        batchModels(vertical, folder.resolve("offered"), pages, byModel, Set.of());
        assertNotRated(former, ImpactScoreMeta.NotRatedReason.LOW_COVERAGE);
        assertThat(former.getScores().get("NOISE_LEVEL").getMetadatas())
                .containsEntry(Score.TWIN_GTIN_METADATA, offered.gtin());
        former.setOffersCount(0);
        batchModels(vertical, folder.resolve("offer lost"), pages, Set.of(), Set.of());
        assertSameContent("offer lost", scores(former), alone);
    }

    /**
     * GOU-5878: the history of a product gives the share of the ranked models placed behind it, like its page, whether
     * the batch counts pages or models, with ties. The files name the models they count, so a rebuild finds every day
     * again, those written before the setting, with it and after it.
     */
    @Test
    void theHistoryGivesTheShareOfThePageWhetherPagesOrModelsAreCounted(@TempDir Path folder) throws Exception {
        VerticalConfig vertical = modelScoreVerticals().filter(v -> "dishwasher".equals(v.getId())).findFirst().orElseThrow();
        Set<String> all = vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet();
        List<Product> pages = new ArrayList<>();
        // Ten models, from the worst to the best: three pages for the first five, one for the others, a tie
        for (int model = 0; model < 10; model++) {
            int place = model == 7 ? 6 : model;
            for (int page = 0; page < (model < 5 ? 3 : 1); page++) {
                pages.add(sourced(sourced(
                        modelPage(vertical, model, page, "WFQP9" + (char) ('A' + model) + "1418VM", true, all),
                        "NOISE_LEVEL", String.valueOf(56 - place), "shop"),
                        "WATER_CONSUMPTION", String.valueOf(16 - place), "shop"));
            }
        }
        Map<String, ImpactScoreHistory> documents = new TreeMap<>();
        ImpactScoreHistoryRepository index = mock(ImpactScoreHistoryRepository.class);
        doAnswer(call -> {
            List<ImpactScoreHistory> saved = call.getArgument(0);
            saved.forEach(document -> documents.put(document.gtin(), document));
            return null;
        }).when(index).saveAll(any());
        Path files = folder.resolve("history");
        ImpactScoreHistoryIndexer indexer = new ImpactScoreHistoryIndexer(files, index);

        Map<Product, List<List<Long>>> shown = new java.util.IdentityHashMap<>();
        // One point per week: a day without the setting, one with it, then without it again
        for (String day : List.of("2027-02-01", "2027-02-08", "2027-02-15")) {
            boolean byModel = "2027-02-08".equals(day);
            batchModels(vertical, folder.resolve(day), pages, byModel ? Set.of(vertical.getId()) : Set.of(), Set.of(),
                    batch -> {
                        batch.setImpactScoreHistoryWriter(new ImpactScoreHistoryWriter(files, null, null,
                                Clock.fixed(Instant.parse(day + "T12:00:00Z"), ZoneOffset.UTC)));
                        batch.setImpactScoreHistoryIndexer(indexer);
                    });

            List<String> lines = gunzip(files.resolve("dishwasher/" + day + ".csv.gz")).lines().skip(1).toList();
            assertThat(lines).hasSize(20).allSatisfy(line -> {
                long gtin = Long.parseLong(line.substring(0, line.indexOf(',')));
                long model = (gtin - MODEL) / 10;
                assertThat(line.substring(line.lastIndexOf(',') + 1)).as(line)
                        .isEqualTo(byModel && model < 5 ? String.valueOf(MODEL + 10 * model) : "");
            });
            for (Product page : pages) {
                shown.computeIfAbsent(page, key -> new ArrayList<>())
                        .add(List.of(page.ecoscore().getRanking().longValue(), page.getRanking().getGlobalCount()));
                assertThat(documents.get(String.valueOf(page.getId())).points()).as("page %s, %s", page.getId(), day)
                        .extracting(point -> List.of(point.placedAfter(), point.ratedCount()))
                        .isEqualTo(shown.get(page));
            }
            Product seventh = byId(pages).get(MODEL + 60);
            assertThat(shown.get(seventh).getLast()).as("six models worse, five of them with three pages")
                    .isEqualTo(byModel ? List.of(6L, 10L) : List.of(16L, 20L));
        }

        Map<String, ImpactScoreHistory> daily = Map.copyOf(documents);
        documents.clear();
        indexer.rebuild();
        assertThat(documents).isEqualTo(daily);
    }

    /**
     * GOU-5976: a white page and two steel ones, one of them without offers, share their values, one score and one
     * position, and count once; they stay separate pages. Another volume, an unproven title, an excluded page and a pair
     * of the corrections table stay out. The history does not blame the product for the day it enters or leaves.
     */
    @Test
    void twoColoursOfOneModelShareOneScoreAndOnePosition(@TempDir Path folder) throws Exception {
        VerticalConfig vertical = modelScoreVerticals().filter(v -> "refrigerator".equals(v.getId())).findFirst().orElseThrow();
        Set<String> all = vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet();
        Set<String> noWarranty = without(all, "WARRANTY");
        List<Product> pages = new ArrayList<>(v3Products(vertical));
        Product white = titled(modelPage(vertical, 1, 0, "WFQP901418VM", true, without(noWarranty, "NOISE_LEVEL")), "blanc");
        Product steel = titled(modelPage(vertical, 1, 1, "WFQP901418VM", true, noWarranty), "inox");
        Product steelTwin = titled(sourced(modelPage(vertical, 1, 2, "WFQP901418VM", false, Set.of()), "WARRANTY", "5",
                "shop-a"), "inox");
        // Judged first, hence the page the other colours are compared with
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName("second-shop");
        offer.setPrice(410.0);
        offer.setTimeStamp(System.currentTimeMillis());
        white.getPrice().getOffers().add(offer);
        white.setOffersCount(2);
        pages.addAll(List.of(white, steel, steelTwin));
        // Each second page knows the warranty the first one lacks, and must not give it
        List<Product> apart = new ArrayList<>();
        apart.add(titled(modelPage(vertical, 2, 0, "KDX4100AXB", true, noWarranty), "blanc 300 L"));
        pages.add(titled(modelPage(vertical, 2, 1, "KDX4100AXB", true, all), "inox 250 L"));
        apart.add(titled(modelPage(vertical, 3, 0, "RTZ7300GLU", true, noWarranty), "blanc"));
        Product unproven = modelPage(vertical, 3, 1, "RTZ7300GLU", true, all);
        unproven.setOfferNames(new LinkedHashSet<>(List.of("Réfrigérateur Hisense inox")));
        pages.add(unproven);
        apart.add(titled(modelPage(vertical, 4, 0, "MNP5200HQS", true, noWarranty), "blanc"));
        Product excluded = titled(modelPage(vertical, 4, 1, "MNP5200HQS", true, all), "inox");
        excluded.setExcluded(true);
        excluded.setExcludedCauses(new java.util.HashSet<>(Set.of("REFURBISHED")));
        pages.add(excluded);
        // Amica: the model and the two GTINs of the shipped table
        Product amica = titled(modelPage(vertical, 5, 0, "FK2695.2FT", true, noWarranty), "blanc");
        amica.setId(5906006943370L);
        apart.add(amica);
        Product amicaSteel = titled(modelPage(vertical, 5, 1, "FK2695.2FT", true, all), "inox");
        amicaSteel.setId(5906006943363L);
        pages.add(amicaSteel);
        pages.addAll(apart);

        Map<String, ImpactScoreHistory> documents = new TreeMap<>();
        ImpactScoreHistoryRepository index = mock(ImpactScoreHistoryRepository.class);
        doAnswer(call -> {
            List<ImpactScoreHistory> saved = call.getArgument(0);
            saved.forEach(document -> documents.put(document.gtin(), document));
            return null;
        }).when(index).saveAll(any());
        Path files = folder.resolve("history");
        SameProductCorrections table = SameProductCorrectionTable.load(SameProductCorrectionTable.DEFAULT_LOCATION,
                "smartphones"::equals);
        List<String> proofs = null;
        for (String day : List.of("2027-02-01", "2027-02-02", "2027-02-03")) {
            boolean byModel = "2027-02-02".equals(day);
            List<String> lines = batchModels(vertical, folder.resolve(day), pages, Set.of(), Set.of(), batch -> {
                batch.setSameProduct(new SameProductSettings(Set.of(), table, Set.of(),
                        byModel ? Set.of(vertical.getId()) : Set.of()));
                batch.setImpactScoreHistoryWriter(new ImpactScoreHistoryWriter(files, null, null,
                        Clock.fixed(Instant.parse(day + "T12:00:00Z"), ZoneOffset.UTC)));
                batch.setImpactScoreHistoryIndexer(new ImpactScoreHistoryIndexer(files, index));
            });

            assertThat(white.getModelGroup().getConfidence()).isEqualTo(ProductModelGroup.Confidence.CERTAIN);
            assertThat(List.of(steel, steelTwin)).as("three pages, each with its own offers").allSatisfy(page -> {
                assertThat(page.getModelGroup().sameModelInAnotherColor()).hasValue(white.gtin());
                assertThat(page.getModelGroup().getGtins()).containsExactly(page.gtin());
                assertThat(page.getModelGroup().isHead()).isTrue();
            });
            List<String> proof = pages.stream().map(ImpactScoreRealVerticalsTest::proof).toList();
            assertThat(proofs == null ? proof : proofs).as(day).isEqualTo(proof);
            proofs = proof;
            assertThat(apart).as(day).allSatisfy(page -> {
                assertThat(page.ecoscore()).isNotNull();
                assertThat(page.getScores()).doesNotContainKey("WARRANTY");
            });
            long offered = pages.stream().filter(page -> page.getOffersCount() > 0 && page.ecoscore() != null).count();
            assertThat(white.getRanking().getGlobalCount()).as(day).isEqualTo(byModel ? offered - 1 : offered);
            if (!byModel) {
                assertThat(white.ecoscore().getValue()).as(day).isNotEqualTo(steel.ecoscore().getValue());
                continue;
            }
            assertThat(lines).contains("Batch of vertical refrigerator : scored again with one value per model, "
                    + "1 models of 3 pages, 0 groups where another order of the pages would join others");
            assertThat(white.ecoscore().getValue()).isEqualTo(steel.ecoscore().getValue());
            assertThat(stored(white.getRanking())).isEqualTo(stored(steel.getRanking()));
            assertThat(white.getScores().get("NOISE_LEVEL").getMetadatas())
                    .containsEntry(Score.TWIN_GTIN_METADATA, steel.gtin());
            assertThat(List.of(white, steel)).allSatisfy(page -> assertThat(page.getScores().get("WARRANTY").getMetadatas())
                    .containsEntry(Score.TWIN_GTIN_METADATA, steelTwin.gtin()));
        }

        // Entered on the second day, left on the third when the setting was emptied: the data never changed
        for (Product page : List.of(white, steel)) {
            ImpactScoreHistory.Change change = documents.get(page.gtin()).lastChange();
            assertThat(change.date()).isEqualTo("2027-02-03");
            assertThat(change.cause()).isEqualTo(ImpactScoreHistory.Cause.UNKNOWN);
        }
    }

    private static Product titled(Product page, String words) {
        page.setOfferNames(new LinkedHashSet<>(List.of(page.getOfferNames().iterator().next() + " " + words)));
        return page;
    }

    /**
     * GOU-5878: EPREL says one year and a merchant two, then two merchants disagree: one value, one score, and the
     * sources of each page unchanged.
     */
    @Test
    void twoPagesThatDisagreeShareTheValueOfTheBestSource(@TempDir Path folder) throws Exception {
        VerticalConfig vertical = modelScoreVerticals().filter(v -> "dishwasher".equals(v.getId())).findFirst().orElseThrow();
        Set<String> all = vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet();
        List<Product> pages = new ArrayList<>(v3Products(vertical));
        Product merchant = modelPage(vertical, 1, 0, "WFQP901418VM", true, all);
        Product official = modelPage(vertical, 1, 1, "WFQP901418VM", true, all);
        sourced(merchant, "WARRANTY", "2", "shop-a", "shop-b");
        sourced(official, "WARRANTY", "1", "eprel");
        sourced(merchant, "NOISE_LEVEL", "40", "shop-a");
        sourced(official, "NOISE_LEVEL", "44", "shop-c");
        pages.addAll(List.of(merchant, official));

        batchModels(vertical, folder, pages, Set.of(vertical.getId()), Set.of());

        assertThat(merchant.getScores().get("WARRANTY").getValue()).isEqualTo(1.0);
        assertThat(merchant.getScores().get("WARRANTY").getMetadatas())
                .containsEntry(Score.TWIN_GTIN_METADATA, official.gtin()).containsEntry(Score.TWIN_SOURCE_METADATA, "eprel");
        assertThat(official.getScores().get("WARRANTY").getValue()).isEqualTo(1.0);
        assertThat(official.getScores().get("WARRANTY").getMetadatas()).doesNotContainKey(Score.TWIN_GTIN_METADATA);
        assertThat(merchant.getScores().get("NOISE_LEVEL").getValue()).as("tie: the least favourable").isEqualTo(44.0);
        assertThat(merchant.ecoscore().getValue()).isEqualTo(official.ecoscore().getValue());
        assertThat(merchant.getRanking().getGlobalPosition()).isEqualTo(official.getRanking().getGlobalPosition());
        assertThat(merchant.getAttributes().getIndexed().get("WARRANTY").getValue()).isEqualTo("2");
        assertThat(merchant.getAttributes().getIndexed().get("NOISE_LEVEL").getValue()).isEqualTo("40");
    }

    /**
     * GOU-5878: a page without capacity joins the one of the two others that is judged first, elected on the score each
     * page has alone. The shared score never changes that choice, from one batch to the next, not even when the other page
     * comes first: the proof is at each batch the one of a vertical scored page by page.
     */
    @Test
    void theSharedScoreNeverChangesWhichPagesAreJoined(@TempDir Path folder) throws Exception {
        VerticalConfig vertical = modelScoreVerticals().filter(v -> "dishwasher".equals(v.getId())).findFirst().orElseThrow();
        Set<String> all = vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet();
        List<List<Product>> runs = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            List<Product> pages = new ArrayList<>(v3Products(vertical));
            // The lowest GTIN: it would be elected if it had the score of its model
            pages.add(modelPage(vertical, 1, 0, "WFQP901418VM", true, Set.of()));
            pages.add(modelPage(vertical, 1, 1, "WFQP901418VM", true, all));
            pages.add(modelPage(vertical, 1, 2, "WFQP901418VM", true, all));
            pages.get(pages.size() - 2).setOfferNames(new LinkedHashSet<>(List.of("Hisense WFQP901418VM 13 couverts")));
            pages.getLast().setOfferNames(new LinkedHashSet<>(List.of("Hisense WFQP901418VM 14 couverts")));
            runs.add(pages);
        }
        List<Product> alone = runs.getFirst();
        List<Product> byModel = runs.getLast();
        Set<List<String>> joined = new LinkedHashSet<>();
        for (int run = 1; run <= 4; run++) {
            // From the second batch, the page judged first has worse values than the other one
            String gtin = joined.isEmpty() ? null : joined.iterator().next().getLast();
            for (List<Product> pages : runs) {
                pages.stream().filter(page -> page.gtin().equals(gtin)).forEach(
                        page -> sourced(sourced(page, "NOISE_LEVEL", "90", "shop"), "WATER_CONSUMPTION", "90", "shop"));
            }
            batchModels(vertical, folder.resolve("alone" + run), alone, Set.of(), Set.of());
            List<String> lines = batchModels(vertical, folder.resolve("by-model" + run), byModel,
                    Set.of(vertical.getId()), Set.of());

            for (int i = 0; i < alone.size(); i++) {
                assertThat(proof(byModel.get(i))).as("batch %s, page %s", run, alone.get(i).getId())
                        .isEqualTo(proof(alone.get(i)));
            }
            Map<Long, Product> on = byId(byModel);
            Product silent = on.get(MODEL + 10);
            List<String> gtins = silent.getModelGroup().getGtins();
            assertThat(gtins).as("batch %s", run).hasSize(2).contains(silent.gtin());
            joined.add(gtins);
            assertThat(lines).contains("Batch of vertical dishwasher : scored again with one value per model, 1 models of 2 "
                    + "pages, 1 groups where another order of the pages would join others");
            Product other = byModel.stream().filter(page -> page.gtin().equals(gtins.getLast())).findFirst().orElseThrow();
            assertThat(silent.ecoscore().getValue()).isEqualTo(other.ecoscore().getValue());
            assertThat(byId(alone).get(MODEL + 10).ecoscore()).as("it knows nothing alone").isNull();
        }
        assertThat(joined).as("it ends with the values of the other page").hasSize(2);
    }

    /** The cohort of {@link #v3Products} and, for each criterion, the two pages of a model: one lacks it, one is complete. */
    private static List<Product> modelsPerCriterion(VerticalConfig vertical, List<String> criteria) {
        List<Product> pages = new ArrayList<>(v3Products(vertical));
        for (int i = 0; i < criteria.size(); i++) {
            String model = "WFQP9" + (char) ('A' + i) + "1418VM";
            String missing = criteria.get(i);
            Set<String> others = new TreeSet<>(criteria);
            others.removeIf(criterion -> criterion.equals(missing) || vertical.getAttributesConfig()
                    .getAttributeConfigByKey(criterion).getScoreSources().contains(missing));
            pages.add(modelPage(vertical, i, 0, model, true, others));
            pages.add(modelPage(vertical, i, 1, model, true, new TreeSet<>(criteria)));
        }
        return pages;
    }

    /** A page named by its brand and model, whose title proves the model, with the first value of the given criteria. */
    private static Product modelPage(VerticalConfig vertical, int model, int page, String name, boolean offered,
            Set<String> criteria) {
        Product product = new Product(MODEL + 10L * model + page);
        product.setVertical(vertical.getId());
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "HISENSE");
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, name);
        product.setOfferNames(new LinkedHashSet<>(List.of("Hisense " + name)));
        criteria.forEach(criterion -> giveValue(product, vertical, criterion, 0));
        if (offered) {
            AggregatedPrice offer = new AggregatedPrice();
            offer.setDatasourceName("shop");
            offer.setPrice(400.0);
            offer.setTimeStamp(System.currentTimeMillis());
            product.getPrice().getOffers().add(offer);
        }
        product.setOffersCount(offered ? 1 : 0);
        return product;
    }

    private static Product sourced(Product page, String key, String value, String... datasources) {
        IndexedAttribute attribute = new IndexedAttribute(key, value);
        for (String datasource : datasources) {
            SourcedAttribute source = new SourcedAttribute();
            source.setDataSourcename(datasource);
            source.setValue(value);
            attribute.getSource().add(source);
        }
        attribute.setProvenance(new ValueProvenance("eprel".equals(datasources[0]) ? "EPREL" : "MERCHANT", datasources[0],
                null, null, null, null));
        page.getAttributes().getIndexed().put(key, attribute);
        return page;
    }

    private static Set<String> without(Set<String> criteria, String criterion) {
        Set<String> others = new TreeSet<>(criteria);
        others.remove(criterion);
        return others;
    }

    /** One batch of a vertical on these pages; gives back the lines of its timings log. */
    private static List<String> batchModels(VerticalConfig vertical, Path folder, List<Product> pages,
            Set<String> byModel, Set<String> joined) {
        return batchModels(vertical, folder, pages, byModel, joined, batch -> {
        });
    }

    private static List<String> batchModels(VerticalConfig vertical, Path folder, List<Product> pages,
            Set<String> byModel, Set<String> joined, Consumer<BatchService> settings) {
        ProductRepository repository = mock(ProductRepository.class);
        when(repository.getProductsMatchingVerticalId(vertical)).thenAnswer(call -> pages.stream());
        BatchService batch = batchService(vertical, folder, repository);
        batch.setImpactScoreGuard(guard());
        batch.setSameProduct(new SameProductSettings(joined, SameProductCorrections.NONE, Set.of(), byModel));
        settings.accept(batch);
        ch.qos.logback.classic.Logger timings = (ch.qos.logback.classic.Logger) LoggerFactory
                .getLogger(BatchService.TIMINGS_LOGGER);
        ListAppender<ILoggingEvent> lines = new ListAppender<>();
        lines.start();
        ch.qos.logback.classic.Level level = timings.getLevel();
        timings.setLevel(ch.qos.logback.classic.Level.INFO);
        timings.addAppender(lines);
        try {
            batch.batch(vertical);
        } finally {
            timings.detachAppender(lines);
            timings.setLevel(level);
        }
        verify(repository, atLeastOnce()).addToFullindexationQueue(anyCollection());
        return lines.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    private static ImpactScoreBatchGuard guard() {
        return new ImpactScoreBatchGuard(new ImpactScoreGuardProperties(), null, null, ShippedSourceClasses.RESOLVER);
    }

    /** The rules of the real checks that the scored products of a batch break. */
    private static Set<String> brokenRules(VerticalConfig vertical, List<Product> pages) {
        List<Product> scored = pages.stream().filter(page -> !page.isExcluded() && page.getOffersCount() > 0).toList();
        return guard().verify(vertical, scored).violations().stream().map(ImpactScoreBatchGuard.Violation::rule)
                .collect(java.util.stream.Collectors.toSet());
    }

    private static Map<Long, Product> byId(List<Product> pages) {
        Map<Long, Product> byId = new java.util.LinkedHashMap<>();
        pages.forEach(page -> byId.put(page.getId(), page));
        return byId;
    }

    private static String proof(Product page) {
        return stored(page.getModelGroup()) + stored(page.getDuplicateGroup()).replaceAll("\"[a-zA-Z]*At\":\\d+", "")
                + stored(page.getAttributes());
    }

    private static String undated(Product page) {
        return stored(page).replaceAll("\"(timeStamp|[a-zA-Z]*Since|[a-zA-Z]*At)\":\\d+", "");
    }

    private static String scores(Product page) {
        return stored(page.getScores()) + stored(page.getRanking());
    }

    /**
     * ImpactScore of each product and note of its criteria. The ranks depend on the other products, and so do the
     * scores out of the matrix, which no frozen scale covers.
     */
    private static List<String> v3Notes(List<Product> products, VerticalConfig vertical) {
        Set<String> criteria = new TreeSet<>(vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet());
        return products.stream().map(product -> {
            StringBuilder note = new StringBuilder().append(product.getId()).append(' ')
                    .append(product.ecoscore() == null ? null : product.ecoscore().getValue());
            criteria.forEach(criterion -> {
                Score score = product.getScores().get(criterion);
                note.append(' ').append(criterion).append('=').append(score == null ? null : score.getRelativ().getValue());
            });
            return note.toString();
        }).toList();
    }

    /**
     * Products of a vertical in version 3, all with offers: three with every value, one without each criterion (nor those
     * derived from it), one with a single criterion, one excluded, and for the air conditioners one of type
     * {@code OTHER} that declares its hourly consumption all the same.
     */
    static List<Product> v3Products(VerticalConfig vertical) {
        List<String> criteria = new ArrayList<>(
                new TreeSet<>(vertical.getImpactScoreConfig().activeCriteriasPonderation().keySet()));
        Map<Long, Set<String>> cohort = new java.util.LinkedHashMap<>();
        for (long i = 0; i < 3; i++) {
            cohort.put(3000L + i, Set.copyOf(criteria));
        }
        for (int i = 0; i < criteria.size(); i++) {
            String without = criteria.get(i);
            Set<String> others = new TreeSet<>(criteria);
            others.removeIf(criterion -> criterion.equals(without) || vertical.getAttributesConfig()
                    .getAttributeConfigByKey(criterion).getScoreSources().contains(without));
            cohort.put(3100L + i, others);
        }
        cohort.put(V3_ONE_CRITERION, Set.of(criteria.getFirst()));
        cohort.put(V3_EXCLUDED, Set.copyOf(criteria));
        if (!vertical.getImpactScoreConfig().getV3().getNotApplicable().isEmpty()) {
            cohort.put(V3_OTHER_TYPE, Set.copyOf(criteria));
        }
        List<Product> products = new ArrayList<>();
        cohort.forEach((id, given) -> {
            Product product = new Product(id);
            int index = products.size();
            given.forEach(criterion -> giveValue(product, vertical, criterion, index));
            product.setVertical(vertical.getId());
            product.setOffersCount(1);
            if (id == V3_EXCLUDED) {
                product.setExcluded(true);
                product.setExcludedCauses(new java.util.HashSet<>(Set.of("REFURBISHED")));
                ImpactScoreMeta former = new ImpactScoreMeta();
                former.setMethodologyVersion(2);
                product.setImpactScoreMeta(former);
            }
            if (id == V3_OTHER_TYPE) {
                ProductAttribute type = new ProductAttribute();
                type.setName("DUCTEDTYPE");
                type.setValue("OTHER");
                product.getAttributes().getAll().put("DUCTEDTYPE", type);
            }
            products.add(product);
        });
        return products;
    }

    /**
     * The products of {@link #products(VerticalConfig)} offered in France, plus one without any criterion (not rated)
     * and one excluded.
     */
    private static List<Product> batchProducts(VerticalConfig vertical) {
        List<Product> products = new ArrayList<>(products(vertical));
        products.add(new Product(1000L + PRODUCT_COUNT));
        Product excluded = new Product(1001L + PRODUCT_COUNT);
        excluded.setExcluded(true);
        excluded.setExcludedCauses(new java.util.HashSet<>(Set.of("REFURBISHED", "NO_OFFER_IN_FRANCE")));
        products.add(excluded);
        products.forEach(product -> {
            product.setVertical(vertical.getId());
            product.setOffersCount(1);
        });
        return products;
    }

    /**
     * A batch of {@code vertical} whose scoring is the real chain and whose ImpactScore checks are disabled (they are
     * not the subject); the other services are mocks.
     */
    private static BatchService batchService(VerticalConfig vertical, Path logs, ProductRepository repository) {
        VerticalsConfigService configs = mock(VerticalsConfigService.class);
        when(configs.getConfigByIdOrDefault(vertical.getId())).thenReturn(vertical);
        return batchService(vertical, aggregationFacadeService(logs, mock(BrandService.class),
                mock(ProductRepository.class), configs), repository);
    }

    /** The same batch on a given scoring chain; also for the open data sample ({@code ImpactScoreOpenDataSampleTest}). */
    static BatchService batchService(VerticalConfig vertical, AggregationFacadeService scoring,
            ProductRepository repository) {
        AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
        when(aggregation.score(eq(vertical), anySet(), anySet()))
                .thenAnswer(call -> scoring.score(vertical, call.getArgument(1), call.getArgument(2)));
        when(aggregation.score(eq(vertical), anySet(), anySet(), any())).thenAnswer(
                call -> scoring.score(vertical, call.getArgument(1), call.getArgument(2), call.getArgument(3)));
        BatchService batch = new BatchService(aggregation, mock(CompletionFacadeService.class),
                mock(VerticalsConfigService.class), repository, mock(FeedIndexingService.class), mock(FeedService.class),
                mock(SerialisationService.class), mock(ResourceService.class), mock(ApiProperties.class));
        ImpactScoreGuardProperties guard = new ImpactScoreGuardProperties();
        guard.setEnabled(false);
        batch.setImpactScoreGuard(new ImpactScoreBatchGuard(guard, null));
        return batch;
    }

    /** What the batch writes on each product once scored: scores, ranking and assessment. */
    private static List<String> scored(List<Product> products, VerticalConfig vertical, Path logs) throws Exception {
        aggregationFacadeService(logs).getScoringAggregator().score(products, vertical);
        SerialisationService json = new SerialisationService();
        List<String> scored = new ArrayList<>();
        for (Product product : products) {
            product.getImpactScoreMeta().setScoredAt(0);
            scored.add(json.toJson(product.getScores()) + json.toJson(product.getRanking())
                    + json.toJson(product.getImpactScoreMeta()));
        }
        return scored;
    }

    /**
     * GOU-5916: from the raw EPREL record to the note, with the shipped matrix. A tablet is rated on its five criteria;
     * one without EPREL record, or with a phone one, is excluded and keeps no score.
     */
    @Test
    void tabletsAreRatedOnTheFiveCriteriaOfTheirEprelRecord(@TempDir Path logs) throws Exception {
        VerticalConfig vertical = realVertical("tablet");
        vertical.getImpactScoreConfig().setMethodologyVersionOverride(null);
        Set<String> criteria = Set.of("EU_REPAIRABILITY_INDEX", "CLASSE_ENERGY", "BATTERY_ENDURANCE_CYCLES", "WARRANTY",
                "FREE_FALL_RELIABILITY_CLASS");

        List<Product> tablets = new ArrayList<>();
        List<String> classes = List.of("A", "B", "C", "D", "E");
        for (int i = 0; i < 5; i++) {
            tablets.add(tablet(vertical, 1L + i, "TABLET", Map.of("repairabilityIndex", 4.5 - i * 0.6,
                    "batteryEnduranceInCycles", 20 - i * 3, "repeatedFreeFallReliabilityClass", classes.get(i),
                    "guaranteeDuration", i < 3 ? 24 : 12), classes.get(i), "5 ans"));
        }
        Product yearsInsteadOfMonths = tablet(vertical, 6L, "TABLET", Map.of("repairabilityIndex", 3.23,
                "batteryEnduranceInCycles", 10, "repeatedFreeFallReliabilityClass", "B", "guaranteeDuration", 2), "B", null);
        Product withoutEprel = tablet(vertical, 7L, null, Map.of(), null, "2 ans");
        Product phone = tablet(vertical, 8L, "SMARTPHONE", Map.of("repairabilityIndex", 3.23,
                "batteryEnduranceInCycles", 10, "repeatedFreeFallReliabilityClass", "B", "guaranteeDuration", 24), "B", null);

        assertThat(withoutEprel.getExcludedCauses()).containsExactly("missing_eprel");
        assertThat(phone.getExcludedCauses()).containsExactly("eprel_category_SMARTPHONE");
        // The EPREL warranty, in months, wins over the 5 years of the merchant; below 12 it is not a number of months
        assertThat(tablets).extracting(p -> p.getAttributes().getIndexed().get("WARRANTY").getNumericValue())
                .containsExactly(2.0, 2.0, 2.0, 1.0, 1.0);
        assertThat(yearsInsteadOfMonths.getAttributes().getIndexed()).doesNotContainKey("WARRANTY");
        assertThat(tablets.get(0).getAttributes().getIndexed().get("BATTERY_ENDURANCE_CYCLES").getNumericValue())
                .isEqualTo(2000.0);

        List<Product> cohort = new ArrayList<>(tablets);
        cohort.add(yearsInsteadOfMonths);
        assertThat(cohort).noneMatch(Product::isExcluded);
        aggregationFacadeService(logs).getScoringAggregator().score(cohort, vertical);

        assertThat(tablets).allSatisfy(p -> {
            assertThat(p.getImpactScoreMeta().getStatus()).isEqualTo(ImpactScoreMeta.Status.RATED.name());
            assertThat(p.getImpactScoreMeta().getRealCriteria()).containsExactlyInAnyOrderElementsOf(criteria);
            assertThat(p.getImpactScoreMeta().getRealCriteriaCount()).isEqualTo(5);
            assertThat(p.ecoscore()).isNotNull();
        });
        assertThat(yearsInsteadOfMonths.getImpactScoreMeta().getRealCriteriaCount()).isEqualTo(4);
        assertThat(tablets).extracting(p -> p.ecoscore().getValue()).as("from the best record to the worst")
                .isSortedAccordingTo(Comparator.reverseOrder()).doesNotHaveDuplicates();
        assertThat(List.of(withoutEprel, phone)).extracting(Product::ecoscore).containsOnlyNulls();
    }

    /** A tablet aggregated from its raw EPREL record (none when {@code deviceType} is null) and a merchant warranty. */
    private static Product tablet(VerticalConfig vertical, long gtin, String deviceType, Map<String, Object> record,
            String energyClass, String merchantWarranty) throws Exception {
        Product product = new Product(gtin);
        product.setVertical(vertical.getId());
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "SAMSUNG");
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "SM-X" + gtin);
        BrandService brands = mock(BrandService.class);
        when(brands.resolve(anyString(), any())).thenAnswer(call -> new Brand(call.getArgument(0)));
        AttributeRealtimeAggregationService attributes = new AttributeRealtimeAggregationService(brands,
                LoggerFactory.getLogger(ImpactScoreRealVerticalsTest.class), mock(IcecatFeatureResolver.class),
                ShippedSourceClasses.RESOLVER, new SimpleMeterRegistry());
        if (merchantWarranty != null) {
            DataFragment merchant = new DataFragment();
            merchant.setDatasourceName("amazon.fr");
            merchant.addAttribute("GARANTIE", merchantWarranty, "fr", null);
            attributes.onDataFragment(merchant, product, vertical);
        }
        if (deviceType != null) {
            EprelProduct eprel = new EprelProduct();
            eprel.setProductGroup("smartphonestablets20231669");
            eprel.setEnergyClass(energyClass);
            eprel.getCategorySpecificAttributes().putAll(record);
            eprel.getCategorySpecificAttributes().put("deviceType", deviceType);
            product.setEprelDatas(eprel);
            ApiProperties properties = new ApiProperties();
            EprelCompletionService completion = new EprelCompletionService(mock(VerticalsConfigService.class),
                    mock(ProductRepository.class), properties, mock(EprelSearchService.class),
                    mock(AggregationFacadeService.class), Clock.systemUTC());
            Set<DataFragment> fragments = ReflectionTestUtils.invokeMethod(completion, "getEprelAttributesFragments",
                    product, vertical);
            for (DataFragment fragment : fragments) {
                attributes.onDataFragment(fragment, product, vertical);
            }
        }
        attributes.onProduct(product, vertical);
        return product;
    }

    private static String gunzip(Path file) throws Exception {
        try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void assertNotRated(Product product, ImpactScoreMeta.NotRatedReason reason) {
        assertThat(product.ecoscore()).as("ImpactScore of not rated product %s", product.getId()).isNull();
        assertThat(product.getImpactScoreMeta().getStatus()).isEqualTo(ImpactScoreMeta.Status.NOT_RATED.name());
        assertThat(product.getImpactScoreMeta().getNotRatedReason()).as("reason of product %s", product.getId())
                .isEqualTo(reason.name());
        assertThat(product.getRanking().getGlobalPosition()).isZero();
        assertThat(product.getRanking().getGlobalCount()).isZero();
    }

    private static String status(List<Product> products, long id) {
        return products.stream().filter(p -> p.getId() == id).findFirst().orElseThrow().getImpactScoreMeta()
                .getStatus();
    }

    /** Body run with the methodology version forced to 2, given the coverage threshold. */
    @FunctionalInterface
    private interface V2Body {
        void run(double threshold) throws Exception;
    }

    /**
     * Runs {@code body} with the version forced to 2 by the override, and the configured threshold, or
     * {@link #DEFAULT_V2_THRESHOLD} while it is not set; both are restored afterwards.
     */
    private static void withV2(VerticalConfig vertical, V2Body body) throws Exception {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        assertThat(config.getV2()).as("v2 block of %s", vertical.getId()).isNotNull();
        Double configured = config.getV2().getMinRealWeightCoverage();
        try {
            config.setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V2);
            if (configured == null) {
                config.getV2().setMinRealWeightCoverage(DEFAULT_V2_THRESHOLD);
            }
            body.run(config.minRealWeightCoverage());
        } finally {
            config.getV2().setMinRealWeightCoverage(configured);
            config.setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V1);
        }
    }

    /**
     * The outcomes the designed cohort reaches. {@code LOW_COVERAGE} only when a subset of at least
     * {@code minRealCriteriaCount} criteria covers less than the threshold: laptop (4 criteria, at least 3 real, threshold
     * 0.5) covers at least 0.67, so the count decides alone (GOU-4311).
     */
    private static List<String> designedOutcomes(VerticalConfig vertical, double threshold) {
        List<Double> weights = v2Weights(vertical).values().stream().sorted().toList();
        double total = weights.stream().mapToDouble(Double::doubleValue).sum();
        Integer minCount = vertical.getImpactScoreConfig().minRealCriteriaCount();
        double lightest = weights.subList(0, Math.min(weights.size(), minCount == null ? 1 : minCount)).stream()
                .mapToDouble(Double::doubleValue).sum();
        List<String> outcomes = new ArrayList<>(List.of("RATED/null", "NOT_RATED/NO_REAL_CRITERIA"));
        if (lightest / total < threshold - 1e-6) {
            outcomes.add("NOT_RATED/LOW_COVERAGE");
        }
        if (minCount != null && minCount > 1) {
            outcomes.add("NOT_RATED/FEW_CRITERIA");
        }
        return outcomes;
    }

    /** The V2 matrix of the vertical, criteria weighted above 0. */
    private static Map<String, Double> v2Weights(VerticalConfig vertical) {
        Map<String, Double> weights = new TreeMap<>();
        vertical.getImpactScoreConfig().getV2().getCriteriasPonderation().forEach((key, weight) -> {
            if (weight != null && weight > 0) {
                weights.put(key, weight);
            }
        });
        return weights;
    }

    /**
     * Products with a designed coverage of the V2 matrix: every criterion (two of them tied), none, just below and
     * just above the threshold, heavy criteria only, light criteria only.
     *
     * @param designed filled with the criteria given to each product, by id
     */
    private static List<Product> v2Products(VerticalConfig vertical, double threshold, Map<Long, Set<String>> designed) {
        Map<String, Double> weights = v2Weights(vertical);
        for (String criterion : weights.keySet()) {
            AttributeConfig attribute = vertical.getAttributesConfig().getAttributeConfigByKey(criterion);
            assertThat(attribute).as("attribute of V2 criterion %s", criterion).isNotNull();
            assertThat(attribute.isAsScore() && hasParseableValue(attribute)).as("V2 criterion %s", criterion).isTrue();
        }
        List<String> criteria = new ArrayList<>(weights.keySet());
        double total = weights.values().stream().mapToDouble(Double::doubleValue).sum();

        // Designed subsets: the largest coverage below the threshold, the smallest at or above it, with at least the
        // minimal number of real criteria (GOU-3467), so that the coverage decides
        Integer minCount = vertical.getImpactScoreConfig().minRealCriteriaCount();
        int minSize = minCount == null ? 1 : minCount;
        Set<String> justBelow = Set.of();
        Set<String> justAbove = Set.copyOf(criteria);
        double below = -1;
        double above = 2;
        for (int mask = 1; mask < (1 << criteria.size()); mask++) {
            Set<String> subset = new TreeSet<>();
            for (int bit = 0; bit < criteria.size(); bit++) {
                if ((mask & (1 << bit)) != 0) {
                    subset.add(criteria.get(bit));
                }
            }
            // A screen area density comes with its power: without it when the matrix weights both, no such product (monitor)
            boolean impossible = subset.stream()
                    .map(key -> vertical.getAttributesConfig().getAttributeConfigByKey(key))
                    .filter(a -> a.scoreDerivationMethod() == ScoreDerivationMethod.SCREEN_AREA_DENSITY)
                    .flatMap(a -> a.getScoreSources().stream())
                    .anyMatch(source -> weights.containsKey(source) && !subset.contains(source));
            if (subset.size() < minSize || impossible) {
                continue;
            }
            double coverage = subset.stream().mapToDouble(weights::get).sum() / total;
            if (coverage < threshold - 1e-6 && coverage > below) {
                below = coverage;
                justBelow = subset;
            } else if (coverage >= threshold && coverage < above) {
                above = coverage;
                justAbove = subset;
            }
        }
        List<String> byWeight = criteria.stream().sorted(Comparator.comparing(weights::get).reversed()).toList();
        int half = (byWeight.size() + 1) / 2;

        Map<Long, Set<String>> cohort = new java.util.LinkedHashMap<>();
        cohort.put(TIED, Set.copyOf(criteria));
        cohort.put(TIED + 1, Set.copyOf(criteria));
        cohort.put(2000L, Set.copyOf(criteria));
        cohort.put(2001L, Set.copyOf(criteria));
        cohort.put(2002L, Set.of());
        cohort.put(JUST_BELOW, justBelow);
        cohort.put(JUST_ABOVE, justAbove);
        cohort.put(2005L, Set.copyOf(byWeight.subList(0, half)));
        cohort.put(2006L, Set.copyOf(byWeight.subList(half, byWeight.size())));
        if (minSize > 1) {
            // The heaviest criterion alone: fewer real criteria than the minimum, whatever its coverage
            cohort.put(FEW, Set.of(byWeight.getFirst()));
        }

        List<Product> products = new ArrayList<>();
        int index = 0;
        for (Map.Entry<Long, Set<String>> entry : cohort.entrySet()) {
            // The two tied products carry the same values
            int valueIndex = entry.getKey() == TIED + 1 ? 0 : index;
            Product product = new Product(entry.getKey());
            for (String criterion : entry.getValue()) {
                giveValue(product, vertical, criterion, valueIndex);
            }
            products.add(product);
            designed.put(entry.getKey(), new TreeSet<>(entry.getValue()));
            index++;
        }
        return products;
    }

    /** Gives a product a readable value of a criterion, in the attributes the scoring reads it from. */
    private static void giveValue(Product product, VerticalConfig vertical, String criterion, int valueIndex) {
        AttributeConfig attribute = vertical.getAttributesConfig().getAttributeConfigByKey(criterion);
        // A criterion with a value table is read from its source only (GOU-3096): one of the table keys
        ImpactScoreCriterionValueTable table = vertical.getImpactScoreConfig().criterionValueTable(criterion);
        if (table != null) {
            List<String> keys = new ArrayList<>(table.getValues().keySet());
            product.getAttributes().getIndexed().put(table.getSource(),
                    new IndexedAttribute(table.getSource(), keys.get(valueIndex % keys.size())));
            return;
        }
        // A derived criterion is read from its sources only: the first one (GOU-2041), or all of them for a
        // screen area density (GOU-1884) or an oven electric equivalent, here an electric oven (GOU-4622)
        if (attribute.scoreDerivationMethod() == ScoreDerivationMethod.OVEN_ELECTRIC_EQUIVALENT) {
            String energy = attribute.getScoreSources().get(2);
            product.getAttributes().getIndexed().put(energy, new IndexedAttribute(energy, "ELECTRIC"));
        }
        List<String> keys = !attribute.isDerivedScore() ? List.of(criterion)
                : attribute.scoreDerivationMethod() == ScoreDerivationMethod.SCREEN_AREA_DENSITY
                        || attribute.scoreDerivationMethod() == ScoreDerivationMethod.OVEN_ELECTRIC_EQUIVALENT
                        ? attribute.getScoreSources().subList(0, 2)
                        : List.of(attribute.getScoreSources().getFirst());
        for (String key : keys) {
            AttributeConfig valued = vertical.getAttributesConfig().getAttributeConfigByKey(key);
            product.getAttributes().getIndexed().put(key, new IndexedAttribute(key, value(valued, valueIndex)));
        }
    }

    /** A criterion counted by the V2 {@code DATA_QUALITY}, read from the configuration (design 2.3). */
    private static boolean isV2DataQualityCriterion(VerticalConfig vertical, String name) {
        if (DATA_QUALITY.equals(name) || name.startsWith("BRAND_") || vertical.getCompositeScores().contains(name)
                || !vertical.getImpactScoreConfig().getV2().getCriteriasPonderation().containsKey(name)) {
            return false;
        }
        AttributeConfig attribute = vertical.getAttributesConfig().getAttributeConfigByKey(name);
        return attribute != null && attribute.isAsScore();
    }

    /**
     * ImpactScore of each product of {@link #products(VerticalConfig)}, scored in production order. With
     * {@code worstDataQuality}, every {@code DATA_QUALITY} is set to 0 once computed, before the ImpactScore.
     */
    private static Map<Long, Double> impactScores(VerticalConfig vertical, boolean worstDataQuality) {
        Logger logger = LoggerFactory.getLogger(ImpactScoreRealVerticalsTest.class);
        List<AbstractAggregationService> services = new ArrayList<>();
        services.add(new CleanScoreAggregationService(logger));
        services.add(new Attribute2ScoreAggregationService(logger));
        services.add(new BrandScoresAggregationService(logger, mock(BrandService.class)));
        services.add(new DataCompletion2ScoreAggregationService(logger));
        if (worstDataQuality) {
            services.add(new AbstractAggregationService(logger) {
                @Override
                public void onProduct(Product data, VerticalConfig vConf) {
                    Score dataQuality = data.getScores().get(DATA_QUALITY);
                    assertThat(dataQuality).as("DATA_QUALITY of product %s", data.getId()).isNotNull();
                    dataQuality.getRelativ().setValue(0.0);
                }
            });
        }
        services.add(new EcoScoreAggregationService(logger));
        services.add(new ParticipatingScoresAggregationService(logger));

        List<Product> products = products(vertical);
        new ScoringBatchedAggregator(services).score(products, vertical);

        Map<Long, Double> scores = new TreeMap<>();
        products.forEach(product -> scores.put(product.getId(), product.ecoscore().getValue()));
        return scores;
    }

    /** {@link #products(VerticalConfig)} with a brand, resolved to a company carrying two scores (CDP, Good On You). */
    private static List<Product> brandedProducts(VerticalConfig vertical) {
        return branded(products(vertical));
    }

    private static BrandService brandServiceWithTwoScores() {
        Company company = new Company("acme", "Acme");
        for (String provider : List.of("cdp", "good-on-you")) {
            CompanyScore score = new CompanyScore();
            score.setValue(60.0);
            score.setScale(new ScoreScale(0.0, 100.0, true));
            company.getScores().put(provider, score);
        }
        Brand brand = new Brand("ACME");
        brand.setCompanyName("Acme");
        brand.setCompany(company);

        BrandService brandService = mock(BrandService.class);
        when(brandService.resolve(anyString())).thenReturn(brand);
        return brandService;
    }

    /** Real brand referential where ACME has a reliability of 150 in the only family of the vertical, in force. */
    static BrandService barometerBrandService(String verticalId) throws Exception {
        String referential = """
                { "version": 3,
                  "serviceBarometerEditions": [ { "edition": "current", "publishedAt": "%s", "publisherBrands": ["PROLINE"],
                    "families": [ { "family": "family", "verticalIds": ["%s"] } ] } ],
                  "brands": [ { "canonicalName": "ACME", "serviceBarometer": [ { "edition": "current", "family": "family",
                    "reliability": 150, "url": "https://example.org/acme" } ] } ] }
                """.formatted(LocalDate.now().minusMonths(1), verticalId);
        return new BrandService(null, new SerialisationService(), () -> referential, id -> "{}");
    }

    /** Builds products that all carry the very same attribute values, hence the same ImpactScore. */
    private static List<Product> tiedProducts(VerticalConfig vertical) {
        List<Product> products = new ArrayList<>();
        for (int i = 0; i < PRODUCT_COUNT; i++) {
            Product product = new Product(1000L + i);
            for (AttributeConfig attribute : vertical.getAttributesConfig().getConfigs()) {
                if (attribute.isAsScore() && hasParseableValue(attribute)) {
                    product.getAttributes().getIndexed().put(attribute.getKey(),
                            new IndexedAttribute(attribute.getKey(), value(attribute, 0)));
                }
            }
            products.add(product);
        }
        return products;
    }

    /** Builds products carrying a distinct, parseable value for every attribute scored by the vertical. */
    private static List<Product> products(VerticalConfig vertical) {
        List<Product> products = new ArrayList<>();
        for (int i = 0; i < PRODUCT_COUNT; i++) {
            Product product = new Product(1000L + i);
            for (AttributeConfig attribute : vertical.getAttributesConfig().getConfigs()) {
                if (attribute.isAsScore() && hasParseableValue(attribute)) {
                    product.getAttributes().getIndexed().put(attribute.getKey(),
                            new IndexedAttribute(attribute.getKey(), value(attribute, i)));
                }
                // An electric oven: without its energy type it has no consumption criterion, and the energy class and the
                // weight alone stay below the V2 coverage threshold (GOU-5422)
                if (attribute.scoreDerivationMethod() == ScoreDerivationMethod.OVEN_ELECTRIC_EQUIVALENT) {
                    String energy = attribute.getScoreSources().get(2);
                    product.getAttributes().getIndexed().put(energy, new IndexedAttribute(energy, "ELECTRIC"));
                }
            }
            products.add(product);
        }
        return products;
    }

    private static boolean hasParseableValue(AttributeConfig attribute) {
        return AttributeType.NUMERIC.equals(attribute.getFilteringType()) || !attribute.getNumericMapping().isEmpty();
    }

    private static String value(AttributeConfig attribute, int index) {
        if (AttributeType.NUMERIC.equals(attribute.getFilteringType())) {
            return String.valueOf(1.0 + index * 2.5);
        }
        List<String> labels = attribute.getNumericMapping().keySet().stream().sorted().toList();
        return labels.get(index % labels.size());
    }

    private static AggregationFacadeService aggregationFacadeService(Path logs) {
        return aggregationFacadeService(logs, mock(BrandService.class));
    }

    private static AggregationFacadeService aggregationFacadeService(Path logs, BrandService brandService) {
        return aggregationFacadeService(logs, brandService, mock(ProductRepository.class),
                mock(VerticalsConfigService.class));
    }

    private static AggregationFacadeService aggregationFacadeService(Path logs, BrandService brandService,
            BrandReliabilityFlag flag) {
        return aggregationFacadeService(logs, brandService, mock(ProductRepository.class),
                mock(VerticalsConfigService.class), flag);
    }

    private static AggregationFacadeService aggregationFacadeService(Path logs, BrandService brandService,
            ProductRepository repository, VerticalsConfigService verticalsConfigService) {
        return aggregationFacadeService(logs, brandService, repository, verticalsConfigService,
                BrandReliabilityFlag.DISABLED);
    }

    static AggregationFacadeService aggregationFacadeService(Path logs, BrandService brandService,
            ProductRepository repository, VerticalsConfigService verticalsConfigService, BrandReliabilityFlag flag) {
        ApiProperties apiProperties = new ApiProperties();
        apiProperties.setRootFolder(logs + "/");

        return new AggregationFacadeService(
                repository,
                apiProperties,
                mock(Gs1PrefixService.class),
                verticalsConfigService,
                mock(BarcodeValidationService.class),
                brandService,
                mock(BlablaService.class),
                mock(IcecatFeatureResolver.class),
                mock(BarcodeForensicsService.class),
                ShippedSourceClasses.RESOLVER,
                flag);
    }
}
