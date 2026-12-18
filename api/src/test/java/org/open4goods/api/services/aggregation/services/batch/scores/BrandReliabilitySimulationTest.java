package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.BufferedReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.open4goods.api.config.yml.BrandReliabilityFlag;
import org.open4goods.api.services.aggregation.aggregator.ScoringBatchedAggregator;
import org.open4goods.api.services.aggregation.services.batch.scores.BrandReliabilityResolver.BrandReliability;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Offline simulation of the {@code BRAND_RELIABILITY} criterion before its activation (GOU-4410, study GOU-3874).
 * Never runs in CI: it needs an export of production, which stays outside the repository, and writes one CSV file.
 *
 * <p>Input {@code -Dbrand-reliability.simulation.input}: one JSON line per product ({@code _source} under
 * {@code _source}, as written by the {@code es_export.py} client of the Elasticsearch reading connector), holding the
 * stored sub-scores ({@code scores.*}), {@code impactScoreMeta}, the brand and the routing attributes of the
 * barometer families. The connector cannot read the whole product, so the scoring chain is not run from the
 * attributes: the V2 ImpactScore is computed again from the stored sub-scores, as the batch does after their
 * relativisation, by the real {@link BrandReliabilityAggregationService} and {@link EcoScoreAggregationService}:
 * <ul>
 * <li>{@code off}: configuration of the working tree, flag empty, as in production;</li>
 * <li>{@code on}: flag on every vertical with an ImpactScore, {@code PROLINE} excluded, matrix with the brand
 * criteria.</li>
 * </ul>
 * The {@code off} run must reproduce the stored ImpactScore (fidelity check of the report). Brand referential
 * {@code -Dbrand-reliability.simulation.referential} (the {@code brands-company-mapping.json} of a given commit).
 * Output {@code -Dbrand-reliability.simulation.output} (default {@code target/brand-reliability-simulation}):
 * {@code products.csv}, read by {@code scripts/impactscore/brand_reliability_report.py}.
 */
@EnabledIfSystemProperty(named = "brand-reliability.simulation.input", matches = ".+")
class BrandReliabilitySimulationTest {

	private static final Logger LOGGER = LoggerFactory.getLogger(BrandReliabilitySimulationTest.class);

	private static final String EXCLUDED_BRANDS = "PROLINE";

	/** Reader of the export, see {@code ImpactScoreSimulationTest}. */
	private static final JsonMapper EXPORT_READER = JsonMapper.builder()
			.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
			.changeDefaultPropertyInclusion(v -> JsonInclude.Value.construct(JsonInclude.Include.NON_EMPTY,
					JsonInclude.Include.NON_EMPTY))
			.disable(MapperFeature.DETECT_PARAMETER_NAMES)
			.build();

