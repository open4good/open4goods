package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.api.services.aggregation.services.realtime.ExclusionRules;
import org.open4goods.api.services.completion.EprelCompletionService;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.model.Company;
import org.open4goods.brand.model.CompanyScore;
import org.open4goods.brand.model.ScoreScale;
import org.open4goods.brand.service.BrandService;
import org.open4goods.commons.services.BarcodeForensicsService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.commons.services.Gs1PrefixService;
import org.open4goods.commons.services.textgen.BlablaService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreLowValueRule;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ImpactScoreV3Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.ImpactScoreMethodology;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Offline ImpactScore V1/V2/V3 simulation on a production export (GOU-1887, design
 * {@code docs/impactscore/v2-design.md}, section 6). Never runs in CI: it needs the export, which stays outside the
 * repository, and writes nothing but CSV files.
 *
 * <p>For each {@code <vertical>.jsonl.gz} of {@code -Dimpactscore.simulation.input} (one product {@code _source} per
 * line), the real vertical configuration is loaded twice, forced to version 1 then 2 by
 * {@code impactscore.methodology-version-overrides}, and the real scoring chain runs in production order:
 * <ul>
 * <li>V1: cohort {@code offersCount > 0 && !excluded}, with the stored exclusion;</li>
 * <li>V2: exclusion recomputed by {@link ExclusionRules#evaluate} with the V2 configuration, same cohort rule;</li>
 * <li>V1 exclusion also recomputed with the V1 configuration ({@code v1_excluded}, {@code v1_causes}), to check that a
 * rule change leaves V1 as stored;</li>
 * <li>brand scores: a stub {@link BrandService} returns the real {@code BRAND_*} scores read from the export;</li>
 * <li>each version scores its own copy of the products.</li>
 * </ul>
 * Optional {@code -Dimpactscore.simulation.params=<file.yml>}: per vertical id, fields replacing those of the
 * {@code v2} block (for example {@code dishwasher: {minRealWeightCoverage: 0.5}}), to compare candidate values.
 * Optional {@code -Dimpactscore.simulation.verticals=tv,oven} restricts the run.
 * Optional {@code -Dimpactscore.simulation.reserved-places-verticals=tv,oven} reserves the first places of these
 * verticals ({@code v2.reservedPlaces}, GOU-5744), as {@code impactscore.reserved-places-verticals} does: V2 positions
 * then follow the rule, {@code v2_score_position} keeps the position by the score alone.
 * Optional {@code -Dimpactscore.simulation.reparse=WARRANTY}: the indexed value of these attributes is elected again
 * from its stored sources by the parser of the attribute, with the vertical configuration of the working tree (a
 * parser change, GOU-3097; an excluded source or a warranty threshold, GOU-5666), in every copy. An attribute without
 * parser class, or any attribute of a product exported with its raw attributes, goes through the real aggregation, over
 * every raw attribute of the export: a new synonym or a new bound is read as the next batch will (GOU-5390, GOU-5747),
 * and so is the attribute a value is compared with ({@code parsers.ignoredUnlessAbove}, GOU-5744). The stored
 * V1 can then no longer be reproduced: waive the fidelity check of the verticals concerned.
 *
 * <p>Outputs in {@code -Dimpactscore.simulation.output} (default {@code target/impactscore-simulation}), read by
 * {@code scripts/impactscore/simulation_report.py}: {@code <vertical>-products.csv} (every product with offers, plus
 * every product holding a stored ImpactScore), {@code <vertical>-weights.csv} and {@code fidelity.csv}.
 *
 * <p>Fidelity check: a third run scores in V1 the cohort of the last batch (products whose
 * {@code impactScoreMeta.scoredAt} belongs to it, offers lost since or not), since the min-max scales depend on the
 * cohort. The run fails when it does not reproduce at least 99 % of the stored ImpactScores within 0.05, except for
 * the verticals of {@code -Dimpactscore.simulation.fidelity-waived=air-conditioner}: a V1 configuration changed on
 * purpose since the last batch (air conditioners, GOU-2137) cannot reproduce it, and the report states why.
 *
 * <p>Version 3 ({@link #simulateV3()}, GOU-5820) runs only with {@code -Dimpactscore.simulation.scales=<folder>}, and
 * changes nothing of the outputs above. It generates the frozen scale of each vertical with
 * {@link ImpactScoreScaleGenerator}, writes it to {@code <folder>/<vertical>.v3.yml}, reads it back and scores the
 * products with it. Its own properties, all prefixed by {@code impactscore.simulation.}:
 * <ul>
 * <li>{@code export-date} (required), {@code scale-source} (required): the data, written in the file;</li>
 * <li>{@code scale-provisional}, {@code true} by default: {@code false} for a production export only;</li>
 * <li>{@code score-by-model}: verticals, comma separated, whose pages of one proven model give one value per criterion
 * and count once ({@code impactscore.score-by-model-verticals}, GOU-5878). The export must hold the {@code modelGroup} of
 * every page, those without offers included;</li>
 * <li>{@code low-value-rule}: {@code P25} by default, {@code WORST_QUARTER_MEAN} or {@code P25_ELSE_MEAN};</li>
 * <li>{@code v3-params}: as {@code params}, for the fields of the {@code v3} block.</li>
 * </ul>
 * Outputs: {@code <vertical>-v3-products.csv} and {@code v3-criteria.csv}, one line per criterion, whose column
 * {@code p25_is_best} marks the criteria where not giving the value is worth the best known one under {@code P25}.
 */
@EnabledIfSystemProperty(named = "impactscore.simulation.input", matches = ".+")
class ImpactScoreSimulationTest {

	private static final Logger LOGGER = LoggerFactory.getLogger(ImpactScoreSimulationTest.class);

	/** Tolerance and share of the fidelity check (issue GOU-1887). */
	private static final double FIDELITY_TOLERANCE = 0.05;
	private static final double FIDELITY_MIN_SHARE = 0.99;

	/** Products assessed less than this before the latest assessment belong to the last batch. */
	private static final long LAST_BATCH_WINDOW_MS = 6L * 3600 * 1000;

	private static final String ECOSCORE = "ECOSCORE";
	private static final String DATA_QUALITY = "DATA_QUALITY";

	private final SerialisationService serialisation = new SerialisationService();

	/** Applies the EPREL support rule of the aggregation on {@code impactscore.simulation.reparse} (GOU-5122). */
	private static final AttributeRealtimeAggregationService AGGREGATION = new AttributeRealtimeAggregationService(
			mock(BrandService.class), LOGGER, mock(IcecatFeatureResolver.class), ShippedSourceClasses.RESOLVER,
			new SimpleMeterRegistry());

	/**
	 * Reader of the export: the settings of {@link SerialisationService}, which cannot read a {@link Product} back.
	 * Jackson 3 detects parameter names and builds {@code SourcedAttribute} or {@code IndexedAttribute} through their
	 * copy constructors, which fail; without that detection it uses their no-argument constructors.
	 */
	private static final JsonMapper EXPORT_READER = JsonMapper.builder()
			.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
			.changeDefaultPropertyInclusion(v -> JsonInclude.Value.construct(JsonInclude.Include.NON_EMPTY,
					JsonInclude.Include.NON_EMPTY))
			.disable(MapperFeature.DETECT_PARAMETER_NAMES)
			.build();

	@Test
	void simulate() throws Exception {
		Path output = output();
		List<String> ids = configs(null).stream().map(VerticalConfig::getId).toList();
		Map<String, VerticalConfig> v1 = byId(configs(overrides(ids, ImpactScoreConfig.METHODOLOGY_V1)));
		Map<String, VerticalConfig> v2 = byId(configs(overrides(ids, ImpactScoreConfig.METHODOLOGY_V2)));
		applyParams(v2, "params", ImpactScoreV2Config.class, ImpactScoreConfig::getV2, ImpactScoreConfig::setV2);

		List<String> fidelity = new ArrayList<>();
		fidelity.add("vertical,last_batch,reproduced,share,max_gap,cohort_compared,cohort_reproduced,cohort_share,"
				+ "cohort_max_gap");
		Map<String, Double> shares = new TreeMap<>();
		for (Map.Entry<String, Path> export : exports(ids).entrySet()) {
			String id = export.getKey();
			Path file = export.getValue();
			long start = System.nanoTime();
			String line = simulate(file, v1.get(id), v2.get(id), output);
			fidelity.add(line);
			shares.put(id, Double.parseDouble(line.split(",")[3]));
			LOGGER.info("Simulation of {} done in {} s : {}", id, (System.nanoTime() - start) / 1_000_000_000L, line);
		}
		Files.write(output.resolve("fidelity.csv"), fidelity, StandardCharsets.UTF_8);

		assertThat(shares).as("simulated verticals").isNotEmpty();
		Set<String> waived = Set.of(System.getProperty("impactscore.simulation.fidelity-waived", "").split(","));
		shares.forEach((id, share) -> {
			if (!waived.contains(id)) {
				assertThat(share).as("fidelity of the offline V1 on %s", id).isGreaterThanOrEqualTo(FIDELITY_MIN_SHARE);
			}
		});
	}

	@Test
	@EnabledIfSystemProperty(named = "impactscore.simulation.scales", matches = ".+")
	void simulateV3() throws Exception {
		Path output = output();
		Path scales = Files.createDirectories(Path.of(System.getProperty("impactscore.simulation.scales")));
		ImpactScoreScaleGenerator.Origin origin = new ImpactScoreScaleGenerator.Origin(
				ImpactScoreLowValueRule.valueOf(System.getProperty("impactscore.simulation.low-value-rule", "P25")),
				required("scale-source"), LocalDate.parse(required("export-date")).toString(),
				Boolean.parseBoolean(System.getProperty("impactscore.simulation.scale-provisional", "true")));

		// Loaded in version 2, then switched: a vertical in version 3 does not load without the file generated here
		List<String> ids = configs(null).stream().map(VerticalConfig::getId).toList();
		Map<String, VerticalConfig> v3 = byId(configs(overrides(ids, ImpactScoreConfig.METHODOLOGY_V2)));
		applyParams(v3, "params", ImpactScoreV2Config.class, ImpactScoreConfig::getV2, ImpactScoreConfig::setV2);
		applyParams(v3, "v3-params", ImpactScoreV3Config.class, ImpactScoreConfig::getV3, ImpactScoreConfig::setV3);
		v3.values().forEach(vertical -> {
			vertical.getImpactScoreConfig().setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V3);
			vertical.getImpactScoreConfig().refreshMethodologyRevision();
		});

		List<String> criteria = new ArrayList<>();
		criteria.add("vertical,criterion,weight,min,max,low_value,p25,best_known,known,unknown,not_applicable,p25_is_best");
		List<String> refused = new ArrayList<>();
		Map<String, Path> exports = exports(ids);
		assertThat(exports).as("simulated verticals").isNotEmpty();
		for (Map.Entry<String, Path> export : exports.entrySet()) {
			try {
				criteria.addAll(simulateV3(export.getValue(), v3.get(export.getKey()), origin, scales, output));
			} catch (IllegalStateException e) {
				LOGGER.error("Version 3 of {} not simulated: {}", export.getKey(), e.getMessage());
				refused.add(e.getMessage());
			}
		}
		Files.write(output.resolve("v3-criteria.csv"), criteria, StandardCharsets.UTF_8);
		assertThat(refused).as("verticals without a scale").isEmpty();
	}

	/**
	 * Generates the scale of one vertical, then scores its products with the file read back.
	 *
	 * @return one line per criterion of {@code v3-criteria.csv}
	 */
	private List<String> simulateV3(Path file, VerticalConfig vertical, ImpactScoreScaleGenerator.Origin origin,
			Path scales, Path output) throws Exception {
		ImpactScoreConfig config = vertical.getImpactScoreConfig();
		List<Product> cohort = new ArrayList<>();
		List<Product> pages = new ArrayList<>();
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(
				new GZIPInputStream(Files.newInputStream(file), 1 << 16), StandardCharsets.UTF_8), 1 << 20)) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (line.isBlank()) {
					continue;
				}
				Product product = read(line, vertical);
				if (ExclusionRules.evaluate(product, vertical).excluded()) {
					continue;
				}
				product.setExcluded(false);
				pages.add(product);
				if (product.getOffersCount() != null && product.getOffersCount() > 0) {
					cohort.add(product);
				}
			}
		}
		// The proof is the one of the last batch before the export, stored on each page; without offers, a page only gives
		// its values
		ImpactScoreModels models = Set.of(System.getProperty("impactscore.simulation.score-by-model", "").split(","))
				.contains(vertical.getId()) ? ImpactScoreModels.of(pages, vertical) : ImpactScoreModels.NONE;

		ImpactScoreScaleGenerator.Generated generated = ImpactScoreScaleGenerator.generate(cohort, models, vertical,
				origin);
		Path scaleFile = scales.resolve(vertical.getId() + ".v3.yml");
		Files.writeString(scaleFile, ImpactScoreScaleGenerator.yaml(generated.scale(), scaleCommand()));
		config.setScale(serialisation.fromYaml(Files.readString(scaleFile), ImpactScoreScale.class));
		assertThat(ImpactScoreMethodology.blockingErrors(config, vertical, true)).as("%s", scaleFile).isEmpty();
		config.refreshScaleRevision(vertical.getAttributesConfig());

		aggregationFacadeService(Files.createTempDirectory("impactscore-simulation"), brandService(Map.of()))
				.getScoringAggregator(models).score(cohort, vertical);
		List<String> keys = generated.criteria().stream().map(ImpactScoreScaleGenerator.CriterionReport::criterion).toList();
		List<String> lines = new ArrayList<>();
		lines.add("id,brand,model,v3_status,v3_reason,v3_coverage,v3_real,v3_total,v3_value,v3_position,v3_count,"
				+ keys.stream().map(key -> "v3:" + key).collect(Collectors.joining(",")));
		for (Product product : cohort) {
			ImpactScoreMeta meta = product.getImpactScoreMeta();
			Score score = product.ecoscore();
			List<Object> row = new ArrayList<>(List.of(product.getId(), csv(product.brand()), csv(product.model()),
					meta.getStatus(), str(meta.getNotRatedReason()), str(meta.getRealWeightCoverage()),
					meta.getRealCriteriaCount(), meta.getTotalCriteriaCount(), str(score == null ? null : score.getValue()),
					score == null ? "" : product.getRanking().getGlobalPosition(),
					score == null ? "" : product.getRanking().getGlobalCount()));
			for (String key : keys) {
				Double known = relative(product.getScores().get(key));
				row.add(config.isNotApplicable(key, product) ? "not_applicable" : known == null ? "unknown" : known);
			}
			lines.add(row.stream().map(String::valueOf).collect(Collectors.joining(",")));
		}
		Files.write(output.resolve(vertical.getId() + "-v3-products.csv"), lines, StandardCharsets.UTF_8);

		generated.criteria().stream().filter(ImpactScoreScaleGenerator.CriterionReport::p25IsBest)
				.forEach(c -> LOGGER.warn("{} {} : p25 equals the best known note, {} ({} known, {} unknown)", vertical.getId(),
						c.criterion(), c.bestKnown(), c.known(), c.unknown()));
		LOGGER.info("Version 3 of {} : cohort {}, {} models of {} pages, rated {}, scale {}", vertical.getId(),
				cohort.size(), models.size(), models.pageCount(), generated.scale().getRatedCount(), config.getScaleRevision());
		return generated.criteria().stream().map(c -> String.join(",", vertical.getId(), c.criterion(), str(c.weight()),
				str(c.min()), str(c.max()), str(c.lowValue()), str(c.p25()), str(c.bestKnown()), str(c.known()),
				str(c.unknown()), str(c.notApplicable()), str(c.p25IsBest()))).toList();
	}

	/** The command that generates the scales again, written in each file, without any path of this machine. */
	private static List<String> scaleCommand() {
		List<String> command = new ArrayList<>(List.of("Generated again by:",
				"  mvn -pl api -am test -Dtest='ImpactScoreSimulationTest#simulateV3' -Dsurefire.failIfNoSpecifiedTests=false",
				"    -Dimpactscore.simulation.input=<folder of the exports> -Dimpactscore.simulation.scales=<this folder>"));
		for (String name : List.of("export-date", "scale-source", "scale-provisional", "low-value-rule", "reparse",
				"score-by-model", "params", "v3-params")) {
			String value = System.getProperty("impactscore.simulation." + name, "");
			if (!value.isBlank()) {
				command.add("    -Dimpactscore.simulation." + name + "="
						+ (name.endsWith("params") ? "<" + Path.of(value).getFileName() + ">" : "'" + value + "'"));
			}
		}
		return command;
	}

	private static String required(String name) {
		String value = System.getProperty("impactscore.simulation." + name, "");
		assertThat(value).as("-Dimpactscore.simulation.%s, required with impactscore.simulation.scales", name).isNotBlank();
		return value;
	}

	private static Path output() throws IOException {
		return Files.createDirectories(
				Path.of(System.getProperty("impactscore.simulation.output", "target/impactscore-simulation")));
	}

	/** The export of each vertical to simulate, in the order of the configurations. */
	private static Map<String, Path> exports(List<String> ids) {
		Path input = Path.of(System.getProperty("impactscore.simulation.input"));
		Set<String> only = Arrays.stream(System.getProperty("impactscore.simulation.verticals", "").split(","))
				.map(String::trim).filter(id -> !id.isEmpty()).collect(Collectors.toSet());
		Map<String, Path> exports = new LinkedHashMap<>();
		for (String id : ids) {
			Path file = input.resolve(id + ".jsonl.gz");
			if ((only.isEmpty() || only.contains(id)) && Files.exists(file)) {
				exports.put(id, file);
			}
		}
		return exports;
	}

	/**
	 * Simulates one vertical and writes its CSV files.
	 *
	 * @return the fidelity line of the vertical
	 */
	private String simulate(Path file, VerticalConfig v1Conf, VerticalConfig v2Conf, Path output) throws Exception {
		List<Product> v1Products = new ArrayList<>();
		List<Product> v2Products = new ArrayList<>();
		List<Product> assessed = new ArrayList<>();
		Map<Long, Stored> stored = new LinkedHashMap<>();
		Map<String, BrandScores> brandScores = new HashMap<>();
		Set<String> keys = criterionKeys(v1Conf, v2Conf);

		try (BufferedReader reader = new BufferedReader(new InputStreamReader(
				new GZIPInputStream(Files.newInputStream(file), 1 << 16), StandardCharsets.UTF_8), 1 << 20)) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (line.isBlank()) {
					continue;
				}
				Product product = read(line, v2Conf);
				boolean offers = product.getOffersCount() != null && product.getOffersCount() > 0;
				Score ecoscore = product.getScores().get(ECOSCORE);
				if (!offers && ecoscore == null) {
					continue;
				}
				ExclusionRules.Result exclusion = ExclusionRules.evaluate(product, v2Conf);
				stored.put(product.getId(), Stored.of(product, keys, exclusion, ExclusionRules.evaluate(product, v1Conf)));
				collectBrandScores(product, brandScores);
				if (product.getImpactScoreMeta() != null && product.getImpactScoreMeta().getScoredAt() > 0) {
					assessed.add(read(line, v2Conf));
				}
				if (!offers) {
					continue;
				}

				// Each version scores its own copy: the V2 copy is read again from the export
				Product v2Product = read(line, v2Conf);
				v2Product.setExcluded(exclusion.excluded());
				v2Product.setExcludedCauses(new LinkedHashSet<>(exclusion.excludedCauses()));
				if (!v2Product.isExcluded()) {
					v2Products.add(v2Product);
				}
				if (!product.isExcluded()) {
					v1Products.add(product);
				}
			}
		}
		// The last batch's cohort: products it assessed, offers lost or not since. Its min-max scales depend on it.
		long last = assessed.stream().mapToLong(p -> p.getImpactScoreMeta().getScoredAt()).max().orElse(0);
		List<Product> lastBatch = assessed.stream()
				.filter(p -> p.getImpactScoreMeta().getScoredAt() >= last - LAST_BATCH_WINDOW_MS)
				.filter(p -> !p.isExcluded()).toList();
		assessed.clear();
		LOGGER.info("{} : {} rows kept, V1 cohort {}, V2 cohort {}, last batch {}, {} brands", v1Conf.getId(),
				stored.size(), v1Products.size(), v2Products.size(), lastBatch.size(), brandScores.size());

		BrandService brandService = brandService(brandScores);
		Path logs = Files.createTempDirectory("impactscore-simulation");
		aggregationFacadeService(logs, brandService).getScoringAggregator().score(lastBatch, v1Conf);
		aggregationFacadeService(logs, brandService).getScoringAggregator().score(v1Products, v1Conf);
		aggregationFacadeService(logs, brandService).getScoringAggregator().score(v2Products, v2Conf);

		Map<Long, Product> batchById = lastBatch.stream().collect(Collectors.toMap(Product::getId, p -> p));
		Map<Long, Product> v1ById = v1Products.stream().collect(Collectors.toMap(Product::getId, p -> p));
		Map<Long, Product> v2ById = v2Products.stream().collect(Collectors.toMap(Product::getId, p -> p));
		writeProducts(output.resolve(v1Conf.getId() + "-products.csv"), stored, keys, batchById, v1ById, v2ById,
				v2Conf);
		writeWeights(output.resolve(v1Conf.getId() + "-weights.csv"), v1Conf, v2Conf);
		return v1Conf.getId() + "," + fidelity(stored, batchById) + "," + fidelity(stored, v1ById);
	}

	/**
	 * Share of stored ImpactScores reproduced by an offline V1 run within {@link #FIDELITY_TOLERANCE}.
	 *
	 * @return {@code compared,reproduced,share,max_gap}
	 */
	private static String fidelity(Map<Long, Stored> stored, Map<Long, Product> offline) {
		int total = 0;
		int reproduced = 0;
		double maxGap = 0;
		for (Product product : offline.values()) {
			Stored s = stored.get(product.getId());
			if (s == null || s.storedValue == null || s.scoredAt <= 0) {
				continue;
			}
			total++;
			double gap = product.ecoscore() == null ? Double.MAX_VALUE
					: Math.abs(product.ecoscore().getValue() - s.storedValue);
			maxGap = Math.max(maxGap, gap);
			if (gap <= FIDELITY_TOLERANCE) {
				reproduced++;
			}
		}
		double share = total == 0 ? 0 : (double) reproduced / total;
		return String.format(java.util.Locale.ROOT, "%d,%d,%.4f,%.4f", total, reproduced, share, maxGap);
	}

	private void writeProducts(Path path, Map<Long, Stored> stored, Set<String> keys, Map<Long, Product> batchById,
			Map<Long, Product> v1ById, Map<Long, Product> v2ById, VerticalConfig v2Conf) throws IOException {
		List<String> header = new ArrayList<>(List.of("id", "brand", "model", "name", "offers_count", "last_change",
				"stored_excluded", "stored_causes", "stored_value", "stored_version", "stored_scored_at", "stored_ranked",
				"v2_excluded", "v2_causes", "v1_excluded", "v1_causes", "v1_batch_value", "v1_value", "v1_ranking", "v1_position", "v1_count", "v2_status",
				"v2_reason", "v2_coverage", "v2_real", "v2_total", "v2_value", "v2_ranking", "v2_position", "v2_count",
				"v2_level", "v2_score_position", "v2_reserved_place"));
		for (String key : keys) {
			header.add("raw:" + key);
			header.add("v1:" + key);
			header.add("v1virtual:" + key);
			header.add("v2:" + key);
		}
		try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
			writer.write(String.join(",", header));
			writer.write('\n');
			for (Stored s : stored.values()) {
				Product v1 = v1ById.get(s.id);
				Product v2 = v2ById.get(s.id);
				List<Object> row = new ArrayList<>(List.of(s.id, csv(s.brand), csv(s.model), csv(s.name), s.offersCount,
						s.lastChange, s.excluded, csv(String.join("|", s.causes)), str(s.storedValue), str(s.version),
						s.scoredAt, s.ranked, s.v2Excluded, csv(String.join("|", s.v2Causes)), s.v1Excluded,
						csv(String.join("|", s.v1Causes))));
				Product batch = batchById.get(s.id);
				row.add(str(batch == null || batch.ecoscore() == null ? null : batch.ecoscore().getValue()));
				Score v1Score = v1 == null ? null : v1.ecoscore();
				row.add(str(v1Score == null ? null : v1Score.getValue()));
				row.add(str(v1Score == null ? null : v1Score.getRanking()));
				row.add(v1Score == null ? "" : v1.getRanking().getGlobalPosition());
				row.add(v1Score == null ? "" : v1.getRanking().getGlobalCount());
				ImpactScoreMeta meta = v2 == null ? null : v2.getImpactScoreMeta();
				Score v2Score = v2 == null ? null : v2.getScores().get(ECOSCORE);
				row.add(meta == null ? "" : meta.getStatus());
				row.add(meta == null ? "" : str(meta.getNotRatedReason()));
				row.add(meta == null ? "" : str(meta.getRealWeightCoverage()));
				row.add(meta == null ? "" : str(meta.getRealCriteriaCount()));
				row.add(meta == null ? "" : str(meta.getTotalCriteriaCount()));
				row.add(str(v2Score == null ? null : v2Score.getValue()));
				row.add(str(v2Score == null ? null : v2Score.getRanking()));
				row.add(v2Score == null ? "" : v2.getRanking().getGlobalPosition());
				row.add(v2Score == null ? "" : v2.getRanking().getGlobalCount());
				row.add(csv(level(v2Score, v2, v2Conf)));
				row.add(v2Score == null ? "" : str(v2.getRanking().getScorePosition()));
				row.add(v2Score == null ? "" : v2.getRanking().holdsReservedPlace());
				for (String key : keys) {
					row.add(csv(s.raw.get(key)));
					Score c1 = v1 == null ? null : v1.getScores().get(key);
					row.add(str(relative(c1)));
					row.add(c1 == null ? "" : String.valueOf(Boolean.TRUE.equals(c1.getVirtual())));
					row.add(str(relative(v2 == null ? null : v2.getScores().get(key))));
				}
				writer.write(row.stream().map(String::valueOf).collect(Collectors.joining(",")));
				writer.write('\n');
			}
		}
	}

	/** Position label of a V2 rated product, from its stored ranking (design 2.4, applied by the front-api). */
	private static String level(Score v2Score, Product v2, VerticalConfig v2Conf) {
		if (v2Score == null || v2Score.getRanking() == null) {
			return null;
		}
		long count = v2.getRanking().getGlobalCount();
		if (count < 2) {
			return null;
		}
		return v2Conf.getImpactScoreConfig().positionLevel(v2Score.getRanking() / (double) (count - 1), count);
	}

	private static void writeWeights(Path path, VerticalConfig v1Conf, VerticalConfig v2Conf) throws IOException {
		Map<String, Double> w1 = normalised(v1Conf.getImpactScoreConfig().activeCriteriasPonderation());
		Map<String, Double> w2 = normalised(v2Conf.getImpactScoreConfig().activeCriteriasPonderation());
		Set<String> keys = new java.util.TreeSet<>(w1.keySet());
		keys.addAll(w2.keySet());
		List<String> lines = new ArrayList<>();
		lines.add("criterion,v1_weight,v2_weight,v2_scoring_override,v2_threshold,v2_eprel_required");
		ImpactScoreConfig config = v2Conf.getImpactScoreConfig();
		for (String key : keys) {
			lines.add(key + "," + str(w1.get(key)) + "," + str(w2.get(key)) + "," + (config.criteriaScoring(key) != null)
					+ "," + str(config.minRealWeightCoverage())
					+ "," + config.isEprelRequired());
		}
		Files.write(path, lines, StandardCharsets.UTF_8);
	}

	private static Map<String, Double> normalised(Map<String, Double> weights) {
		double total = weights.values().stream().filter(w -> w != null && w > 0).mapToDouble(Double::doubleValue).sum();
		Map<String, Double> ret = new TreeMap<>();
		weights.forEach((key, w) -> {
			if (w != null && w > 0) {
				ret.put(key, w / total);
			}
		});
		return ret;
	}

	/** Keys of both matrices, the sources of derived criteria and {@code DATA_QUALITY}. */
	private static Set<String> criterionKeys(VerticalConfig v1Conf, VerticalConfig v2Conf) {
		Set<String> keys = new java.util.TreeSet<>(v1Conf.getImpactScoreConfig().activeCriteriasPonderation().keySet());
		keys.addAll(v2Conf.getImpactScoreConfig().activeCriteriasPonderation().keySet());
		keys.add(DATA_QUALITY);
		for (String key : List.copyOf(keys)) {
			AttributeConfig attribute = v2Conf.getAttributesConfig().getAttributeConfigByKey(key);
			if (attribute != null && attribute.isDerivedScore()) {
				keys.addAll(attribute.getScoreSources());
			}
		}
		return keys;
	}

	private static Double relative(Score score) {
		return score == null || score.getRelativ() == null ? null : score.getRelativ().getValue();
	}

	/**
	 * Keeps, for each brand, the real {@code BRAND_*} scores of its most recently assessed product: a product
	 * scored by an earlier batch may hold brand scores the last batch no longer gave.
	 */
	private static void collectBrandScores(Product product, Map<String, BrandScores> brandScores) {
		if (product.brand() == null) {
			return;
		}
		long scoredAt = product.getImpactScoreMeta() == null ? 0 : product.getImpactScoreMeta().getScoredAt();
		BrandScores known = brandScores.get(product.brand());
		if (known != null && known.scoredAt() >= scoredAt) {
			return;
		}
		Map<String, Double> scores = new TreeMap<>();
		for (Score score : product.getScores().values()) {
			if (score.getName() == null || !score.getName().startsWith("BRAND_") || Boolean.TRUE.equals(score.getVirtual())
					|| score.getAbsolute() == null || score.getAbsolute().getValue() == null) {
				continue;
			}
			String provider = score.getMetadatas() != null && score.getMetadatas().get(BrandScoresAggregationService.PROVIDER) != null
					? score.getMetadatas().get(BrandScoresAggregationService.PROVIDER)
					: score.getName().substring("BRAND_".length(), score.getName().length() - "_SCORING".length())
							.toLowerCase(java.util.Locale.ROOT);
			scores.put(provider, score.getAbsolute().getValue());
		}
		brandScores.put(product.brand(), new BrandScores(scoredAt, scores));
	}

	/** Real brand scores of the most recently assessed product of a brand, by provider. */
	private record BrandScores(long scoredAt, Map<String, Double> byProvider) {
	}

	/** Returns, for a brand, a company whose normalised scores are the stored {@code BRAND_*} values. */
	private static BrandService brandService(Map<String, BrandScores> brandScores) {
		BrandService brandService = mock(BrandService.class);
		when(brandService.resolve(anyString())).thenAnswer(invocation -> {
			String name = invocation.getArgument(0);
			BrandScores known = brandScores.get(name);
			if (known == null || known.byProvider().isEmpty()) {
				return null;
			}
			Map<String, Double> scores = known.byProvider();
			Company company = new Company(name, name);
			scores.forEach((provider, value) -> {
				CompanyScore score = new CompanyScore();
				score.setValue(value);
				score.setScale(new ScoreScale(0.0, 100.0, true));
				company.getScores().put(provider, score);
			});
			Brand brand = new Brand(name);
			brand.setCompanyName(name);
			brand.setCompany(company);
			return brand;
		});
		return brandService;
	}

	/**
	 * Reads one product of the export, then elects again the attributes of {@code -Dimpactscore.simulation.reparse}
	 * as the aggregation does: the parser of the attribute over its sources, less a NUMERIC source whose cleaned value
	 * was rejected, an excluded datasource, and an EPREL warranty too low (GOU-5666) or equal to a support duration
	 * (GOU-5122). An attribute the parser no longer reads, or without any source left, is removed.
	 * An attribute without parser class is taken from {@link #aggregated}, and so is any attribute of a product exported
	 * with its raw attributes: a new synonym gives a value to a product that had none (GOU-5747).
	 */
	private static Product read(String line, VerticalConfig conf) throws Exception {
		Product product = EXPORT_READER.readValue(line, Product.class);
		for (String key : System.getProperty("impactscore.simulation.reparse", "").split(",")) {
			AttributeConfig reaggregated = key.isBlank() ? null
					: conf.getAttributesConfig().getAttributeConfigByKey(key.trim());
			if (reaggregated != null
					&& (!hasParserClass(reaggregated) || !product.getAttributes().getAll().isEmpty())) {
				IndexedAttribute elected = aggregated(product, reaggregated, conf);
				if (elected == null) {
					product.getAttributes().getIndexed().remove(reaggregated.getKey());
				} else {
					product.getAttributes().getIndexed().put(reaggregated.getKey(), elected);
				}
				continue;
			}
			IndexedAttribute indexed = key.isBlank() ? null : product.getAttributes().getIndexed().get(key.trim());
			AttributeConfig attributeConfig = indexed == null ? null
					: conf.getAttributesConfig().getAttributeConfigByKey(key.trim());
			if (attributeConfig == null || attributeConfig.getParser() == null) {
				continue;
			}
			ProductAttribute sources = new ProductAttribute();
			sources.setName(attributeConfig.getKey());
			sources.setSource(indexed.getSource().stream().filter(source -> !"".equals(source.getCleanedValue()))
					.collect(Collectors.toCollection(LinkedHashSet::new)));
			sources = AttributeRealtimeAggregationService.withoutExcludedSources(sources, attributeConfig);
			if (sources != null) {
				sources = AttributeRealtimeAggregationService.withoutLowEprelWarranty(sources, attributeConfig, conf);
			}
			if (sources != null) {
				sources = AGGREGATION.withoutEprelWarrantyEqualToSupport(sources, attributeConfig, conf,
						eprelSupportYears(product));
			}
			String value = sources == null ? null
					: attributeConfig.getParserInstance().parse(sources, attributeConfig, conf);
			if (value == null) {
				product.getAttributes().getIndexed().remove(attributeConfig.getKey());
			} else {
				indexed.setValue(value);
				indexed.setNumericValue(indexed.numericOrNull(value));
			}
		}
		return product;
	}

	private static boolean hasParserClass(AttributeConfig attributeConfig) {
		return attributeConfig.getParser() != null && attributeConfig.getParser().getClazz() != null
				&& !attributeConfig.getParser().getClazz().isBlank();
	}

	/**
	 * The indexed attribute the aggregation elects from the raw attributes of the export and from the sources already
	 * indexed for this attribute: an export may hold only some of the raw attributes, and an old source has no name.
	 * The attribute it is compared with ({@code parsers.ignoredUnlessAbove}, GOU-5744) comes with it: without its value,
	 * the rule would silently not apply.
	 */
	private static IndexedAttribute aggregated(Product product, AttributeConfig attributeConfig, VerticalConfig conf)
			throws Exception {
		Product scratch = new Product(product.getId());
		Map<String, ProductAttribute> all = scratch.getAttributes().getAll();
		all.putAll(product.getAttributes().getAll());
		addIndexedSources(product, attributeConfig, all);
		String referenceKey = conf.getParsers().getIgnoredUnlessAbove().get(attributeConfig.getKey());
		if (referenceKey != null) {
			addIndexedSources(product, conf.getAttributesConfig().getAttributeConfigByKey(referenceKey), all);
		}
		AGGREGATION.onProduct(scratch, conf);
		return scratch.getAttributes().getIndexed().get(attributeConfig.getKey());
	}

	/** Adds to the raw attributes the sources indexed for an attribute, unless their datasource is already there. */
	private static void addIndexedSources(Product product, AttributeConfig attributeConfig,
			Map<String, ProductAttribute> all) {
		IndexedAttribute indexed = product.getAttributes().getIndexed().get(attributeConfig.getKey());
		for (SourcedAttribute source : indexed == null ? Set.<SourcedAttribute>of() : indexed.getSource()) {
			String name = source.getName() == null ? attributeConfig.getSynonyms().get("all").iterator().next()
					: source.getName();
			ProductAttribute raw = all.computeIfAbsent(name, ignored -> new ProductAttribute());
			raw.setName(name);
			if (raw.getSource().stream()
					.noneMatch(known -> Objects.equals(known.getDataSourcename(), source.getDataSourcename()))) {
				raw.addSourceAttribute(source);
			}
		}
	}

	/** The durations the aggregation compares an EPREL warranty with (GOU-5122), read from the indexed attributes. */
	private static Set<Double> eprelSupportYears(Product product) {
		return AttributeRealtimeAggregationService.SUPPORT_DURATION_KEYS.stream()
				.map(product.getAttributes().getIndexed()::get).filter(Objects::nonNull)
				.flatMap(indexed -> indexed.getSource().stream())
				.filter(source -> EprelCompletionService.EPREL_DS_NAME.equals(source.getDataSourcename()))
				.map(source -> Double.valueOf(source.getValue())).collect(Collectors.toSet());
	}

	/**
	 * Applies {@code -Dimpactscore.simulation.params} or {@code v3-params}: per vertical id, the given fields replace
	 * those of the {@code v2} or {@code v3} block.
	 */
	private <T> void applyParams(Map<String, VerticalConfig> verticals, String property, Class<T> type,
			Function<ImpactScoreConfig, T> getter, BiConsumer<ImpactScoreConfig, T> setter) throws Exception {
		String params = System.getProperty("impactscore.simulation." + property);
		if (params == null || params.isBlank()) {
			return;
		}
		@SuppressWarnings("unchecked")
		Map<String, Object> byVertical = serialisation.fromYaml(Files.readString(Path.of(params)), Map.class);
		for (Map.Entry<String, Object> entry : byVertical.entrySet()) {
			VerticalConfig vertical = verticals.get(entry.getKey());
			assertThat(vertical).as("vertical %s of %s", entry.getKey(), params).isNotNull();
			ImpactScoreConfig config = vertical.getImpactScoreConfig();
			Map<String, Object> merged = serialisation.fromJsonTypeRef(serialisation.toJson(getter.apply(config)),
					new TypeReference<Map<String, Object>>() {
					});
			@SuppressWarnings("unchecked")
			Map<String, Object> fields = (Map<String, Object>) entry.getValue();
			merged.putAll(fields);
			setter.accept(config, serialisation.fromJson(serialisation.toJson(merged), type));
			config.refreshMethodologyRevision();
			LOGGER.info("Simulation parameters of {} : {}", entry.getKey(), fields);
		}
	}

	private static String overrides(List<String> ids, int version) {
		return ids.stream().map(id -> id + ":" + version).collect(Collectors.joining(","));
	}

	private List<VerticalConfig> configs(String overrides) throws Exception {
		VerticalsConfigService service = new VerticalsConfigService(serialisation, mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver(), overrides, Set.of(),
				ImpactScoreMethodology.parseBrandCriteriaVerticals(
						System.getProperty("impactscore.simulation.reserved-places-verticals")));
		return new ArrayList<>(service.getConfigsWithoutDefault());
	}

	private static Map<String, VerticalConfig> byId(List<VerticalConfig> configs) {
		return configs.stream().collect(Collectors.toMap(VerticalConfig::getId, c -> c));
	}

	private static String str(Object value) {
		return value == null ? "" : String.valueOf(value);
	}

	private static String csv(String value) {
		if (value == null) {
			return "";
		}
		String flat = value.replace('\n', ' ').replace('\r', ' ');
		return flat.contains(",") || flat.contains("\"") ? "\"" + flat.replace("\"", "\"\"") + "\"" : flat;
	}

	private static AggregationFacadeService aggregationFacadeService(Path logs, BrandService brandService) {
		ApiProperties apiProperties = new ApiProperties();
		apiProperties.setRootFolder(logs + "/");

		return new AggregationFacadeService(mock(ProductRepository.class), apiProperties, mock(Gs1PrefixService.class),
				mock(VerticalsConfigService.class), mock(BarcodeValidationService.class), brandService,
				mock(BlablaService.class), mock(IcecatFeatureResolver.class), mock(BarcodeForensicsService.class),
				ShippedSourceClasses.RESOLVER);
	}

	/** What the export holds for a product, read before any scoring. */
	private record Stored(long id, String brand, String model, String name, int offersCount, long lastChange,
			boolean excluded, Set<String> causes, Double storedValue, Integer version, long scoredAt, boolean ranked,
			boolean v2Excluded, Set<String> v2Causes, boolean v1Excluded, Set<String> v1Causes, Map<String, String> raw) {

		static Stored of(Product product, Set<String> keys, ExclusionRules.Result v2Exclusion,
				ExclusionRules.Result v1Exclusion) {
			Score ecoscore = product.getScores().get(ECOSCORE);
			ImpactScoreMeta meta = product.getImpactScoreMeta();
			Map<String, String> raw = new HashMap<>();
			for (String key : keys) {
				IndexedAttribute attribute = product.getAttributes().getIndexed().get(key);
				if (attribute != null) {
					raw.put(key, attribute.getValue());
				}
			}
			return new Stored(product.getId(), product.brand(), product.model(), product.bestName(),
					product.getOffersCount() == null ? 0 : product.getOffersCount(), product.getLastChange(),
					product.isExcluded(), product.getExcludedCauses() == null ? Set.of() : product.getExcludedCauses(),
					ecoscore == null ? null : ecoscore.getValue(), meta == null ? null : meta.getMethodologyVersion(),
					meta == null ? 0 : meta.getScoredAt(),
					product.getRanking() != null && product.getRanking().getGlobalCount() > 0, v2Exclusion.excluded(),
					v2Exclusion.excludedCauses(), v1Exclusion.excluded(), v1Exclusion.excludedCauses(), raw);
		}
	}
}
