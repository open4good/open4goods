package org.open4goods.services.productrepository.services;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import org.open4goods.model.product.Product;
import org.open4goods.model.util.SourceFilters;
import org.open4goods.services.productrepository.workers.IndexationRejections;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.BulkFailureException;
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
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.mget.MultiGetResponseItem;
import co.elastic.clients.json.JsonData;

/**
 * The single writer of product documents (ADR 0026, section 2). A full write indexes the global products index and,
 * when the product's vertical is one of {@value #VERTICAL_INDEXES_PROPERTY}, the alias
 * {@code products-v-<verticalId>}, in the same bulk request. Without a listed vertical, the global index only.
 * <p>
 * The writer does not trust callers to carry the previous vertical: before each bulk it reads {@code vertical} from
 * the global index for the ids of the page ({@code mget}, at most {@value #PAGE_SIZE} ids) and deletes the id from the
 * previous vertical index when it differs. An item refused by a vertical index is counted in the
 * {@link IndexationRejections} and logged; it never fails the global write, the nightly batch rewrites the vertical.
 * A scripted update ({@link #update}) runs the same painless script on both targets, in the same bulk. After the batch
 * of a vertical, {@link #reconcile} removes from its index the products that left it.
 * With an empty list, every write is the request of the former {@code ProductRepository} writes.
 */
public class ProductIndexWriter {

	/** Verticals written to their own index, comma-separated, empty by default (ADR 0026, lot 2) */
	public static final String VERTICAL_INDEXES_PROPERTY = "product-index.vertical-indexes";

	/** Alias over every vertical index, for the reads scoped to several verticals (ADR 0026, section 5) */
	public static final String VERTICALS_ALIAS = "products-verticals";

	/** Products per bulk of full writes, and ids per previous-vertical read */
	static final int PAGE_SIZE = 200;

	private static final Logger logger = LoggerFactory.getLogger(ProductIndexWriter.class);

	private final ElasticsearchOperations operations;

	private final Set<String> verticals;

	private final IndexationRejections rejections;

	/**
	 * @param operations Elasticsearch access, an {@link ElasticsearchTemplate} when {@code verticals} is not empty
	 * @param verticals ids of the verticals written to their own index
	 * @param rejections where the items refused by a vertical index are counted
	 */
	public ProductIndexWriter(ElasticsearchOperations operations, Collection<String> verticals,
			IndexationRejections rejections) {
		this.operations = operations;
		this.verticals = Set.copyOf(verticals);
		this.rejections = rejections;
		if (!this.verticals.isEmpty()) {
			logger.info("Products of verticals {} are also written to their vertical index", new TreeSet<>(this.verticals));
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
	 * @param verticalId a vertical id
	 * @return the alias of its vertical index
	 */
	public static String verticalIndex(String verticalId) {
		return "products-v-" + verticalId;
	}

	/**
	 * Writes complete products, {@value #PAGE_SIZE} per bulk.
	 *
	 * @param products complete products, written in their order
	 * @param global the global products index or alias
	 * @throws BulkFailureException holding the products the global index refused; the others are written
	 */
	public void index(Collection<Product> products, IndexCoordinates global) {
		if (verticals.isEmpty()) {
			List<IndexQuery> queries = products.stream()
					.map(p -> new IndexQueryBuilder().withId(String.valueOf(p.getId())).withObject(p).build())
					.toList();
			operations.bulkIndex(queries, global);
			return;
		}
		List<Product> list = new ArrayList<>(products);
		Map<String, FailureDetails> failed = new LinkedHashMap<>();
		for (int from = 0; from < list.size(); from += PAGE_SIZE) {
			failed.putAll(indexPage(list.subList(from, Math.min(from + PAGE_SIZE, list.size())), global));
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
		if (verticals.isEmpty()) {
			operations.save(product, global);
		} else {
			index(List.of(product), global);
		}
	}

	/**
	 * Deletes a product by id from the global index and from the index of its vertical. A copy left in another
	 * vertical index is removed by the reconciliation of its batch.
	 *
	 * @param product the product to delete
	 * @param global the global products index or alias
	 * @throws BulkFailureException when the global index refuses the delete
	 */
	public void delete(Product product, IndexCoordinates global) {
		String id = String.valueOf(product.getId());
		String vertical = listed(product.getVertical());
		if (vertical == null) {
			operations.delete(id, global);
			return;
		}
		Bulk bulk = new Bulk();
		bulk.add(null, BulkOperation.of(b -> b.delete(d -> d.index(global.getIndexName()).id(id))));
		bulk.add(vertical, BulkOperation.of(b -> b.delete(d -> d.index(verticalIndex(vertical)).id(id))));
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
		}
		return bulk.globalItems(client.bulk(b -> bulk.request(b, global, refresh)));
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

	private Map<String, FailureDetails> indexPage(List<Product> page, IndexCoordinates global) {
		// The vertical held by the global index, updated as the page writes it: an id twice in a page moves once
		Map<Long, String> stored = storedVerticals(page, global);
		Bulk bulk = new Bulk();
		for (Product product : page) {
			String id = String.valueOf(product.getId());
			Document document = operations.getElasticsearchConverter().mapObject(product);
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
			}
		}
		return bulk.execute();
	}

	/** The verticals stored in the global index, by product id; a product absent or not read is missing. */
	private Map<Long, String> storedVerticals(List<Product> products, IndexCoordinates global) {
		Map<Long, String> stored = new HashMap<>();
		List<String> ids = products.stream().map(p -> String.valueOf(p.getId())).distinct().toList();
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

	private String listed(String vertical) {
		return vertical != null && verticals.contains(vertical) ? vertical : null;
	}

	/** One bulk request, each operation labelled with its vertical, {@code null} for the global index. */
	private final class Bulk {

		private final List<BulkOperation> items = new ArrayList<>();

		private final List<String> targets = new ArrayList<>();

		void add(String vertical, BulkOperation operation) {
			items.add(operation);
			targets.add(vertical);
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
		 * Counts and logs the refused vertical items, a document missing from a vertical index excepted.
		 *
		 * @return the global items, in order
		 */
		List<BulkResponseItem> globalItems(BulkResponse response) {
			List<BulkResponseItem> global = new ArrayList<>();
			Map<String, FailureDetails> vertical = new LinkedHashMap<>();
			List<BulkResponseItem> responses = response.items();
			for (int i = 0; i < responses.size(); i++) {
				BulkResponseItem item = responses.get(i);
				if (targets.get(i) == null) {
					global.add(item);
				} else if (item.error() != null && !"document_missing_exception".equals(item.error().type())) {
					vertical.put(verticalIndex(targets.get(i)) + "/" + item.id(),
							new FailureDetails(item.status(), item.error().reason()));
				}
			}
			if (!vertical.isEmpty()) {
				rejections.record(vertical);
				logger.error("{} of {} vertical index items refused by Elasticsearch, global writes kept: {}",
						vertical.size(), targets.stream().filter(Objects::nonNull).count(), vertical);
			}
			return global;
		}
	}
}
