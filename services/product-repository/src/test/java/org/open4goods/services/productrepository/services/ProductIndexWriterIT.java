package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringReader;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductPartialUpdateField;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.model.product.Score;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.open4goods.services.productrepository.workers.IndexationRejections;
import org.open4goods.services.productrepository.workers.ProductWrite;
import org.open4goods.services.productrepository.workers.StoredVertical;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.MultiGetItem;
import org.springframework.data.elasticsearch.core.RefreshPolicy;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.Query;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;

/**
 * {@link ProductIndexWriter} on a real Elasticsearch (ADR 0026, section 2): the global index and the vertical aliases
 * {@code products-v-tv}, {@code products-v-smartphones} and {@code products-v-laptop}, the last one on a
 * write-blocked index: full writes, partial updates through {@link ProductRepository} and the reconciliation.
 * {@code oven} is listed without an index, as a vertical whose creation failed at the api startup.
 */
@SharedElasticsearch
class ProductIndexWriterIT {

	private static final IndexCoordinates GLOBAL = IndexCoordinates.of(Product.INDEX_ALIAS);

	/** A vertical mapping reduced to what the writer reads: the declared score and attribute keys */
	private static final String VERTICAL_MAPPING = """
			{"dynamic": false, "properties": {
			  "vertical": {"type": "keyword"},
			  "scores": {"properties": {"ECOSCORE": {"properties": {"value": {"type": "double"}}}}},
			  "attributes": {"properties": {"indexed": {"properties": {
			    "CLASSE_ENERGY": {"properties": {"value": {"type": "keyword"}}}}}}}}}""";

	private static ElasticsearchTemplate operations;

	private final IndexationRejections rejections = new IndexationRejections();

	private final ProductIndexWriter writer = new ProductIndexWriter(operations, List.of("tv", "smartphones", "laptop"),
			rejections);

	private static long nextId = 1;

	/** Ids of each multi-get sent, and number of the other raw requests: the bulks, once the mappings are read. */
	private static final List<List<String>> MULTI_GETS = new ArrayList<>();
	private static final AtomicInteger RAW_REQUESTS = new AtomicInteger();

	@BeforeAll
	static void createIndexes() {
		operations = new CountingTemplate(ElasticsearchClients.createImperative(
				Rest5Clients.getRest5Client(ClientConfiguration.builder()
						.connectedTo(SharedElasticsearchContainer.httpHostAddress()).build()), null, new Jackson3JsonpMapper()),
				ElasticsearchTestConverters.springBootConverter());
		operations.setRefreshPolicy(RefreshPolicy.IMMEDIATE);
		operations.indexOps(Product.class).createWithMapping();
		createVerticalIndex("tv", false);
		createVerticalIndex("smartphones", false);
		createVerticalIndex("laptop", true);
	}

	/** Records the reads of the previous verticals and the bulks (GOU-5711). */
	private static final class CountingTemplate extends ElasticsearchTemplate {

		private CountingTemplate(ElasticsearchClient client, ElasticsearchConverter converter) {
			super(client, converter);
		}

		@Override
		public <T> List<MultiGetItem<T>> multiGet(Query query, Class<T> type, IndexCoordinates index) {
			MULTI_GETS.add(List.copyOf(query.getIds()));
			return super.multiGet(query, type, index);
		}

		@Override
		public <T> T execute(ClientCallback<T> callback) {
			RAW_REQUESTS.incrementAndGet();
			return super.execute(callback);
		}
	}

	private static void createVerticalIndex(String vertical, boolean writeBlocked) {
		String alias = ProductIndexWriter.verticalIndex(vertical);
		operations.execute(client -> client.indices().create(r -> r.index(alias + "-1")
				.aliases(alias, a -> a)
				.mappings(m -> m.withJson(new StringReader(VERTICAL_MAPPING)))
				.settings(s -> s.withJson(new StringReader("{\"index.blocks.write\": " + writeBlocked + "}")))));
	}

	private static Product product(String vertical) {
		Product product = new Product(nextId++);
		product.setVertical(vertical);
		return product;
	}

