package org.open4goods.services.productrepository.services;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.open4goods.model.constants.CacheConstants;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.MarketPriceFields;
import org.open4goods.model.price.OfferValidity;
import org.open4goods.model.product.BarcodeType;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductPartialUpdateField;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.model.util.SourceFilters;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ScoreRange;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.SubsetCriteriaOperator;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductIndexWriter.ScriptedUpdate;
import org.open4goods.services.productrepository.workers.FullProductIndexationWorker;
import org.open4goods.services.productrepository.workers.IndexationQueue;
import org.open4goods.services.productrepository.workers.ProductWrite;
import org.open4goods.services.productrepository.workers.StoredVertical;
import org.open4goods.services.productrepository.workers.IndexationRejections;
import org.open4goods.services.productrepository.workers.PartialProductIndexationWorker;
import org.open4goods.services.productrepository.workers.PendingWrites;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.BulkFailureException;
import org.springframework.data.elasticsearch.BulkFailureException.FailureDetails;
import org.springframework.data.elasticsearch.NoSuchIndexException;
import org.springframework.data.elasticsearch.UncategorizedElasticsearchException;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchAggregations;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.MultiGetItem;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.index.Settings;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.Criteria;
import org.springframework.data.elasticsearch.core.query.CriteriaQuery;
import org.springframework.data.elasticsearch.core.query.FetchSourceFilter;
import org.springframework.data.elasticsearch.core.query.IndexQuery;
import org.springframework.data.elasticsearch.core.query.IndexQueryBuilder;
import org.springframework.data.elasticsearch.core.query.Query;
import org.springframework.data.elasticsearch.core.query.UpdateQuery;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.FieldSort;
import co.elastic.clients.elasticsearch._types.KnnSearch;
import co.elastic.clients.elasticsearch._types.SortOptions;
import co.elastic.clients.elasticsearch._types.SortOrder;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregation;
import co.elastic.clients.elasticsearch._types.aggregations.ExtendedStatsAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.LongTermsAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.LongTermsBucket;
import co.elastic.clients.elasticsearch._types.mapping.FieldType;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.json.JsonData;
import co.elastic.clients.elasticsearch._types.ScriptSortType;


/**
 * The Elastic Data Access Object for products
 *
 * @author goulven
 *
 */
public class ProductRepository implements DisposableBean {

        private static final Logger logger = LoggerFactory.getLogger(ProductRepository.class);

        /**
         * Maximum page size for any read of <b>complete</b> products (no source projection).
         * A full product weighs about 21 KB on average in production, so 1000 per page is about 21 MB,
         * a x5 margin under the 100 MB response buffer of the Elasticsearch client
         * ("entity content is too long ... for the configured buffer limit", GOU-1134, GOU-1203).
         * Do not raise it, and do not raise the client buffer instead.
         */
        public static final int FULL_PRODUCT_PAGE_SIZE = 1000;

        /**
         * Page size used when streaming exports restricted to a few source fields (small payloads).
         */
        private static final int PROJECTED_EXPORT_PAGE_SIZE = 5000;

        /**
         * Scroll keep-alive of {@link #getProductsMatchingCategoriesOrVerticalId(VerticalConfig)}, the time allowed
         * between two scroll requests (GOU-2274). Its caller aggregates the products while they stream and queues
         * them by pages into the full indexation queue, whose {@code put} blocks while the queue is full: with the
         * 1 minute default of Spring Data Elasticsearch, a slow queue could let the scroll expire and fail the run.
         */
        static final Duration CATEGORY_MATCH_SCROLL_KEEP_ALIVE = Duration.ofMinutes(5);

        /**
         * Complete products per scroll request of {@link #getProductsMatchingCategoriesOrVerticalId(VerticalConfig)}
         * (about 2 MB): ten times fewer requests than the default of 10, while the time between two requests stays
         * that of aggregating at most 100 products and queueing at most one page.
         */
        static final int CATEGORY_MATCH_SCROLL_PAGE_SIZE = 100;

        /**
         * Shared {@link PageRequest} for exports of complete products.
         */
        /**
         * Keep-alive of the point in time of an adaptive export, between two pages: the open data pass pauses up to
         * 30 s and writes the page into its datasets before the next request (GOU-2956).
         */
        static final Duration EXPORT_PIT_KEEP_ALIVE = Duration.ofMinutes(5);

        /**
         * Complete products per page of {@link #getProductsMatchingVerticalId(VerticalConfig)}: about 10 MB, half the
         * {@link #FULL_PRODUCT_PAGE_SIZE} limit, as some products of a vertical weigh far more than the average.
         */
        static final int VERTICAL_READ_PAGE_SIZE = 500;

        /** Keep-alive of the point in time of {@link #getProductsMatchingVerticalId(VerticalConfig)} between two pages. */
        static final Duration VERTICAL_READ_PIT_KEEP_ALIVE = Duration.ofMinutes(5);

        /** Pause before reading again a page of {@link #getProductsMatchingVerticalId(VerticalConfig)} whose shard failed. */
        static final Duration VERTICAL_READ_RETRY_PAUSE = Duration.ofSeconds(5);

        private static final PageRequest EXPORT_STREAM_PAGE = PageRequest.of(0, FULL_PRODUCT_PAGE_SIZE);

        /**
         * Fields required when building the public OpenData CSVs. Fetching only these fields keeps
         * the Elasticsearch payload lean, which considerably lowers the CPU pressure of bulk exports.
         */
        private static final String[] OPEN_DATA_EXPORT_FIELDS = {
                        "id",
                        "attributes",
                        "gtinInfos",
                        "offersCount",
                        "price",
                        "datasourceCategories",
                        "offerNames",
                        "lastChange"
        };

        /**
         * Field closing an explicit sort so that ties keep a stable order between requests and pages. It holds the
         * GTIN zero-padded to 14 digits (lexical order = numeric order) and is a keyword with doc values. Never use
         * {@code id}: it is mapped without doc values and Elasticsearch rejects any sort on it (GOU-1940).
         */
        public static final String STABLE_SORT_TIE_BREAK_FIELD = "gtinInfos.normalizedGtin14";

        private static final String PRODUCT_EMBEDDING_FIELD = "embedding";
        private static final String IMAGE_EMBEDDING_FIELD = "resources.imageInfo.embedding";

        /**
         * Deprecated compatibility constant. Use {@link #productFieldsWithoutEmbeddingSourceFilter()}
         * or {@link ProductProjection#WITHOUT_VECTORS} instead.
         */
        @Deprecated(forRemoval = false)
        public static final String[] PRODUCT_FIELDS_WITHOUT_EMBEDDING = {};

        /**
         * Named product source projections used by repository queries.
         */
        public enum ProductProjection
        {
                FULL,
                WITHOUT_VECTORS,
                NO_SOURCE,
                OPEN_DATA
        }

        /**
         * Builds the common product source filter used by public read paths that do not need the
         * dense vector payload.
         *
         * @return a source filter explicitly including every public product field except embedding
         */
        public static FetchSourceFilter productFieldsWithoutEmbeddingSourceFilter() {
                return sourceFilter(ProductProjection.WITHOUT_VECTORS);
        }

        /**
         * Builds the ascending tie-break order on {@link #STABLE_SORT_TIE_BREAK_FIELD}. Products without the field
         * come last, and an index that does not map it yet still answers instead of failing.
         *
         * @return the tie-break order to append as last criterion of an explicit sort
         */
        public static Sort.Order stableSortTieBreak() {
                return new org.springframework.data.elasticsearch.core.query.Order(Sort.Direction.ASC,
                                STABLE_SORT_TIE_BREAK_FIELD).withUnmappedType("keyword").withMissing("_last");
        }

        /**
         * Builds a source filter for queries that only need counts or aggregations.
         *
         * @return a source filter disabling hit source retrieval
         */
        public static FetchSourceFilter noSourceFilter() {
                return sourceFilter(ProductProjection.NO_SOURCE);
        }

        /**
         * Builds a source filter for a named projection.
         *
         * @param projection projection to apply
         * @return source filter for the projection
         */
        public static FetchSourceFilter sourceFilter(ProductProjection projection) {
                Objects.requireNonNull(projection, "Product projection is required");
                return switch (projection) {
                case FULL -> new FetchSourceFilter(true, null, null);
                case WITHOUT_VECTORS -> customSourceFilter(null, new String[] {
                                PRODUCT_EMBEDDING_FIELD,
                                IMAGE_EMBEDDING_FIELD
                });
                case NO_SOURCE -> new FetchSourceFilter(false, null, null);
                case OPEN_DATA -> customSourceFilter(OPEN_DATA_EXPORT_FIELDS, null);
                };
        }

        /**
         * Builds a validated custom source filter for products, through {@link SourceFilters#projection(String[],
         * String[])}, the only factory of source projections.
         *
         * <p>With includes or excludes, {@code fetchSource} is left unset: Spring Data Elasticsearch sends
         * {@code "_source": true} as soon as it is set and drops the includes and the excludes, so the whole product
         * was read (GOU-2956, GOU-2960). The returned products are then partial: never write one back with
         * {@link #index(Product)}, {@link #store(Collection)} or a full indexation queue, use a partial update
         * ({@link #bulkUpdateDocument(Collection)}) or read it with {@link ProductProjection#FULL} first.
         *
         * @param includes fields to include, or {@code null}
         * @param excludes fields to exclude, or {@code null}
         * @return custom source filter, the full source when both are {@code null} or empty
         */
        public static FetchSourceFilter customSourceFilter(String[] includes, String[] excludes) {
                if (SourceFilters.isEmpty(includes) && SourceFilters.isEmpty(excludes)) {
                        return sourceFilter(ProductProjection.FULL);
                }
                return SourceFilters.projection(includes, excludes);
        }

        /**
         * {@link #customSourceFilter(String[], String[])} reading the {@code includes} fields only.
         *
         * @param includes source fields to fetch, at least one
         */
        static FetchSourceFilter projectionSourceFilter(String[] includes) {
                if (includes == null || includes.length == 0) {
                        throw new IllegalArgumentException("A projection needs at least one field");
                }
                return customSourceFilter(includes, null);
        }


	// The file queue implementation for Full products (no partial updates)
	private IndexationQueue<ProductWrite> fullProductQueue;

	// The file queue implementation for Full products (no partial updates)
	private IndexationQueue<ProductPartialUpdateHolder> partialProductQueue;

	/** Products queued in one of the two queues and not yet written (GOU-5665) */
	private final PendingWrites pendingWrites = new PendingWrites();



	/**
	 * !!!MAJOR CONST !!! Duration in ms where a price is considered to be valid. Only data with a
	 * price greater than this one will be returned to the user. Also defines the caching TTL of redis.
	 *
	 * <p>An offer also stays valid while its {@code expiresAt} is in the future (GOU-5705): the shared rule is
	 * {@link OfferValidity#isValid(Long, Long, long, long)} in Java and {@link #validOfferQuery(String, long, long)} or
	 * {@link #aliveQuery(long, long, Collection)} in Elasticsearch.
	 **/
	public final static long VALID_UNTIL_DURATION = OfferValidity.VALID_FOR_MILLIS;

	/**
	 * Offers valid on a best price field (GOU-5705, {@link OfferValidity}): seen at or after {@code seenSince}, or with
	 * an {@code expiresAt} after {@code now}.
	 *
	 * @param timeStampPath index path of the seen date, for instance {@link MarketPriceFields#MIN_PRICE_TIMESTAMP}; the
	 *                      {@code expiresAt} next to it is read with it ({@link OfferValidity#expiresAtPath})
	 * @param seenSince     oldest date of a valid seen offer, epoch ms
	 * @param now           current instant, epoch ms
	 * @return the native query
	 */
	public static co.elastic.clients.elasticsearch._types.query_dsl.Query validOfferQuery(String timeStampPath,
			long seenSince, long now) {
		String expiresAt = OfferValidity.expiresAtPath(timeStampPath);
		return co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
				.should(s -> s.range(r -> r.date(d -> d.field(timeStampPath).gte(String.valueOf(seenSince)))))
				.should(s -> s.range(r -> r.date(d -> d.field(expiresAt).gt(String.valueOf(now)))))
				.minimumShouldMatch("1")));
	}

	/**
	 * Products still alive (GOU-5705): {@code lastChange} after {@code expiration}, or a best offer on one of the
	 * markets whose {@code expiresAt} is after {@code now}. A product whose feed rows are skipped because unchanged is not
	 * written again, so its {@code lastChange} stops moving while its offers stay valid.
	 *
	 * @param expiration oldest {@code lastChange} of a live product, exclusive, usually {@link #expirationClause()}
	 * @param now        current instant, epoch ms
	 * @param markets    markets whose best offer can keep the product alive
	 * @return the native query
	 */
	public static co.elastic.clients.elasticsearch._types.query_dsl.Query aliveQuery(long expiration, long now,
			Collection<Market> markets) {
		return co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> {
			b.should(s -> s.range(r -> r.date(d -> d.field("lastChange").gt(String.valueOf(expiration)))));
			for (Market market : markets) {
				String expiresAt = MarketPriceFields.path(market, MarketPriceFields.MIN_PRICE_EXPIRES_AT);
				b.should(s -> s.range(r -> r.date(d -> d.field(expiresAt).gt(String.valueOf(now)))));
			}
			return b.minimumShouldMatch("1");
		}));
	}


	private ElasticsearchOperations elasticsearchOperations;


//	private @Autowired RedisProductRepository redisRepository;

