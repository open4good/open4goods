package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.workers.IndexationRejections;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.IndexQuery;

/**
 * With no vertical index, {@link ProductIndexWriter} sends the requests of the former {@code ProductRepository}
 * writes: one bulk on the global index, without reading the previous verticals.
 */
class ProductIndexWriterTest {

	private static final IndexCoordinates GLOBAL = IndexCoordinates.of(Product.DEFAULT_REPO);

	private final ElasticsearchOperations operations = mock(ElasticsearchOperations.class);

	private final ProductIndexWriter writer = new ProductIndexWriter(operations, List.of(), new IndexationRejections());

	@Test
	@SuppressWarnings("unchecked")
	void emptyListSendsTheFormerBulk() {
		Product tv = new Product(1L);
		tv.setVertical("tv");
		Product unclassified = new Product(2L);

		writer.index(List.of(tv, unclassified), GLOBAL);

		ArgumentCaptor<List<IndexQuery>> queries = ArgumentCaptor.forClass(List.class);
		verify(operations).bulkIndex(queries.capture(), eq(GLOBAL));
		assertThat(queries.getValue()).extracting(IndexQuery::getId, IndexQuery::getObject, IndexQuery::getIndexName)
				.containsExactly(tuple("1", tv, null),
						tuple("2", unclassified, null));
		verifyNoMoreInteractions(operations);
	}

	@Test
	void emptyListSavesAndDeletesById() {
		Product product = new Product(3L);
		product.setVertical("tv");

		writer.index(product, GLOBAL);
		writer.delete(product, GLOBAL);

		verify(operations).save(product, GLOBAL);
		verify(operations).delete("3", GLOBAL);
		verifyNoMoreInteractions(operations);
	}
}
