package org.open4goods.services.productrepository.services;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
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
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.MultiGetItem;
import org.springframework.data.elasticsearch.core.RefreshPolicy;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.IndexQuery;
import org.springframework.data.elasticsearch.core.query.IndexQueryBuilder;

import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch.core.BulkRequest;
import co.elastic.clients.elasticsearch.core.BulkResponse;
import co.elastic.clients.elasticsearch.core.bulk.BulkOperation;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;

/**
 * The single writer of product documents (ADR 0026, section 2). A full write indexes the global products index and,
 * when the product's vertical is one of {@value #VERTICAL_INDEXES_PROPERTY}, the alias
 * {@code products-v-<verticalId>}, in the same bulk request. Without a listed vertical, the global index only.
 * <p>
 * The writer does not trust callers to carry the previous vertical: before each bulk it reads {@code vertical} from
 * the global index for the ids of the page ({@code mget}, at most {@value #PAGE_SIZE} ids) and deletes the id from the
 * previous vertical index when it differs. An item refused by a vertical index is counted in the
 * {@link IndexationRejections} and logged; it never fails the global write, the nightly batch rewrites the vertical.
 * With an empty list, every write is the request of the former {@code ProductRepository} writes.
 */
public class ProductIndexWriter {

	/** Verticals written to their own index, comma-separated, empty by default (ADR 0026, lot 2) */
	public static final String VERTICAL_INDEXES_PROPERTY = "product-index.vertical-indexes";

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

		/** @return the global items refused, by id; the vertical ones are counted and logged */
		Map<String, FailureDetails> execute() {
			if (!(operations instanceof ElasticsearchTemplate template)) {
				throw new IllegalStateException("Vertical indexes need an ElasticsearchTemplate, not " + operations);
			}
			BulkRequest.Builder request = new BulkRequest.Builder().operations(items);
			RefreshPolicy refresh = template.getRefreshPolicy();
			if (refresh != null) {
				request.refresh(switch (refresh) {
				case IMMEDIATE -> Refresh.True;
				case WAIT_UNTIL -> Refresh.WaitFor;
				case NONE -> Refresh.False;
				});
			}
			BulkResponse response = template.execute(client -> client.bulk(request.build()));
			Map<String, FailureDetails> global = new LinkedHashMap<>();
			Map<String, FailureDetails> vertical = new LinkedHashMap<>();
			List<BulkResponseItem> responses = response.items();
			for (int i = 0; i < responses.size(); i++) {
				BulkResponseItem item = responses.get(i);
				if (item.error() != null) {
					FailureDetails details = new FailureDetails(item.status(), item.error().reason());
					if (targets.get(i) == null) {
						global.put(item.id(), details);
					} else {
						vertical.put(verticalIndex(targets.get(i)) + "/" + item.id(), details);
					}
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
