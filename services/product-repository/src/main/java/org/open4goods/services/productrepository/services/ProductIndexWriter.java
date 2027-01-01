package org.open4goods.services.productrepository.services;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import org.open4goods.model.product.Product;
import org.open4goods.model.util.SourceFilters;
import org.open4goods.services.productrepository.workers.IndexationRejections;
import org.open4goods.services.productrepository.workers.ProductWrite;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.BulkFailureException;
import org.springframework.data.elasticsearch.NoSuchIndexException;
import org.springframework.data.elasticsearch.BulkFailureException.FailureDetails;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.MultiGetItem;
import org.springframework.data.elasticsearch.core.RefreshPolicy;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.FetchSourceFilter;
import org.springframework.data.elasticsearch.core.query.IndexQuery;
import org.springframework.data.elasticsearch.core.query.IndexQueryBuilder;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch._types.mapping.Property;
import co.elastic.clients.elasticsearch._types.mapping.TypeMapping;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.mget.MultiGetResponseItem;
import co.elastic.clients.json.JsonData;
import co.elastic.clients.transport.TransportException;

/**
 * The single writer of product documents (ADR 0026, section 2). A full write indexes the global products index and,
 * when the product's vertical is one of {@value #VERTICAL_INDEXES_PROPERTY}, the alias
 * {@code products-v-<verticalId>}, in the same bulk request. Without a listed vertical, the global index only.
 * <p>
 * When the vertical of a product changes, the same bulk deletes its id from the index of the previous one: the vertical
 * the global index holds, never the one the product had before the caller changed it. A caller that read the product in
 * the global index just before gives that vertical with the write ({@link ProductWrite#stored()}, GOU-5711: the feeds);
 * for the other writes of the page, the writer reads {@code vertical} there before the bulk ({@code mget}, at most
 * {@value #PAGE_SIZE} ids). When another write moves the product between the read of the caller and its write, a copy
 * can stay in the index of that other vertical until its {@link #reconcile}. An item refused by a vertical index is counted in the
 * {@link IndexationRejections} and logged; it never fails the global write, the nightly batch rewrites the vertical.
 * A scripted update ({@link #update}) runs the same painless script on both targets, in the same bulk. After the batch
 * of a vertical, {@link #reconcile} removes from its index the products that left it.
 * A listed vertical whose index is missing (its creation failed at the api startup) refuses every item with
 * {@code require_alias}: those refusals are counted as the others, and logged once per vertical every
 * {@link #MISSING_ALIAS_LOG_PERIOD} with their total, instead of one ERROR per bulk (GOU-4724).
 * <p>
 * A vertical index has {@code dynamic: false}: a key of {@code scores} or {@code attributes.indexed} missing from its
 * mapping stays in {@code _source} but is not searchable. The writer counts those keys per vertical
 * ({@link #undeclaredKeys()}) and logs each of them at WARN when it first appears in a vertical, then at most once per
 * {@link #UNDECLARED_KEY_LOG_PERIOD} with the products written since its last log (ADR 0026, section 3). The declared
 * keys are read on the live mapping of the alias and reloaded after {@link #DECLARED_KEYS_TTL}; an unreadable mapping
 * counts nothing.
 * <p>
 * <b>Clean reindex of the global index (ADR 0026, section 6).</b> With {@value #REINDEX_TARGET_PROPERTY} set, every
 * write also goes to the alias {@value #NEXT_GLOBAL_ALIAS} of the new global index, in the same bulk, with
 * {@code require_alias}, deletes excepted. The ids of the updates of a product not copied there yet
 * ({@code document_missing_exception}) and of every delete are recorded in {@value #REPLAY_INDEX}: after the copy, each
 * recorded id is copied again from the global index, or deleted from the new one.
 * With an empty list and no reindex, every write is the request of the former {@code ProductRepository} writes.
 * <p>
 * <b>Bulk above {@code http.max_content_length} (GOU-4852).</b> Elasticsearch refuses the whole request with a 413.
 * The bulk is then sent again in two halves, down to one product, in the same order and without separating the
 * operations of a product. A product refused alone joins the failures of the {@link BulkFailureException}.
 * Elasticsearch closes the connection after its 413: when the client is still sending, it often gets a broken pipe
 * instead of the answer, always so a few megabytes above the limit (GOU-4860). A bulk of several products whose
 * connection is cut is therefore sent again in halves too, which is safe: each operation writes or deletes a whole
 * document. A product cut alone throws the error, nothing proving that its size is the cause.
 */
public class ProductIndexWriter {

	/** Verticals written to their own index, comma-separated, empty by default (ADR 0026, lot 2) */
	public static final String VERTICAL_INDEXES_PROPERTY = "product-index.vertical-indexes";

	/** Alias over every vertical index, for the reads scoped to several verticals (ADR 0026, section 5) */
	public static final String VERTICALS_ALIAS = "products-verticals";

