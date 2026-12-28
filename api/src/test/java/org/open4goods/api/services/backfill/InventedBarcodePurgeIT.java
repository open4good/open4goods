package org.open4goods.api.services.backfill;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.provider.Arguments;
import org.open4goods.model.product.Product;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;

/**
 * GOU-5309 against a real Elasticsearch, on the real products mapping: the dry run writes nothing, the deletion takes
 * only the products that meet every condition, and the script keeps a product changed since it was read.
 *
 * <p>Run by failsafe: same command as {@link BackfillEngineIT}, with {@code -Dit.test=InventedBarcodePurgeIT}.
 */
@SharedElasticsearch
class InventedBarcodePurgeIT {

	private static final String INDEX = Product.INDEX_ALIAS;

	/** Invented products indexed, ids from {@link #FIRST_ID}. */
	private static final int INVENTED = 12;
	private static final long FIRST_ID = 3_004_390_000_000L;

	static ElasticsearchClient client;
	static ElasticsearchOperations operations;

	@TempDir
	Path tmp;

	/** Sources of the products to keep, by id. */
	private final Map<String, Map<String, Object>> neighbours = new HashMap<>();

	@BeforeAll
	static void connect() {
		client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(ClientConfiguration.builder()
				.connectedTo(SharedElasticsearchContainer.httpHostAddress()).build()));
		ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
		SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
		mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
		MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
		converter.setConversions(conversions);
		converter.afterPropertiesSet();
		operations = new ElasticsearchTemplate(client, converter);
	}

	@BeforeEach
	void createIndex() throws IOException {
		IndexOperations productOperations = operations.indexOps(Product.class);
		productOperations.create(productOperations.createSettings(), productOperations.createMapping());
		for (int i = 0; i < INVENTED; i++) {
			index(String.valueOf(FIRST_ID + i), InventedBarcodePurgeOperationTest.invented());
		}
		long id = 3_009_000_000_000L;
		for (Map<String, Object> source : neighbourSources()) {
			neighbours.put(String.valueOf(id), source);
			index(String.valueOf(id++), source);
		}
		refresh();
	}

	@AfterEach
	void deleteIndex() throws IOException {
		client.indices().delete(r -> r.index(INDEX).ignoreUnavailable(true));
	}

	@Test
	void dryRunCountsWithoutWriting() throws IOException {
		BackfillReport report = engine().run(new InventedBarcodePurgeOperation(), options(true), null, null,
				() -> false, r -> { });

		assertThat(report.matchedProducts()).isEqualTo(INVENTED);
		assertThat(report.writtenProducts()).isZero();
		assertThat(report.labelCounts()).isEqualTo(Map.of("created=2026-12", (long) INVENTED));
		assertThat(report.sampleIds()).hasSize(INVENTED);
		// The neighbours without prefix 300 are not even read
		assertThat(report.details().get("kept")).isEqualTo(Map.of("CREATED_BEFORE", 1L, "HAS_VERTICAL", 1L, "MIXED", 1L,
				"NOT_EXCLUDED", 1L, "OTHER_DATASOURCES", 1L, "OTHER_OFFERS", 2L, "UNEXPECTED_SHAPE",
				(long) neighbours.size() - 9));
		assertThat(report.backupFile()).isNull();
		assertThat(invented()).hasSize(INVENTED);
		assertNeighboursUntouched();
	}

	@Test
	void deletesOnlyTheInventedProductsOnceSavedThenNothing() throws IOException {
		Path backup = tmp.resolve("purge.jsonl");
		BackfillReport report = engine().run(new InventedBarcodePurgeOperation(), options(false), backup, null,
				() -> false, r -> { });

		assertThat(report.writtenProducts()).isEqualTo(INVENTED);
		assertThat(report.failedProducts()).isZero();
		assertThat(Files.readAllLines(backup, StandardCharsets.UTF_8)).hasSize(INVENTED).contains(
				"{\"id\":\"3004390000000\",\"data\":{\"creationDate\":" + InventedBarcodePurgeOperationTest.CREATED
						+ ",\"sku\":[\"300211049 1001\"],\"urls\":[\"https://moto-axxe.fr/p\"]}}");
		assertThat(invented()).isEmpty();
		assertNeighboursUntouched();

		refresh();
		BackfillReport second = engine().run(new InventedBarcodePurgeOperation(), options(false),
				tmp.resolve("second.jsonl"), null, () -> false, r -> { });
		assertThat(second.matchedProducts()).isZero();
		assertThat(second.writtenProducts()).isZero();
	}

	/** GOU-5477: a product created at the bound is deleted, one created 1 ms before is kept. */
	@Test
	void keepsTheProductsCreatedBeforeTheBound() throws IOException {
		String atBound = String.valueOf(FIRST_ID + INVENTED);
		String before = String.valueOf(FIRST_ID + INVENTED + 1);
		index(atBound, InventedBarcodePurgeOperationTest.with("creationDate", InventedBarcodePurgeOperationTest.AT_BOUND));
		index(before,
				InventedBarcodePurgeOperationTest.with("creationDate", InventedBarcodePurgeOperationTest.AT_BOUND - 1));
		refresh();

		BackfillReport report = engine().run(new InventedBarcodePurgeOperation(), options(false),
				tmp.resolve("purge.jsonl"), null, () -> false, r -> { });

		assertThat(report.writtenProducts()).isEqualTo(INVENTED + 1);
		assertThat(report.labelCounts()).isEqualTo(Map.of("created=2026-12", (long) INVENTED, "created=2025-12", 1L));
		// The neighbour created 1 ms before the bound, and this one
		assertThat(((Map<?, ?>) report.details().get("kept")).get("CREATED_BEFORE")).isEqualTo(2L);
		assertThat(invented()).containsExactly(before);
		assertThat(client.get(r -> r.index(INDEX).id(before), Map.class).version()).isEqualTo(1L);
		assertNeighboursUntouched();
	}

	/**
	 * Each product meets the conditions when read, then loses one before the bulk: the script alone keeps it. Among
	 * them (GOU-5477): created 1 ms before the bound, without creationDate, creationDate not a number.
	 */
	@Test
	void productChangedSinceItWasReadIsKept() throws IOException {
		List<Map<String, Object>> changes = neighbourSources();
		Map<String, Map<String, Object>> changed = new HashMap<>();
		for (int i = 0; i < changes.size(); i++) {
			index(String.valueOf(FIRST_ID + i), InventedBarcodePurgeOperationTest.invented());
			changed.put(String.valueOf(FIRST_ID + i), changes.get(i));
		}
		refresh();
		InventedBarcodePurgeOperation purge = new InventedBarcodePurgeOperation();
		BackfillOperation changedMeanwhile = new BackfillOperation() {
			@Override
			public String name() {
				return purge.name();
			}

			@Override
			public Query query() {
				return purge.query();
			}

			@Override
			public List<String> sourceFields() {
				return purge.sourceFields();
			}

			@Override
			public Optional<BackfillChange> plan(String id, Map<String, Object> source) {
				Optional<BackfillChange> change = purge.plan(id, source);
				if (change.isPresent()) {
					try {
						index(id, changed.get(id));
					} catch (IOException e) {
						throw new UncheckedIOException(e);
					}
				}
				return change;
			}

			@Override
			public String restoreScript() {
				return null;
			}
		};

		BackfillReport report = engine().run(changedMeanwhile, options(false), null, null, () -> false, r -> { });

		assertThat(report.matchedProducts()).isEqualTo(changes.size());
		assertThat(report.writtenProducts()).isZero();
		assertThat(report.failedProducts()).isZero();
		assertThat(report.unchangedProducts()).isEqualTo(changes.size());
		assertThat(invented()).hasSize(changes.size());
	}

	@Test
	void stoppedRunResumesFromItsCursor() throws IOException {
		Path backup = tmp.resolve("purge.jsonl");
		AtomicBoolean stop = new AtomicBoolean();
		BackfillReport stopped = engine().run(new InventedBarcodePurgeOperation(), options(false), backup, null,
				stop::get, r -> stop.set(true));

		assertThat(stopped.stopReason()).isEqualTo(BackfillReport.STOP_REQUESTED);
		assertThat(stopped.scannedProducts()).isEqualTo(5);

		BackfillReport resumed = engine().run(new InventedBarcodePurgeOperation(), options(false), backup,
				stopped.cursor(), () -> false, r -> { });

		assertThat(resumed.stopReason()).isNull();
		assertThat(stopped.writtenProducts() + resumed.writtenProducts()).isEqualTo(INVENTED);
		assertThat(Files.readAllLines(backup, StandardCharsets.UTF_8)).hasSize(INVENTED);
		assertThat(invented()).isEmpty();
		assertNeighboursUntouched();
	}

	@SuppressWarnings("unchecked")
	private static List<Map<String, Object>> neighbourSources() {
		return InventedBarcodePurgeOperationTest.neighbours().map(Arguments::get)
				.map(arguments -> (Map<String, Object>) arguments[1]).toList();
	}

	private static BackfillEngine engine() {
		return new BackfillEngine(client, INDEX, Duration.ofMinutes(1));
	}

	private static BackfillOptions options(boolean dryRun) {
		return new BackfillOptions(dryRun, 5, 0, false);
	}

	private static void index(String id, Map<String, Object> source) throws IOException {
		Map<String, Object> document = new HashMap<>(source);
		document.put("id", Long.valueOf(id));
		client.index(r -> r.index(INDEX).id(id).document(document));
	}

	/** Ids of the invented products still there, by realtime get. */
	private static List<String> invented() throws IOException {
		List<String> found = new ArrayList<>();
		for (int i = 0; i < 100; i++) {
			String id = String.valueOf(FIRST_ID + i);
			if (client.exists(r -> r.index(INDEX).id(id)).value()) {
				found.add(id);
			}
		}
		return found;
	}

	/** Neither deleted nor written: still at their first version. */
	private void assertNeighboursUntouched() throws IOException {
		for (String id : neighbours.keySet()) {
			assertThat(client.get(r -> r.index(INDEX).id(id), Map.class).version()).as(id).isEqualTo(1L);
		}
	}

	private static void refresh() throws IOException {
		client.indices().refresh(r -> r.index(INDEX));
	}
}