	private static boolean holds(String index, Product product) {
		return operations.get(String.valueOf(product.getId()), Map.class, IndexCoordinates.of(index)) != null;
	}

	@Test
	void changeOfVerticalMovesTheProductBetweenVerticalIndexes() {
		Product product = product("tv");
		writer.index(List.of(product), GLOBAL);
		assertThat(holds("products-v-tv", product)).isTrue();

		// The caller does not tell the previous vertical: the writer reads it from the global index
		Product moved = product("smartphones");
		moved.setId(product.getId());
		writer.index(List.of(moved), GLOBAL);

		assertThat(operations.get(String.valueOf(product.getId()), Product.class, GLOBAL).getVertical())
				.isEqualTo("smartphones");
		assertThat(holds("products-v-smartphones", product)).isTrue();
		assertThat(holds("products-v-tv", product)).isFalse();
		assertThat(rejections.snapshot().total()).isZero();
	}

	@Test
	void productWithoutVerticalIsWrittenToTheGlobalIndexOnly() {
		Product unclassified = product(null);
		Product leaving = product("tv");
		Product unlisted = product("washing-machine");
		writer.index(List.of(leaving), GLOBAL);

		leaving.setVertical(null);
		writer.index(List.of(unclassified, leaving, unlisted), GLOBAL);

		assertThat(holds(Product.INDEX_ALIAS, unclassified)).isTrue();
		assertThat(holds(Product.INDEX_ALIAS, leaving)).isTrue();
		assertThat(holds(Product.INDEX_ALIAS, unlisted)).isTrue();
		assertThat(holds("products-v-tv", leaving)).isFalse();
		assertThat(operations.indexOps(IndexCoordinates.of("products-v-washing-machine")).exists()).isFalse();
		assertThat(rejections.snapshot().total()).isZero();
	}

	/** GOU-5711: the vertical the aggregation read goes with the write, down to the bulk of the worker. */
	@Test
	void writeOfAProductReadByTheAggregationReadsNoVertical() throws Exception {
		Product unchanged = product("tv");
		Product moving = product("tv");
		Product unclassified = product(null);
		Product created = product("smartphones");
		writer.index(List.of(unchanged, moving, unclassified, product("smartphones")), GLOBAL);
		ProductRepository repository = withoutWorkers("tv", "smartphones");
		// The mappings of both vertical indexes are read once per writer, here
		repository.store(List.of(product("tv"), product("smartphones")));

		AggregationLookup read = repository.multiGetForAggregation(
				List.of(unchanged.getId(), moving.getId(), unclassified.getId(), created.getId()));
		assertThat(read.found()).hasSize(3);
		read.found().get(moving.getId()).setVertical("smartphones");
		read.found().get(unclassified.getId()).setVertical("tv");
		read.found().put(created.getId(), created);
		MULTI_GETS.clear();
		repository.addToFullindexationQueue(read.found().values(), read, written -> null);
		int requests = RAW_REQUESTS.get();
		writeQueue(repository);

		assertThat(MULTI_GETS).as("no read of the previous verticals").isEmpty();
		assertThat(RAW_REQUESTS.get() - requests).as("one bulk: the former copy leaves with the new one").isEqualTo(1);
		assertThat(globalVertical(moving)).isEqualTo("smartphones");
		assertThat(holds("products-v-smartphones", moving)).isTrue();
		assertThat(holds("products-v-tv", moving)).isFalse();
		assertThat(holds("products-v-tv", unchanged)).isTrue();
		assertThat(holds("products-v-tv", unclassified)).isTrue();
		assertThat(globalVertical(created)).isEqualTo("smartphones");
		assertThat(holds("products-v-smartphones", created)).isTrue();
		assertThat(repository.getFullIndexationRejections().snapshot().total()).isZero();
	}