	@Test
	void simulate() throws Exception {
		Path input = Path.of(System.getProperty("brand-reliability.simulation.input"));
		Path referential = Path.of(System.getProperty("brand-reliability.simulation.referential"));
		Path output = Path.of(System.getProperty("brand-reliability.simulation.output",
				"target/brand-reliability-simulation"));
		Files.createDirectories(output);

		SerialisationService serialisation = new SerialisationService();
		String referentialJson = Files.readString(referential);
		BrandService brandService = new BrandService(null, serialisation, () -> referentialJson, id -> "{}");

		Map<String, List<String>> lines = new TreeMap<>();
		try (BufferedReader reader = Files.newBufferedReader(input, StandardCharsets.UTF_8)) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (!line.isBlank()) {
					JsonNode source = EXPORT_READER.readTree(line).get("_source");
					lines.computeIfAbsent(source.get("vertical").asString(), k -> new ArrayList<>())
							.add(source.toString());
				}
			}
		}
		Map<String, VerticalConfig> off = configs(serialisation, Set.of());
		Set<String> verticals = off.values().stream().filter(v -> v.getImpactScoreConfig() != null
				&& v.getImpactScoreConfig().getV2() != null && lines.containsKey(v.getId()))
				.map(VerticalConfig::getId).collect(Collectors.toCollection(java.util.TreeSet::new));
		Map<String, VerticalConfig> on = configs(serialisation, verticals);
		BrandReliabilityFlag flag = BrandReliabilityFlag.parse(String.join(",", verticals), EXCLUDED_BRANDS, id -> true);
		BrandReliabilityResolver resolver = new BrandReliabilityResolver(brandService, flag.excludedBrands(),
				LocalDate.now());

		List<String> rows = new ArrayList<>();
		rows.add("vertical,gtin,id,brand,model,stored_status,stored_reason,stored_revision,stored_value,stored_coverage,"
				+ "brand_outcome,family,reliability,off_revision,off_status,off_reason,off_coverage,off_value,"
				+ "on_revision,on_status,on_reason,on_coverage,on_value");
		for (String id : verticals) {
			List<Product> offProducts = read(lines.get(id));
			List<Product> onProducts = read(lines.get(id));
			Map<Long, Stored> stored = new LinkedHashMap<>();
			offProducts.forEach(p -> stored.put(p.getId(), Stored.of(p, resolver.resolve(p, id))));
			score(brandService, BrandReliabilityFlag.DISABLED, offProducts, off.get(id));
			score(brandService, flag, onProducts, on.get(id));
			Map<Long, Product> onById = onProducts.stream().collect(Collectors.toMap(Product::getId, p -> p));
			for (Product offProduct : offProducts) {
				Product onProduct = onById.get(offProduct.getId());
				Stored s = stored.get(offProduct.getId());
				rows.add(String.join(",", id, s.gtin, String.valueOf(offProduct.getId()), csv(s.brand), csv(s.model),
						str(s.status), str(s.reason), str(s.revision), str(s.value), str(s.coverage), csv(s.outcome),
						csv(s.family), str(s.reliability), assessed(offProduct, off.get(id)),
						assessed(onProduct, on.get(id))));
			}
			LOGGER.info("{} : {} products, revision off {}, on {}", id, offProducts.size(),
					off.get(id).getImpactScoreConfig().getMethodologyRevision(),
					on.get(id).getImpactScoreConfig().getMethodologyRevision());
		}
		Files.write(output.resolve("products.csv"), rows, StandardCharsets.UTF_8);
		assertThat(rows).hasSizeGreaterThan(1);
	}

	/** The two services of the batch that build the V2 ImpactScore from the relativised sub-scores. */
	private static void score(BrandService brandService, BrandReliabilityFlag flag, List<Product> products,
			VerticalConfig vertical) {
		new ScoringBatchedAggregator(List.of(new BrandReliabilityAggregationService(LOGGER, brandService, flag),
				new EcoScoreAggregationService(LOGGER))).score(products, vertical);
	}

	private static String assessed(Product product, VerticalConfig vertical) {
		ImpactScoreMeta meta = product.getImpactScoreMeta();
		Score ecoscore = product.getScores().get("ECOSCORE");
		return String.join(",", vertical.getImpactScoreConfig().getMethodologyRevision(),
				str(meta == null ? null : meta.getStatus()), str(meta == null ? null : meta.getNotRatedReason()),
				str(meta == null ? null : meta.getRealWeightCoverage()), str(ecoscore == null ? null : ecoscore.getValue()));
	}

	private static List<Product> read(List<String> sources) throws Exception {
		List<Product> products = new ArrayList<>();
		for (String source : sources) {
			products.add(EXPORT_READER.readValue(source, Product.class));
		}
		return products;
	}

	private static Map<String, VerticalConfig> configs(SerialisationService serialisation, Set<String> brandVerticals)
			throws Exception {
		VerticalsConfigService service = new VerticalsConfigService(serialisation, mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver(), null, brandVerticals);
		return service.getConfigsWithoutDefault().stream().collect(Collectors.toMap(VerticalConfig::getId, c -> c));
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

	/** What the export holds for a product, and its brand value, read before any scoring. */
	private record Stored(String gtin, String brand, String model, String status,
			String reason, String revision, Double value, Double coverage, String outcome,
			String family, Double reliability) {

		static Stored of(Product product, BrandReliability reliability) {
			ImpactScoreMeta meta = product.getImpactScoreMeta();
			Score ecoscore = product.getScores().get("ECOSCORE");
			return new Stored(product.getGtinInfos() == null ? "" : product.getGtinInfos().getNormalizedGtin14(),
					product.brand(), product.model(), meta == null ? null : meta.getStatus(),
					meta == null ? null : meta.getNotRatedReason(), meta == null ? null : meta.getMethodologyRevision(),
					ecoscore == null ? null : ecoscore.getValue(), meta == null ? null : meta.getRealWeightCoverage(),
					reliability.outcome(), reliability.family() == null ? null : reliability.family().getFamily(),
					reliability.value());
		}
	}
}