	/** Concrete name of the new global index of a clean reindex, empty by default: no double write */
	public static final String REINDEX_TARGET_PROPERTY = "product-index.reindex-target";

	/** Alias of the new global index during a clean reindex */
	public static final String NEXT_GLOBAL_ALIAS = "products-next";

	/** Ids of the products to replay on the new global index after the copy, one document per id */
	public static final String REPLAY_INDEX = "products-next-replay";

	/** Products per bulk of full writes, and ids at most per previous-vertical read */
	static final int PAGE_SIZE = 200;

	/** Minimum time between two logs of the items refused because the index of a vertical is missing */
	static final Duration MISSING_ALIAS_LOG_PERIOD = Duration.ofMinutes(10);

	/** Minimum time between two logs of the same key missing from the mapping of the same vertical index */
	static final Duration UNDECLARED_KEY_LOG_PERIOD = Duration.ofDays(1);

	/** Reload delay of the keys declared in a vertical index mapping: an api startup may add keys */
	static final Duration DECLARED_KEYS_TTL = Duration.ofMinutes(10);

	/** HTTP status of a request above {@code http.max_content_length} */
	private static final int CONTENT_TOO_LARGE = 413;

	/** Messages of the {@link IOException} of a connection closed by the server while the client sends */
	private static final List<String> CONNECTION_CUT = List.of("Broken pipe", "Connection reset");

	/** Causes walked to recognize a 413 or a cut connection */
	private static final int MAX_CAUSE_DEPTH = 20;

	/** Products named in the log of a bulk refused as too large, the heaviest first */
	private static final int HEAVIEST_LOGGED = 3;

	private static final Logger logger = LoggerFactory.getLogger(ProductIndexWriter.class);

	private final ElasticsearchOperations operations;

	private final Set<String> verticals;

	/** Whether every write also goes to {@value #NEXT_GLOBAL_ALIAS} */
	private final boolean nextGlobal;

	private final IndexationRejections rejections;

	/** Current time in milliseconds, for the periods of the logs and the reload of the declared keys */
	private final LongSupplier clock;

	/** Missing vertical indexes, by vertical: refused items not logged yet and time of the last log, guarded by itself */
	private final Map<String, long[]> missingAliases = new HashMap<>();

	/** Keys declared in the mapping of each vertical index, as last read */
	private final Map<String, DeclaredKeys> declaredKeys = new ConcurrentHashMap<>();

	/** Products written with a key missing from their vertical index mapping, by {@code <verticalId> <field>.<KEY>} */
	private final Map<String, LongAdder> undeclaredKeys = new ConcurrentHashMap<>();

	/** Same keys as {@link #undeclaredKeys}: products not logged yet and time of the last log, guarded by itself */
	private final Map<String, long[]> undeclaredKeyLogs = new HashMap<>();

	/**
	 * @param operations Elasticsearch access, an {@link ElasticsearchTemplate} when {@code verticals} is not empty
	 * @param verticals ids of the verticals written to their own index
	 * @param rejections where the items refused by a vertical index are counted
	 */
	public ProductIndexWriter(ElasticsearchOperations operations, Collection<String> verticals,
			IndexationRejections rejections) {
		this(operations, verticals, rejections, false);
	}

	/**
	 * @param operations Elasticsearch access, an {@link ElasticsearchTemplate} when {@code verticals} is not empty or
	 *        {@code nextGlobal} is true
	 * @param verticals ids of the verticals written to their own index
	 * @param rejections where the items refused by a vertical index or the new global index are counted
	 * @param nextGlobal true to write {@value #NEXT_GLOBAL_ALIAS} too, during a clean reindex
	 */
	public ProductIndexWriter(ElasticsearchOperations operations, Collection<String> verticals,
			IndexationRejections rejections, boolean nextGlobal) {
		this(operations, verticals, rejections, nextGlobal, System::currentTimeMillis);
	}

	ProductIndexWriter(ElasticsearchOperations operations, Collection<String> verticals,
			IndexationRejections rejections, boolean nextGlobal, LongSupplier clock) {
		this.operations = operations;
		this.clock = clock;
		this.verticals = Set.copyOf(verticals);
		this.nextGlobal = nextGlobal;
		this.rejections = rejections;
		if (!this.verticals.isEmpty()) {
			logger.info("Products of verticals {} are also written to their vertical index", new TreeSet<>(this.verticals));
		}
		if (nextGlobal) {
			logger.warn("Clean reindex: every product write also goes to {}, ids to replay recorded in {}",
					NEXT_GLOBAL_ALIAS, REPLAY_INDEX);
		}
	}

	/**
	 * A painless update of a few fields of one product.
	 *
	 * @param id the product id
	 * @param vertical the product's vertical, as read with it; null when it has none
	 * @param script painless source, run on the global index and on the index of {@code vertical}
	 * @param params script parameters
	 */
	public record ScriptedUpdate(String id, String vertical, String script, Map<String, JsonData> params) {