//	private @Autowired RedisOperations<String, Product> redisRepo;

	/** Retries done by Elasticsearch on a version conflict of a scripted update (see {@link IndexationConfig}) */
	private int updateRetryOnConflict = 3;

	/** Documents refused by Elasticsearch in the bulks of the full indexation queue (GOU-4535) */
	private final IndexationRejections fullIndexationRejections = new IndexationRejections();

	/** Writes the global index and the vertical indexes (ADR 0026); none until a constructor sets it */
	private ProductIndexWriter indexWriter = new ProductIndexWriter(null, List.of(), fullIndexationRejections);

	public ProductRepository() {


	}

	public ProductRepository(ElasticsearchOperations elasticsearchOperations) {
		this(elasticsearchOperations, List.of());
	}

	/**
	 * A repository without indexation queue (front-api).
	 *
	 * @param verticalIndexes verticals that have their own index ({@value ProductIndexWriter#VERTICAL_INDEXES_PROPERTY})
	 */
	public ProductRepository(ElasticsearchOperations elasticsearchOperations, Collection<String> verticalIndexes) {
		this.elasticsearchOperations = elasticsearchOperations;
		this.indexWriter = new ProductIndexWriter(elasticsearchOperations, verticalIndexes, fullIndexationRejections);
	}

	public ProductRepository(IndexationConfig indexationConfig) {
		this(indexationConfig, null);
	}

	public ProductRepository(IndexationConfig indexationConfig, ElasticsearchOperations elasticsearchOperations) {
		this(indexationConfig, elasticsearchOperations, List.of());
	}

	/**
	 * @param verticalIndexes verticals written to their own index ({@value ProductIndexWriter#VERTICAL_INDEXES_PROPERTY})
	 */
	public ProductRepository(IndexationConfig indexationConfig, ElasticsearchOperations elasticsearchOperations,
			Collection<String> verticalIndexes) {
		this(indexationConfig, elasticsearchOperations, verticalIndexes, false);
	}

	/**
	 * @param verticalIndexes verticals written to their own index ({@value ProductIndexWriter#VERTICAL_INDEXES_PROPERTY})
	 * @param nextGlobal true to write the new global index too, during a clean reindex
	 *        ({@value ProductIndexWriter#REINDEX_TARGET_PROPERTY})
	 */
	public ProductRepository(IndexationConfig indexationConfig, ElasticsearchOperations elasticsearchOperations,
			Collection<String> verticalIndexes, boolean nextGlobal) {

		this.elasticsearchOperations = elasticsearchOperations;
		this.indexWriter = new ProductIndexWriter(elasticsearchOperations, verticalIndexes, fullIndexationRejections,
				nextGlobal);
		this.updateRetryOnConflict = indexationConfig.getUpdateRetryOnConflict();

		this.fullProductQueue = new IndexationQueue<>("full products", indexationConfig.getProductsQueueMaxSize(),
				pendingWrites.<ProductWrite>tracker(ProductWrite::id));
		this.partialProductQueue = new IndexationQueue<>("partial products", indexationConfig.getPartialProductsQueueMaxSize(),
				pendingWrites.<ProductPartialUpdateHolder>tracker(ProductPartialUpdateHolder::getProductId));

		for (int i = 0; i < indexationConfig.getProductWorkers(); i++) {
			new Thread((new FullProductIndexationWorker(this, indexationConfig.getProductsbulkPageSize(), indexationConfig.getPauseDuration(),"full-products-worker-"+i))).start();
		}

		for (int i = 0; i < indexationConfig.getPartialProductWorkers(); i++) {
			new Thread((new PartialProductIndexationWorker(this, indexationConfig.getPartialProductsbulkPageSize(), indexationConfig.getPauseDuration(),"partial-products-worker-"+i))).start();
		}

	}



	/**
	 * Every product of a vertical, complete, read from a point in time {@value #VERTICAL_READ_PAGE_SIZE} products per
	 * page ({@link CompleteProductReader}, GOU-3417). The vertical batch reclassifies the products it loads: a product
	 * missing from this read keeps its vertical. The former scroll never checked its shards and could return part of
	 * the vertical silently, whose failures Elasticsearch reports in an HTTP 200; a failed shard is now read again, then
	 * fails the stream, and the stream fails when it ends with fewer products than the point in time holds. Close the
	 * stream to release the point in time.
	 *
	 * @param v the vertical
	 * @return the products whose {@code vertical} is the id of {@code v}
	 * @throws IllegalStateException while consuming the stream, when a shard still fails or a product is missing
	 */
	public Stream<Product> getProductsMatchingVerticalId(VerticalConfig v) {
		Query filter = new CriteriaQuery(new Criteria("vertical").is(v.getId()));
		// Elasticsearch may return a new point in time id with each page: the next page uses the last one
		String[] pit = { elasticsearchOperations.openPointInTime(currentIndex(), VERTICAL_READ_PIT_KEEP_ALIVE) };
		CompleteProductReader reader = new CompleteProductReader((after, size, first) -> {
			NativeQueryBuilder builder = new NativeQueryBuilder()
					.withQuery(filter)
					.withPointInTime(new Query.PointInTime(pit[0], VERTICAL_READ_PIT_KEEP_ALIVE))
					.withSort(s -> s.field(f -> f.field("_shard_doc").order(SortOrder.Asc)))
					.withTrackTotalHits(first)
					.withPageable(PageRequest.of(0, size));
			if (after != null && !after.isEmpty()) {
				builder.withSearchAfter(after);
			}
			SearchHits<Product> hits = elasticsearchOperations.search(builder.build(), Product.class, currentIndex());
			if (hits.getPointInTimeId() != null) {
				pit[0] = hits.getPointInTimeId();
			}
			return hits;
		}, VERTICAL_READ_PAGE_SIZE, VERTICAL_READ_RETRY_PAUSE, "vertical " + v.getId());
		return StreamSupport
				.stream(Spliterators.spliteratorUnknownSize(reader, Spliterator.ORDERED | Spliterator.NONNULL), false)
				.onClose(() -> closePointInTime(pit[0]));
	}

	/**
	 * Export all aggregated data, full products, {@value #FULL_PRODUCT_PAGE_SIZE} per page
	 * ({@link #FULL_PRODUCT_PAGE_SIZE} keeps each Elasticsearch response far below the 100 MB buffer
	 * of the client, GOU-1134 / GOU-1203). Use {@link #exportAll(String[])} when only a few fields are needed.
	 *
	 * @return stream of products
	 */
        public Stream<Product> exportAll() {
            Query query = Query.findAll();
            query.setPageable(EXPORT_STREAM_PAGE); // Fetch larger batches
            // Stream sequentially to avoid parallel overhead
            var iterator = elasticsearchOperations
                    .searchForStream(query, Product.class, currentIndex());
            return iterator.stream().onClose(iterator::close)
                    .map(SearchHit::getContent);
        }

        /**
         * Export all aggregated data (complete products) with a configurable page size.
         * The caller is responsible for keeping the page at or below {@link #FULL_PRODUCT_PAGE_SIZE}
         * unless the payload is known to be small.
         *
         * @param pageSize the page size to use when streaming products
         * @return stream of products
         */
        public Stream<Product> exportAll(int pageSize) {
            Query query = Query.findAll();
            query.setPageable(PageRequest.of(0, pageSize));
            var iterator = elasticsearchOperations
                    .searchForStream(query, Product.class, currentIndex());
            return iterator.stream().onClose(iterator::close)
                    .map(SearchHit::getContent);
        }





	/**
	 * Export all aggregated data restricted to the given source fields, with a page of
	 * {@value #PROJECTED_EXPORT_PAGE_SIZE} when a projection is given (small payload), or
	 * {@value #FULL_PRODUCT_PAGE_SIZE} when {@code includeFields} is null or empty (complete products).
	 */


        public Stream<Product> exportAll( String[] includeFields) {
                boolean projected = includeFields != null && includeFields.length > 0;
                return exportAll(includeFields, projected ? PROJECTED_EXPORT_PAGE_SIZE : FULL_PRODUCT_PAGE_SIZE);
        }

        /**
         * Export all aggregated data, restricted to the given source fields, with a configurable page size.
         * Keeps each Elasticsearch response far below the 100 MB buffer limit of the REST client.
         *
         * @param includeFields source fields to fetch (all fields when null or empty)
         * @param pageSize      the page size to use when streaming products
         * @return stream of (partial) products
         */
        public Stream<Product> exportAll( String[] includeFields, int pageSize) {

                NativeQueryBuilder queryBuilder = new NativeQueryBuilder().withQuery(Query.findAll());
                if (includeFields != null && includeFields.length > 0) {
                        queryBuilder = queryBuilder.withSourceFilter(customSourceFilter(includeFields, null));
                }

                NativeQuery query = queryBuilder
                		.withPageable(PageRequest.of(0, pageSize))
                		.build();

                var iterator = elasticsearchOperations.searchForStream(query, Product.class, currentIndex());
                return iterator.stream().onClose(iterator::close)
                                .map(SearchHit::getContent);
        }

        /**
         * Export the products of the given verticals ({@code terms} on {@code vertical}), restricted to the given source
         * fields, with a configurable page size (open data impact pass, GOU-2556).
         *
         * @param verticals     vertical identifiers; none gives an empty stream, without any request
         * @param includeFields source fields to fetch (all fields when null or empty)
         * @param pageSize      the page size to use when streaming products
         * @return stream of (partial) products whose {@code vertical} is one of {@code verticals}
         */
        public Stream<Product> exportAllInVerticals(Collection<String> verticals, String[] includeFields, int pageSize) {
                if (verticals == null || verticals.isEmpty()) {
                        return Stream.empty();
                }
                NativeQueryBuilder queryBuilder = new NativeQueryBuilder()
                                .withQuery(new CriteriaQuery(new Criteria("vertical").in(verticals)));
                if (includeFields != null && includeFields.length > 0) {
                        queryBuilder = queryBuilder.withSourceFilter(customSourceFilter(includeFields, null));
                }

                NativeQuery query = queryBuilder
                		.withPageable(PageRequest.of(0, pageSize))
                		.build();

                var iterator = elasticsearchOperations.searchForStream(query, Product.class, currentIndex());
                return iterator.stream().onClose(iterator::close)
                                .map(SearchHit::getContent);
        }

        /**
         * Export the products a datasource contributes to ({@code term} on {@link Product#getSources() sources}), restricted
         * to the given source fields. The reference projection reads this way the products a disappeared record was
         * projected onto (GOU-3308).
         *
         * @param source        datasource name, as in the keys of {@code datasourceCodes}
         * @param includeFields source fields to fetch (all fields when null or empty)
         * @param pageSize      the page size to use when streaming products
         * @return stream of (partial) products whose {@code sources} contain {@code source}; close it
         */
        public Stream<Product> exportAllWithSource(String source, String[] includeFields, int pageSize) {
                NativeQueryBuilder queryBuilder = new NativeQueryBuilder()
                                .withQuery(new CriteriaQuery(new Criteria("sources").is(source)));
                if (includeFields != null && includeFields.length > 0) {
                        queryBuilder = queryBuilder.withSourceFilter(customSourceFilter(includeFields, null));
                }
                NativeQuery query = queryBuilder.withPageable(PageRequest.of(0, pageSize)).build();

                var iterator = elasticsearchOperations.searchForStream(query, Product.class, currentIndex());
                return iterator.stream().onClose(iterator::close)
                                .map(SearchHit::getContent);
        }

        /**
         * Export all aggregated data, restricted to the given source fields, through a point in time read by
         * {@code search_after} with a page that adapts to the 100 MB response buffer of the client (GOU-2956): a page
         * above the buffer is read again from the same cursor with half the products, and a product alone above it is
         * skipped. Both are logged at WARN and counted in {@code report}. Close the stream to release the point in time.
         *
         * @param includeFields source fields to fetch (all fields when null or empty)
         * @param pageSize      the nominal page size
         * @param report        filled while the stream is consumed
         * @return stream of (partial) products, in the order of the shards
         */
        public Stream<Product> exportAllAdaptive(String[] includeFields, int pageSize, ExportReadReport report) {
                return adaptiveExport(Query.findAll(), null, includeFields, pageSize, report);
        }

        /**
         * {@link #exportAllAdaptive(String[], int, ExportReadReport)} restricted to the products of the given verticals
         * ({@code terms} on {@code vertical}), read from {@link #verticalsSearchIndex(Collection)}.
         *
         * @param verticals vertical identifiers; none gives an empty stream, without any request
         */
        public Stream<Product> exportAllInVerticalsAdaptive(Collection<String> verticals, String[] includeFields,
                        int pageSize, ExportReadReport report) {
                if (verticals == null || verticals.isEmpty()) {
                        return Stream.empty();
                }
                return adaptiveExport(new CriteriaQuery(new Criteria("vertical").in(verticals)),
                                verticalsSearchIndex(verticals), includeFields, pageSize, report);
        }

        /**
         * The complete products of a vertical, read from the global index ({@link #currentIndex()}) even when the
         * vertical has its own index, with the adaptive read of
         * {@link #exportAllAdaptive(String[], int, ExportReadReport)}: the source of the copy into a vertical index
         * (ADR 0026, GOU-4724), whose 1,000 TV products per page were above the response buffer of the client.
         *
         * @param vertical     the vertical id
         * @param changedAfter when not null, only the products whose {@code lastChange} is after it, epoch millis
         * @param pageSize     the nominal page size
         * @param report       filled while the stream is consumed
         * @return stream of complete products, in the order of the shards
         */
        public Stream<Product> exportGlobalVerticalAdaptive(String vertical, Long changedAfter, int pageSize,
                        ExportReadReport report) {
                Criteria criteria = new Criteria("vertical").is(vertical);
                if (changedAfter != null) {
                        criteria = criteria.and(new Criteria("lastChange").greaterThan(changedAfter));
                }
                return adaptiveExport(new CriteriaQuery(criteria), null, null, pageSize, report);
        }

        private Stream<Product> adaptiveExport(Query filter, String verticalIndex, String[] includeFields, int pageSize,
                        ExportReadReport report) {
                FetchSourceFilter fields = includeFields != null && includeFields.length > 0
                                ? projectionSourceFilter(includeFields)
                                : null;
                FetchSourceFilter idOnly = projectionSourceFilter(new String[] { "id" });
                // Elasticsearch may return a new point in time id with each page: the next page uses the last one
                IndexCoordinates[] index = new IndexCoordinates[1];
                String[] pit = { readVertical(verticalIndex, coordinates -> {
                        index[0] = coordinates;
                        return elasticsearchOperations.openPointInTime(coordinates, EXPORT_PIT_KEEP_ALIVE);
                }) };
                AdaptiveExportReader reader = new AdaptiveExportReader((after, size, idsOnly) -> {
                        NativeQueryBuilder builder = new NativeQueryBuilder()
                                        .withQuery(filter)
                                        .withPointInTime(new Query.PointInTime(pit[0], EXPORT_PIT_KEEP_ALIVE))
                                        .withSort(s -> s.field(f -> f.field("_shard_doc").order(SortOrder.Asc)))
                                        .withTrackTotalHits(false)
                                        .withPageable(PageRequest.of(0, size));
                        FetchSourceFilter source = idsOnly ? idOnly : fields;
                        if (source != null) {
                                builder.withSourceFilter(source);
                        }
                        if (after != null && !after.isEmpty()) {
                                builder.withSearchAfter(after);
                        }
                        SearchHits<Product> hits = elasticsearchOperations.search(builder.build(), Product.class,
                                        index[0]);
                        if (hits.getPointInTimeId() != null) {
                                pit[0] = hits.getPointInTimeId();
                        }
                        return hits.getSearchHits();
                }, pageSize, report);
                return StreamSupport
                                .stream(Spliterators.spliteratorUnknownSize(reader, Spliterator.ORDERED | Spliterator.NONNULL),
                                                false)
                                .onClose(() -> closePointInTime(pit[0]));
        }

        private void closePointInTime(String pitId) {
                try {
                        elasticsearchOperations.closePointInTime(pitId);
                } catch (RuntimeException e) {
                        logger.warn("Cannot close the export point in time, it expires after {}", EXPORT_PIT_KEEP_ALIVE, e);
                }
        }

	/**
	 * Return the scores coverage stats for a vertical
	 * @param vConf
	 * @return
	 */
	public Map<String,Long> scoresCoverage(VerticalConfig vConf) {

                Map<String, Long> ret = new HashMap<>();

                if (vConf.getAvailableImpactScoreCriterias() == null) {
                        logger.debug("No available impact score criteria configured for vertical {}", vConf.getId());
                        return ret;
                }

                vConf.getAvailableImpactScoreCriterias().forEach(criteriaKey -> {

                        Long count = countMainIndexHavingScore(criteriaKey,vConf.getId());

                        if (count > 10) {
                                ret.put(criteriaKey ,  count);
                        } else {
                                logger.info("Excluded from score mapping : {}", criteriaKey );
                        }
                });


		return ret;
	}

	/**
	 * Export all aggregateddatas for a vertical
	 *
	 * @param vertical
	 * @param max
	 * @param indexName
	 * @return
	 */
	public Stream<Product> exportVerticalWithValidDate(VerticalConfig vertical, boolean withExcluded) {




		Criteria c = getRecentPriceQuery()
				.and( new Criteria("vertical").is(vertical.getId()))

				//				.or(new Criteria("datasourceCategories").in(vertical.getMatchingCategories())
				;

		if (!withExcluded) {
            c = c.and(new Criteria("excluded").is(false));
        }

		final NativeQuery initialQuery = new NativeQueryBuilder()
				.withQuery(new CriteriaQuery(c)).build();
		var iterator = elasticsearchOperations.searchForStream(initialQuery, Product.class, currentIndex());
		return iterator.stream().onClose(iterator::close)
				.map(SearchHit::getContent);
	}


	/**
	 * Export all products in a vertical having at least the provided minOfferscount
	 * @param vertical
	 * @param minOfferscount
	 * @return
	 */
	public Stream<Product> exportVerticalWithOffersCountGreater(VerticalConfig vertical, Integer minOfferscount) {


		Criteria c = getRecentPriceQuery()
				.and( new Criteria("vertical").is(vertical.getId()))
				.and(new Criteria("offersCount").greaterThanEqual(minOfferscount) )

				//				.or(new Criteria("datasourceCategories").in(vertical.getMatchingCategories())
				;


		final NativeQuery initialQuery = new NativeQueryBuilder()
				.withQuery(new CriteriaQuery(c)).build();
		var iterator = elasticsearchOperations.searchForStream(initialQuery, Product.class, currentIndex());
		return iterator.stream().onClose(iterator::close)
				.map(SearchHit::getContent);
	}









	/**
	 * Export all aggregateddatas for a vertical, ordered by ecoscore descending
	 *
	 * @param vertical
	 * @param max
	 * @param max
	 * @param withExcluded
	 * @param indexName
	 * @return
	 */

	/**
	 * Export the non excluded products of a vertical that belong in the sitemap of an edition: a recent
	 * offer on its market <b>or</b> an impact score (a product without offer but with an impact score
	 * stays listed, GOU-1744). Ordered by impact score descending, products without score last. Read from
	 * {@link #verticalSearchIndex(String)} (ADR 0026, section 5).
	 *
	 * <p>Only an impact score of the vertical's current methodology counts (design
	 * {@code docs/impactscore/v2-design.md}, section 4.2), so that the sitemap keeps no product the site shows as
	 * not rated: in version 1, a score without {@code impactScoreMeta.methodologyVersion} (legacy) or of version 1;
	 * from version 2, a score of that version only, and in version 3 one of version 2 too until the batch
	 * ({@link ImpactScoreConfig#currentMethodologyVersions(int)}); without offers, a score of
	 * {@code currentMethodologyRevision} only ({@link #currentImpactScoreQuery(int, String, Collection)}).
	 *
	 * @param vertical                   vertical id
	 * @param market                     market of the edition, whose offers count
	 * @param currentMethodologyVersion  the vertical's effective ImpactScore methodology version
	 * @param currentMethodologyRevision the vertical's {@code ImpactScoreConfig.requiredRevisionWithoutOffers()},
	 *                                   {@code null} for no revision rule
	 * @param cohortMarkets              markets of the ImpactScore cohort ({@code ImpactScoreConfig.getCohortMarkets()})
	 * @return streaming export, to be closed by the caller
	 */
	public Stream<Product> exportVerticalForSitemap(String vertical, Market market, int currentMethodologyVersion,
	        String currentMethodologyRevision, Collection<Market> cohortMarkets) {
	    // Native bool query: Criteria cannot express (A AND B) OR C without dropping the AND part.
	    var recentOffer = recentOfferQuery(List.of(market));
	    var hasScore = currentImpactScoreQuery(currentMethodologyVersion, currentMethodologyRevision, cohortMarkets);
	    var query = co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
	        .must(m -> m.term(t -> t.field("vertical").value(vertical)))
	        .must(m -> m.term(t -> t.field("excluded").value(false)))
	        .must(m -> m.bool(or -> or.should(recentOffer).should(hasScore).minimumShouldMatch("1")))));
	    return streamOrderedByEcoscore(builder -> builder.withQuery(query), null, verticalSearchIndex(vertical));
	}

	/** Index path of the absolute ImpactScore, on the 0 to 20 scale. */
	public static final String IMPACT_SCORE_FIELD = "scores.ECOSCORE.value";

	/** Index path of the methodology version the ImpactScore of a product was computed with. */
	private static final String METHODOLOGY_VERSION_FIELD = "impactScoreMeta.methodologyVersion";

	/** Index path of the matrix fingerprint ({@code ImpactScoreConfig.getMethodologyRevision()}) of the ImpactScore. */
	private static final String METHODOLOGY_REVISION_FIELD = "impactScoreMeta.methodologyRevision";

	/**
	 * Sort key of {@link #currentImpactScoreSort}: 0 for a product holding an ImpactScore of its vertical's current
	 * methodology, 1 otherwise. Same rule as {@link #currentImpactScoreQuery(Map)} and
	 * {@code ImpactScoreConfig.isCurrentMethodology}: a vertical missing from the map has no rule (any score counts),
	 * a product without recorded version is of version 1, a product without offers on a market of the cohort needs the
	 * revision of {@code ImpactScoreConfig.requiredRevisionWithoutOffers()}, any one when it is {@code null}
	 * ({@code offersCounts}: the paths of their offers counts, by vertical). {@code %s} is
	 * {@link #OTHER_VERSION} or {@link #NOT_ACCEPTED_VERSION}.
	 */
	private static final String CURRENT_IMPACT_SCORE_SCRIPT = """
	    if (!doc.containsKey('scores.ECOSCORE.value') || doc['scores.ECOSCORE.value'].size() == 0) { return 1; }
	    def current = params.versions.get(doc['vertical'].size() == 0 ? '' : doc['vertical'].value);
	    if (current == null) { return 0; }
	    int version = (!doc.containsKey('impactScoreMeta.methodologyVersion')
	        || doc['impactScoreMeta.methodologyVersion'].size() == 0) ? 1 : (int) doc['impactScoreMeta.methodologyVersion'].value;
	    if (%s) { return 1; }
	    def revision = params.revisions.get(doc['vertical'].value);
	    if (revision == null) { return 0; }
	    for (def field : params.offersCounts.get(doc['vertical'].value)) {
	        if (doc.containsKey(field) && doc[field].size() > 0 && doc[field].value > 0) { return 0; }
	    }
	    return doc.containsKey('impactScoreMeta.methodologyRevision')
	        && doc['impactScoreMeta.methodologyRevision'].size() > 0
	        && doc['impactScoreMeta.methodologyRevision'].value == revision ? 0 : 1;
	    """;

	/** Version clause of {@link #CURRENT_IMPACT_SCORE_SCRIPT} while no vertical accepts another version than its own. */
	private static final String OTHER_VERSION = "version != (int) current";

	/** The same, once a vertical accepts several versions ({@link ImpactScoreConfig#currentMethodologyVersions(int)}). */
	private static final String NOT_ACCEPTED_VERSION =
	    "!params.acceptedVersions.get(doc['vertical'].value).contains(version)";

	/**
	 * Products of the given methodology version, rated or not (design section 4.2): version 1 also takes the products
	 * without recorded version, version 3 those of version 2
	 * ({@link ImpactScoreConfig#currentMethodologyVersions(int)}). To keep to products with offers, or to complete with
	 * the revision: alone, it lets in the scores of version 2 no batch will ever replace.
	 *
	 * @param methodologyVersion the vertical's effective ImpactScore methodology version
	 * @return the version clause alone, without any condition on the score
	 */
	public static co.elastic.clients.elasticsearch._types.query_dsl.Query currentMethodologyQuery(int methodologyVersion) {
	    var versionField = METHODOLOGY_VERSION_FIELD;
	    var accepted = ImpactScoreConfig.currentMethodologyVersions(methodologyVersion);
	    if (accepted.size() > 1) {
	        var values = accepted.stream().map(version -> co.elastic.clients.elasticsearch._types.FieldValue.of((long) version))
	            .toList();
	        return co.elastic.clients.elasticsearch._types.query_dsl.Query
	            .of(q -> q.terms(t -> t.field(versionField).terms(v -> v.value(values))));
	    }
	    var sameVersion = co.elastic.clients.elasticsearch._types.query_dsl.Query
	        .of(q -> q.term(t -> t.field(versionField).value(methodologyVersion)));
	    return methodologyVersion == 1
	        ? co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
	            .should(sameVersion)
	            .should(s -> s.bool(none -> none.mustNot(m -> m.exists(e -> e.field(versionField)))))
	            .minimumShouldMatch("1")))
	        : sameVersion;
	}

	/**
	 * Products holding an impact score of the given methodology version ({@link #currentMethodologyQuery(int)}), and
	 * for a product without offers on a market of the cohort ({@code offersCount} 0 or missing) a score of the given
	 * revision of the matrix (GOU-4734): until the batch rescores it (GOU-5912), it keeps the score of an older matrix.
	 * Same rule as
	 * {@code ImpactScoreConfig.isCurrentMethodology(ImpactScoreConfig, Product)}.
	 *
	 * @param methodologyVersion  the vertical's effective ImpactScore methodology version
	 * @param methodologyRevision the vertical's {@code ImpactScoreConfig.requiredRevisionWithoutOffers()}, {@code null}
	 *                            for no revision rule. In version 3 it alone keeps out the scores of version 2 of the
	 *                            products without offers: {@code null} only when the batch scores every one of them
	 *                            ({@code ImpactScoreConfig.isScoredWithoutOffers()})
	 * @param cohortMarkets       markets of the cohort ({@code ImpactScoreConfig.getCohortMarkets()}), not empty
	 * @return the products a page shows as rated
	 */
	public static co.elastic.clients.elasticsearch._types.query_dsl.Query currentImpactScoreQuery(int methodologyVersion,
	        String methodologyRevision, Collection<Market> cohortMarkets) {
	    return co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> {
	        b.must(m -> m.exists(e -> e.field(IMPACT_SCORE_FIELD)))
	            .must(currentMethodologyQuery(methodologyVersion));
	        if (methodologyRevision != null) {
	            b.must(m -> m.bool(r -> r
	                .should(offeredQuery(cohortMarkets))
	                .should(s -> s.term(t -> t.field(METHODOLOGY_REVISION_FIELD).value(methodologyRevision)))
	                .minimumShouldMatch("1")));
	        }
	        return b;
	    }));
	}

	/**
	 * The same rule over several verticals, for a query that is not scoped to one (global search, category tree,
	 * several verticals): a product counts when it holds a score of the current methodology of its own vertical. A
	 * product of a vertical absent from the map (no ImpactScore configuration) or without vertical has no rule: any
	 * score counts, as in {@code ImpactScoreConfig.isCurrentMethodology}.
	 *
	 * @param configByVertical ImpactScore configuration of each vertical that has one
	 * @return the products a page shows as rated
	 */
	public static co.elastic.clients.elasticsearch._types.query_dsl.Query currentImpactScoreQuery(
	        Map<String, ImpactScoreConfig> configByVertical) {
	    var hasScore = co.elastic.clients.elasticsearch._types.query_dsl.Query
	        .of(q -> q.exists(e -> e.field(IMPACT_SCORE_FIELD)));
	    if (configByVertical == null || configByVertical.isEmpty()) {
	        return hasScore;
	    }
	    var ruleless = configByVertical.keySet().stream()
	        .map(co.elastic.clients.elasticsearch._types.FieldValue::of).toList();
	    return co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> {
	        configByVertical.forEach((vertical, config) -> b.should(s -> s.bool(v -> v
	            .filter(f -> f.term(t -> t.field("vertical").value(vertical)))
	            .filter(currentImpactScoreQuery(config)))));
	        b.should(s -> s.bool(other -> other
	            .filter(hasScore)
	            .mustNot(m -> m.terms(t -> t.field("vertical").terms(tv -> tv.value(ruleless))))));
	        return b.minimumShouldMatch("1");
	    }));
	}

	/**
	 * {@link #currentImpactScoreQuery(int, String, Collection)} of one vertical, from its configuration.
	 *
	 * @param config the vertical's ImpactScore configuration, {@code null} for a vertical without one (no rule: any
	 *               score counts, as in {@code ImpactScoreConfig.isCurrentMethodology})
	 * @return the products a page shows as rated
	 */
	public static co.elastic.clients.elasticsearch._types.query_dsl.Query currentImpactScoreQuery(ImpactScoreConfig config) {
	    return config == null
	        ? co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.exists(e -> e.field(IMPACT_SCORE_FIELD)))
	        : currentImpactScoreQuery(config.effectiveMethodologyVersion(), config.requiredRevisionWithoutOffers(),
	            config.getCohortMarkets());
	}

	/**
	 * The input of {@link #currentImpactScoreQuery(Map)}: the ImpactScore configuration of each vertical that has one.
	 *
	 * @param verticals vertical configurations, usually {@code VerticalsConfigService.getConfigsWithoutDefault()}
	 * @return the configuration of each vertical, by id
	 */
	public static Map<String, ImpactScoreConfig> impactScoreConfigs(Collection<VerticalConfig> verticals) {
	    Map<String, ImpactScoreConfig> configs = new LinkedHashMap<>();
	    if (verticals != null) {
	        for (VerticalConfig vertical : verticals) {
	            if (vertical != null && vertical.getId() != null && !vertical.getId().isBlank()
	                    && vertical.getImpactScoreConfig() != null) {
	                configs.put(vertical.getId(), vertical.getImpactScoreConfig());
	            }
	        }
	    }
	    return configs;
	}

	/**
	 * Products with an offer on one of the markets, whatever its age.
	 *
	 * @param markets the markets, not empty
	 * @return the clause on their offers counts
	 */
	private static co.elastic.clients.elasticsearch._types.query_dsl.Query offeredQuery(Collection<Market> markets) {
	    var counts = markets.stream()
	        .map(market -> co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.range(r -> r.number(n -> n
	            .field(MarketPriceFields.path(market, MarketPriceFields.OFFERS_COUNT)).gt(0.0)))))
	        .toList();
	    return counts.size() == 1 ? counts.getFirst()
	        : co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
	            .should(counts).minimumShouldMatch("1")));
	}

	/**
	 * Products with a recent offer on one of the markets: same rule as {@link #getRecentPriceQuery()} for France, as a
	 * native query.
	 */
	private co.elastic.clients.elasticsearch._types.query_dsl.Query recentOfferQuery(Collection<Market> markets) {
	    return co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
	        .filter(aliveQuery(expirationClause(), System.currentTimeMillis(), markets))
	        .filter(offeredQuery(markets))));
	}

	/**
	 * Recent, not excluded products holding a score of their vertical's current methodology: the rated products of
	 * the counters.
	 */
	private co.elastic.clients.elasticsearch._types.query_dsl.Query ratedWithRecentOfferQuery(
	        co.elastic.clients.elasticsearch._types.query_dsl.Query currentScore) {
	    return co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
	        .filter(recentOfferQuery(List.of(Market.FR)))
	        .filter(f -> f.term(t -> t.field("excluded").value(false)))
	        .filter(currentScore)));
	}

	/**
	 * First key of an ImpactScore sort: the products holding a score of their vertical's current methodology come
	 * first, whatever the direction of the score order that follows; the others (stale score, no score) come after
	 * all of them. Same rule as {@link #currentImpactScoreQuery(Map)}.
	 *
	 * @param configByVertical ImpactScore configuration of each vertical that has one
	 * @return a native sort option, to put before the score order of the request
	 */
	public static SortOptions currentImpactScoreSort(Map<String, ImpactScoreConfig> configByVertical) {
	    Map<String, Integer> versionByVertical = new HashMap<>();
	    Map<String, String> revisionByVertical = new HashMap<>();
	    Map<String, List<String>> offersCountsByVertical = new HashMap<>();
	    Map<String, List<Integer>> acceptedByVertical = new HashMap<>();
	    if (configByVertical != null) {
	        configByVertical.forEach((vertical, config) -> {
	            versionByVertical.put(vertical, config.effectiveMethodologyVersion());
	            acceptedByVertical.put(vertical,
	                ImpactScoreConfig.currentMethodologyVersions(config.effectiveMethodologyVersion()));
	            revisionByVertical.put(vertical, config.requiredRevisionWithoutOffers());
	            offersCountsByVertical.put(vertical, config.getCohortMarkets().stream()
	                .map(market -> MarketPriceFields.path(market, MarketPriceFields.OFFERS_COUNT)).toList());
	        });
	    }
	    boolean severalAccepted = acceptedByVertical.values().stream().anyMatch(versions -> versions.size() > 1);
	    var script = co.elastic.clients.elasticsearch._types.Script.of(s -> {
	        s.source(src -> src.scriptString(CURRENT_IMPACT_SCORE_SCRIPT
	                .formatted(severalAccepted ? NOT_ACCEPTED_VERSION : OTHER_VERSION)))
	            .params("versions", co.elastic.clients.json.JsonData.of(versionByVertical))
	            .params("revisions", co.elastic.clients.json.JsonData.of(revisionByVertical))
	            .params("offersCounts", co.elastic.clients.json.JsonData.of(offersCountsByVertical));
	        return severalAccepted
	            ? s.params("acceptedVersions", co.elastic.clients.json.JsonData.of(acceptedByVertical)) : s;
	    });
	    return SortOptions.of(o -> o.script(ss -> ss
	        .script(script)
	        .type(co.elastic.clients.elasticsearch._types.ScriptSortType.Number)
	        .order(SortOrder.Asc)));
	}

	/** Index path of the number of products placed after a product by its ImpactScore rank. */
	private static final String IMPACT_SCORE_RANKING_FIELD = "scores.ECOSCORE.ranking";

	/** Sort key of {@link #reservedPlacesSort}: the rank of a product holding a reserved place, -1 for any other. */
	private static final String RESERVED_PLACES_SCRIPT = """
	    if (!doc.containsKey('scores.ECOSCORE.ranking') || doc['scores.ECOSCORE.ranking'].size() == 0) { return -1; }
	    return doc['scores.ECOSCORE.ranking'].value >= params.first ? doc['scores.ECOSCORE.ranking'].value : -1;
	    """;

	/**
	 * First value of {@code scores.ECOSCORE.ranking} that is a reserved place of a vertical (GOU-5744), as its last batch
	 * ranked it, read on the best ranked product of {@link #verticalSearchIndex(String)}. Cached one hour, as the lists.
	 *
	 * @param vertical            vertical id
	 * @param methodologyVersion  the vertical's effective ImpactScore methodology version
	 * @param methodologyRevision the vertical's {@code ImpactScoreConfig.getMethodologyRevision()}
	 * @param cohortMarkets       markets of the ImpactScore cohort ({@code ImpactScoreConfig.getCohortMarkets()})
	 * @return the value, {@code null} when the last batch reserved no place
	 */
	@Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
	public Long firstReservedRanking(String vertical, int methodologyVersion, String methodologyRevision,
	        Collection<Market> cohortMarkets) {
	    var ranked = co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
	        .filter(f -> f.term(t -> t.field("vertical").value(vertical)))
	        .filter(f -> f.exists(e -> e.field(IMPACT_SCORE_RANKING_FIELD)))
	        .filter(currentImpactScoreQuery(methodologyVersion, methodologyRevision, cohortMarkets))));
	    SearchHits<Product> hits = searchVertical(new NativeQueryBuilder()
	        .withQuery(ranked)
	        .withSort(Sort.by(Sort.Order.desc(IMPACT_SCORE_RANKING_FIELD)))
	        .withSourceFilter(customSourceFilter(new String[] { "ranking" }, null))
	        .withPageable(PageRequest.of(0, 1))
	        .build(), vertical);
	    if (hits == null || !hits.hasSearchHits()) {
	        return null;
	    }
	    var ranking = hits.getSearchHit(0).getContent().getRanking();
	    return ranking == null || ranking.getReservedCount() == null || ranking.getReservedCount() <= 0 ? null
	        : ranking.getGlobalCount() - ranking.getReservedCount();
	}

	/**
	 * Key of an ImpactScore sort, best first, of a single vertical with reserved places (GOU-5744), to put after
	 * {@link #currentImpactScoreSort} and before the score order of the request: the products holding a reserved place
	 * come first, in the order of their rank. Every other product, ranked or not, is left to the score order.
	 *
	 * @param firstReservedRanking {@link #firstReservedRanking}
	 * @return a native sort option
	 */
	public static SortOptions reservedPlacesSort(long firstReservedRanking) {
	    return SortOptions.of(o -> o.script(ss -> ss
	        .script(s -> s
	            .source(src -> src.scriptString(RESERVED_PLACES_SCRIPT))
	            .params("first", co.elastic.clients.json.JsonData.of(firstReservedRanking)))
	        .type(co.elastic.clients.elasticsearch._types.ScriptSortType.Number)
	        .order(SortOrder.Desc)));
	}

	/** Width, on the 0 to 20 scale, of a band of the ImpactScore histogram. */
	private static final int SCORE_BAND_WIDTH = 2;

	/** Maximum of the ImpactScore scale, and number of histogram bands (maximum / band width). */
	private static final double SCORE_MAX = 20.0;
	private static final int SCORE_BAND_COUNT = (int) SCORE_MAX / SCORE_BAND_WIDTH;

	/**
	 * Measured figures of the ImpactScore of a vertical (counts by outcome, coverage per criterion, distribution of
	 * the scores), computed in one aggregated query over the products of the vertical's current methodology, read from
	 * {@link #verticalSearchIndex(String)}.
	 *
	 * <p>Cached one hour: the figures only change with the batch.
	 *
	 * @param vertical           vertical id
	 * @param methodologyVersion the vertical's effective ImpactScore methodology version
	 * @param cohortMarkets      markets of the ImpactScore cohort ({@code ImpactScoreConfig.getCohortMarkets()})
	 * @return the figures, never {@code null}; empty counts when the index cannot be read
	 */
	@Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
	public org.open4goods.model.rating.ImpactScoreVerticalStats impactScoreVerticalStats(String vertical, int methodologyVersion,
	        Collection<Market> cohortMarkets) {
	    var current = currentMethodologyQuery(methodologyVersion);
	    var recentOffer = recentOfferQuery(cohortMarkets);
	    var cohort = co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
	        .must(m -> m.term(t -> t.field("vertical").value(vertical)))
	        .must(m -> m.term(t -> t.field("excluded").value(false)))
	        .must(recentOffer)));
	    var rated = co.elastic.clients.elasticsearch._types.query_dsl.Query
	        .of(q -> q.term(t -> t.field("impactScoreMeta.status").value("RATED")));
	    // scores.ECOSCORE.value is the absolute score on 0 to 20 (relativ.value is the 0 to 5 one): no conversion
	    var scoreField = "scores.ECOSCORE.value";

	    NativeQueryBuilder queryBuilder = new NativeQueryBuilder()
	        .withQuery(co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b.must(cohort).must(current))))
	        .withAggregation("reasons", Aggregation.of(a -> a.terms(t -> t.field("impactScoreMeta.notRatedReason").size(10))))
	        .withAggregation("lastScoredAt", Aggregation.of(a -> a.max(m -> m.field("impactScoreMeta.scoredAt"))))
	        .withAggregation("rated", Aggregation.of(a -> a.filter(rated)
	            .aggregations("brands", Aggregation.of(c -> c.cardinality(t -> t.field("attributes.referentielAttributes.BRAND"))))
            .aggregations("coverage", Aggregation.of(c -> c.terms(t -> t.field("impactScoreMeta.realCriteria").size(200))))
	            .aggregations("criteriaCount", Aggregation.of(c -> c.terms(t -> t.field("impactScoreMeta.realCriteriaCount").size(200))))
	            .aggregations("histogram", Aggregation.of(c -> c.histogram(h -> h.field(scoreField).interval((double) SCORE_BAND_WIDTH)
	                .minDocCount(0).extendedBounds(eb -> eb.min(0.0).max(SCORE_MAX - SCORE_BAND_WIDTH)))))
	            .aggregations("stats", Aggregation.of(c -> c.stats(st -> st.field(scoreField))))
	            .aggregations("percentiles", Aggregation.of(c -> c.percentiles(p -> p.field(scoreField).percents(5.0, 50.0, 95.0))))))
	        .withPageable(PageRequest.of(0, 1))
	        .withSourceFilter(noSourceFilter());

	    long outdated = 0;
	    long excluded = 0;
	    try {
	        var outdatedQuery = co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
	            .must(cohort).mustNot(current)));
	        outdated = countVertical(new NativeQueryBuilder().withQuery(outdatedQuery).build(), vertical);
	        excluded = countMainIndexExcluded(vertical);
	    } catch (RuntimeException e) {
	        logger.warn("Cannot count the outdated or excluded products of vertical {}", vertical, e);
	    }

	    SearchHits<Product> results = searchVertical(queryBuilder.build(), vertical);
	    if (results == null || !(results.getAggregations() instanceof ElasticsearchAggregations aggregations)) {
	        return new org.open4goods.model.rating.ImpactScoreVerticalStats(0, 0, 0, outdated, excluded, 0, Map.of(), Map.of(),
	            List.of(), SCORE_BAND_WIDTH, null, null, null, null, null, null);
	    }

	    long lowCoverage = 0;
	    long noCriteria = 0;
	    for (var bucket : aggregations.get("reasons").aggregation().getAggregate().sterms().buckets().array()) {
	        if ("LOW_COVERAGE".equals(bucket.key().stringValue()) || "FEW_CRITERIA".equals(bucket.key().stringValue())) {
	            // Not enough data: too little weight, or too few criteria (GOU-3467)
	            lowCoverage += bucket.docCount();
	        } else if ("NO_REAL_CRITERIA".equals(bucket.key().stringValue())) {
	            noCriteria = bucket.docCount();
	        }
	    }
	    var maxScoredAt = aggregations.get("lastScoredAt").aggregation().getAggregate().max().value();
	    Long lastScoredAt = maxScoredAt != null && Double.isFinite(maxScoredAt) ? Long.valueOf(maxScoredAt.longValue()) : null;

	    var ratedAgg = aggregations.get("rated").aggregation().getAggregate().filter();
	    long ratedCount = ratedAgg.docCount();
	    long brandCount = ratedAgg.aggregations().get("brands").cardinality().value();
    Map<String, Long> coverage = new java.util.TreeMap<>();
	    for (var bucket : ratedAgg.aggregations().get("coverage").sterms().buckets().array()) {
	        coverage.put(bucket.key().stringValue(), bucket.docCount());
	    }
	    Map<Integer, Long> criteriaCount = new java.util.TreeMap<>();
	    for (LongTermsBucket bucket : ratedAgg.aggregations().get("criteriaCount").lterms().buckets().array()) {
	        criteriaCount.put((int) bucket.key(), bucket.docCount());
	    }
	    List<Long> histogram = List.of();
	    if (ratedCount > 0) {
	        // a score of exactly 20 opens a band above the scale: it belongs to the last band
	        long[] bands = new long[SCORE_BAND_COUNT];
	        for (var bucket : ratedAgg.aggregations().get("histogram").histogram().buckets().array()) {
	            int index = (int) Math.min(Math.max(Math.floor(bucket.key() / SCORE_BAND_WIDTH), 0), SCORE_BAND_COUNT - 1);
	            bands[index] += bucket.docCount();
	        }
	        histogram = java.util.Arrays.stream(bands).boxed().toList();
	    }
	    Double min = null;
	    Double max = null;
	    Double p5 = null;
	    Double p50 = null;
	    Double p95 = null;
	    if (ratedCount > 0) {
	        var stats = ratedAgg.aggregations().get("stats").stats();
	        min = round2(stats.min());
	        max = round2(stats.max());
	        var values = ratedAgg.aggregations().get("percentiles").tdigestPercentiles().values().keyed();
	        p5 = round2(percentile(values, "5.0"));
	        p50 = round2(percentile(values, "50.0"));
	        p95 = round2(percentile(values, "95.0"));
	    }
	    return new org.open4goods.model.rating.ImpactScoreVerticalStats(ratedCount, lowCoverage, noCriteria, outdated, excluded, brandCount,
	        coverage, criteriaCount, histogram, SCORE_BAND_WIDTH, min, p5, p50, p95, max, lastScoredAt);
	}

	/**
	 * Median best price, on a market, of the products of a vertical that have a recent offer there and are not
	 * excluded, read from {@link #verticalSearchIndex(String)}, used by the factual product summary (GOU-2802).
	 *
	 * <p>Cached one hour: the median only moves with the offers. The value is the {@code price.minPrice.price}
	 * percentile 50 (t-digest, approximate on large verticals).
	 *
	 * @param vertical vertical id
	 * @param market   market whose offers and prices are read
	 * @return the median best price, or {@code null} when the vertical has no priced product or the index cannot be
	 *         read
	 */
	@Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
	public Double verticalMedianBestPrice(String vertical, Market market) {
	    if (vertical == null || vertical.isBlank()) {
	        return null;
	    }
	    var priceField = MarketPriceFields.path(market, MarketPriceFields.MIN_PRICE);
	    var cohort = co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
	        .must(m -> m.term(t -> t.field("vertical").value(vertical)))
	        .must(m -> m.term(t -> t.field("excluded").value(false)))
	        .must(recentOfferQuery(List.of(market)))
	        .must(m -> m.range(r -> r.number(n -> n.field(priceField).gt(0.0))))));
	    NativeQueryBuilder queryBuilder = new NativeQueryBuilder()
	        .withQuery(cohort)
	        .withAggregation("percentiles", Aggregation.of(a -> a.percentiles(p -> p.field(priceField).percents(50.0))))
	        .withPageable(PageRequest.of(0, 1))
	        .withSourceFilter(noSourceFilter());
	    try {
	        SearchHits<Product> results = searchVertical(queryBuilder.build(), vertical);
	        if (results == null || results.getTotalHits() == 0
	                || !(results.getAggregations() instanceof ElasticsearchAggregations aggregations)) {
	            return null;
	        }
	        var values = aggregations.get("percentiles").aggregation().getAggregate().tdigestPercentiles().values().keyed();
	        Double median = percentile(values, "50.0");
	        return median != null && Double.isFinite(median) && median > 0 ? round2(median) : null;
	    } catch (RuntimeException e) {
	        logger.warn("Cannot compute the median best price of vertical {}", vertical, e);
	        return null;
	    }
	}

	private static Double round2(Double value) {
	    return value == null ? null : Math.round(value * 100.0) / 100.0;
	}

	private static Double percentile(Map<String, String> values, String key) {
	    String value = values.get(key);
	    try {
	        return value == null ? null : Double.valueOf(value);
	    } catch (NumberFormatException e) {
	        return null;
	    }
	}

	private Stream<Product> streamOrderedByEcoscore(UnaryOperator<NativeQueryBuilder> filter, Integer max,
	        String verticalIndex) {

	    // Build sort with unmapped_type to avoid shard-level mapping issues
	    SortOptions ecoscoreSort = new SortOptions.Builder()
	        .field(new FieldSort.Builder()
                .field("scores.ECOSCORE.value")
	            .order(SortOrder.Desc)
	            .unmappedType(FieldType.Float)
	            .missing("_last")
	            .build())
	        .build();

	    NativeQueryBuilder queryBuilder = filter.apply(new NativeQueryBuilder())
	        .withSort(ecoscoreSort);

	    if (max != null) {
	        queryBuilder = queryBuilder.withMaxResults(max);
	    }

	    NativeQuery query = queryBuilder.build();

	    try {
	        var iterator = readVertical(verticalIndex,
	            index -> elasticsearchOperations.searchForStream(query, Product.class, index));
	        return iterator.stream().onClose(iterator::close)
	            .map(SearchHit::getContent);
	    } catch (Exception e) {
	        elasticLog(e);
			throw e;
	    }
	}

	private void elasticLog(Exception e)  {
		if (e instanceof UncategorizedElasticsearchException) {
		    Throwable cause = e.getCause();
		    if (cause instanceof ElasticsearchException ee) {
		        logger.error("Elasticsearch error: " + ee.response());
		    } else {
		    	logger.error("Error : ",e );
		    }
		}
	}




	/**
	 * Export all aggregateddatas for a vertical, ordered by ecoscore descending
	 *
	 * @param vertical
	 * @param max
	 * @param max
	 * @param indexName
	 * @return
	 */

	/**
	 * Products index or alias this repository reads and writes: {@code product-index.name}, else
	 * the alias {@value Product#INDEX_ALIAS} (GOU-4647, GOU-4677).
	 *
	 * @return the coordinates resolved from {@link Product}'s {@code @Document}
	 */
	public IndexCoordinates currentIndex() {
		return elasticsearchOperations.getIndexCoordinatesFor(Product.class);
	}

	/**
	 * @return the name of {@link #currentIndex()}, for the raw Elasticsearch client
	 */
	public String mainIndexName() {
		return currentIndex().getIndexName();
	}

	/**
	 * Index that serves the searches of a vertical (ADR 0026, section 5).
	 *
	 * @param verticalId a vertical id, may be null
	 * @return its alias {@code products-v-<id>} when the vertical has its own index, else null: search
	 *         {@link #currentIndex()}
	 */
	public String verticalSearchIndex(String verticalId) {
		return indexWriter.writesVertical(verticalId) ? ProductIndexWriter.verticalIndex(verticalId) : null;
	}

	/**
	 * Index that serves the reads scoped to several verticals (ADR 0026, section 5). The query keeps its
	 * {@code vertical} filter. The common alias would silently miss a vertical whose index the api has not created
	 * yet: each one is checked, one request per vertical.
	 *
	 * @param verticalIds vertical ids
	 * @return {@link #verticalSearchIndex(String)} for a single vertical, {@value ProductIndexWriter#VERTICALS_ALIAS}
	 *         when every vertical has its own index, else null: search {@link #currentIndex()}
	 */
	public String verticalsSearchIndex(Collection<String> verticalIds) {
		if (verticalIds == null || verticalIds.isEmpty()) {
			return null;
		}
		List<String> distinct = verticalIds.stream().distinct().toList();
		if (distinct.size() == 1) {
			return verticalSearchIndex(distinct.get(0));
		}
		if (!distinct.stream().allMatch(indexWriter::writesVertical)) {
			return null;
		}
		for (String verticalId : distinct) {
			String index = ProductIndexWriter.verticalIndex(verticalId);
			if (!elasticsearchOperations.indexOps(IndexCoordinates.of(index)).exists()) {
				logger.warn("Vertical index {} missing, read of verticals {} served by the global index", index, distinct);
				return null;
			}
		}
		return ProductIndexWriter.VERTICALS_ALIAS;
	}

	/**
	 * Searches the index of a vertical ({@link #verticalSearchIndex(String)}), else the global index.
	 *
	 * @param query a query that keeps its {@code vertical} filter, so that the global index gives the same result
	 * @param verticalId a vertical id, may be null
	 */
	public SearchHits<Product> searchVertical(Query query, String verticalId) {
		return readVertical(verticalSearchIndex(verticalId),
				index -> elasticsearchOperations.search(query, Product.class, index));
	}

	/**
	 * Counts in the index of a vertical ({@link #verticalSearchIndex(String)}), else in the global index.
	 */
	private long countVertical(Query query, String verticalId) {
		return readVertical(verticalSearchIndex(verticalId), index -> elasticsearchOperations.count(query, index));
	}

	/**
	 * Counts scored products of every vertical (ADR 0026, section 4): in {@value ProductIndexWriter#VERTICALS_ALIAS}
	 * when each vertical of {@code product-index.vertical-indexes} has its index, since every scored product has a
	 * vertical and the list holds every vertical (lot 4); else in the global index, as before.
	 */
	private long countScored(Query query) {
		String index = indexWriter.writesVerticals() ? verticalsSearchIndex(indexWriter.verticals()) : null;
		return readVertical(index, coordinates -> elasticsearchOperations.count(query, coordinates));
	}

	/**
	 * Runs a read on a vertical index, or on {@link #currentIndex()} when {@code verticalIndex} is null or not created
	 * yet by the api (same rule as the category search of the front-api).
	 */
	private <T> T readVertical(String verticalIndex, Function<IndexCoordinates, T> read) {
		if (verticalIndex == null) {
			return read.apply(currentIndex());
		}
		try {
			return read.apply(IndexCoordinates.of(verticalIndex));
		} catch (NoSuchIndexException e) {
			logger.warn("Vertical index {} missing, read served by the global index", verticalIndex);
			return read.apply(currentIndex());
		}
	}

	/**
	 * Searches the products index ({@link #currentIndex()}).
	 */
	public SearchHits<Product> search(Query query) {
		return search(query, mainIndexName());
	}

	public SearchHits<Product> search(Query query, final String indexName) {
		return elasticsearchOperations.search(query, Product.class, IndexCoordinates.of(indexName));

	}

    /**
     * Random products of a vertical holding an ImpactScore of its current methodology
     * ({@link #currentImpactScoreQuery(ImpactScoreConfig)}): a stale score is not a sample of the rated products.
     *
     * @param vertical vertical id
     * @param config   the vertical's ImpactScore configuration, {@code null} for no rule (any score)
     * @param limit    number of products
     * @return the sampled products, in random order
     */
    public List<Product> getRandomProducts(String vertical, ImpactScoreConfig config, int limit) {

        var verticalAndScore = co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
                .filter(f -> f.term(t -> t.field("vertical").value(vertical)))
                .filter(currentImpactScoreQuery(config))));

        // Script sort for random
        SortOptions sortOptions = new SortOptions.Builder()
                .script(s -> s
                        .script(sc -> sc
                                .source(src -> src.scriptString("Math.random()"))
                        )
                        .type(ScriptSortType.Number)
                        .order(SortOrder.Asc)
                )
                .build();

        NativeQuery query = new NativeQueryBuilder()
                .withQuery(verticalAndScore)
                .withSort(sortOptions)
                .withMaxResults(limit)
                .withSourceFilter(productFieldsWithoutEmbeddingSourceFilter())
                .build();

        return searchVertical(query, vertical)
                .stream()
                .map(SearchHit::getContent)
                .collect(Collectors.toList());
    }

