package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.productindex.GlobalReindexService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.services.productrepository.services.ProductIndexWriter.ScriptedUpdate;
import org.open4goods.services.productrepository.workers.IndexationRejections;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.RefreshPolicy;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Conflicts;
import co.elastic.clients.elasticsearch._types.OpType;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch.tasks.GetTasksResponse;
import co.elastic.clients.json.JsonData;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Clean reindex of the global index (ADR 0026, section 6) on a real Elasticsearch: lean target created by the api, a
 * throttled {@code _reindex} in progress while the {@link ProductIndexWriter} deletes, updates and rewrites products
 * not copied yet, then the replay, then the api startup on the lean index after the switch. The startup creates nothing
 * while a configured vertical has no index of its own (GOU-4938).
 * <p>
 * {@code mvn -Pit verify -pl api -am -Dit.test=GlobalReindexIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false}
 */
@SharedElasticsearch
class GlobalReindexIT {

	private static final String OLD = "products-old";

	private static final String NEW = "products-new";

	private static final IndexCoordinates GLOBAL = IndexCoordinates.of(Product.INDEX_ALIAS);

	private static final int PRODUCTS = 12;

	static ElasticsearchClient client;

	static ElasticsearchTemplate operations;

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
		operations.setRefreshPolicy(RefreshPolicy.IMMEDIATE);
	}

	/** A failure before the end of the throttled copy leaves its task running on the cluster shared by the JVM. */
	@AfterEach
	void cancelTheCopy() throws IOException {
		client.tasks().cancel(c -> c.actions("*reindex").waitForCompletion(true));
		SharedElasticsearchContainer.deleteIndices();
	}

	@Test
	void aVerticalWithoutIndexRefusesTheReindex() throws IOException {
		IndexOperations products = operations.indexOps(Product.class);
		client.indices().create(r -> r.index(OLD).aliases(Product.INDEX_ALIAS, a -> a)
				.settings(s -> s.withJson(new StringReader(products.createSettings().toJson())))
				.mappings(m -> m.withJson(new StringReader(products.createMapping().toJson()))));
		Logger logger = (Logger) LoggerFactory.getLogger(GlobalReindexService.class);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			// The startup hook returns: the api goes on starting
			service(List.of("tv"), "tv", "oven", "freezer").afterSingletonsInstantiated();
		} finally {
			logger.detachAppender(appender);
		}
		assertThat(appender.list).singleElement().satisfies(event -> {
			assertThat(event.getLevel()).isEqualTo(Level.ERROR);
			assertThat(event.getFormattedMessage())
					.startsWith("Clean reindex refused: verticals [freezer, oven] of the 3 configured are missing from "
							+ "product-index.vertical-indexes");
		});

		// The writer is still configured for the double write: the global index is written, nothing is auto-created
		ProductIndexWriter writer = new ProductIndexWriter(operations, List.of(), new IndexationRejections(), true);
		Product deleted = product(1, "ECOSCORE", "WEIGHT");
		writer.index(List.of(deleted, product(2, "ECOSCORE", "WEIGHT")), GLOBAL);
		writer.delete(deleted, GLOBAL);

		assertThat(exists(OLD, 1)).isFalse();
		assertThat(exists(OLD, 2)).isTrue();
		assertThat(client.indices().get(r -> r.index("*")).indices()).containsOnlyKeys(OLD);
		assertThat(client.indices().existsAlias(r -> r.name(ProductIndexWriter.NEXT_GLOBAL_ALIAS)).value()).isFalse();
	}

	@Test
	void writesDuringTheCopyAreReplayedOnTheLeanIndex() throws Exception {
		// The production index: product-mappings.json, the alias products and a legacy root object (reviewMetadata)
		IndexOperations products = operations.indexOps(Product.class);
		client.indices().create(r -> r.index(OLD).aliases(Product.INDEX_ALIAS, a -> a)
				.settings(s -> s.withJson(new StringReader(products.createSettings().toJson())))
				.mappings(m -> m.withJson(new StringReader(products.createMapping().toJson()))));
		client.indices().putMapping(r -> r.index(OLD).withJson(new StringReader("""
				{"properties": {"reviewMetadata": {"properties": {"locales": {"properties": {"fr": {"properties": {
				  "createdMs": {"type": "long"}, "enoughData": {"type": "boolean"}}}}}}}}}""")));
		for (long id = 1; id <= PRODUCTS; id++) {
			operations.save(product(id, "ECOSCORE_" + id, "WEIGHT_" + id), GLOBAL);
		}
		client.update(u -> u.index(OLD).id("1").doc(Map.of("reviewMetadata", Map.of("locales", Map.of("fr",
				Map.of("enoughData", true))))).refresh(Refresh.True), Map.class);

		GlobalReindexService service = service(List.of("tv", "oven"), "tv", "oven");
		service.createTarget();
		// A second startup keeps what exists
		service.createTarget();
		assertThat(client.indices().getAlias(r -> r.name(ProductIndexWriter.NEXT_GLOBAL_ALIAS)).aliases())
				.containsOnlyKeys(NEW);
		assertThat(client.indices().exists(r -> r.index(ProductIndexWriter.REPLAY_INDEX)).value()).isTrue();
		assertThat(GlobalReindexService.isLean(mapping(NEW))).isTrue();
		assertThat(GlobalReindexService.isLean(mapping(OLD))).isFalse();
		assertThat(client.indices().getSettings(r -> r.index(NEW)).get(NEW).settings().index().codec())
				.isEqualTo("best_compression");

		// One product per batch, then 100 s between two batches: the copy stays in progress
		String task = client.reindex(r -> r.source(s -> s.index(OLD).size(1))
				.dest(d -> d.index(NEW).opType(OpType.Create)).conflicts(Conflicts.Proceed)
				.requestsPerSecond(0.01f).waitForCompletion(false)).task();
		List<Long> notCopied = List.of();
		for (int attempt = 0; attempt < 100 && notCopied.size() != PRODUCTS - 1; attempt++) {
			Thread.sleep(100);
			client.indices().refresh(r -> r.index(NEW));
			notCopied = LongStream.rangeClosed(1, PRODUCTS).boxed().filter(id -> !exists(NEW, id)).toList();
		}
		assertThat(notCopied).as("the first batch only is copied").hasSize(PRODUCTS - 1);
		// Product 1 keeps its legacy reviewMetadata for the checks below
		List<Long> touched = notCopied.stream().filter(id -> id != 1).toList();
		long deleted = touched.get(0);
		long updated = touched.get(1);
		long rewritten = touched.get(2);

		ProductIndexWriter writer = new ProductIndexWriter(operations, List.of(), new IndexationRejections(), true);
		writer.delete(new Product(deleted), GLOBAL);
		writer.update(client, Product.INDEX_ALIAS, List.of(new ScriptedUpdate(String.valueOf(updated), null,
				"ctx._source.offersCount = params.count", Map.of("count", JsonData.of(42)))), 0, Refresh.True);
		Product rewrite = product(rewritten, "ECOSCORE", "WEIGHT");
		rewrite.setOffersCount(7);
		writer.index(rewrite, GLOBAL);
		client.indices().refresh(r -> r.index(ProductIndexWriter.REPLAY_INDEX));
		assertThat(client.search(s -> s.index(ProductIndexWriter.REPLAY_INDEX), Map.class).hits().hits())
				.extracting(h -> h.id()).containsExactlyInAnyOrder(String.valueOf(deleted), String.valueOf(updated));

		client.reindexRethrottle(r -> r.taskId(task).requestsPerSecond(-1f));
		GetTasksResponse done = client.tasks().get(t -> t.taskId(task).waitForCompletion(true)
				.timeout(ti -> ti.time("60s")));
		assertThat(done.completed()).isTrue();
		assertThat(done.error()).isNull();
		assertThat(String.valueOf(done.response().toJson())).contains("\"failures\":[]");
		client.indices().refresh(r -> r.index(NEW));

		// The copy brought back the deleted product and the former version of the updated one
		assertThat(exists(NEW, deleted)).isTrue();
		assertThat(source(NEW, updated).get("offersCount")).isNotEqualTo(42);
		assertThat(source(NEW, rewritten).get("offersCount")).as("op_type create keeps the double write").isEqualTo(7);

		assertThat(service.replay()).isEqualTo(new GlobalReindexService.Replay(1, 1, 0));
		client.indices().refresh(r -> r.index(NEW));

		assertThat(exists(NEW, deleted)).isFalse();
		assertThat(source(NEW, updated).get("offersCount")).isEqualTo(42);
		assertThat(client.count(c -> c.index(ProductIndexWriter.REPLAY_INDEX)).count()).isZero();
		assertThat(client.count(c -> c.index(NEW)).count()).isEqualTo(client.count(c -> c.index(OLD)).count())
				.isEqualTo(PRODUCTS - 1);
		assertThat(source(NEW, 1)).containsKeys("reviewMetadata", "scores", "attributes");
		long oldFields = ProductIndexMappingRunner.fieldCount(mapping(OLD).get("properties"));
		long newFields = ProductIndexMappingRunner.fieldCount(mapping(NEW).get("properties"));
		assertThat(newFields).isLessThan(oldFields - 2 * PRODUCTS);

		// Switch, then the api startup puts the lean mapping on the lean index instead of failing
		client.indices().updateAliases(r -> r
				.actions(a -> a.remove(x -> x.index(OLD).alias(Product.INDEX_ALIAS)))
				.actions(a -> a.add(x -> x.index(NEW).alias(Product.INDEX_ALIAS)))
				.actions(a -> a.remove(x -> x.index(NEW).alias(ProductIndexWriter.NEXT_GLOBAL_ALIAS))));
		assertThat(new ProductIndexMappingRunner(operations, client, Duration.ofMillis(1)).applyMapping())
				.isEqualTo(Optional.of(ProductIndexMappingRunner.Action.MAPPING_UPDATED));
		assertThat(GlobalReindexService.isLean(mapping(NEW))).isTrue();
		assertThat(ProductIndexMappingRunner.fieldCount(mapping(NEW).get("properties"))).isEqualTo(newFields);
	}

	private static GlobalReindexService service(List<String> verticalIndexes, String... configured) {
		VerticalsConfigService verticals = mock(VerticalsConfigService.class);
		when(verticals.getConfigsWithoutDefault()).thenReturn(Stream.of(configured).map(id -> {
			VerticalConfig vertical = new VerticalConfig();
			vertical.setId(id);
			return vertical;
		}).toList());
		return new GlobalReindexService(operations, client, NEW, "best_compression", verticalIndexes, verticals);
	}

	private static Product product(long id, String scoreKey, String attributeKey) {
		Product product = new Product(id);
		product.getScores().put(scoreKey, new Score(scoreKey, 4.5d));
		product.getAttributes().getIndexed().put(attributeKey, new IndexedAttribute(attributeKey, "12.5"));
		return product;
	}

	private static Map<String, Object> mapping(String index) throws IOException {
		return operations.indexOps(IndexCoordinates.of(index)).getMapping();
	}

	private static boolean exists(String index, long id) {
		try {
			return client.exists(e -> e.index(index).id(String.valueOf(id))).value();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> source(String index, long id) throws IOException {
		return client.get(g -> g.index(index).id(String.valueOf(id)), Map.class).source();
	}
}
