package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.elastic.clients.elasticsearch._types.KnnSearch;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.IdsQuery;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.model.vertical.SubsetCriteriaOperator;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.MultiGetItem;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.query.Criteria;
import org.springframework.data.elasticsearch.core.query.CriteriaQuery;
import org.springframework.data.elasticsearch.core.query.FetchSourceFilter;
import org.springframework.data.elasticsearch.core.query.SourceFilter;
import org.springframework.data.elasticsearch.core.query.UpdateQuery;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

@ExtendWith(MockitoExtension.class)
class ProductRepositoryTest
{

    @Mock
    private ElasticsearchOperations elasticsearchOperations;

    @Mock
    private SearchHits<Product> searchHits;

    private ProductRepository repository;

    @BeforeEach
    void setUp()
    {
        repository = new ProductRepository();
        ReflectionTestUtils.setField(repository, "elasticsearchOperations", elasticsearchOperations);
        lenient().when(elasticsearchOperations.getIndexCoordinatesFor(Product.class))
                .thenReturn(IndexCoordinates.of(Product.DEFAULT_REPO));
    }

    @Test
    void computeMissingIdsUsesStringKeysFromExistingResults()
    {
        Map<String, Product> cachedResults = new HashMap<>();
        Product cachedProduct = new Product();
        cachedProduct.setId(123L);
        cachedResults.put("123", cachedProduct);

        Set<String> missingIds = ProductRepository.computeMissingIds(List.of(123L, 456L), cachedResults);

        assertThat(missingIds).containsExactlyInAnyOrder("456");
    }

    @Test
    void multiGetForAggregationKeysByIdAndReportsFailedLookups()
    {
        // GOU-1700: the referential GTIN string ("07333394145372") is not the id
        Product leadingZero = new Product();
        leadingZero.setId(7333394145372L);
        leadingZero.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, "07333394145372");
        MultiGetItem.Failure failure = MultiGetItem.Failure.of(Product.DEFAULT_REPO, null, "8690842629433", null, null);
        when(elasticsearchOperations.multiGet(any(org.springframework.data.elasticsearch.core.query.Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
                .thenReturn(List.of(MultiGetItem.of(leadingZero, null), MultiGetItem.of(null, failure), MultiGetItem.of(null, null)));

        ProductRepository.AggregationLookup lookup = repository.multiGetForAggregation(List.of(7333394145372L, 8690842629433L, 1L));

        assertThat(lookup.found()).containsOnlyKeys(7333394145372L);
        assertThat(lookup.failedIds()).containsExactly(8690842629433L);
    }

    @Test
    void knnSearchByEmbeddingAddsGuardrailsToQuery()
    {
        when(elasticsearchOperations.search(any(org.springframework.data.elasticsearch.core.query.Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)))).thenReturn(searchHits);

        Criteria baseCriteria = new Criteria("vertical").is("phones");
        repository.knnSearchByEmbedding(new float[] {0.1f, 0.2f}, baseCriteria, 3);

        ArgumentCaptor<NativeQuery> queryCaptor = ArgumentCaptor.forClass(NativeQuery.class);
        verify(elasticsearchOperations).search(queryCaptor.capture(), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)));

        NativeQuery submittedQuery = queryCaptor.getValue();
        KnnSearch knnSearch = submittedQuery.getKnnSearches().getFirst();

