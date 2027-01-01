package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import co.elastic.clients.elasticsearch._types.KnnSearch;
import co.elastic.clients.elasticsearch._types.Script;
import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.json.JsonpSerializable;
import co.elastic.clients.json.JsonpUtils;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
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
import org.open4goods.model.localization.Market;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.workers.StoredVertical;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.ElasticsearchErrorCause;
import org.springframework.data.elasticsearch.core.MultiGetItem;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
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
        // GOU-5711: the vertical is the one of the read, whatever the aggregation does to the products
        lookup.found().get(7333394145372L).setVertical("dishwasher");
        lookup.found().put(1L, new Product(1L));
        assertThat(lookup.storedVertical(7333394145372L)).as("stored without vertical").isEqualTo(StoredVertical.NONE);
        assertThat(lookup.storedVertical(1L)).as("absent").isEqualTo(StoredVertical.NONE);
        assertThat(lookup.storedVertical(8690842629433L)).as("lookup failed").isEqualTo(StoredVertical.UNKNOWN);
        assertThat(lookup.storedVertical(2L)).as("not asked for").isEqualTo(StoredVertical.UNKNOWN);
        assertThat(new ProductRepository.AggregationLookup(new HashMap<>(), Set.of()).storedVertical(1L))
                .as("lookup without verticals").isEqualTo(StoredVertical.UNKNOWN);
    }

    /** GOU-5754: a lookup that fails is left out of the result, but not without a trace. */
    @Test
    void multiGetFieldsLogsTheFailedLookupsAndKeepsTheOthers()
    {
        MultiGetItem.Failure failure = MultiGetItem.Failure.of(Product.DEFAULT_REPO, null, "8690842629433",
                new IllegalStateException("shard down"), null);
        // What Spring Data gives for an error of Elasticsearch: no exception
        MultiGetItem.Failure rejected = MultiGetItem.Failure.of(Product.DEFAULT_REPO, null, "3666749000000", null,
                new ElasticsearchErrorCause("es_rejected_execution_exception", "queue full", null, null, List.of(), List.of()));
        when(elasticsearchOperations.multiGet(any(org.springframework.data.elasticsearch.core.query.Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
                .thenReturn(List.of(MultiGetItem.of(new Product(7333394145372L), null), MultiGetItem.of(null, failure), MultiGetItem.of(null, rejected), MultiGetItem.of(null, null)));
        Logger logger = (Logger) LoggerFactory.getLogger(ProductRepository.class);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            assertThat(repository.multiGetFields(List.of(7333394145372L, 8690842629433L, 3666749000000L, 1L), "id"))
                    .containsOnlyKeys(7333394145372L);
        } finally {
            logger.detachAppender(logs);
        }

        assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.ERROR)
                .satisfiesExactly(event -> {
                    assertThat(event.getFormattedMessage()).contains("8690842629433");
                    // Logged with its stack trace
                    assertThat(event.getThrowableProxy().getMessage()).isEqualTo("shard down");
                }, event -> assertThat(event.getFormattedMessage()).contains("3666749000000", "queue full"));
    }

    @Test
    void knnSearchByEmbeddingAddsGuardrailsToQuery()
    {
        when(elasticsearchOperations.search(any(org.springframework.data.elasticsearch.core.query.Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)))).thenReturn(searchHits);

        co.elastic.clients.elasticsearch._types.query_dsl.Query phones = co.elastic.clients.elasticsearch._types.query_dsl.Query
                .of(q -> q.term(t -> t.field("vertical").value("phones")));
        repository.knnSearchByEmbedding(new float[] {0.1f, 0.2f}, phones, 3);

        ArgumentCaptor<NativeQuery> queryCaptor = ArgumentCaptor.forClass(NativeQuery.class);
        verify(elasticsearchOperations).search(queryCaptor.capture(), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO)));

        NativeQuery submittedQuery = queryCaptor.getValue();
        KnnSearch knnSearch = submittedQuery.getKnnSearches().getFirst();

        assertThat(knnSearch.k()).isEqualTo(3);
        assertThat(knnSearch.queryVector()).containsExactly(0.1f, 0.2f);
        // Filter of the neighbours, not query of the request: Elasticsearch would unite the two
        assertThat(knnSearch.filter()).hasSize(2).contains(phones);
        assertThat(submittedQuery.getQuery()).isNull();
        assertThat(submittedQuery.getSpringDataQuery()).isNull();
        assertThat(submittedQuery.getPageable().getPageSize()).isEqualTo(3);
        assertProductProjection(submittedQuery.getSourceFilter());
    }

    @Test
    void knnSearchByEmbeddingRejectsEmptyVectors()
    {
        assertThatThrownBy(() -> repository.knnSearchByEmbedding(new float[0], null, 2))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("Embedding vector must not be empty");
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

    private void assertProductProjection(SourceFilter sourceFilter)
    {
        assertThat(sourceFilter).isInstanceOf(FetchSourceFilter.class);
        FetchSourceFilter fetchSourceFilter = (FetchSourceFilter) sourceFilter;
        assertThat(fetchSourceFilter.fetchSource()).isNull();
        assertThat(fetchSourceFilter.getIncludes()).isNull();
        assertThat(fetchSourceFilter.getExcludes()).contains("embedding", "resources.imageInfo.embedding");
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
        repository.exportAll((String[]) null);
        repository.exportAll(new String[0]);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> captor =
                ArgumentCaptor.forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(elasticsearchOperations, org.mockito.Mockito.times(3))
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

    /**
     * GOU-5820: what versions 1 and 2 send to Elasticsearch, written out, so that a rule of version 3 cannot change it.
     * GOU-1882: from version 2, a legacy score (no recorded version) or a score of version 1 does not count.
     */
    @Test
    void versionsOneAndTwoSendTheSameQueriesAndSortWhateverVersionThreeAccepts()
    {
        String offeredOrRevision = "{\"bool\":{\"minimum_should_match\":\"1\",\"should\":["
                + "{\"range\":{\"offersCount\":{\"gt\":0.0}}},"
                + "{\"term\":{\"impactScoreMeta.methodologyRevision\":{\"value\":\"0123abcd\"}}}]}}";
        String exists = "{\"exists\":{\"field\":\"scores.ECOSCORE.value\"}}";
        String version1 = "{\"bool\":{\"minimum_should_match\":\"1\",\"should\":["
                + "{\"term\":{\"impactScoreMeta.methodologyVersion\":{\"value\":1}}},"
                + "{\"bool\":{\"must_not\":[{\"exists\":{\"field\":\"impactScoreMeta.methodologyVersion\"}}]}}]}}";
        String version2 = "{\"term\":{\"impactScoreMeta.methodologyVersion\":{\"value\":2}}}";

        assertThat(json(ProductRepository.currentMethodologyQuery(1))).isEqualTo(version1);
        assertThat(json(ProductRepository.currentMethodologyQuery(2))).isEqualTo(version2);
        assertThat(json(ProductRepository.currentImpactScoreQuery(1, "0123abcd", Set.of(Market.FR))))
                .isEqualTo("{\"bool\":{\"must\":[" + exists + "," + version1 + "," + offeredOrRevision + "]}}");
        assertThat(json(ProductRepository.currentImpactScoreQuery(2, "0123abcd", Set.of(Market.FR))))
                .isEqualTo("{\"bool\":{\"must\":[" + exists + "," + version2 + "," + offeredOrRevision + "]}}");

        ImpactScoreConfig config1 = new ImpactScoreConfig();
        ImpactScoreConfig config2 = new ImpactScoreConfig();
        config2.setMethodologyVersion(2);
        Script script = ProductRepository.currentImpactScoreSort(Map.of("tv", config1, "oven", config2)).script().script();
        assertThat(script.source().scriptString()).isEqualTo("""
                if (!doc.containsKey('scores.ECOSCORE.value') || doc['scores.ECOSCORE.value'].size() == 0) { return 1; }
                def current = params.versions.get(doc['vertical'].size() == 0 ? '' : doc['vertical'].value);
                if (current == null) { return 0; }
                int version = (!doc.containsKey('impactScoreMeta.methodologyVersion')
                    || doc['impactScoreMeta.methodologyVersion'].size() == 0) ? 1 : (int) doc['impactScoreMeta.methodologyVersion'].value;
                if (version != (int) current) { return 1; }
                def revision = params.revisions.get(doc['vertical'].value);
                if (revision == null) { return 0; }
                for (def field : params.offersCounts.get(doc['vertical'].value)) {
                    if (doc.containsKey(field) && doc[field].size() > 0 && doc[field].value > 0) { return 0; }
                }
                return doc.containsKey('impactScoreMeta.methodologyRevision')
                    && doc['impactScoreMeta.methodologyRevision'].size() > 0
                    && doc['impactScoreMeta.methodologyRevision'].value == revision ? 0 : 1;
                """);
        assertThat(script.params()).containsOnlyKeys("versions", "revisions", "offersCounts");
        assertThat(script.params().get("versions").to(Map.class)).isEqualTo(Map.of("tv", 1, "oven", 2));
    }

    private static String json(JsonpSerializable query)
    {
        return JsonpUtils.toJsonString(query, new Jackson3JsonpMapper());
    }
}