		BulkOperation operation(String index, int retryOnConflict, boolean requireAlias) {
			return BulkOperation.of(o -> o.update(u -> u.index(index).id(id).retryOnConflict(retryOnConflict)
					.requireAlias(requireAlias ? Boolean.TRUE : null)
					.action(a -> a.script(sc -> sc.source(src -> src.scriptString(script)).lang("painless").params(params)))));
		}
	}

	/**
	 * Counts of a reconciliation.
	 *
	 * @param verticalIndex ids held by the vertical index before it
	 * @param global products of the vertical in the global index
	 * @param deleted ids deleted from the vertical index
	 */
	public record Reconciliation(int verticalIndex, int global, int deleted) {
	}

	/**
	 * @return true when some vertical is written to its own index
	 */
	public boolean writesVerticals() {
		return !verticals.isEmpty();
	}

	/**
	 * @return true when a write goes to more than the global index: a vertical index or the new global index
	 */
	public boolean writesSeveralIndexes() {
		return !verticals.isEmpty() || nextGlobal;
	}

	/**
	 * @return ids of the verticals written to their own index
	 */
	public Set<String> verticals() {
		return verticals;
	}

	/**
	 * @param verticalId a vertical id, may be null
	 * @return true when this vertical is written to its own index
	 */
	public boolean writesVertical(String verticalId) {
		return listed(verticalId) != null;
	}

	/**
	 * @return the products written to a vertical index with a score or attribute key missing from its mapping,
	 *         counted since the start by {@code <verticalId> scores.<KEY>} or
	 *         {@code <verticalId> attributes.indexed.<KEY>}
	 */
	public Map<String, Long> undeclaredKeys() {
		Map<String, Long> counts = new TreeMap<>();
		undeclaredKeys.forEach((key, count) -> counts.put(key, count.sum()));
		return counts;
	}

	/**
	 * @param verticalId a vertical id
	 * @return the alias of its vertical index
	 */
	public static String verticalIndex(String verticalId) {
		return "products-v-" + verticalId;
	}

	/**
	 * Writes complete products whose vertical in the global index is unknown, see {@link #write}.
	 *
	 * @param products complete products, written in their order
	 * @param global the global products index or alias
	 * @throws BulkFailureException as {@link #write}
	 */
	public void index(Collection<Product> products, IndexCoordinates global) {
		write(products.stream().map(ProductWrite::of).toList(), global);
	}

	/**
	 * Writes complete products, {@value #PAGE_SIZE} per bulk. A bulk refused as too large is sent again in halves.
	 *
	 * @param writes complete products, written in their order, with their vertical in the global index when it is known
	 * @param global the global products index or alias
	 * @throws BulkFailureException holding the products the global index refused, those too large to be sent alone
	 *         included; the others are written
	 */
	public void write(Collection<ProductWrite> writes, IndexCoordinates global) {
		Map<String, FailureDetails> failed = new LinkedHashMap<>();
		if (!writesSeveralIndexes()) {
			List<IndexQuery> queries = writes.stream().map(ProductWrite::product)
					.map(p -> new IndexQueryBuilder().withId(String.valueOf(p.getId())).withObject(p).build())
					.toList();
			failed.putAll(sendInHalves(queries, part -> bulkIndex(part, global), query -> new Weight(query.getId(),
					bytes(operations.getElasticsearchConverter().mapObject(query.getObject())))));
		} else {
			List<ProductWrite> list = new ArrayList<>(writes);
			for (int from = 0; from < list.size(); from += PAGE_SIZE) {
				failed.putAll(indexPage(list.subList(from, Math.min(from + PAGE_SIZE, list.size())), global));
			}
		}
		if (!failed.isEmpty()) {
			throw new BulkFailureException("Bulk operation has failures [" + failed + "]", failed);
		}
	}

	/**
	 * Writes one complete product.
	 *
	 * @param product a complete product
	 * @param global the global products index or alias
	 */
	public void index(Product product, IndexCoordinates global) {
		if (!writesSeveralIndexes()) {
			operations.save(product, global);
		} else {
			index(List.of(product), global);
		}
	}

	/**
	 * Deletes a product by id from the global index, from the index of its vertical and from the new global index
	 * during a clean reindex. A copy left in another vertical index is removed by the reconciliation of its batch.
	 *
	 * @param product the product to delete
	 * @param global the global products index or alias
	 * @throws BulkFailureException when the global index refuses the delete
	 */
	public void delete(Product product, IndexCoordinates global) {
		String id = String.valueOf(product.getId());
		String vertical = listed(product.getVertical());
		if (vertical == null && !nextGlobal) {
			operations.delete(id, global);
			return;
		}
		Bulk bulk = new Bulk();
		bulk.add(null, BulkOperation.of(b -> b.delete(d -> d.index(global.getIndexName()).id(id))));
		if (vertical != null) {
			bulk.add(vertical, BulkOperation.of(b -> b.delete(d -> d.index(verticalIndex(vertical)).id(id))));
		}
		if (nextGlobal) {
			// A delete has no require_alias: the replay deletes the id from the new global index once the copy is done
			bulk.replay.add(id);
		}
		Map<String, FailureDetails> failed = bulk.execute();
		if (!failed.isEmpty()) {
			throw new BulkFailureException("Delete of product " + id + " failed [" + failed + "]", failed);
		}
	}