//	/**
//	 * Index an Product
//	 *
//	 * @param p
//	 */
//	public void index(final Product p, final String indexName) {
//
//		logger.info("Indexing single product : {} in index {}", p.gtin(), indexName);
//
////		executor.submit(() -> {
//			elasticsearchTemplate.save(p, IndexCoordinates.of(indexName));
////		});
//
//		saveToRedis(p);
//
//	}

	/**
	 * Index an Product
	 *
	 * @param p
	 */
	public void index(final Product p) {

		logger.info("Queuing single product : {}", p.gtin());
		enqueue(fullProductQueue, List.of(ProductWrite.of(p)), write -> null);
	}

//	/**
//	 * Bulk Index multiple Product
//	 *
//	 * @param p
//	 */
//	public void index(Collection<Product> data, final String indexName) {
//
//		logger.info("Queuing {} products in index {}", data.size(), indexName);
//
////		executor.submit(() -> {
//			elasticsearchTemplate.save(data, IndexCoordinates.of(indexName));
////		});
//
////		executor.submit(() -> {
//			redisRepo.opsForValue().multiSet(data.stream().collect(Collectors.toMap(Product::gtin, Function.identity())));
////		});
//
//	}

	/**
	 * Queues complete products whose vertical in the index is unknown: the writer reads it before their write.
	 *
	 * @param data the products, written in their order
	 */
	public void addToFullindexationQueue(Collection<Product> data) {

		addToFullindexationQueue(data, new AggregationLookup(Map.of(), Set.of()), product -> null);
	}

	/**
	 * Queues complete products aggregated from a read of the index: the vertical each one had there goes with its write,
	 * and the writer does not read it again (GOU-5711).
	 *
	 * @param data      the products, written in their order
	 * @param read      the read of the index these products come from
	 * @param onWritten gives what to run once Elasticsearch has written a product, {@code null} for nothing (GOU-5707).
	 *                  Never run for a product refused, lost with its bulk or dropped by a stop of the api
	 */
	public void addToFullindexationQueue(Collection<Product> data, AggregationLookup read,
			Function<Product, Runnable> onWritten) {

		logger.info("Queuing {} products", data.size());
		enqueue(fullProductQueue, data.stream()
				.map(product -> new ProductWrite(product, read.storedVertical(product.getId()))).toList(),
				write -> onWritten.apply(write.product()));
	}

	public void addToPartialIndexationQueue(Collection<ProductPartialUpdateHolder> data) {

		addToPartialIndexationQueue(data, partial -> null);
	}

	/**
	 * Queues partial updates, with what to run once each is written, as
	 * {@link #addToFullindexationQueue(Collection, AggregationLookup, Function)} (GOU-5707).
	 */
	public void addToPartialIndexationQueue(Collection<ProductPartialUpdateHolder> data,
			Function<ProductPartialUpdateHolder, Runnable> onWritten) {

		logger.info("Queuing {} products", data.size());
		enqueue(partialProductQueue, data, onWritten);
	}

	/**
	 * @return a check that turns true once every write queued before this call has ended, written or not (GOU-5707)
	 */
	public BooleanSupplier writesEnded() {
		if (fullProductQueue == null) {
			return () -> true;
		}
		long full = fullProductQueue.queued();
		long partial = partialProductQueue.queued();
		return () -> fullProductQueue.settledThrough() >= full && partialProductQueue.settledThrough() >= partial;
	}

	/** Queues elements in order. Those a closed queue or an interruption leaves out are counted in one log line. */
	private static <T> void enqueue(IndexationQueue<T> queue, Collection<T> data, Function<T, Runnable> onWritten) {
		int refused = 0;
		for (T element : data) {
			try {
				if (queue == null || !queue.put(element, onWritten.apply(element))) {
					refused++;
				}
			} catch (InterruptedException e) {
				// The next elements are queued as long as the queue has a free place
				Thread.currentThread().interrupt();
				refused++;
			}
		}
		if (refused > 0) {
			logger.error("{} of {} products not queued for indexation: the api stops, or has no queue", refused, data.size());
		}
	}

	/**
	 * Products whose write waits in the full or the partial queue (GOU-5665): read from the index now, they would be read
	 * in their former version. A write leaves once written, refused, failed or dropped by {@link #stopIndexation}.
	 *
	 * @param ids product ids
	 * @return those whose write waits, none without queue
	 */
	public Set<Long> pendingWrites(Collection<Long> ids) {
		return pendingWrites.among(ids);
	}

	/**
	 * Waits until no write of these products waits in the full or the partial queue (GOU-5665), whoever queued it.
	 *
	 * @param ids     product ids
	 * @param timeout longest wait
	 * @return true once none waits, false when the time is over
	 * @throws InterruptedException if interrupted while waiting
	 */
	public boolean awaitWritten(Collection<Long> ids, Duration timeout) throws InterruptedException {
		return pendingWrites.awaitEnded(ids, timeout);
	}

	/**
	 * Waits until the products queued for full indexation before this call are written, or refused by Elasticsearch
	 * (GOU-5092). Those queued afterwards by the feeds are not waited for.
	 *
	 * @param timeout longest wait
	 * @return 0 once they are, else the products left at most
	 * @throws InterruptedException if interrupted while waiting
	 */
	public long awaitQueuedProductsWritten(Duration timeout) throws InterruptedException {
		return fullProductQueue == null ? 0 : fullProductQueue.awaitSettled(timeout);
	}

	/**
	 * Tells that {@link #stopIndexation} comes next, once the producers have ended (GOU-5092): the products that cannot be
	 * written from now on are counted in its losses. Both queues still accept products.
	 */
	public void beforeStopIndexation() {
		if (fullProductQueue != null) {
			fullProductQueue.stopping();
			partialProductQueue.stopping();
		}
	}

	/**
	 * Stops the indexation (GOU-5092): both product queues refuse any further product, then the workers write what the
	 * queues hold and stop. Returns at once when the queues are empty, or without queue (front-api, ui).
	 *
	 * @param timeout longest wait for both queues; the products left after it are dropped
	 * @return what was lost, by queue
	 */
	public List<IndexationQueue.Drained> stopIndexation(Duration timeout) {
		if (fullProductQueue == null) {
			return List.of();
		}
		long end = System.nanoTime() + timeout.toNanos();
		destroy();
		return List.of(fullProductQueue.drain(timeout, Duration.ZERO),
				partialProductQueue.drain(Duration.ofNanos(Math.max(0, end - System.nanoTime())), Duration.ZERO));
	}

	/** Closes the queues, so that the workers end when the context stops without {@link #stopIndexation}. */
	@Override
	public void destroy() {
		if (fullProductQueue != null) {
			fullProductQueue.close();
			partialProductQueue.close();
		}
	}

	/**
	 * Offer state written by the realtime aggregation: the fields of a realtime
	 * {@link ProductPartialUpdateHolder}, also carried by a realtime full update.
	 *
	 * @param lastChange  {@code lastChange} written with the offers
	 * @param price       the offers, as written (shared with the queue or read from the index: copy before changing)
	 * @param offersCount number of offers written with them
	 */
	public record OfferState(long lastChange, AggregatedPrices price, Integer offersCount) {
	}

	/** Fields read back from the index by {@link #newerOfferStates(Collection, ToLongFunction)}. */
	private static final String[] OFFER_STATE_FIELDS = { "id", "lastChange", "price", "offersCount" };

	/**
	 * Gives products about to be rewritten in full the newest realtime offer state
	 * (GOU-1709), compared with their own {@code lastChange}.
	 *
	 * <p>For each product, the newest state among the index, the full queue and the
	 * partial queue ({@link #newerOfferStates}) replaces {@code price},
	 * {@code offersCount} and {@code lastChange} when it is newer than the product; an
	 * older or equal state never does. Other fields stay those of the product: the
	 * datasource hashes are kept, so a fragment whose content changed meanwhile is
	 * aggregated again in full at its next ingestion.
	 *
	 * <p>Only valid for products whose {@code lastChange} has not moved since they were
	 * read, such as {@code AggregationFacadeService.sanitizeVertical} (the standard
	 * chain's {@code onProduct} never moves it). The vertical batch completes its
	 * products, which moves {@code lastChange}: it compares with the value read at
	 * load time instead.
	 *
	 * <p>Call it just before queueing the products, in pages of a few hundred: a full
	 * update queued before them is indexed before them, and the gap left to a
	 * concurrent update is the time the queue takes to index them.
	 *
	 * @param products products about to be queued for full indexation
	 * @return number of products whose offers were replaced
	 */
	public int applyNewerOfferStates(Collection<Product> products) {
		Map<Long, OfferState> newer = newerOfferStates(products, Product::getLastChange);
		int replaced = 0;
		for (Product product : products) {
			OfferState state = product == null || product.getId() == null ? null : newer.get(product.getId());
			if (state != null && state.lastChange() > product.getLastChange()) {
				product.setPrice(state.price());
				product.setOffersCount(state.offersCount());
				product.setLastChange(state.lastChange());
				replaced++;
			}
		}
		return replaced;
	}

	/**
	 * Newest realtime offer state of each product written after a given version
	 * (GOU-1709).
	 *
	 * <p>A batch rewrites products it read long before. Meanwhile the realtime
	 * aggregation may have indexed, or queued, a newer price for some of them, always
	 * with a newer {@code lastChange}. For each product, the newest state among the
	 * index, the full queue and the partial queue is returned when its
	 * {@code lastChange} is strictly greater than {@code versionOf(product)} and it
	 * carries a price. The index is read once, for the ids of the products changed
	 * after the oldest version; a read failure is logged and only the queued states are
	 * returned (the batch result is still written).
	 *
	 * @param products  products about to be queued for full indexation
	 * @param versionOf the {@code lastChange} each product was read with
	 * @return newer state per product id, possibly empty
	 */
	public Map<Long, OfferState> newerOfferStates(Collection<Product> products, ToLongFunction<Product> versionOf) {
		Map<Long, Product> byId = new HashMap<>();
		Map<Long, Long> versions = new HashMap<>();
		long oldest = Long.MAX_VALUE;
		for (Product product : products) {
			if (product != null && product.getId() != null) {
				long version = versionOf.applyAsLong(product);
				byId.put(product.getId(), product);
				versions.put(product.getId(), version);
				oldest = Math.min(oldest, version);
			}
		}
		if (byId.isEmpty()) {
			return Map.of();
		}

		// Index first, queues next: an update leaving a queue meanwhile is then read from the index
		Map<Long, OfferState> newest = new HashMap<>();
		List<Product> changed;
		try {
			changed = searchChangedSince(byId.keySet(), oldest);
		} catch (RuntimeException e) {
			// The batch result is still written: losing it would cost more than an offer the next feed restores
			logger.error("Cannot read offers changed since {} for {} products, only queued updates are kept", oldest,
					byId.size(), e);
			changed = List.of();
		}
		for (Product indexed : changed) {
			if (indexed != null && indexed.getId() != null) {
				keepNewest(newest, indexed.getId(),
						new OfferState(indexed.getLastChange(), indexed.getPrice(), indexed.getOffersCount()));
			}
		}
		for (ProductWrite write : fullProductQueue) {
			Product queued = write.product();
			if (queued.getId() != null && byId.containsKey(queued.getId()) && byId.get(queued.getId()) != queued) {
				keepNewest(newest, queued.getId(),
						new OfferState(queued.getLastChange(), queued.getPrice(), queued.getOffersCount()));
			}
		}
		for (ProductPartialUpdateHolder partial : partialProductQueue) {
			Map<String, Object> changes = partial.getChanges();
			if (partial.getProductId() != null && byId.containsKey(partial.getProductId())
					&& changes.get(ProductPartialUpdateField.LAST_CHANGE.path()) instanceof Long lastChange
					&& changes.get(ProductPartialUpdateField.PRICE.path()) instanceof AggregatedPrices price
					&& changes.get(ProductPartialUpdateField.OFFERS_COUNT.path()) instanceof Integer offersCount) {
				keepNewest(newest, partial.getProductId(), new OfferState(lastChange, price, offersCount));
			}
		}

		newest.entrySet().removeIf(entry -> entry.getValue().price() == null
				|| entry.getValue().lastChange() <= versions.get(entry.getKey()));
		return newest;
	}

	/** Keeps the newest state per product; on a tie, the one read last (queues after index). */
	private static void keepNewest(Map<Long, OfferState> newest, Long id, OfferState state) {
		newest.merge(id, state, (current, candidate) -> candidate.lastChange() >= current.lastChange() ? candidate : current);
	}

	/**
	 * Offer fields of the given products changed in the index after {@code since}.
	 *
	 * @param ids   product ids
	 * @param since epoch millis, exclusive
	 * @return the changed products, projected on {@link #OFFER_STATE_FIELDS}
	 */
	private List<Product> searchChangedSince(Set<Long> ids, long since) {
		List<String> stringIds = ids.stream().map(String::valueOf).toList();
		co.elastic.clients.elasticsearch._types.query_dsl.Query changedQuery =
				co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
						.filter(f -> f.ids(i -> i.values(stringIds)))
						.filter(f -> f.range(r -> r.date(d -> d.field("lastChange").gt(String.valueOf(since)))))));
		NativeQuery query = new NativeQueryBuilder()
				.withQuery(changedQuery)
				.withSourceFilter(customSourceFilter(OFFER_STATE_FIELDS, null))
				.withPageable(PageRequest.of(0, stringIds.size()))
				.build();
		return elasticsearchOperations.search(query, Product.class, currentIndex()).getSearchHits().stream()
				.map(SearchHit::getContent)
				.toList();
	}

	public void store(Collection<Product> data) {
	    write(data.stream().map(ProductWrite::of).toList());
	}

	/**
	 * Writes products taken from the full indexation queue.
	 *
	 * @param writes the products, written in their order, with the vertical each had in the index when it was read
	 */
	public void write(Collection<ProductWrite> writes) {
	    logger.info("Indexing {} products", writes.size());

	    writes.forEach(write -> write.product().refreshSources());
	    indexWriter.write(writes, currentIndex());
	}

	/**
	 * Bulk index multiple products into a specific index.
	 *
	 * @param data the products to index
	 * @param indexName the target index name
	 */
	public void store(Collection<Product> data, String indexName) {
	    logger.info("Indexing {} products into {}", data.size(), indexName);

	    data.forEach(Product::refreshSources);
	    List<IndexQuery> indexQueries = data.stream()
	        .map(p -> new IndexQueryBuilder()
	            .withId(String.valueOf(p.getId()))
	            .withObject(p)
	            .build())
	        .collect(Collectors.toList());

	    elasticsearchOperations.bulkIndex(indexQueries, IndexCoordinates.of(indexName));
	}

	/**
	 * Create a new index using Product mapping and settings.
	 *
	 * @param indexName the target index name
	 * @return true if the index was created, false if it already existed
	 */
	public boolean createIndex(String indexName) {
	    IndexOperations indexOperations = elasticsearchOperations.indexOps(IndexCoordinates.of(indexName));
	    if (indexOperations.exists()) {
	        logger.warn("Index {} already exists", indexName);
	        return false;
	    }

	    IndexOperations productIndexOperations = elasticsearchOperations.indexOps(Product.class);
	    Settings settings = productIndexOperations.createSettings();
	    Document mapping = productIndexOperations.createMapping();

	    boolean created = indexOperations.create(settings);
	    if (created) {
	        indexOperations.putMapping(mapping);
	        indexOperations.refresh();
	    }
	    return created;
	}



	public void forceIndex(Product data) {
		logger.info("Indexing  product {}", data.gtin());
		data.refreshSources();
		indexWriter.index(data, currentIndex());
	}

	/**
	 * Return an aggregated data by it's ID
	 *
	 * @param productId
	 * @param indexName
	 * @return
	 * @throws ResourceNotFoundException
	 */