        assertThat(knnSearch.k()).isEqualTo(3);
        assertThat(knnSearch.queryVector()).containsExactly(0.1f, 0.2f);
        assertThat(knnSearch.filter()).isEmpty();
        assertThat(submittedQuery.getPageable().getPageSize()).isEqualTo(3);
        assertProductProjection(submittedQuery.getSourceFilter());
    }

    @Test
    void knnSearchByEmbeddingRejectsEmptyVectors()
    {
        assertThatThrownBy(() -> repository.knnSearchByEmbedding(new float[0], new Criteria("vertical"), 2))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("Embedding vector must not be empty");
    }

    @Test
    void getRandomProductsWithVerticalIdAddsCriteria()
    {
        when(elasticsearchOperations.search(any(org.springframework.data.elasticsearch.core.query.Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)))).thenReturn(searchHits);

        repository.getRandomProducts(10, 3, "test-vertical");

        ArgumentCaptor<NativeQuery> queryCaptor = ArgumentCaptor.forClass(NativeQuery.class);
        verify(elasticsearchOperations).search(queryCaptor.capture(), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)));

        NativeQuery submittedQuery = queryCaptor.getValue();
        assertThat(submittedQuery).isNotNull();
        assertProductProjection(submittedQuery.getSourceFilter());
    }

    @Test
    void countMainIndexHavingScoreWithFiltersReturnsCount()
    {
        when(elasticsearchOperations.count(any(CriteriaQuery.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)))).thenReturn(17L);

        Long count = repository.countMainIndexHavingScoreWithFilters("ECOSCORE", "tv");

        assertThat(count).isEqualTo(17L);
    }

    @Test
    void countMainIndexHavingScoreThresholdReturnsCount()
    {
        when(elasticsearchOperations.count(any(CriteriaQuery.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)))).thenReturn(9L);

        Long count = repository.countMainIndexHavingScoreThreshold("ECOSCORE", "tv", SubsetCriteriaOperator.GREATER_THAN, 2.5);

        assertThat(count).isEqualTo(9L);
    }

    @Test
    void productFieldsWithoutEmbeddingSourceFilterExplicitlyOmitsEmbedding()
    {
        FetchSourceFilter sourceFilter = ProductRepository.productFieldsWithoutEmbeddingSourceFilter();

        // fetchSource set would make Spring Data send "_source": true and drop the excludes (GOU-2960)
        assertThat(sourceFilter.fetchSource()).isNull();
        assertThat(sourceFilter.getIncludes()).isNull();
        assertThat(sourceFilter.getExcludes()).containsExactly("embedding", "resources.imageInfo.embedding");
    }

    @Test
    void customSourceFilterLeavesFetchSourceUnsetWhenItProjects()
    {
        FetchSourceFilter includes = ProductRepository.customSourceFilter(new String[] {"id", "vertical"}, null);
        assertThat(includes.fetchSource()).isNull();
        assertThat(includes.getIncludes()).containsExactly("id", "vertical");
        assertThat(includes.getExcludes()).isNull();

        FetchSourceFilter excludes = ProductRepository.customSourceFilter(null, new String[] {"embedding"});
        assertThat(excludes.fetchSource()).isNull();
        assertThat(excludes.getIncludes()).isNull();
        assertThat(excludes.getExcludes()).containsExactly("embedding");

        assertThat(ProductRepository.sourceFilter(ProductRepository.ProductProjection.OPEN_DATA).fetchSource()).isNull();
    }

    @Test
    void customSourceFilterReadsTheFullSourceWithoutFields()
    {
        for (FetchSourceFilter full : List.of(ProductRepository.customSourceFilter(null, null),
                ProductRepository.customSourceFilter(new String[0], new String[0]),
                ProductRepository.sourceFilter(ProductRepository.ProductProjection.FULL)))
        {
            assertThat(full.fetchSource()).isTrue();
            assertThat(full.getIncludes()).isNull();
            assertThat(full.getExcludes()).isNull();
        }
        assertThat(ProductRepository.noSourceFilter().fetchSource()).isFalse();
    }

    @Test
    void customSourceFilterRejectsUnsafePaths()
    {
        assertThatThrownBy(() -> ProductRepository.customSourceFilter(new String[] {"names.*"}, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid source filter path");
    }

    @Test
    void getLogsAndRethrowsSearchFailure()
    {
        RuntimeException failure = new RuntimeException("boom");
        when(elasticsearchOperations.search(any(org.springframework.data.elasticsearch.core.query.Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
                .thenThrow(failure);

        assertThatThrownBy(() -> repository.get(PageRequest.of(0, 1))).isSameAs(failure);
    }

    @Test
    void countMainIndexHavingImpactScoreUsesEcoscoreField()
    {
        when(elasticsearchOperations.count(any(CriteriaQuery.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)))).thenReturn(4L);

        repository.countMainIndexHavingImpactScore();

        ArgumentCaptor<CriteriaQuery> queryCaptor = ArgumentCaptor.forClass(CriteriaQuery.class);
        verify(elasticsearchOperations).count(queryCaptor.capture(), eq(IndexCoordinates.of(Product.DEFAULT_REPO)));
        assertThat(criteriaFields(queryCaptor.getValue().getCriteria())).contains("scores.ECOSCORE.value");
        assertThat(criteriaFields(queryCaptor.getValue().getCriteria())).doesNotContain("scores.IMPACTSCORE.value");
    }

    @Test
    void exportVerticalWithValidDateOrderByImpactScoreSortsByEcoscore()
    {
        org.springframework.data.elasticsearch.core.SearchHitsIterator<Product> emptyIterator =
                org.mockito.Mockito.mock(org.springframework.data.elasticsearch.core.SearchHitsIterator.class);
        when(elasticsearchOperations.searchForStream(any(NativeQuery.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
                .thenReturn(emptyIterator);

        repository.exportVerticalWithValidDateOrderByImpactScore("tv", false);

        ArgumentCaptor<NativeQuery> queryCaptor = ArgumentCaptor.forClass(NativeQuery.class);
        verify(elasticsearchOperations).searchForStream(queryCaptor.capture(), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)));

        NativeQuery submittedQuery = queryCaptor.getValue();
        CriteriaQuery springDataQuery = (CriteriaQuery) submittedQuery.getSpringDataQuery();
        assertThat(criteriaFields(springDataQuery.getCriteria())).contains("scores.ECOSCORE.value");
        assertThat(criteriaFields(springDataQuery.getCriteria())).doesNotContain("scores.IMPACTSCORE.value");
        assertThat(submittedQuery.getSortOptions()).hasSize(1);
        assertThat(submittedQuery.getSortOptions().getFirst().field().field()).isEqualTo("scores.ECOSCORE.value");
    }

    @Test
    void partialUpdatesAreMergedByProductIdBeforeBulkUpdate()
    {
        ProductPartialUpdateHolder first = new ProductPartialUpdateHolder(42L);
        first.addChange("lastChange", 1L);
        first.addChange("offersCount", 1);
        ProductPartialUpdateHolder second = new ProductPartialUpdateHolder(42L);
        second.addChange("offersCount", 2);
        second.addChange("price", "updated");

        repository.bulkUpdateDocument(List.of(first, second));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<UpdateQuery>> updateCaptor = ArgumentCaptor.forClass(List.class);
        verify(elasticsearchOperations).bulkUpdate(updateCaptor.capture(), eq(IndexCoordinates.of(Product.DEFAULT_REPO)));
        List<UpdateQuery> updates = updateCaptor.getValue();
        assertThat(updates).hasSize(1);
        assertThat(updates.getFirst().getId()).isEqualTo("42");
        // A script replaces the fields: a doc merge would keep the indexed sub-fields the update leaves null (GOU-1784)
        assertThat(updates.getFirst().getDocument()).isNull();
        assertThat(updates.getFirst().getScript()).isEqualTo(ProductRepository.PARTIAL_UPDATE_SCRIPT);
        assertThat(updates.getFirst().getLang()).isEqualTo("painless");
        assertThat(updates.getFirst().getRetryOnConflict()).isEqualTo(3);
        assertThat(updates.getFirst().getParams().get("changes"))
                .isEqualTo(Map.of("lastChange", 1L, "offersCount", 2, "price", "updated"));
    }

    @Test
    void mergePartialUpdatesSkipsNullProductIds()
    {
        ProductPartialUpdateHolder valid = new ProductPartialUpdateHolder(1L);
        valid.addChange("offersCount", 3);
        ProductPartialUpdateHolder invalid = new ProductPartialUpdateHolder(null);
        invalid.addChange("offersCount", 4);

        Collection<ProductPartialUpdateHolder> merged = ProductRepository.mergePartialUpdates(List.of(valid, invalid));

        assertThat(merged).hasSize(1);
        assertThat(merged.iterator().next().getChanges()).containsEntry("offersCount", 3);
    }

    @Test
    void getByIdWithoutEmbeddingUsesNativeIdsQuery()
    {
        Product expectedProduct = new Product();
        expectedProduct.setId(8806094355536L);

        org.springframework.data.elasticsearch.core.SearchHit<Product> hit =
            org.mockito.Mockito.mock(org.springframework.data.elasticsearch.core.SearchHit.class);
        when(hit.getContent()).thenReturn(expectedProduct);

        @SuppressWarnings("unchecked")
        SearchHits<Product> hits = org.mockito.Mockito.mock(SearchHits.class);
        when(hits.stream()).thenReturn(java.util.stream.Stream.of(hit));
        when(elasticsearchOperations.search(any(NativeQuery.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
            .thenReturn(hits);

        Product result;
        try {
            result = repository.getByIdWithoutEmbedding(8806094355536L);
        } catch (org.open4goods.model.exceptions.ResourceNotFoundException e) {
            throw new RuntimeException(e);
        }

        assertThat(result).isEqualTo(expectedProduct);

        ArgumentCaptor<NativeQuery> queryCaptor = ArgumentCaptor.forClass(NativeQuery.class);
        verify(elasticsearchOperations).search(queryCaptor.capture(), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)));

        NativeQuery submitted = queryCaptor.getValue();
        // The query must be a native ids query — NOT a match-all generated by withIds()
        assertThat(submitted.getQuery()).isNotNull();
        IdsQuery idsQuery = submitted.getQuery()._get() instanceof IdsQuery
            ? (IdsQuery) submitted.getQuery()._get()
            : null;
        assertThat(idsQuery).as("query must be an ids query, not match-all").isNotNull();
        assertThat(idsQuery.values()).containsExactly("8806094355536");
        assertProductProjection(submitted.getSourceFilter());
    }

    private void assertProductProjection(SourceFilter sourceFilter)
    {
        assertThat(sourceFilter).isInstanceOf(FetchSourceFilter.class);
        FetchSourceFilter fetchSourceFilter = (FetchSourceFilter) sourceFilter;
        assertThat(fetchSourceFilter.fetchSource()).isNull();
        assertThat(fetchSourceFilter.getIncludes()).isNull();
        assertThat(fetchSourceFilter.getExcludes()).contains("embedding", "resources.imageInfo.embedding");
    }

    private Set<String> criteriaFields(Criteria criteria)
    {
        Set<String> fields = new java.util.LinkedHashSet<>();
        Set<Criteria> visited = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        collectCriteriaFields(criteria, fields, visited);
        return fields;
    }

    private void collectCriteriaFields(Criteria criteria, Set<String> fields, Set<Criteria> visited)
    {
        if (criteria == null || !visited.add(criteria)) {
            return;
        }
        if (criteria.getField() != null && criteria.getField().getName() != null) {
            fields.add(criteria.getField().getName());
        }
        criteria.getCriteriaChain().forEach(child -> collectCriteriaFields(child, fields, visited));
        criteria.getSubCriteria().forEach(child -> collectCriteriaFields(child, fields, visited));
    }

    @Test
    void exportAllInVerticalsShouldFilterOnTheVerticalsWithTheGivenProjectionAndPage()
    {
        org.springframework.data.elasticsearch.core.SearchHitsIterator<Product> it =
                org.mockito.Mockito.mock(org.springframework.data.elasticsearch.core.SearchHitsIterator.class);
        when(elasticsearchOperations.searchForStream(any(NativeQuery.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
                .thenReturn(it);

        repository.exportAllInVerticals(List.of("tv", "oven"), new String[] {"id", "attributes.indexed.WARRANTY.value"}, 500);

        ArgumentCaptor<NativeQuery> captor = ArgumentCaptor.forClass(NativeQuery.class);
        verify(elasticsearchOperations).searchForStream(captor.capture(), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)));
        NativeQuery submitted = captor.getValue();
        Criteria criteria = ((CriteriaQuery) submitted.getSpringDataQuery()).getCriteria();
        assertThat(criteria.getField().getName()).isEqualTo("vertical");
        assertThat(criteria.getQueryCriteriaEntries()).singleElement().satisfies(entry -> {
            assertThat(entry.getKey()).isEqualTo(Criteria.OperationKey.IN);
            assertThat((Collection<Object>) entry.getValue()).containsExactly("tv", "oven");
        });
        assertThat(submitted.getPageable().getPageSize()).isEqualTo(500);
        assertThat(submitted.getSourceFilter().getIncludes()).containsExactly("id", "attributes.indexed.WARRANTY.value");
    }

    @Test
    void exportAllInNoVerticalShouldNotQueryTheIndex()
    {
        assertThat(repository.exportAllInVerticals(List.of(), new String[] {"id"}, 500)).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(elasticsearchOperations);
    }

    @Test
    void fullProductExportsNeverExceedSafePageSize()
    {
        // ~21 KB per complete product: 1000 per page keeps responses far below the 100 MB client buffer
        assertThat(ProductRepository.FULL_PRODUCT_PAGE_SIZE).isLessThanOrEqualTo(1000);

        org.springframework.data.elasticsearch.core.SearchHitsIterator<Product> it =
                org.mockito.Mockito.mock(org.springframework.data.elasticsearch.core.SearchHitsIterator.class);
        when(elasticsearchOperations.searchForStream(any(org.springframework.data.elasticsearch.core.query.Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
                .thenReturn(it);

        repository.exportAll();
        repository.exportAll("tv");
        repository.exportAll((String[]) null);
        repository.exportAll(new String[0]);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> captor =
                ArgumentCaptor.forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(elasticsearchOperations, org.mockito.Mockito.times(4))
                .searchForStream(captor.capture(), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)));
        assertThat(captor.getAllValues()).allSatisfy(q -> {
            assertThat(q.getPageable().isPaged()).isTrue();
            assertThat(q.getPageable().getPageSize()).isLessThanOrEqualTo(ProductRepository.FULL_PRODUCT_PAGE_SIZE);
        });
    }

    @Test
    void categoryMatchScrollOutlivesASlowIndexationQueue()
    {
        // GOU-2274: the caller queues pages of products between two scroll requests; the 1 minute default could expire
        org.springframework.data.elasticsearch.core.SearchHitsIterator<Product> it =
                org.mockito.Mockito.mock(org.springframework.data.elasticsearch.core.SearchHitsIterator.class);
        when(elasticsearchOperations.searchForStream(any(org.springframework.data.elasticsearch.core.query.Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
                .thenReturn(it);
        org.open4goods.model.vertical.VerticalConfig vertical = new org.open4goods.model.vertical.VerticalConfig();
        vertical.setId("washing-machine");
        vertical.setMatchingCategories(Map.of("fnac.com", Set.of("LAVE-LINGE")));

        repository.getProductsMatchingCategoriesOrVerticalId(vertical).close();

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> captor =
                ArgumentCaptor.forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(elasticsearchOperations).searchForStream(captor.capture(), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)));
        assertThat(captor.getValue().getScrollTime()).isEqualTo(java.time.Duration.ofMinutes(5))
                .isEqualTo(ProductRepository.CATEGORY_MATCH_SCROLL_KEEP_ALIVE);
        assertThat(captor.getValue().getPageable().getPageSize()).isEqualTo(ProductRepository.CATEGORY_MATCH_SCROLL_PAGE_SIZE)
                .isGreaterThan(10)
                .isLessThanOrEqualTo(ProductRepository.FULL_PRODUCT_PAGE_SIZE);
        // Closing the stream releases the scroll
        verify(it).close();
    }

    @Test
    void newerOfferStatesComparesWithTheVersionTheProductWasReadWith()
    {
        // A batch completion moved lastChange after the load: the realtime state is compared with the loaded version
        IndexationConfig indexationConfig = new IndexationConfig();
        indexationConfig.setProductWorkers(0);
        indexationConfig.setPartialProductWorkers(0);
        ProductRepository batchRepository = new ProductRepository(indexationConfig, elasticsearchOperations);
        Product completed = new Product();
        completed.setId(7333394145372L);
        completed.setLastChange(5_000L);
        Product indexed = new Product();
        indexed.setId(7333394145372L);
        indexed.setLastChange(2_000L);
        indexed.setOffersCount(2);
        org.springframework.data.elasticsearch.core.SearchHit<Product> hit =
                org.mockito.Mockito.mock(org.springframework.data.elasticsearch.core.SearchHit.class);
        when(hit.getContent()).thenReturn(indexed);
        when(searchHits.getSearchHits()).thenReturn(List.of(hit));
        when(elasticsearchOperations.search(any(org.springframework.data.elasticsearch.core.query.Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
                .thenReturn(searchHits);

        java.util.Map<Long, ProductRepository.OfferState> newer =
                batchRepository.newerOfferStates(List.of(completed), product -> 1_000L);

        assertThat(newer).containsOnlyKeys(7333394145372L);
        assertThat(newer.get(7333394145372L).lastChange()).isEqualTo(2_000L);
        assertThat(newer.get(7333394145372L).offersCount()).isEqualTo(2);
        assertThat(newer.get(7333394145372L).price()).isSameAs(indexed.getPrice());
        // Compared with the lastChange the completion wrote, the same state looks older
        assertThat(batchRepository.newerOfferStates(List.of(completed), Product::getLastChange)).isEmpty();
        assertThat(batchRepository.applyNewerOfferStates(List.of(completed))).isZero();
        assertThat(completed.getOffersCount()).isZero();
    }

    @Test
    void applyNewerOfferStatesReadsOnlyOfferFieldsChangedSinceTheOldestProduct()
    {
        // GOU-1709: one index read per batch page, restricted to its ids and to documents changed since
        IndexationConfig indexationConfig = new IndexationConfig();
        indexationConfig.setProductWorkers(0);
        indexationConfig.setPartialProductWorkers(0);
        ProductRepository batchRepository = new ProductRepository(indexationConfig, elasticsearchOperations);
        Product older = new Product();
        older.setId(7333394145372L);
        older.setLastChange(1_000L);
        Product newer = new Product();
        newer.setId(8690842629433L);
        newer.setLastChange(2_000L);
        Product indexed = new Product();
        indexed.setId(8690842629433L);
        indexed.setLastChange(1_500L);
        indexed.setOffersCount(3);
        org.springframework.data.elasticsearch.core.SearchHit<Product> hit =
                org.mockito.Mockito.mock(org.springframework.data.elasticsearch.core.SearchHit.class);
        when(hit.getContent()).thenReturn(indexed);
        when(searchHits.getSearchHits()).thenReturn(List.of(hit));
        when(elasticsearchOperations.search(any(org.springframework.data.elasticsearch.core.query.Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
                .thenReturn(searchHits);

        // The indexed state is newer than the oldest product of the page, not than this product
        assertThat(batchRepository.applyNewerOfferStates(List.of(older, newer))).isZero();
        assertThat(newer.getOffersCount()).isZero();
        assertThat(newer.getLastChange()).isEqualTo(2_000L);

        ArgumentCaptor<NativeQuery> captor = ArgumentCaptor.forClass(NativeQuery.class);
        verify(elasticsearchOperations).search(captor.capture(), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)));
        NativeQuery submitted = captor.getValue();
        BoolQuery bool = submitted.getQuery().bool();
        assertThat(bool.filter()).filteredOn(f -> f.isIds()).singleElement()
                .satisfies(f -> assertThat(f.ids().values()).containsExactlyInAnyOrder("7333394145372", "8690842629433"));
        assertThat(bool.filter()).filteredOn(f -> f.isRange()).singleElement().satisfies(f -> {
            assertThat(f.range().date().field()).isEqualTo("lastChange");
            assertThat(f.range().date().gt()).isEqualTo("1000");
        });
        assertThat(submitted.getSourceFilter().getIncludes())
                .containsExactlyInAnyOrder("id", "lastChange", "price", "offersCount");
        assertThat(submitted.getPageable().getPageSize()).isEqualTo(2);
    }

    @Test
    void exportVerticalForSitemapSelectsRecentOfferOrImpactScoreAmongNonExcluded() throws Exception
    {
        // GOU-1744: a product without offer but with an impact score stays in the sitemap
        org.springframework.data.elasticsearch.core.SearchHitsIterator<Product> iterator =
                org.mockito.Mockito.mock(org.springframework.data.elasticsearch.core.SearchHitsIterator.class);
        when(iterator.stream()).thenReturn(java.util.stream.Stream.empty());
        when(elasticsearchOperations.searchForStream(any(org.springframework.data.elasticsearch.core.query.Query.class),
                eq(Product.class), any(org.springframework.data.elasticsearch.core.mapping.IndexCoordinates.class)))
                .thenReturn(iterator);

        repository.exportVerticalForSitemap("tv", 1).close();

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> captor =
                ArgumentCaptor.forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(elasticsearchOperations).searchForStream(captor.capture(), eq(Product.class),
                any(org.springframework.data.elasticsearch.core.mapping.IndexCoordinates.class));
        BoolQuery root = ((NativeQuery) captor.getValue()).getQuery().bool();
        assertThat(root.must()).hasSize(3);
        assertThat(root.must().get(0).term().field()).isEqualTo("vertical");
        assertThat(root.must().get(0).term().value().stringValue()).isEqualTo("tv");
        assertThat(root.must().get(1).term().field()).isEqualTo("excluded");
        assertThat(root.must().get(1).term().value().booleanValue()).isFalse();

        // (recent offer AND offersCount > 0) OR score present, at least one clause
        BoolQuery or = root.must().get(2).bool();
        assertThat(or.minimumShouldMatch()).isEqualTo("1");
        assertThat(or.should()).hasSize(2);
        BoolQuery recentOffer = or.should().get(0).bool();
        assertThat(recentOffer.must()).hasSize(2);
        assertThat(recentOffer.must().get(0).range().date().field()).isEqualTo("lastChange");
        assertThat(recentOffer.must().get(1).range().number().field()).isEqualTo("offersCount");
        // score present AND of the current methodology: version 1, or no recorded version (legacy score)
        BoolQuery currentScore = or.should().get(1).bool();
        assertThat(currentScore.must()).hasSize(2);
        assertThat(currentScore.must().get(0).exists().field()).isEqualTo("scores.ECOSCORE.value");
        BoolQuery v1 = currentScore.must().get(1).bool();
        assertThat(v1.minimumShouldMatch()).isEqualTo("1");
        assertThat(v1.should()).hasSize(2);
        assertThat(v1.should().get(0).term().field()).isEqualTo("impactScoreMeta.methodologyVersion");
        assertThat(v1.should().get(0).term().value().longValue()).isEqualTo(1L);
        assertThat(v1.should().get(1).bool().mustNot().get(0).exists().field())
                .isEqualTo("impactScoreMeta.methodologyVersion");
    }

    @Test
    void currentImpactScoreQueryKeepsOnlyScoresOfTheVersionFromV2()
    {
        // GOU-1882: in V2 a legacy score (no recorded version) or a V1 score does not keep a product in the sitemap
        BoolQuery currentScore = ProductRepository.currentImpactScoreQuery(2).bool();
        assertThat(currentScore.must()).hasSize(2);
        assertThat(currentScore.must().get(0).exists().field()).isEqualTo("scores.ECOSCORE.value");
        assertThat(currentScore.must().get(1).term().field()).isEqualTo("impactScoreMeta.methodologyVersion");
        assertThat(currentScore.must().get(1).term().value().longValue()).isEqualTo(2L);
    }
}