	@Test
	void onlyTheWritesWithoutTheirStoredVerticalAreRead() {
		Product known = product("tv");
		Product unknown = product("tv");
		Product both = product("tv");
		writer.index(List.of(known, unknown, both), GLOBAL);
		List.of(known, unknown, both).forEach(product -> product.setVertical("smartphones"));
		MULTI_GETS.clear();

		// The last product has two writes in the page, one of them unknown: the index is read, and believed
		writer.write(List.of(new ProductWrite(known, StoredVertical.of("tv")), ProductWrite.of(unknown),
				new ProductWrite(both, StoredVertical.of("laptop")), ProductWrite.of(both)), GLOBAL);

		assertThat(MULTI_GETS).containsExactly(List.of(String.valueOf(unknown.getId()), String.valueOf(both.getId())));
		assertThat(List.of(known, unknown, both)).allSatisfy(product -> {
			assertThat(holds("products-v-tv", product)).isFalse();
			assertThat(holds("products-v-smartphones", product)).isTrue();
		});
		assertThat(rejections.snapshot().total()).isZero();
	}

	@Test
	void productTwiceInAPageLeavesACopyInItsLastVerticalOnly() {
		Product first = product("tv");
		writer.index(List.of(first), GLOBAL);
		first.setVertical("smartphones");
		Product second = product("tv");
		second.setId(first.getId());
		Product third = product(null);
		third.setId(first.getId());
		StoredVertical read = StoredVertical.of("tv");

		writer.write(List.of(new ProductWrite(first, read), new ProductWrite(second, read)), GLOBAL);
		assertThat(globalVertical(first)).isEqualTo("tv");
		assertThat(holds("products-v-tv", first)).isTrue();
		assertThat(holds("products-v-smartphones", first)).isFalse();

		writer.write(List.of(new ProductWrite(first, read), new ProductWrite(third, read)), GLOBAL);
		assertThat(globalVertical(first)).isNull();
		assertThat(holds("products-v-tv", first)).isFalse();
		assertThat(holds("products-v-smartphones", first)).isFalse();
	}

	/**
	 * GOU-5711: the batch moves a product from tv to smartphones between the read of a feed and its write. The write
	 * puts tv back and leaves the copy of smartphones, that the reconciliation of smartphones deletes, alone.
	 */
	@Test
	void copyLeftByAMoveDuringTheAggregationIsDeletedByTheReconciliation() throws Exception {
		Product product = product("tv");
		Product valid = product("smartphones");
		writer.index(List.of(product, valid), GLOBAL);
		ProductRepository repository = withoutWorkers("tv", "smartphones");
		AggregationLookup read = repository.multiGetForAggregation(List.of(product.getId()));
		product.setVertical("smartphones");
		repository.store(List.of(product));

		repository.addToFullindexationQueue(read.found().values(), read, written -> null);
		writeQueue(repository);

		assertThat(globalVertical(product)).as("the last write").isEqualTo("tv");
		assertThat(holds("products-v-tv", product)).isTrue();
		assertThat(holds("products-v-smartphones", product)).as("copy the writer does not know").isTrue();

		assertThat(repository.reconcileVerticalIndex("tv")).isNotNull();
		ProductIndexWriter.Reconciliation smartphones = repository.reconcileVerticalIndex("smartphones");

		assertThat(smartphones.deleted()).isEqualTo(1);
		assertThat(holds("products-v-smartphones", product)).isFalse();
		assertThat(holds("products-v-smartphones", valid)).isTrue();
		assertThat(holds("products-v-tv", product)).isTrue();
		assertThat(globalVertical(product)).isEqualTo("tv");
		assertThat(globalVertical(valid)).isEqualTo("smartphones");
	}

	@Test
	void storedVerticalIsNotWrittenInTheDocument() {
		Product product = rated("tv", "ECOSCORE");
		writer.index(List.of(product), GLOBAL);
		List<Map<?, ?>> before = List.of(source(Product.INDEX_ALIAS, product), source("products-v-tv", product));

		writer.write(List.of(new ProductWrite(product, StoredVertical.of("tv"))), GLOBAL);

		assertThat(List.<Map<?, ?>>of(source(Product.INDEX_ALIAS, product), source("products-v-tv", product)))
				.isEqualTo(before);
	}