	/**
	 * Sends scripted updates in one bulk: each one on the global index and, when its vertical is listed, on the index
	 * of its vertical. A product missing from its vertical index is skipped there (the batch adds it); another item
	 * refused by a vertical index is counted in the {@link IndexationRejections} and logged. With no vertical item,
	 * the request is {@code client.bulk(index, refresh, operations)} of the global updates.
	 *
	 * @param client the client that sends the bulk
	 * @param global the global products index or alias
	 * @param updates the updates, one per product
	 * @param retryOnConflict retries on a version conflict
	 * @param refresh refresh of the request, null for the default
	 * @return the items of the global updates, in the order of {@code updates}
	 * @throws IOException when the bulk cannot be sent
	 */
	public List<BulkResponseItem> update(ElasticsearchClient client, String global, List<ScriptedUpdate> updates,
			int retryOnConflict, Refresh refresh) throws IOException {
		Bulk bulk = new Bulk();
		for (ScriptedUpdate update : updates) {
			bulk.add(null, update.operation(global, retryOnConflict, false));
			String vertical = listed(update.vertical());
			if (vertical != null) {
				bulk.add(vertical, update.operation(verticalIndex(vertical), retryOnConflict, true));
			}
			if (nextGlobal) {
				bulk.add(NEXT_GLOBAL_ALIAS, update.operation(NEXT_GLOBAL_ALIAS, retryOnConflict, true));
			}
		}
		List<BulkResponseItem> items = bulk.globalItems(client.bulk(b -> bulk.request(b, global, refresh)));
		bulk.recordReplay(client);
		return items;
	}

	/**
	 * Deletes from the index of a vertical the products whose global document no longer has this vertical, after
	 * its batch rewrote every product of the vertical (ADR 0026, section 2). Both id sets are read in memory; an id
	 * is deleted only when a realtime get of the global index confirms it, a product written meanwhile being kept.
	 *
	 * @param verticalId the vertical batched
	 * @param global the global products index or alias
	 * @return the counts, also logged; null when the vertical has no index
	 */
	public Reconciliation reconcile(String verticalId, IndexCoordinates global) {
		String vertical = listed(verticalId);
		if (vertical == null) {
			return null;
		}
		// The vertical index first: a product written to both indexes meanwhile is then found in the global one
		Set<String> indexed = ids(IndexCoordinates.of(verticalIndex(vertical)), Query.of(q -> q.matchAll(m -> m)));
		Set<String> expected = ids(global, Query.of(q -> q.term(t -> t.field("vertical").value(vertical))));
		List<String> candidates = indexed.stream().filter(id -> !expected.contains(id)).toList();
		List<String> stale = new ArrayList<>();
		for (int from = 0; from < candidates.size(); from += PAGE_SIZE) {
			List<String> page = candidates.subList(from, Math.min(from + PAGE_SIZE, candidates.size()));
			for (MultiGetResponseItem<Map> item : template().execute(client -> client.mget(m -> m
					.index(global.getIndexName()).ids(page).sourceIncludes("vertical"), Map.class)).docs()) {
				// A failed read keeps the id, the next reconciliation checks it again
				if (item.isResult() && (!item.result().found() || item.result().source() == null
						|| !vertical.equals(item.result().source().get("vertical")))) {
					stale.add(item.result().id());
				}
			}
		}
		for (int from = 0; from < stale.size(); from += PAGE_SIZE) {
			Bulk bulk = new Bulk();
			stale.subList(from, Math.min(from + PAGE_SIZE, stale.size())).forEach(id -> bulk.add(vertical,
					BulkOperation.of(b -> b.delete(d -> d.index(verticalIndex(vertical)).id(id)))));
			bulk.execute();
		}
		Reconciliation result = new Reconciliation(indexed.size(), expected.size(), stale.size());
		logger.info("Reconciliation of {}: {} products in the vertical index, {} of the vertical in the global index, "
				+ "{} deleted from the vertical index", verticalIndex(vertical), result.verticalIndex(), result.global(),
				result.deleted());
		return result;
	}

	/** The ids of the documents matching a query, without their source. */
	private Set<String> ids(IndexCoordinates index, Query query) {
		NativeQuery search = new NativeQueryBuilder().withQuery(query)
				.withSourceFilter(new FetchSourceFilter(false, null, null))
				.withPageable(PageRequest.of(0, 1000)).build();
		Set<String> ids = new HashSet<>();
		try (var hits = operations.searchForStream(search, Product.class, index)) {
			hits.forEachRemaining(hit -> ids.add(hit.getId()));
		}
		return ids;
	}