//	@Cacheable(cacheNames = CacheConstants.ONE_MINUTE_LOCAL_CACHE_NAME)
	public Product getById(final Long productId) throws ResourceNotFoundException {

		logger.info("Getting product  {}", productId);
		// Getting from redis



//		Product result = redisRepo.opsForValue().get(productId);
		Product result = null;
//		try {
//			result = redisRepository.findById(productId).orElseThrow(ResourceNotFoundException::new);
//		} catch (ResourceNotFoundException e) {
//
//			result = null;
//
//		} catch (Exception e) {
//			logger.error("Error getting product {} from redis", productId, e);
//			result = null;
//		}

		// Fail, getting from elastic
		result = elasticsearchOperations.get(String.valueOf(productId), Product.class);

		if (null == result) {
			throw new ResourceNotFoundException("Product '" + productId + "' does not exists");
		}

		// found, adding it in redis cache
		saveToRedis(result);


		return result;

	}

	/**
	 * Return a product by id without fetching the dense vector embedding.
	 *
	 * @param productId product identifier
	 * @return product document projected without the public search embedding
	 * @throws ResourceNotFoundException when the product does not exist
	 */
	public Product getByIdWithoutEmbedding(final Long productId) throws ResourceNotFoundException {

		logger.info("Getting product {} without embedding", productId);
		co.elastic.clients.elasticsearch._types.query_dsl.Query idsQuery =
				co.elastic.clients.elasticsearch._types.query_dsl.Query.of(
						q -> q.ids(i -> i.values(String.valueOf(productId))));
		NativeQuery query = new NativeQueryBuilder()
				.withQuery(idsQuery)
				.withSourceFilter(productFieldsWithoutEmbeddingSourceFilter())
				.build();

		Product result = elasticsearchOperations.search(query, Product.class, currentIndex()).stream()
				.map(SearchHit::getContent)
				.findFirst()
				.orElse(null);

		if (result == null) {
			throw new ResourceNotFoundException("Product '" + productId + "' does not exists");
		}

		saveToRedis(result);
		return result;
	}


	/**
	 * Products read before a realtime aggregation, keyed by their numeric id.
	 *
	 * @param found     products present in the index, keyed by {@link Product#getId()}
	 * @param failedIds ids whose lookup failed on Elasticsearch side: the product
	 *                  may exist, so it must not be treated as a new one
	 * @param verticals vertical of each id read, {@code null} when the product has none or is absent, noted at the
	 *                  read: the aggregation then changes the products and adds the new ones to {@code found}
	 *                  (GOU-5711)
	 */
	public record AggregationLookup(Map<Long, Product> found, Set<Long> failedIds, Map<Long, String> verticals) {

		/** A lookup that does not know the vertical of its products in the index. */
		public AggregationLookup(Map<Long, Product> found, Set<Long> failedIds) {
			this(found, failedIds, Map.of());
		}

		/**
		 * @param id a product id, may be null
		 * @return its vertical in the index at the read, unknown when the id was not read
		 */
		public StoredVertical storedVertical(Long id) {
			return id != null && verticals.containsKey(id) ? StoredVertical.of(verticals.get(id)) : StoredVertical.UNKNOWN;
		}
	}

	/**
	 * Reads the products targeted by a realtime aggregation batch.
	 *
	 * <p>Results are keyed by the
	 * Elasticsearch document id ({@link Product#getId()}), not by
	 * {@link Product#gtin()}: the referential GTIN string can differ from the id
	 * (leading zeros of a GTIN-14 or of a padded UPC-12), and a key mismatch made
	 * an existing product look new, so it was recreated from a single fragment
	 * (GOU-1700). Ids whose lookup failed are reported apart from absent ones.
	 *
	 * <p>A response above the buffer of the client is read again in two halves
	 * (GOU-4852); an id whose product is above it alone is a failed lookup.
	 *
	 * @param ids product ids (numeric GTIN)
	 * @return found products and failed ids
	 */
	public AggregationLookup multiGetForAggregation(final Collection<Long> ids) {
		Map<Long, Product> found = new HashMap<>();
		Set<Long> failedIds = new HashSet<>();
		if (ids.isEmpty()) {
			return new AggregationLookup(found, failedIds);
		}

		List<Long> read = ids.stream().distinct().toList();
		lookup(read, found, failedIds);
		Map<Long, String> verticals = new HashMap<>();
		for (Long id : read) {
			if (!failedIds.contains(id)) {
				verticals.put(id, found.containsKey(id) ? found.get(id).getVertical() : null);
			}
		}
		return new AggregationLookup(found, failedIds, verticals);
	}

	private void lookup(List<Long> ids, Map<Long, Product> found, Set<Long> failedIds) {
		NativeQuery query = new NativeQueryBuilder().withIds(ids.stream().map(String::valueOf).toList()).build();
		List<MultiGetItem<Product>> items;
		try {
			items = elasticsearchOperations.multiGet(query, Product.class, currentIndex());
		} catch (RuntimeException e) {
			if (!AdaptiveExportReader.exceedsResponseBuffer(e)) {
				throw e;
			}
			if (ids.size() == 1) {
				logger.error("Product lookup failed for id {} : alone, it is above the Elasticsearch response buffer ({})",
						ids.getFirst(), e.getMessage());
				failedIds.add(ids.getFirst());
				return;
			}
			logger.warn("Lookup of {} products above the Elasticsearch response buffer ({}), read again in two halves",
					ids.size(), e.getMessage());
			int half = ids.size() / 2;
			lookup(ids.subList(0, half), found, failedIds);
			lookup(ids.subList(half, ids.size()), found, failedIds);
			return;
		}
		for (MultiGetItem<Product> item : items) {
			if (item.isFailed()) {
				MultiGetItem.Failure failure = item.getFailure();
				logFailure(failure);
				if (failure.getId() != null && !failure.getId().isEmpty()
						&& failure.getId().chars().allMatch(Character::isDigit)) {
					failedIds.add(Long.valueOf(failure.getId()));
				}
			} else if (item.hasItem() && item.getItem().getId() != null) {
				found.put(item.getItem().getId(), item.getItem());
			}
		}
	}

	private static void logFailure(MultiGetItem.Failure failure) {
		logger.error("Product lookup failed for id {} : {}", failure.getId(),
				failure.getElasticsearchErrorCause() != null ? failure.getElasticsearchErrorCause().getReason()
						: failure.getException());
	}

	/**
	 * Reads some fields of several products in one request, without cache. The products are partial: never write one back.
	 *
	 * @param ids    product ids (numeric GTIN)
	 * @param fields source fields to read, {@code id} among them
	 * @return the products read, by {@link Product#getId()}: {@link Product#gtin()} may be padded with zeros. One whose
	 *         lookup failed is logged and left out, like one that does not exist
	 */
	public Map<Long, Product> multiGetFields(final Collection<Long> ids, final String... fields) {
		Map<Long, Product> found = new HashMap<>();
		if (ids.isEmpty()) {
			return found;
		}
		NativeQuery query = new NativeQueryBuilder()
				.withIds(ids.stream().distinct().map(String::valueOf).toList())
				.withSourceFilter(projectionSourceFilter(fields))
				.build();
		for (MultiGetItem<Product> item : elasticsearchOperations.multiGet(query, Product.class, currentIndex())) {
			if (item.isFailed()) {
				logFailure(item.getFailure());
			} else if (item.hasItem()) {
				found.put(item.getItem().getId(), item.getItem());
			}
		}
		return found;
	}

	/**
	 * Get multiple products by id without fetching dense vector embeddings.
	 *
	 * @param ids product identifiers
	 * @return products keyed by GTIN
	 * @throws ResourceNotFoundException when Elasticsearch cannot resolve requested products
	 */
	public Map<String, Product> multiGetByIdWithoutEmbedding(final Collection<Long> ids)
			throws ResourceNotFoundException {

		logger.info("Getting {} products from default index without embedding", ids.size());
		Map<String, Product> ret = new HashMap<String, Product>();
		Set<String> missingIds = computeMissingIds(ids, ret);
		logger.info("returned hits : {}, missing : {}", ret.size(), missingIds.size());

		if (missingIds.size() != 0) {
			NativeQuery query = new NativeQueryBuilder()
					.withIds(missingIds)
					.withSourceFilter(productFieldsWithoutEmbeddingSourceFilter())
					.build();

			elasticsearchOperations.multiGet(query, Product.class, currentIndex())
					.stream().map(MultiGetItem::getItem)
					.filter(Objects::nonNull)
					.forEach(e -> ret.put(e.gtin(), e));
		}

		return ret;
	}


	@Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
	public Long countMainIndex() {
		return elasticsearchOperations.count(Query.findAll(), currentIndex());
	}

        static Set<String> computeMissingIds(Collection<Long> ids, Map<String, ?> existingResults) {
                return ids.stream()
                                .map(String::valueOf)
                                .filter(id -> !existingResults.containsKey(id))
                                .collect(Collectors.toSet());
        }

        /**
         * Count recent products with offers, not excluded from the catalogue, holding an ImpactScore of their
         * vertical's current methodology ({@link #currentImpactScoreQuery(Map)}, GOU-4665): the same products as
         * {@link #countMainIndexValidAndRated(Map)}. Counted with {@link #countScored}.
         *
         * <p>Not cached here: {@code ImpactScoreConfig} compares by identity, so the caller caches the figure.
         *
         * @param configByVertical ImpactScore configuration of each vertical that has one
         *                         ({@link #impactScoreConfigs(Collection)})
         * @return count of recent products with a current ImpactScore
         */
        public Long countMainIndexHavingImpactScore(Map<String, ImpactScoreConfig> configByVertical) {
                return countMainIndexValidAndRated(configByVertical);
        }

        /**
         * Count recent products with offers that are missing a vertical assignment.
         *
         * @return count of recent products without a vertical
         */
        @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
        public Long countMainIndexWithoutVertical() {
                Criteria criteria = getRecentPriceQuery()
                        .and(new Criteria("vertical").exists().not());
                CriteriaQuery query = new CriteriaQuery(criteria);
                return elasticsearchOperations.count(query, currentIndex());
        }

        /**
         * Count recent products for a specific vertical.
         *
         * @param vertical vertical identifier
         * @return count of recent products with offers for the vertical
         */
        @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
        public Long countMainIndexHavingVertical(String vertical) {
                CriteriaQuery query = new CriteriaQuery(getRecentPriceQuery().and(new Criteria("vertical").is(vertical)));
                return elasticsearchOperations.count(query, currentIndex());
        }

        @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
        public Long countMainIndexHavingScore(String scoreName, String vertical) {
                CriteriaQuery query = new CriteriaQuery(new Criteria("vertical").is(vertical) .and(new Criteria("scores." + scoreName + ".value").exists()));
                return countVertical(query, vertical);
        }

        /**
         * Count recent products with a score registered for a vertical.
         *
         * @param scoreName the score name under {@code scores.<name>.value}
         * @param vertical the vertical identifier
         * @return count of recent, non-excluded products having the score
         */
        @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
        public Long countMainIndexHavingScoreWithFilters(String scoreName, String vertical) {
                String scoreField = "scores." + scoreName + ".value";
                Criteria criteria = getRecentPriceQuery()
                        .and(new Criteria("vertical").is(vertical))
                        .and(new Criteria("excluded").is(false))
                        .and(new Criteria(scoreField).exists());
                CriteriaQuery query = new CriteriaQuery(criteria);
                return countVertical(query, vertical);
        }

        /**
         * Count recent products with the given score field matching a threshold filter.
         *
         * @param scoreName the score name under {@code scores.<name>.value}
         * @param vertical the vertical identifier
         * @param operator the threshold operator to apply
         * @param thresholdValue the numeric threshold to compare against
         * @return the count of products matching the threshold
         */
        @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
        public Long countMainIndexHavingScoreThreshold(String scoreName, String vertical, SubsetCriteriaOperator operator, double thresholdValue) {
                String scoreField = "scores." + scoreName + ".value";
                Criteria criteria = getRecentPriceQuery()
                        .and(new Criteria("vertical").is(vertical))
                        .and(new Criteria("excluded").is(false))
                        .and(new Criteria(scoreField).exists());

                Criteria thresholdCriteria = applyScoreThreshold(new Criteria(scoreField), operator, thresholdValue);
                CriteriaQuery query = new CriteriaQuery(criteria.and(thresholdCriteria));
                return countVertical(query, vertical);
        }

        private Criteria applyScoreThreshold(Criteria criteria, SubsetCriteriaOperator operator, double thresholdValue) {
                return switch (operator) {
                case LOWER_THAN -> criteria.lessThan(thresholdValue);
                case GREATER_THAN -> criteria.greaterThan(thresholdValue);
                case GREATER_THAN_OR_EQUAL -> criteria.greaterThanEqual(thresholdValue);
                case LOWER_THAN_OR_EQUAL -> criteria.lessThanEqual(thresholdValue);
                case EQUALS -> criteria.is(thresholdValue);
                case RANKING_PERCENTILE -> throw new UnsupportedOperationException("Ranking percentile not supported in threshold calculation");
                case CONTAINS -> throw new UnsupportedOperationException("CONTAINS not supported for score thresholds");
                };
        }

        @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
        public Long countMainIndexExcluded() {
            CriteriaQuery query = new CriteriaQuery(new Criteria("excluded").is(true));
            return elasticsearchOperations.count(query, currentIndex());
        }

        /**
         * Count recent products with offers, not excluded from the catalogue, holding an ImpactScore of their
         * vertical's current methodology ({@link #currentImpactScoreQuery(Map)}, GOU-4665): a stale score (version 1
         * or without recorded version in a version 2 vertical) is not counted. Counted with {@link #countScored}.
         *
         * <p>Not cached here: {@code ImpactScoreConfig} compares by identity, so the caller caches the figure.
         *
         * @param configByVertical ImpactScore configuration of each vertical that has one
         *                         ({@link #impactScoreConfigs(Collection)})
         * @return count of recent products with a current ImpactScore
         */
        public Long countMainIndexValidAndRated(Map<String, ImpactScoreConfig> configByVertical) {
            return countScored(new NativeQueryBuilder()
                    .withQuery(ratedWithRecentOfferQuery(currentImpactScoreQuery(configByVertical)))
                    .build());
        }

        @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
        public Long countMainIndexTotal(String vertical) {
            CriteriaQuery query = new CriteriaQuery(new Criteria("vertical").is(vertical));
            return elasticsearchOperations.count(query, currentIndex());
        }

        @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
        public Long countMainIndexExcluded(String vertical) {
            CriteriaQuery query = new CriteriaQuery(new Criteria("vertical").is(vertical).and(new Criteria("excluded").is(true)));
            return elasticsearchOperations.count(query, currentIndex());
        }

        /**
         * {@link #countMainIndexValidAndRated(Map)} for one vertical, read from its index
         * ({@link #verticalSearchIndex(String)}).
         *
         * <p>Not cached here: {@code ImpactScoreConfig} compares by identity, so the caller caches the figure.
         *
         * @param vertical vertical id
         * @param config   the vertical's ImpactScore configuration, {@code null} for no rule (any score)
         * @return count of recent products of the vertical with a current ImpactScore
         */
        public Long countMainIndexValidAndRated(String vertical, ImpactScoreConfig config) {
            var current = co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
                    .filter(f -> f.term(t -> t.field("vertical").value(vertical)))
                    .filter(currentImpactScoreQuery(config))));
            return countVertical(new NativeQueryBuilder().withQuery(ratedWithRecentOfferQuery(current)).build(), vertical);
        }

        /**
         * Aggregate score values for the given field path using Elasticsearch extended stats.
         *
         * @param scoreName score name used for logging
         * @param vertical  vertical identifier
         * @param fieldPath Elasticsearch field path to aggregate
         * @return cardinality statistics or {@code null} if the aggregation is empty
         */
        private org.open4goods.model.rating.Cardinality scoreCardinalityForField(String scoreName, String vertical, String fieldPath) {
                Criteria criteria = getRecentPriceQuery()
                                .and(new Criteria("vertical").is(vertical))
                                .and(new Criteria(fieldPath).exists());

                String aggregationName = "score_stats";
                NativeQueryBuilder queryBuilder = new NativeQueryBuilder()
                                .withQuery(new CriteriaQuery(criteria))
                                .withAggregation(aggregationName, Aggregation.of(a -> a.extendedStats(e -> e.field(fieldPath))))
                                .withPageable(PageRequest.of(0, 1))
                                .withSourceFilter(noSourceFilter());

                SearchHits<Product> results = searchVertical(queryBuilder.build(), vertical);
                if (results == null || results.getAggregations() == null) {
                        logger.debug("No aggregation results for score {} in vertical {}", scoreName, vertical);
                        return null;
                }

                if (!(results.getAggregations() instanceof ElasticsearchAggregations aggregations)) {
                        logger.debug("Unexpected aggregation container for score {} in vertical {}", scoreName, vertical);
                        return null;
                }

                ExtendedStatsAggregate stats = aggregations.get(aggregationName).aggregation().getAggregate().extendedStats();
                if (stats == null || stats.count() == 0) {
                        return null;
                }

                org.open4goods.model.rating.Cardinality cardinality = new org.open4goods.model.rating.Cardinality();
                cardinality.setMin(stats.min());
                cardinality.setMax(stats.max());
                cardinality.setAvg(stats.avg());
                cardinality.setSum(stats.sum());
                cardinality.setSumOfSquares(stats.sumOfSquares());
                cardinality.setCount(Math.toIntExact(stats.count()));
                return cardinality;
        }


    /**
     * Counts products whose {@code gtinInfos.upcType} matches any of the supplied barcode types.
     *
     * @param barcodeTypes one or more barcode types to match
     * @return the number of matching products
     */
    @Cacheable(cacheNames = CacheConstants.ONE_DAY_LOCAL_CACHE_NAME)
    public long countItemsByBarcodeType(BarcodeType... barcodeTypes) {
        List<String> typeNames = Arrays.stream(barcodeTypes)
                .map(BarcodeType::name)
                .toList();

        CriteriaQuery query = new CriteriaQuery(new Criteria("gtinInfos.upcType").in(typeNames));
        return elasticsearchOperations.count(query, currentIndex());
    }

    /**
     * Counts every product of a vertical in the current index, excluded ones included (open data row guard, GOU-2250).
     * Not cached: the generation pass compares its rows with the count taken at its start.
     *
     * @param vertical vertical identifier
     * @return the number of products whose {@code vertical} is {@code vertical}
     */
    public long countItemsByVertical(String vertical) {
        return elasticsearchOperations.count(new CriteriaQuery(new Criteria("vertical").is(vertical)), currentIndex());
    }

	/**
	 * Return all products matching the vertical in the config or already having a
	 * vertical defined.
	 *
	 * <p>Scroll of {@value #CATEGORY_MATCH_SCROLL_PAGE_SIZE} products per request, kept alive
	 * {@link #CATEGORY_MATCH_SCROLL_KEEP_ALIVE} between two requests. Close the stream to release the scroll.
	 *
	 * @param v the vertical
	 * @return the products, streamed
	 */
	public Stream<Product> getProductsMatchingCategoriesOrVerticalId(VerticalConfig v) {

		// We match larger, on all matching categories cause those fields are not indexed
		Set<String> datasources = new HashSet<String>();
		v.getMatchingCategories().values().forEach(cat -> {
			cat.forEach(elem -> {
				datasources.add(elem);
			});
		});

		Criteria c = new Criteria("datasourceCategories").in(datasources)
				.or(new Criteria("vertical").is(v.getId()));

		final NativeQuery initialQuery = new NativeQueryBuilder().withQuery(new CriteriaQuery(c))
				.withPageable(PageRequest.of(0, CATEGORY_MATCH_SCROLL_PAGE_SIZE))
				.withScrollTime(CATEGORY_MATCH_SCROLL_KEEP_ALIVE)
				.build();

		var iterator = getElasticsearchOperations()
				.searchForStream(initialQuery, Product.class, currentIndex());
		return iterator.stream().onClose(iterator::close)
				.map(SearchHit::getContent);
				// We have all categories matching, refine here to match the standard agg behaviour
//				.filter(e -> {
//					VerticalConfig cat = getVerticalForCategories(e.getCategoriesByDatasources());
//					if (null != cat && cat.getId().equals(v.getId())) {
//						return true;
//					}
//					return false;
//				});


	}

	/**
	 * Products without vertical holding one of the {@code matchingCategories} of the vertical, whatever its datasource
	 * (GOU-3413). The batch of a vertical adds them to its products so that its classification sees the stock
	 * indexed before the vertical existed or before a category was added to it (GOU-3675): an unchanged offer only
	 * gets a partial update, which never replays the taxonomy. Products of another vertical are left to the batch of
	 * that vertical.
	 *
	 * <p>Scroll of {@value #CATEGORY_MATCH_SCROLL_PAGE_SIZE} products per request, kept alive
	 * {@link #CATEGORY_MATCH_SCROLL_KEEP_ALIVE} between two requests. Close the stream to release the scroll.
	 *
	 * @param v the vertical
	 * @return the products, streamed; empty when the vertical has no matching category
	 */
	public Stream<Product> getUnclassifiedProductsMatchingCategories(VerticalConfig v) {
		co.elastic.clients.elasticsearch._types.query_dsl.Query query = unclassifiedMatchingCategoriesQuery(v);
		if (query == null) {
			return Stream.empty();
		}
		NativeQuery nativeQuery = new NativeQueryBuilder().withQuery(query)
				.withPageable(PageRequest.of(0, CATEGORY_MATCH_SCROLL_PAGE_SIZE))
				.withScrollTime(CATEGORY_MATCH_SCROLL_KEEP_ALIVE)
				.build();
		var iterator = getElasticsearchOperations().searchForStream(nativeQuery, Product.class, currentIndex());
		return iterator.stream().onClose(iterator::close).map(SearchHit::getContent);
	}

	/**
	 * @param v the vertical
	 * @return products without vertical whose {@code datasourceCategories} hold one of the matching categories of
	 *         the vertical, or {@code null} when it has none
	 */
	static co.elastic.clients.elasticsearch._types.query_dsl.Query unclassifiedMatchingCategoriesQuery(VerticalConfig v) {
		List<co.elastic.clients.elasticsearch._types.FieldValue> categories = v.getMatchingCategories().values().stream()
				.filter(Objects::nonNull)
				.flatMap(Collection::stream)
				.filter(Objects::nonNull)
				.distinct()
				.map(co.elastic.clients.elasticsearch._types.FieldValue::of)
				.toList();
		if (categories.isEmpty()) {
			return null;
		}
		return co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
				.filter(f -> f.terms(t -> t.field("datasourceCategories").terms(terms -> terms.value(categories))))
				.mustNot(m -> m.exists(e -> e.field("vertical")))));
	}

	/**
	 * Products without vertical whose stored referentiel brand is {@code brand} (GOU-4179). No vertical batch loads
	 * them and an unchanged offer only gets a partial update, which never replays the brand election: a brand
	 * excluded after their last full aggregation stays on them.
	 *
	 * @param brand stored brand, as normalised by {@link Product#normalizeBrand(String)}
	 * @return the query
	 */
	static co.elastic.clients.elasticsearch._types.query_dsl.Query withoutVerticalByBrandQuery(String brand) {
		return co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> b
				.filter(f -> f.term(t -> t.field("attributes.referentielAttributes.BRAND").value(brand)))
				.mustNot(m -> m.exists(e -> e.field("vertical")))));
	}

	/**
	 * Counts the products without vertical whose stored brand is {@code brand} (GOU-4179).
	 *
	 * @param brand stored brand, as normalised by {@link Product#normalizeBrand(String)}
	 * @return the number of products
	 */
	public long countWithoutVerticalByBrand(String brand) {
		NativeQuery query = new NativeQueryBuilder().withQuery(withoutVerticalByBrandQuery(brand)).build();
		return elasticsearchOperations.count(query, currentIndex());
	}

	/**
	 * Products without vertical whose stored brand is {@code brand} (GOU-4179), streamed by a scroll of
	 * {@value #CATEGORY_MATCH_SCROLL_PAGE_SIZE} products per request, kept alive {@link #CATEGORY_MATCH_SCROLL_KEEP_ALIVE}
	 * between two requests. Close the stream to release the scroll.
	 *
	 * @param brand stored brand, as normalised by {@link Product#normalizeBrand(String)}
	 * @return the products, streamed
	 */
	public Stream<Product> getProductsWithoutVerticalByBrand(String brand) {
		NativeQuery nativeQuery = new NativeQueryBuilder().withQuery(withoutVerticalByBrandQuery(brand))
				.withPageable(PageRequest.of(0, CATEGORY_MATCH_SCROLL_PAGE_SIZE))
				.withScrollTime(CATEGORY_MATCH_SCROLL_KEEP_ALIVE)
				.build();
		var iterator = getElasticsearchOperations().searchForStream(nativeQuery, Product.class, currentIndex());
		return iterator.stream().onClose(iterator::close).map(SearchHit::getContent);
	}

	/**
	 * Painless script clearing the scores of a product outside the batched verticals (GOU-2133), as
	 * {@code BatchService.clearObsoleteScores} does for a product leaving its vertical: no score, an empty ranking,
	 * no ImpactScore assessment metadata. A product that got one of {@code params.verticals} since it was read is
	 * left untouched: the vertical batch owns its scores.
	 */
	static final String CLEAR_SCORES_SCRIPT = "if (ctx._source.vertical != null && params.verticals.contains(ctx._source.vertical)) { ctx.op = 'noop'; } "
			+ "else { ctx._source.scores = [:]; ctx._source.ranking = [:]; ctx._source.remove('impactScoreMeta'); }";

	/**
	 * Products holding scores, a ranking or an ImpactScore assessment while out of the batched verticals: without a
	 * vertical or of a vertical the batch does not run. The batch never loads them, so it cannot clear their scores
	 * (GOU-2133). A cleared product holds an empty {@code scores} object, which does not match.
	 *
	 * @param batchedVerticals ids of the verticals the batch runs
	 * @return the query
	 */
	static co.elastic.clients.elasticsearch._types.query_dsl.Query scoredOutsideVerticalsQuery(Collection<String> batchedVerticals) {
		return outsideVerticalsQuery(batchedVerticals, b -> b
				.should(s -> s.exists(e -> e.field("scores")))
				.should(s -> s.exists(e -> e.field("impactScoreMeta")))
				.minimumShouldMatch("1"));
	}

	/**
	 * Part of {@link #scoredOutsideVerticalsQuery} read on the global index once verticals have their own index
	 * (ADR 0026, section 4): the products holding an ImpactScore assessment, since {@code impactScoreMeta} stays
	 * searchable there while new {@code scores} keys no longer are.
	 */
	static co.elastic.clients.elasticsearch._types.query_dsl.Query assessedOutsideVerticalsQuery(Collection<String> batchedVerticals) {
		return outsideVerticalsQuery(batchedVerticals, b -> b.must(m -> m.exists(e -> e.field("impactScoreMeta"))));
	}

	/**
	 * The other part, read on {@value ProductIndexWriter#VERTICALS_ALIAS}: the products holding scores without
	 * assessment, which {@link #assessedOutsideVerticalsQuery} already finds on the global index.
	 */
	static co.elastic.clients.elasticsearch._types.query_dsl.Query scoredUnassessedOutsideVerticalsQuery(Collection<String> batchedVerticals) {
		return outsideVerticalsQuery(batchedVerticals, b -> b
				.must(m -> m.exists(e -> e.field("scores")))
				.mustNot(m -> m.exists(e -> e.field("impactScoreMeta"))));
	}

	private static co.elastic.clients.elasticsearch._types.query_dsl.Query outsideVerticalsQuery(
			Collection<String> batchedVerticals,
			UnaryOperator<co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery.Builder> scored) {
		List<co.elastic.clients.elasticsearch._types.FieldValue> verticals = batchedVerticals.stream()
				.map(co.elastic.clients.elasticsearch._types.FieldValue::of)
				.toList();
		return co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.bool(b -> scored.apply(b)
				.mustNot(m -> m.terms(t -> t.field("vertical").terms(v -> v.value(verticals))))));
	}

	/**
	 * Counts the products holding scores outside the batched verticals (GOU-2133). Once verticals have their own
	 * index, the global index is searched on {@code impactScoreMeta} and the vertical indexes on {@code scores}
	 * (ADR 0026, section 4): a product without vertical that holds scores but no assessment is no longer found, the
	 * batch writing such a product unscored.
	 *
	 * @param batchedVerticals ids of the verticals the batch runs
	 * @return the number of products whose scores the batch cannot clear
	 */
	public long countScoredOutsideVerticals(Collection<String> batchedVerticals) {
		if (!indexWriter.writesVerticals()) {
			return elasticsearchOperations.count(nativeQuery(scoredOutsideVerticalsQuery(batchedVerticals)), currentIndex());
		}
		long assessed = elasticsearchOperations.count(nativeQuery(assessedOutsideVerticalsQuery(batchedVerticals)),
				currentIndex());
		return assessed + readVerticalIndexes(0L, index -> elasticsearchOperations.count(
				nativeQuery(scoredUnassessedOutsideVerticalsQuery(batchedVerticals)), index));
	}

	/**
	 * Streams the ids of the products holding scores outside the batched verticals (GOU-2133), without their source,
	 * from the same indexes as {@link #countScoredOutsideVerticals}.
	 *
	 * @param batchedVerticals ids of the verticals the batch runs
	 * @return streaming export of product ids, to be closed by the caller
	 */
	public Stream<Long> exportIdsScoredOutsideVerticals(Collection<String> batchedVerticals) {
		if (!indexWriter.writesVerticals()) {
			return exportIds(scoredOutsideVerticalsQuery(batchedVerticals), currentIndex());
		}
		Stream<Long> assessed = exportIds(assessedOutsideVerticalsQuery(batchedVerticals), currentIndex());
		// Opened once the global part is read, closed by flatMap
		return Stream.concat(assessed, Stream.of(batchedVerticals).flatMap(batched -> readVerticalIndexes(
				Stream.<Long>empty(), index -> exportIds(scoredUnassessedOutsideVerticalsQuery(batched), index))));
	}

	private Stream<Long> exportIds(co.elastic.clients.elasticsearch._types.query_dsl.Query query, IndexCoordinates index) {
		NativeQuery nativeQuery = new NativeQueryBuilder()
				.withQuery(query)
				.withSourceFilter(noSourceFilter())
				.withPageable(PageRequest.of(0, FULL_PRODUCT_PAGE_SIZE))
				.build();
		var iterator = elasticsearchOperations.searchForStream(nativeQuery, Product.class, index);
		return iterator.stream().onClose(iterator::close).map(hit -> Long.valueOf(hit.getId()));
	}

	private static NativeQuery nativeQuery(co.elastic.clients.elasticsearch._types.query_dsl.Query query) {
		return new NativeQueryBuilder().withQuery(query).build();
	}

	/**
	 * Runs a read on {@value ProductIndexWriter#VERTICALS_ALIAS}, or gives {@code none} while no vertical index is
	 * created yet.
	 */
	private <T> T readVerticalIndexes(T none, Function<IndexCoordinates, T> read) {
		try {
			return read.apply(IndexCoordinates.of(ProductIndexWriter.VERTICALS_ALIAS));
		} catch (NoSuchIndexException e) {
			logger.warn("{} missing, nothing read from the vertical indexes", ProductIndexWriter.VERTICALS_ALIAS);
			return none;
		}
	}

	/**
	 * Clears, in one bulk, the scores, ranking and ImpactScore assessment metadata of the given products, unless they
	 * belong to a batched vertical (see {@link #CLEAR_SCORES_SCRIPT}). Only those three fields are written. Once
	 * verticals have their own index, the same script clears these products in the vertical indexes, where
	 * {@link #exportIdsScoredOutsideVerticals} finds them too (ADR 0026).
	 *
	 * @param productIds       ids of the products to clear
	 * @param batchedVerticals ids of the verticals the batch runs
	 */
	public void clearScores(Collection<Long> productIds, Collection<String> batchedVerticals) {
		Map<String, Object> params = Map.of("verticals", List.copyOf(batchedVerticals));
		List<UpdateQuery> updateQueries = productIds.stream()
				.map(id -> UpdateQuery.builder(String.valueOf(id))
						.withScript(CLEAR_SCORES_SCRIPT)
						.withLang("painless")
						.withParams(params)
						.withRetryOnConflict(updateRetryOnConflict)
						.withIndex(currentIndex().getIndexName())
						.build())
				.toList();
		elasticsearchOperations.bulkUpdate(updateQueries, currentIndex());
		if (indexWriter.writesVerticals() && !productIds.isEmpty()) {
			List<String> ids = productIds.stream().map(String::valueOf).toList();
			UpdateQuery byIds = UpdateQuery.builder(new NativeQueryBuilder().withIds(ids).build())
					.withScript(CLEAR_SCORES_SCRIPT)
					.withLang("painless")
					.withParams(params)
					.withAbortOnVersionConflict(false)
					.build();
			readVerticalIndexes(null, index -> elasticsearchOperations.updateByQuery(byIds, index));
		}
	}

	/**
	 * Painless script of a partial update: each changed field replaces the indexed one.
	 * A {@code doc} update would merge objects instead: the client serializer omits null
	 * properties, so a {@code price.minPrice} recomputed to null kept the expired offer
	 * in the index (GOU-1784), and so would a sub-field or a trend that disappeared.
	 */
	static final String PARTIAL_UPDATE_SCRIPT = "for (def change : params.changes.entrySet()) { ctx._source[change.getKey()] = change.getValue(); }";

	/**
	 * Bulk partial update: replaces the changed top-level fields of each product, such
	 * as {@code price}, as a full indexation would (GOU-1784). A product whose holder carries a vertical with its own
	 * index is updated there too, by the same script in the same bulk (ADR 0026).
	 * @param partialItemsResults
	 * @throws BulkFailureException holding the products the global index refused; the others are written
	 */
	public void bulkUpdateDocument(Collection<ProductPartialUpdateHolder> partialItemsResults) {
	    if (indexWriter.writesSeveralIndexes()) {
	        List<ScriptedUpdate> updates = mergePartialUpdates(partialItemsResults).stream()
	                .map(p -> new ScriptedUpdate(String.valueOf(p.getProductId()), p.getVertical(), PARTIAL_UPDATE_SCRIPT,
	                        Map.of("changes", JsonData.of(p.getChanges()))))
	                .toList();
	        Map<String, FailureDetails> failed = new LinkedHashMap<>();
	        ElasticsearchTemplate template = (ElasticsearchTemplate) elasticsearchOperations;
	        for (BulkResponseItem item : template.execute(client -> indexWriter.update(client,
	                currentIndex().getIndexName(), updates, updateRetryOnConflict, ProductIndexWriter.refresh(template)))) {
	            if (item.error() != null) {
	                failed.put(item.id(), new FailureDetails(item.status(), item.error().reason()));
	            }
	        }
	        if (!failed.isEmpty()) {
	            throw new BulkFailureException("Bulk operation has failures [" + failed + "]", failed);
	        }
	        return;
	    }
	    List<UpdateQuery> updateQueries = mergePartialUpdates(partialItemsResults).stream()
	        .map(product -> UpdateQuery.builder(String.valueOf(product.getProductId()))
	                .withScript(PARTIAL_UPDATE_SCRIPT)
	                .withLang("painless")
	                .withParams(Map.of("changes", product.getChanges()))
	                .withRetryOnConflict(updateRetryOnConflict)
	                .withIndex(currentIndex().getIndexName())
	                .build())
	        .collect(Collectors.toList());

	    // Perform the bulk update
	    elasticsearchOperations.bulkUpdate(updateQueries, currentIndex());
	}

        static Collection<ProductPartialUpdateHolder> mergePartialUpdates(Collection<ProductPartialUpdateHolder> partialItemsResults) {
                Map<Long, ProductPartialUpdateHolder> mergedByProductId = new LinkedHashMap<>();
                for (ProductPartialUpdateHolder partial : partialItemsResults) {
                        if (partial == null || partial.getProductId() == null) {
                                continue;
                        }
                        ProductPartialUpdateHolder merged = mergedByProductId.computeIfAbsent(
                                        partial.getProductId(),
                                        ProductPartialUpdateHolder::new);
                        merged.getChanges().putAll(partial.getChanges());
                        if (partial.getVertical() != null) {
                                merged.setVertical(partial.getVertical());
                        }
                }
                return mergedByProductId.values();
        }