	private static ProductRepository withoutWorkers(String... verticals) {
		IndexationConfig config = new IndexationConfig();
		config.setProductWorkers(0);
		config.setPartialProductWorkers(0);
		return new ProductRepository(config, operations, List.of(verticals));
	}

	/** Writes the full queue in one page, as its worker does. */
	private static void writeQueue(ProductRepository repository) throws InterruptedException {
		repository.write(repository.getFullProductQueue().take(ProductIndexWriter.PAGE_SIZE, 0).items());
	}

	private static Map<?, ?> source(String index, Product product) {
		return operations.get(String.valueOf(product.getId()), Map.class, IndexCoordinates.of(index));
	}

	private static Object globalVertical(Product product) {
		return source(Product.INDEX_ALIAS, product).get("vertical");
	}

	@Test
	void itemRefusedByAVerticalIndexIsCountedWithoutFailingTheGlobalWrite() {
		Product laptop = product("laptop");
		Product tv = product("tv");

		writer.index(List.of(laptop, tv), GLOBAL);

		assertThat(holds(Product.INDEX_ALIAS, laptop)).isTrue();
		assertThat(holds(Product.INDEX_ALIAS, tv)).isTrue();
		assertThat(holds("products-v-tv", tv)).isTrue();
		IndexationRejections.Snapshot refused = rejections.snapshot();
		assertThat(refused.total()).isEqualTo(1);
		assertThat(refused.byCause().keySet()).singleElement().asString().startsWith("403 ");
	}

	@Test
	void deleteRemovesTheIdFromTheGlobalAndVerticalIndexes() {
		Product product = product("tv");
		writer.index(List.of(product), GLOBAL);

		writer.delete(product, GLOBAL);

		assertThat(holds(Product.INDEX_ALIAS, product)).isFalse();
		assertThat(holds("products-v-tv", product)).isFalse();
	}

	@Test
	void partialUpdateOfAVerticalProductUpdatesBothIndexes() {
		IndexationConfig config = new IndexationConfig();
		config.setProductWorkers(0);
		config.setPartialProductWorkers(0);
		ProductRepository repository = new ProductRepository(config, operations, List.of("tv"));
		Product tv = product("tv");
		Product notYetInItsIndex = product("tv");
		Product unclassified = product(null);
		repository.getIndexWriter().index(List.of(tv, unclassified), GLOBAL);
		operations.save(notYetInItsIndex, GLOBAL);

		repository.bulkUpdateDocument(List.of(offers(tv, 3), offers(notYetInItsIndex, 4), offers(unclassified, 5)));

		assertThat(offersCount(Product.INDEX_ALIAS, tv)).isEqualTo(3);
		assertThat(offersCount("products-v-tv", tv)).isEqualTo(3);
		assertThat(offersCount(Product.INDEX_ALIAS, notYetInItsIndex)).isEqualTo(4);
		assertThat(holds("products-v-tv", notYetInItsIndex)).as("added by the batch, not by a partial update").isFalse();
		assertThat(offersCount(Product.INDEX_ALIAS, unclassified)).isEqualTo(5);
		assertThat(repository.getFullIndexationRejections().snapshot().total()).isZero();
	}

	@Test
	void queuedProductsAreWrittenByTheWorkerThreadOfTheRepository() throws Exception {
		IndexationConfig config = new IndexationConfig();
		config.setProductWorkers(1);
		config.setPartialProductWorkers(0);
		config.setPauseDuration(50);
		Set<Thread> workers = ConcurrentHashMap.newKeySet();
		ProductRepository repository = new ProductRepository(config, operations, List.of("tv")) {
			@Override
			public void write(Collection<ProductWrite> writes) {
				workers.add(Thread.currentThread());
				super.write(writes);
			}
		};
		try {
			// Two pages in a row: the thread goes on after a write
			for (Product product : List.of(product("tv"), product("tv"))) {
				repository.addToFullindexationQueue(List.of(product));
				for (int i = 0; i < 300 && !(holds(Product.INDEX_ALIAS, product) && holds("products-v-tv", product)); i++) {
					Thread.sleep(100);
				}
				assertThat(holds(Product.INDEX_ALIAS, product)).isTrue();
				assertThat(holds("products-v-tv", product)).isTrue();
			}
			assertThat(workers).hasSize(1).doesNotContain(Thread.currentThread());
			assertThat(repository.getFullIndexationRejections().snapshot().total()).isZero();
		} finally {
			// No thread may outlive the class on the cluster shared by the JVM
			repository.destroy();
			for (Thread worker : workers) {
				worker.join(10_000);
			}
		}
		assertThat(workers).noneMatch(Thread::isAlive);
	}