	/** One bulk of the template. @return the items refused, by id */
	private Map<String, FailureDetails> bulkIndex(List<IndexQuery> queries, IndexCoordinates global) {
		try {
			operations.bulkIndex(queries, global);
			return Map.of();
		} catch (BulkFailureException e) {
			return e.getFailedDocuments();
		}
	}

	/**
	 * Sends products in one bulk, or in two halves sent one after the other when Elasticsearch refuses it with a 413 or
	 * cuts the connection, down to one product. Any other error, and a connection cut on one product, is thrown at
	 * once: the parts sent before it are written. When every send is cut, the first halves alone are tried, down to one
	 * product: 8 sends for {@value #PAGE_SIZE} products.
	 *
	 * @param parts what is sent for each product, in order
	 * @param send sends one bulk and gives its refused products, by id
	 * @param weigh the id and size of a product, read for the logs only
	 * @return the refused products, by id
	 */
	private static <T> Map<String, FailureDetails> sendInHalves(List<T> parts,
			Function<List<T>, Map<String, FailureDetails>> send, Function<T, Weight> weigh) {
		String reason;
		try {
			return send.apply(parts);
		} catch (RuntimeException e) {
			if (tooLarge(e)) {
				reason = "above http.max_content_length (413)";
			} else if (parts.size() > 1 && connectionCut(e)) {
				reason = "cut while sent, probably above http.max_content_length (" + e.getMessage() + ")";
			} else {
				throw e;
			}
		}
		List<Weight> weights = parts.stream().map(weigh).toList();
		if (parts.size() == 1) {
			Weight alone = weights.getFirst();
			logger.warn("Product {} not written: alone, its {} bytes make a bulk above http.max_content_length (413)",
					alone.id(), alone.bytes());
			return Map.of(alone.id(), new FailureDetails(CONTENT_TOO_LARGE,
					"product alone above http.max_content_length"));
		}
		logger.warn("Bulk of {} products ({} bytes, counted once per product) {}, sent again in two halves; heaviest "
				+ "products: {}", parts.size(), weights.stream().mapToLong(Weight::bytes).sum(), reason,
				weights.stream().sorted(Comparator.comparingLong(Weight::bytes).reversed()).limit(HEAVIEST_LOGGED)
						.map(weight -> weight.id() + " (" + weight.bytes() + " bytes)").toList());
		int half = parts.size() / 2;
		Map<String, FailureDetails> failed = new LinkedHashMap<>(sendInHalves(parts.subList(0, half), send, weigh));
		failed.putAll(sendInHalves(parts.subList(half, parts.size()), send, weigh));
		return failed;
	}

	/** Size of a product document, to find the products that make a bulk too large. */
	private record Weight(String id, long bytes) {
	}

	private static long bytes(Document document) {
		return document.toJson().getBytes(StandardCharsets.UTF_8).length;
	}

	/** @return whether Elasticsearch refused the request with a 413, whatever the wrapping of the error */
	static boolean tooLarge(Throwable error) {
		return hasCause(error, cause -> cause instanceof TransportException transport
				&& transport.statusCode() == CONTENT_TOO_LARGE);
	}

	/**
	 * @return whether the connection was cut while the request was sent, whatever the wrapping of the error; a refused
	 *         connection or a timeout is not
	 */
	static boolean connectionCut(Throwable error) {
		return hasCause(error, cause -> cause instanceof IOException && cause.getMessage() != null
				&& CONNECTION_CUT.stream().anyMatch(cause.getMessage()::contains));
	}

	private static boolean hasCause(Throwable error, Predicate<Throwable> expected) {
		Throwable cause = error;
		for (int depth = 0; cause != null && depth < MAX_CAUSE_DEPTH; depth++) {
			if (expected.test(cause)) {
				return true;
			}
			cause = cause.getCause();
		}
		return false;
	}

	/** The operations of one product, kept in the same bulk. */
	private record ProductOperations(String id, Document document, Bulk bulk) {
	}