//	/**
//	 * Bulk update, using script
//	 * @param partialItemsResults
//	 */
//	public void bulkUpdateScript(Set<ProductPartialUpdateHolder> partialItemsResults) {
//	    // Prepare a list to hold the update queries
//	    List<UpdateQuery> updateQueries = partialItemsResults.stream()
//	        .map(product -> {
//	            // Script to iterate over the map and update the fields in _source
//	            String script = "for (entry in params.fieldsToUpdate.entrySet()) { ctx._source[entry.getKey()] = entry.getValue(); }";
//
//	            // Pass the updated fields as parameters
//	            Map<String, Object> params = new HashMap<>();
//	            params.put("fieldsToUpdate", product.getChanges());
//
//	            // Create and return the UpdateQuery with the script and parameters
//	            return UpdateQuery.builder(String.valueOf(product.getProductId()))
//	                .withScript(script)
//	                .withParams(params)
//	                .withIndex(current_index.getIndexName())  // Use the current index
//	                .build();
//	        })
//	        .collect(Collectors.toList());
//
//	    // Perform the bulk update
//	    elasticsearchOperations.bulkUpdate(updateQueries, current_index);
//	}
//


	/**
	 * Recent products with an offer, as {@link #recentOfferQuery(Collection)} for France: {@code lastChange} after
	 * {@link #expirationClause()}, or a French best offer whose {@code expiresAt} is in the future (GOU-5705).
	 *
	 * <p>Add conditions with {@code getRecentPriceQuery().and(new Criteria(...))}, which returns this same root. Never
	 * pass the result to {@code other.and(...)}: Spring Data reads the {@code subCriteria} of the root only, and the
	 * recency rule would be lost. The root holds a field because Spring Data asks the root for one as soon as an
	 * element of the chain is negated (GOU-5794).
	 *
	 * @return Criteria representing recent prices
	 */
	public Criteria getRecentPriceQuery() {
		return new Criteria("offersCount").greaterThan(0).subCriteria(new Criteria()
				.or("lastChange").greaterThan(expirationClause())
				.or(MarketPriceFields.MIN_PRICE_EXPIRES_AT).greaterThan(System.currentTimeMillis()));
	}

        /**
         * Executes a KNN search on the embedding field among the products with a recent offer
         * ({@link #recentOfferQuery(Collection)} for France). The conditions are the filter of the KNN search: as the
         * query of the request, Elasticsearch would add their hits to the neighbours instead of restricting them.
         *
         * @param vector the embedding vector to search with
         * @param baseFilter optional additional filter to apply, {@code null} for none
         * @param k number of neighbours to retrieve
         * @return search hits ordered by vector similarity
         */
        public SearchHits<Product> knnSearchByEmbedding(float[] vector,
                        co.elastic.clients.elasticsearch._types.query_dsl.Query baseFilter, int k)
        {
                Objects.requireNonNull(vector, "Embedding vector is required");
                if (vector.length == 0)
                {
                        throw new IllegalArgumentException("Embedding vector must not be empty");
                }

                List<co.elastic.clients.elasticsearch._types.query_dsl.Query> filters = new ArrayList<>();
                filters.add(recentOfferQuery(List.of(Market.FR)));
                if (baseFilter != null)
                {
                        filters.add(baseFilter);
                }

                List<Float> queryVector = new ArrayList<>(vector.length);
                for (float value : vector)
                {
                        queryVector.add(value);
                }

                KnnSearch knnSearch = KnnSearch.of(knn -> knn
                                .field("embedding")
                                .queryVector(queryVector)
                                .k(k)
                                .numCandidates(Math.max(k * 2, 50))
                                .filter(filters)
                );

                NativeQuery knnQuery = new NativeQueryBuilder()
                                .withKnnSearches(knnSearch)
                                .withPageable(PageRequest.of(0, k))
                                .withSourceFilter(productFieldsWithoutEmbeddingSourceFilter())
                                .build();

                return elasticsearchOperations.search(knnQuery, Product.class, currentIndex());
        }

	/**
	 *
	 * @return Criteria representing the valid dates
	 */
	public Criteria getSinceDateQuery(Long epoch) {
		return new Criteria("lastChange").greaterThan(epoch);
	}

	/**
	 *
	 * @return the date from when aggregateddatas are considered to be valid one
	 */
	public long expirationClause() {
		return System.currentTimeMillis() - VALID_UNTIL_DURATION;
	}

	/**
	 * save the product in redis * @param result
	 */
	private void saveToRedis(Product result) {
//		executor.submit(() -> {
//			redisRepository.save(result);
//		});
	}

	public IndexationQueue<ProductWrite> getFullProductQueue() {
		return fullProductQueue;
	}

	/**
	 * @return the documents refused by Elasticsearch in the bulks of the full indexation queue, counted since the
	 *         start (GOU-4535)
	 */
	public IndexationRejections getFullIndexationRejections() {
		return fullIndexationRejections;
	}

	public IndexationQueue<ProductPartialUpdateHolder> getPartialProductQueue() {
		return partialProductQueue;
	}

	/**
	 * Deletes a product by id, from the global index and its vertical index.
	 *
	 * @param p the product to delete
	 */
	public void delete(Product p) {
		indexWriter.delete(p, currentIndex());
	}

	/**
	 * Removes from the index of a vertical the products that left it, after its batch (ADR 0026).
	 *
	 * @param verticalId the vertical batched
	 * @return the counts, null when the vertical has no index
	 */
	public ProductIndexWriter.Reconciliation reconcileVerticalIndex(String verticalId) {
		return indexWriter.reconcile(verticalId, currentIndex());
	}

	/**
	 * Makes the products written so far visible to the searches at once, instead of at the next {@code refresh_interval}
	 * (80 s): in the global index, where a batch loads all its products from, with or without vertical, and in the index
	 * of the vertical when it has one (ADR 0026).
	 *
	 * @param verticalId the vertical just written
	 */
	public void refreshVertical(String verticalId) {
		elasticsearchOperations.indexOps(currentIndex()).refresh();
		if (indexWriter.writesVertical(verticalId)) {
			elasticsearchOperations.indexOps(IndexCoordinates.of(ProductIndexWriter.verticalIndex(verticalId))).refresh();
		}
	}

	/**
	 * @return the writer of the global and vertical indexes (ADR 0026)
	 */
	public ProductIndexWriter getIndexWriter() {
		return indexWriter;
	}

	public ElasticsearchOperations getElasticsearchOperations() {
		return elasticsearchOperations;
	}





        @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
        public ScoreRange getScoreRange(String scoreName, String verticalId, int sampleSize) {
                // Use aggregation for accurate min/max instead of random sampling
                String fieldPath = "scores." + scoreName + ".value";
                org.open4goods.model.rating.Cardinality cardinality = scoreCardinalityForField(scoreName, verticalId, fieldPath);

                if (cardinality == null) {
                        logger.debug("No cardinality data for score {} in vertical {}, using default range", scoreName, verticalId);
                        return new ScoreRange(0.0, 5.0); // Default fallback
                }

                double min = cardinality.getMin();
                double max = cardinality.getMax();

                // Validate the range
                if (min >= max || Double.isNaN(min) || Double.isNaN(max) || Double.isInfinite(min) || Double.isInfinite(max)) {
                        logger.warn("Invalid score range for {} in {}: min={}, max={}", scoreName, verticalId, min, max);
                        return new ScoreRange(0.0, 5.0);
                }

                logger.debug("Score range for {} in {}: min={}, max={}", scoreName, verticalId, min, max);
                return new ScoreRange(min, max);
        }

}
