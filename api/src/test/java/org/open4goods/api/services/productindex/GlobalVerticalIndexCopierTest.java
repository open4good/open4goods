package org.open4goods.api.services.productindex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ExportReadReport;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.springframework.data.elasticsearch.BulkFailureException;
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
		when(operations.getIndexCoordinatesFor(Product.class)).thenReturn(IndexCoordinates.of(Product.INDEX_ALIAS));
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
		assertThat(searchedIndexes).isNotEmpty().allMatch(Product.INDEX_ALIAS::equals);
	}

	/**
	 * GOU-4740: with {@code since}, only the changed products are read, {@value GlobalVerticalIndexCopier#PAGE_SIZE}
	 * per bulk; a refused page is skipped and the next ones are still written.
	 */
	@Test
	void sinceIsPassedToTheReadAndARefusedPageDoesNotStopTheCopy() {
		ProductRepository repository = mock(ProductRepository.class);
		Instant since = Instant.ofEpochMilli(1_700_000_000_000L);
		when(repository.exportGlobalVerticalAdaptive(eq("tv"), eq(since.toEpochMilli()),
				eq(GlobalVerticalIndexCopier.PAGE_SIZE), any(ExportReadReport.class)))
				.thenReturn(LongStream.range(0, PRODUCTS).mapToObj(GlobalVerticalIndexCopierTest::product));
		List<Integer> bulks = new ArrayList<>();
		doAnswer(call -> {
			List<Product> page = call.getArgument(0);
			bulks.add(page.size());
			if (bulks.size() == 2) {
				throw new BulkFailureException("1 refused",
						Map.of(String.valueOf(page.getFirst().getId()), new BulkFailureException.FailureDetails(400,
								"mapper_parsing_exception")));
			}
			page.forEach(p -> copied.add(p.getId()));
			return null;
		}).when(repository).store(anyList(), eq("products-v-tv-1"));
		when(repository.getElasticsearchOperations()).thenReturn(operations);
		when(operations.indexOps(any(IndexCoordinates.class))).thenReturn(mock(IndexOperations.class));

		new GlobalVerticalIndexCopier(repository).copy("tv", "products-v-tv-1", since);

		assertThat(bulks).containsExactly(200, 200, 50);
		assertThat(copied).hasSize(250).contains(0L, 199L, 400L, 449L).doesNotContain(200L);
		verify(operations).indexOps(IndexCoordinates.of("products-v-tv-1"));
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
				.mapToObj(id -> new SearchHit<>(Product.INDEX_ALIAS, String.valueOf(id), null, 1f,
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