	private Map<String, FailureDetails> indexPage(List<ProductWrite> page, IndexCoordinates global) {
		// The vertical held by the global index, updated as the page writes it: an id twice in a page moves once
		Map<Long, String> stored = verticals.isEmpty() ? new HashMap<>() : storedVerticals(page, global);
		Map<String, Map<String, Long>> undeclared = new TreeMap<>();
		List<ProductOperations> parts = new ArrayList<>();
		for (ProductWrite write : page) {
			Product product = write.product();
			String id = String.valueOf(product.getId());
			Document document = operations.getElasticsearchConverter().mapObject(product);
			Bulk bulk = new Bulk();
			parts.add(new ProductOperations(id, document, bulk));
			bulk.add(null, BulkOperation.of(b -> b.index(i -> i.index(global.getIndexName()).id(id).document(document))));
			String vertical = listed(product.getVertical());
			String previous = listed(stored.put(product.getId(), product.getVertical()));
			if (previous != null && !previous.equals(vertical)) {
				bulk.add(previous, BulkOperation.of(b -> b.delete(d -> d.index(verticalIndex(previous)).id(id))));
			}
			if (vertical != null) {
				// require_alias: a vertical index not created yet refuses the item instead of being auto-created
				bulk.add(vertical, BulkOperation.of(b -> b.index(i -> i.index(verticalIndex(vertical)).id(id)
						.document(document).requireAlias(true))));
				countUndeclared(vertical, product, undeclared);
			}
			if (nextGlobal) {
				bulk.add(NEXT_GLOBAL_ALIAS, BulkOperation.of(b -> b.index(i -> i.index(NEXT_GLOBAL_ALIAS).id(id)
						.document(document).requireAlias(true))));
			}
		}
		undeclared.forEach(this::logUndeclared);
		return sendInHalves(parts, sent -> {
			Bulk bulk = new Bulk();
			sent.forEach(part -> bulk.addAll(part.bulk()));
			return bulk.execute();
		}, part -> new Weight(part.id(), bytes(part.document())));
	}

	/**
	 * Counts the score and attribute keys of a product missing from the mapping of its vertical index, since the start
	 * and in {@code undeclared}, the products of the page by vertical and key.
	 */
	private void countUndeclared(String vertical, Product product, Map<String, Map<String, Long>> undeclared) {
		DeclaredKeys declared = declaredKeys(vertical);
		if (declared.scores() == null) {
			return;
		}
		Set<String> keys = new TreeSet<>();
		if (product.getScores() != null) {
			product.getScores().keySet().stream().filter(k -> !declared.scores().contains(k))
					.forEach(k -> keys.add("scores." + k));
		}
		if (product.getAttributes() != null && product.getAttributes().getIndexed() != null) {
			product.getAttributes().getIndexed().keySet().stream().filter(k -> !declared.attributes().contains(k))
					.forEach(k -> keys.add("attributes.indexed." + k));
		}
		keys.forEach(k -> undeclaredKeys.computeIfAbsent(vertical + " " + k, x -> new LongAdder()).increment());
		keys.forEach(k -> undeclared.computeIfAbsent(vertical, v -> new TreeMap<>()).merge(k, 1L, Long::sum));
	}

	/**
	 * Adds the products of a page to the undeclared keys of a vertical, and logs the keys never logged or last logged
	 * at least {@link #UNDECLARED_KEY_LOG_PERIOD} ago, with their products since that log.
	 */
	private void logUndeclared(String vertical, Map<String, Long> products) {
		long now = clock.getAsLong();
		Map<String, Long> due = new TreeMap<>();
		synchronized (undeclaredKeyLogs) {
			products.forEach((key, count) -> {
				// products not logged yet, time of the last log (none yet: Long.MIN_VALUE)
				long[] state = undeclaredKeyLogs.computeIfAbsent(vertical + " " + key, k -> new long[] { 0, Long.MIN_VALUE });
				state[0] += count;
				if (state[1] == Long.MIN_VALUE || now - state[1] >= UNDECLARED_KEY_LOG_PERIOD.toMillis()) {
					due.put(key, state[0]);
					state[0] = 0;
					state[1] = now;
				}
			});
		}
		if (!due.isEmpty()) {
			logger.warn("Vertical {}: keys {} are not in the mapping of {}, kept in _source but not searchable: declare "
					+ "them in the vertical configuration (products written since the last log of each key, next one in {} "
					+ "at the earliest)", vertical, due, verticalIndex(vertical), UNDECLARED_KEY_LOG_PERIOD);
		}
	}

	/**
	 * @return the keys of the live mapping of a vertical index, reloaded after {@link #DECLARED_KEYS_TTL}; null keys
	 *         when it cannot be read, read again after the same delay so that a missing index logs once per delay
	 */
	private DeclaredKeys declaredKeys(String vertical) {
		long now = clock.getAsLong();
		DeclaredKeys cached = declaredKeys.get(vertical);
		if (cached != null && now - cached.loadedAt() < DECLARED_KEYS_TTL.toMillis()) {
			return cached;
		}
		try {
			TypeMapping mapping = template().execute(client -> client.indices()
					.getMapping(r -> r.index(verticalIndex(vertical)))).mappings().values().iterator().next().mappings();
			Property attributes = mapping.properties().get("attributes");
			Property indexed = attributes == null || !attributes.isObject() ? null
					: attributes.object().properties().get("indexed");
			DeclaredKeys loaded = new DeclaredKeys(keys(mapping.properties().get("scores")), keys(indexed), now);
			declaredKeys.put(vertical, loaded);
			return loaded;
		} catch (RuntimeException e) {
			// A missing vertical index is already logged with its refused items
			if (!(e instanceof NoSuchIndexException)) {
					logger.warn("Mapping of {} not read, undeclared keys not counted until the next read in {}: {}",
						verticalIndex(vertical), DECLARED_KEYS_TTL, e.getMessage());
			}
			DeclaredKeys unread = new DeclaredKeys(null, null, now);
			declaredKeys.put(vertical, unread);
			return unread;
		}
	}

