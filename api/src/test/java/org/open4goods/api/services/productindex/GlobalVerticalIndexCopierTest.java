package org.open4goods.api.services.productindex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.SearchHitsImpl;
import org.springframework.data.elasticsearch.core.TotalHitsRelation;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.IndexQuery;
import org.springframework.data.elasticsearch.core.query.Query;

/**
 * GOU-4724: the copy reads the vertical from the global index with the adaptive read of the repository. A page above
 * the response buffer of the client is read again in smaller pages and every product is copied.
 */
class GlobalVerticalIndexCopierTest {

	private static final int PRODUCTS = 450;

	/** Pages above it fail as the client does past its 100 MB buffer */
	private static final int LARGEST_PAGE = 100;

	private final ElasticsearchOperations operations = mock(ElasticsearchOperations.class);

	private final List<String> searchedIndexes = new ArrayList<>();

	private final List<Long> copied = new ArrayList<>();

	@Test
	@SuppressWarnings("unchecked")
	void pageAboveTheResponseBufferIsReadAgainSmallerAndEveryProductIsCopied() {
		when(operations.getIndexCoordinatesFor(Product.class)).thenReturn(IndexCoordinates.of(Product.DEFAULT_REPO));
		when(operations.openPointInTime(any(IndexCoordinates.class), any(Duration.class))).thenAnswer(call -> {
			searchedIndexes.add(call.<IndexCoordinates>getArgument(0).getIndexName());
			return "pit";
		});
		when(operations.search(any(Query.class), eq(Product.class), any(IndexCoordinates.class)))
				.thenAnswer(call -> page(call.getArgument(0), call.<IndexCoordinates>getArgument(2)));
		when(operations.bulkIndex(anyList(), eq(IndexCoordinates.of("products-v-tv-1")))).thenAnswer(call -> {
			call.<List<IndexQuery>>getArgument(0).forEach(q -> copied.add(Long.valueOf(q.getId())));
			return List.of();
		});
		when(operations.indexOps(any(IndexCoordinates.class))).thenReturn(mock(IndexOperations.class));

		// tv has its own index: the copy still reads the global one
		new GlobalVerticalIndexCopier(new ProductRepository(operations, List.of("tv"))).copy("tv", "products-v-tv-1",
				null);

		assertThat(copied).containsExactlyElementsOf(LongStream.range(0, PRODUCTS).boxed().toList());
		assertThat(searchedIndexes).isNotEmpty().allMatch(Product.DEFAULT_REPO::equals);
	}

	private SearchHits<Product> page(Query query, IndexCoordinates index) {
		searchedIndexes.add(index.getIndexName());
		int size = query.getPageable().getPageSize();
		if (size > LARGEST_PAGE) {
			throw new RuntimeException("entity content is too long [104860080] for the configured buffer limit "
					+ "[104857600]");
		}
		List<Object> after = query.getSearchAfter();
		long from = after == null || after.isEmpty() ? 0 : (Long) after.getFirst() + 1;
		List<SearchHit<Product>> hits = LongStream.range(from, Math.min(PRODUCTS, from + size))
				.mapToObj(id -> new SearchHit<>(Product.DEFAULT_REPO, String.valueOf(id), null, 1f,
						new Object[] { id }, null, null, null, null, null, product(id)))
				.toList();
		return new SearchHitsImpl<>(0, TotalHitsRelation.OFF, 1f, Duration.ZERO, null, "pit", hits, null, null, null);
	}

	private static Product product(long id) {
		Product product = new Product(id);
		product.setVertical("tv");
		return product;
	}
}