	/** GOU-5092: every product queued, full or partial, is on Elasticsearch when the stop returns. */
	@Test
	void stopOfTheIndexationWritesTheQueuedProducts() throws Exception {
		IndexationConfig config = new IndexationConfig();
		config.setProductWorkers(1);
		config.setPartialProductWorkers(1);
		config.setProductsbulkPageSize(100);
		ProductRepository repository = new ProductRepository(config, operations, List.of("tv"));
		Product updated = product("tv");
		repository.getIndexWriter().index(List.of(updated), GLOBAL);
		ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(updated.getId(), "tv");
		partial.addChange(ProductPartialUpdateField.OFFERS_COUNT, 7);
		List<Product> products = Stream.generate(() -> product("tv")).limit(1_000).toList();
		repository.addToFullindexationQueue(products);
		repository.addToPartialIndexationQueue(List.of(partial));

		assertThat(repository.stopIndexation(Duration.ofSeconds(60))).hasSize(2)
				.allSatisfy(drained -> assertThat(drained.lost()).isZero());

		assertThat(products).allMatch(product -> holds(Product.INDEX_ALIAS, product) && holds("products-v-tv", product));
		assertThat(offersCount(Product.INDEX_ALIAS, updated)).isEqualTo(7);
	}

	@Test
	void doubleWriteOfACleanReindexRecordsTheIdsToReplay() throws Exception {
		operations.execute(client -> client.indices().create(r -> r.index("products-next-1")
				.aliases(ProductIndexWriter.NEXT_GLOBAL_ALIAS, a -> a)
				.mappings(m -> m.withJson(new StringReader(VERTICAL_MAPPING)))));
		IndexationConfig config = new IndexationConfig();
		config.setProductWorkers(0);
		config.setPartialProductWorkers(0);
		ProductRepository repository = new ProductRepository(config, operations, List.of(), true);
		Product copied = product(null);
		Product notCopied = product(null);
		Product deleted = product(null);
		repository.getIndexWriter().index(List.of(copied), GLOBAL);
		// Written before the double write, not copied yet by the _reindex
		operations.save(notCopied, GLOBAL);
		operations.save(deleted, GLOBAL);

		repository.bulkUpdateDocument(List.of(offers(copied, 3), offers(notCopied, 4)));
		repository.getIndexWriter().delete(deleted, GLOBAL);

		assertThat(offersCount(ProductIndexWriter.NEXT_GLOBAL_ALIAS, copied)).isEqualTo(3);
		assertThat(offersCount(Product.INDEX_ALIAS, notCopied)).isEqualTo(4);
		assertThat(holds(ProductIndexWriter.NEXT_GLOBAL_ALIAS, notCopied)).isFalse();
		assertThat(holds(Product.INDEX_ALIAS, deleted)).isFalse();
		operations.indexOps(IndexCoordinates.of(ProductIndexWriter.REPLAY_INDEX)).refresh();
		assertThat(operations.execute(client -> client.search(s -> s.index(ProductIndexWriter.REPLAY_INDEX), Map.class))
				.hits().hits()).extracting(hit -> hit.id()).containsExactlyInAnyOrder(
						String.valueOf(notCopied.getId()), String.valueOf(deleted.getId()));
		assertThat(repository.getFullIndexationRejections().snapshot().total()).isZero();
	}