	/** @return the properties of an object mapping, none when it is missing or not an object */
	private static Set<String> keys(Property object) {
		return object == null || !object.isObject() ? Set.of() : Set.copyOf(object.object().properties().keySet());
	}

	/**
	 * Keys of {@code scores} and {@code attributes.indexed} in a vertical index mapping, read at {@code loadedAt};
	 * null when the mapping was not read
	 */
	private record DeclaredKeys(Set<String> scores, Set<String> attributes, long loadedAt) {
	}

	/**
	 * The verticals stored in the global index, by product id: given with the writes, or read here for the products that
	 * have a write without it. A product absent or not read is missing. A product twice in the page keeps its first
	 * vertical, the later writes follow the page.
	 */
	private Map<Long, String> storedVerticals(List<ProductWrite> page, IndexCoordinates global) {
		Map<Long, String> stored = new HashMap<>();
		page.stream().filter(write -> write.stored().known() && write.stored().vertical() != null)
				.forEach(write -> stored.putIfAbsent(write.id(), write.stored().vertical()));
		List<String> ids = page.stream().filter(write -> !write.stored().known()).map(write -> String.valueOf(write.id()))
				.distinct().toList();
		if (ids.isEmpty()) {
			return stored;
		}
		var query = new NativeQueryBuilder().withIds(ids)
				.withSourceFilter(SourceFilters.projection(new String[] { "vertical" }, null)).build();
		for (MultiGetItem<Product> item : operations.multiGet(query, Product.class, global)) {
			if (item.isFailed()) {
				// The previous vertical index keeps a stale copy until the reconciliation of its batch
				logger.warn("Previous vertical of product {} not read: {}", item.getFailure().getId(),
						item.getFailure().getElasticsearchErrorCause() != null
								? item.getFailure().getElasticsearchErrorCause().getReason()
								: item.getFailure().getException());
			} else if (item.hasItem() && item.getItem().getId() != null) {
				stored.put(item.getItem().getId(), item.getItem().getVertical());
			}
		}
		return stored;
	}

	/**
	 * @param template a template
	 * @return the refresh of a bulk sent with its refresh policy, null for the default
	 */
	static Refresh refresh(ElasticsearchTemplate template) {
		RefreshPolicy policy = template.getRefreshPolicy();
		return policy == null ? null : switch (policy) {
		case IMMEDIATE -> Refresh.True;
		case WAIT_UNTIL -> Refresh.WaitFor;
		case NONE -> Refresh.False;
		};
	}

	private ElasticsearchTemplate template() {
		if (!(operations instanceof ElasticsearchTemplate template)) {
			throw new IllegalStateException("Vertical indexes need an ElasticsearchTemplate, not " + operations);
		}
		return template;
	}

	/**
	 * @return true when the item was refused because the vertical index does not exist: {@code require_alias} found
	 *         neither the alias nor an index
	 */
	static boolean missingAlias(BulkResponseItem item) {
		return item.status() == 404 && "index_not_found_exception".equals(item.error().type())
				&& item.error().reason() != null && item.error().reason().contains("require_alias");
	}

	/**
	 * Adds refused items to the total of a missing vertical index or new global index, and logs that total at most
	 * once per {@link #MISSING_ALIAS_LOG_PERIOD}.
	 */
	private void missingAliasRefused(String target, long refused) {
		long now = clock.getAsLong();
		long logged;
		synchronized (missingAliases) {
			// pending items, time of the last log (none yet: Long.MIN_VALUE)
			long[] state = missingAliases.computeIfAbsent(target, v -> new long[] { 0, Long.MIN_VALUE });
			state[0] += refused;
			if (state[1] != Long.MIN_VALUE && now - state[1] < MISSING_ALIAS_LOG_PERIOD.toMillis()) {
				return;
			}
			logged = state[0];
			state[0] = 0;
			state[1] = now;
		}
		logger.warn("Index {} missing: {} items refused (require_alias) since the last log, global writes "
				+ "kept; next log in {} at the earliest, the api creates the index at its startup", index(target),
				logged, MISSING_ALIAS_LOG_PERIOD);
	}

	/** @return the index written for a bulk target: a vertical id or {@value #NEXT_GLOBAL_ALIAS} */
	private static String index(String target) {
		return NEXT_GLOBAL_ALIAS.equals(target) ? NEXT_GLOBAL_ALIAS : verticalIndex(target);
	}

