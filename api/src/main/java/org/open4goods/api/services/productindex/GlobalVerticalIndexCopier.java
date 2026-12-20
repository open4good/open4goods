package org.open4goods.api.services.productindex;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Stream;

import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.BulkFailureException;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * Copies the complete products of a vertical, excluded ones included, from the global index into a concrete vertical
 * index (ADR 0026, section 3), {@value #PAGE_SIZE} per bulk, then refreshes it. With {@code since}, the products of
 * the vertical are read again and only those changed after it are written. A refused page is logged and skipped: the
 * nightly batch of the vertical rewrites it.
 */
public class GlobalVerticalIndexCopier implements VerticalIndexCopier {

	static final int PAGE_SIZE = 200;

	private static final Logger LOGGER = LoggerFactory.getLogger(GlobalVerticalIndexCopier.class);

	private final ProductRepository repository;

	public GlobalVerticalIndexCopier(ProductRepository repository) {
		this.repository = repository;
	}

	@Override
	public void copy(String verticalId, String targetIndex, Instant since) {
		long start = System.nanoTime();
		long after = since == null ? Long.MIN_VALUE : since.toEpochMilli();
		List<Product> page = new ArrayList<>(PAGE_SIZE);
		long copied = 0;
		long refused = 0;
		try (Stream<Product> products = repository.exportAll(verticalId)) {
			Iterator<Product> changed = products.filter(p -> p.getLastChange() > after).iterator();
			while (changed.hasNext()) {
				page.add(changed.next());
				if (page.size() == PAGE_SIZE || !changed.hasNext()) {
					try {
						repository.store(page, targetIndex);
						copied += page.size();
					} catch (BulkFailureException e) {
						refused += e.getFailedDocuments().size();
						copied += page.size() - e.getFailedDocuments().size();
						LOGGER.warn("Vertical index: {} refused {} products of {}: {}", targetIndex,
								e.getFailedDocuments().size(), verticalId, e.getMessage());
					}
					page.clear();
				}
			}
		}
		repository.getElasticsearchOperations().indexOps(IndexCoordinates.of(targetIndex)).refresh();
		LOGGER.info("Vertical index: {} products of {} copied into {} ({}), {} refused, {} ms", copied, verticalId,
				targetIndex, since == null ? "all" : "changed since " + since, refused,
				(System.nanoTime() - start) / 1_000_000);
	}
}