	@Test
	void reconciliationDeletesTheProductsThatLeftTheVertical() {
		Product kept = product("tv");
		Product moved = product("tv");
		Product deleted = product("tv");
		writer.index(List.of(kept, moved, deleted), GLOBAL);
		// Writes that bypassed the vertical index, as a failed delete would leave it
		moved.setVertical("smartphones");
		operations.save(moved, GLOBAL);
		operations.delete(String.valueOf(deleted.getId()), GLOBAL);

		ProductIndexWriter.Reconciliation result = writer.reconcile("tv", GLOBAL);

		assertThat(result.deleted()).isEqualTo(2);
		assertThat(result.verticalIndex()).isGreaterThanOrEqualTo(3);
		assertThat(result.global()).isGreaterThanOrEqualTo(1);
		assertThat(holds("products-v-tv", kept)).isTrue();
		assertThat(holds("products-v-tv", moved)).isFalse();
		assertThat(holds("products-v-tv", deleted)).isFalse();
		assertThat(writer.reconcile("washing-machine", GLOBAL)).as("no index").isNull();
	}

	@Test
	void missingVerticalIndexIsCountedForEachItemAndLoggedOncePerPeriod() {
		AtomicLong now = new AtomicLong(1_000_000);
		ProductIndexWriter missing = new ProductIndexWriter(operations, List.of("tv", "oven"), rejections, false, now::get);
		Logger logger = (Logger) LoggerFactory.getLogger(ProductIndexWriter.class);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			Product first = product("oven");
			for (int bulk = 0; bulk < 3; bulk++) {
				missing.index(List.of(bulk == 0 ? first : product("oven"), product("oven"), product("tv")), GLOBAL);
				now.addAndGet(60_000);
			}

			assertThat(holds(Product.INDEX_ALIAS, first)).as("global write kept").isTrue();
			IndexationRejections.Snapshot refused = rejections.snapshot();
			assertThat(refused.total()).isEqualTo(6);
			assertThat(refused.byCause().keySet()).singleElement().asString().startsWith("404 no such index [products-v-oven]");
			assertThat(appender.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN);
			assertThat(appender.list.getFirst().getFormattedMessage()).contains("products-v-oven missing: 2 items refused");

			now.addAndGet(ProductIndexWriter.MISSING_ALIAS_LOG_PERIOD.toMillis());
			missing.index(List.of(product("oven")), GLOBAL);

			assertThat(rejections.snapshot().total()).isEqualTo(7);
			assertThat(appender.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN, Level.WARN);
			assertThat(appender.list.getLast().getFormattedMessage()).contains("products-v-oven missing: 5 items refused");
		} finally {
			logger.detachAppender(appender);
		}
	}

	@Test
	void undeclaredKeysAreCountedForTheirVerticalAndLoggedOncePerKeyAndPeriod() {
		createVerticalIndex("tablet", false);
		AtomicLong now = new AtomicLong(1_000_000);
		ProductIndexWriter tablets = new ProductIndexWriter(operations, List.of("tablet"), rejections, false, now::get);
		Logger logger = (Logger) LoggerFactory.getLogger(ProductIndexWriter.class);
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		try {
			Product first = rated("tablet", "ECOSCORE", "BRAND_X_SCORING");
			first.getAttributes().getIndexed().put("CLASSE_ENERGY", new IndexedAttribute("CLASSE_ENERGY", "A"));
			first.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", "BLACK"));
			tablets.index(List.of(first, rated("tablet", "BRAND_X_SCORING"), rated(null, "BRAND_X_SCORING")), GLOBAL);

			// Kept in _source, not searchable: counted so that the key gets declared
			assertThat(holds("products-v-tablet", first)).isTrue();
			assertThat(tablets.undeclaredKeys()).containsExactlyInAnyOrderEntriesOf(Map.of(
					"tablet scores.BRAND_X_SCORING", 2L, "tablet attributes.indexed.COLOR", 1L));
			assertThat(appender.list).extracting(ILoggingEvent::getLevel).containsExactly(Level.WARN);
			assertThat(appender.list.getFirst().getFormattedMessage()).startsWith(
					"Vertical tablet: keys {attributes.indexed.COLOR=1, scores.BRAND_X_SCORING=2} are not in the mapping of "
							+ "products-v-tablet, kept in _source but not searchable: declare them in the vertical configuration");

			// The same key in the next bulks is counted, not logged
			tablets.index(List.of(rated("tablet", "BRAND_X_SCORING"), rated("tablet", "BRAND_X_SCORING")), GLOBAL);
			now.addAndGet(60_000);
			tablets.index(List.of(rated("tablet", "BRAND_X_SCORING")), GLOBAL);
			assertThat(tablets.undeclaredKeys()).containsEntry("tablet scores.BRAND_X_SCORING", 5L);
			assertThat(appender.list).hasSize(1);

			// Another key is logged at once, alone
			tablets.index(List.of(rated("tablet", "BRAND_X_SCORING", "BRAND_Y_SCORING")), GLOBAL);
			assertThat(appender.list).hasSize(2);
			assertThat(appender.list.getLast().getFormattedMessage())
					.startsWith("Vertical tablet: keys {scores.BRAND_Y_SCORING=1} are not in the mapping");

			// One day after its own log, a key comes back with the 6 products written since, not the 8 of the start
			now.addAndGet(ProductIndexWriter.UNDECLARED_KEY_LOG_PERIOD.toMillis() - 60_001);
			tablets.index(List.of(rated("tablet", "BRAND_X_SCORING")), GLOBAL);
			assertThat(appender.list).as("one millisecond before the period").hasSize(2);
			now.addAndGet(1);
			tablets.index(List.of(rated("tablet", "BRAND_X_SCORING", "BRAND_Y_SCORING")), GLOBAL);
			assertThat(appender.list).hasSize(3).extracting(ILoggingEvent::getLevel).containsOnly(Level.WARN);
			assertThat(appender.list.getLast().getFormattedMessage())
					.startsWith("Vertical tablet: keys {scores.BRAND_X_SCORING=6} are not in the mapping");
			assertThat(tablets.undeclaredKeys()).containsEntry("tablet scores.BRAND_X_SCORING", 8L);

			// A key declared meanwhile is read again after the cache delay only
			operations.execute(client -> client.indices().putMapping(m -> m.index("products-v-tablet")
					.withJson(new StringReader("{\"properties\": {\"scores\": {\"properties\": "
							+ "{\"BRAND_X_SCORING\": {\"properties\": {\"value\": {\"type\": \"double\"}}}}}}}"))));
			tablets.index(List.of(rated("tablet", "BRAND_X_SCORING")), GLOBAL);
			assertThat(tablets.undeclaredKeys()).containsEntry("tablet scores.BRAND_X_SCORING", 9L);

			now.addAndGet(ProductIndexWriter.DECLARED_KEYS_TTL.toMillis());
			tablets.index(List.of(rated("tablet", "BRAND_X_SCORING")), GLOBAL);
			assertThat(tablets.undeclaredKeys()).containsEntry("tablet scores.BRAND_X_SCORING", 9L);
			assertThat(rejections.snapshot().total()).isZero();
		} finally {
			logger.detachAppender(appender);
		}
	}

	private static Product rated(String vertical, String... scores) {
		Product product = product(vertical);
		Map<String, Score> values = new HashMap<>();
		for (String score : scores) {
			values.put(score, new Score(score, 3.0));
		}
		product.setScores(values);
		return product;
	}

	private static ProductPartialUpdateHolder offers(Product product, int offersCount) {
		ProductPartialUpdateHolder update = new ProductPartialUpdateHolder(product.getId(), product.getVertical());
		update.addChange(ProductPartialUpdateField.OFFERS_COUNT, offersCount);
		return update;
	}

	private static Object offersCount(String index, Product product) {
		return operations.get(String.valueOf(product.getId()), Map.class, IndexCoordinates.of(index)).get("offersCount");
	}
}