	/**
	 * @return true when an update of the new global index missed a product not copied there yet
	 */
	static boolean toReplay(BulkResponseItem item) {
		return item.error() != null && "document_missing_exception".equals(item.error().type());
	}

	private String listed(String vertical) {
		return vertical != null && verticals.contains(vertical) ? vertical : null;
	}

	/**
	 * One bulk request, each operation labelled with its vertical, {@value #NEXT_GLOBAL_ALIAS} for the new global
	 * index, {@code null} for the global index.
	 */
	private final class Bulk {

		private final List<BulkOperation> items = new ArrayList<>();

		private final List<String> targets = new ArrayList<>();

		/** Ids of the items of the new global index to replay after the copy */
		private final Set<String> replay = new TreeSet<>();

		void add(String vertical, BulkOperation operation) {
			items.add(operation);
			targets.add(vertical);
		}

		void addAll(Bulk other) {
			items.addAll(other.items);
			targets.addAll(other.targets);
		}

		/** Sends through the template, with its refresh policy. @return the global items refused, by id */
		Map<String, FailureDetails> execute() {
			ElasticsearchTemplate template = template();
			BulkResponse response = template.execute(client -> client.bulk(b -> request(b, null, refresh(template))));
			Map<String, FailureDetails> global = new LinkedHashMap<>();
			for (BulkResponseItem item : globalItems(response)) {
				if (item.error() != null) {
					global.put(item.id(), new FailureDetails(item.status(), item.error().reason()));
				}
			}
			if (!replay.isEmpty()) {
				template.execute(client -> {
					recordReplay(client);
					return null;
				});
			}
			return global;
		}

		BulkRequest.Builder request(BulkRequest.Builder request, String index, Refresh refresh) {
			request.operations(items);
			if (index != null) {
				request.index(index);
			}
			if (refresh != null) {
				request.refresh(refresh);
			}
			return request;
		}

		/**
		 * Records the ids to replay in {@value #REPLAY_INDEX}. A failure is logged with the ids, to replay by hand.
		 * Nothing is recorded when the api startup created neither the new global index nor the replay index: the
		 * record would auto-create the latter, with nothing to replay to (GOU-4938).
		 */
		void recordReplay(ElasticsearchClient client) {
			if (replay.isEmpty()) {
				return;
			}
			Map<String, Long> at = Map.of("at", clock.getAsLong());
			List<BulkOperation> records = replay.stream().map(id -> BulkOperation.of(b -> b.index(i -> i.index(REPLAY_INDEX)
					.id(id).document(at)))).toList();
			try {
				if (!client.indices().exists(r -> r.index(REPLAY_INDEX)).value()
						&& !client.indices().existsAlias(r -> r.name(NEXT_GLOBAL_ALIAS)).value()) {
					return;
				}
				BulkResponse response = client.bulk(b -> b.operations(records));
				if (response.errors()) {
					throw new IllegalStateException(response.items().stream().filter(i -> i.error() != null)
							.map(i -> i.id() + ": " + i.error().reason()).toList().toString());
				}
			} catch (IOException | RuntimeException e) {
				logger.error("Clean reindex: ids to replay not recorded in {}, replay them by hand: {}", REPLAY_INDEX,
						replay, e);
			}
		}

		/**
		 * Counts and logs the refused vertical and new global items, a document missing from a vertical index
		 * excepted, and collects the ids to replay.
		 *
		 * @return the global items, in order
		 */
		List<BulkResponseItem> globalItems(BulkResponse response) {
			List<BulkResponseItem> global = new ArrayList<>();
			Map<String, FailureDetails> vertical = new LinkedHashMap<>();
			Map<String, FailureDetails> logged = new LinkedHashMap<>();
			Map<String, Long> missing = new TreeMap<>();
			List<BulkResponseItem> responses = response.items();
			for (int i = 0; i < responses.size(); i++) {
				BulkResponseItem item = responses.get(i);
				if (targets.get(i) == null) {
					global.add(item);
				} else if (NEXT_GLOBAL_ALIAS.equals(targets.get(i)) && toReplay(item)) {
					replay.add(item.id());
				} else if (item.error() != null && !"document_missing_exception".equals(item.error().type())) {
					String key = index(targets.get(i)) + "/" + item.id();
					FailureDetails details = new FailureDetails(item.status(), item.error().reason());
					vertical.put(key, details);
					if (missingAlias(item)) {
						missing.merge(targets.get(i), 1L, Long::sum);
					} else {
						logged.put(key, details);
					}
				}
			}
			rejections.record(vertical);
			if (!logged.isEmpty()) {
				logger.error("{} of {} vertical or new global index items refused by Elasticsearch, global writes kept: {}",
						logged.size(), targets.stream().filter(Objects::nonNull).count(), logged);
			}
			missing.forEach(ProductIndexWriter.this::missingAliasRefused);
			return global;
		}
	}
}
