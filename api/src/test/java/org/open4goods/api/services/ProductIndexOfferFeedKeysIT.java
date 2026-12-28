package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.StringReader;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.ProductIndexMappingRunner.Action;
import org.open4goods.api.services.productindex.GlobalReindexService;
import org.open4goods.api.services.productindex.VerticalIndexCopier;
import org.open4goods.api.services.productindex.VerticalIndexManager;
import org.open4goods.api.services.productindex.VerticalIndexMappingFactory;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.MarketPriceFields;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductPartialUpdateField;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.workers.IndexationRejections;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.springframework.mock.env.MockEnvironment;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.mapping.KeywordProperty;
import co.elastic.clients.elasticsearch._types.mapping.Property;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;

/**
 * GOU-4802: {@code price.offerFeedKeys} against a real Elasticsearch, in the global products index and in a vertical
 * index (ADR 0026), both made by the api startup code ({@link ProductIndexMappingRunner},
 * {@link VerticalIndexManager}) from the production {@code product-mappings.json}:
 * <ul>
 * <li>on new indexes, the field is a searchable {@code keyword}, and {@code price.minPrice.feedKey} a stored one;</li>
 * <li>on indexes made before GOU-4802 (the production mapping without these two fields), every product is refused by
 * the {@code strict} mapping, even one without feed key (its empty list is written), then the next api startup adds
 * them by {@code PUT _mapping}, without reindexing nor rebuilding the vertical index;</li>
 * <li>a product written by a full save (Spring Data converter) and one given its offers by the partial price update
 * of the aggregation (Jackson) are found by a {@code term} query on the key of their feed, in both indexes;</li>
 * <li>during a clean reindex, the new global index created by an earlier startup refuses the double writes until the
 * api restarts, whose {@link GlobalReindexService} puts the lean mapping on it; a refused put does not prevent the
 * alias {@value ProductIndexWriter#NEXT_GLOBAL_ALIAS}.</li>
 * <li>GOU-4803: the offers kept apart for another feed of their datasource name ({@code price.feedOffers}) are stored
 * without being indexed, their feed keys found through {@code price.offerFeedKeys}; an index made before gets the
 * field at the next api startup.</li>
 * <li>GOU-4896: the stock state of the best offer ({@code price.minPrice.stockStatus}) is searchable; a product indexed
 * before is read with none, and an index made before gets the field at the next api startup.</li>
 * <li>GOU-4375: the prices of a market other than France ({@code price.markets}) are searchable under that market only;
 * an index made before gets the field at the next api startup.</li>
 * <li>GOU-5438: the last pass of an offer read outside a feed pass is stored with the offers only, without any new
 * mapping.</li>
 * </ul>
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl api -am -Dit.test=ProductIndexOfferFeedKeysIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class ProductIndexOfferFeedKeysIT {

    private static final String VERTICAL = "it-tv";

    /** New global index of a clean reindex */
    private static final String NEW = "products-it-next";

    private static final String SECRET = "0123456789abcdef";

    /** Two feeds of one datasource configuration, their URLs carrying an API key. */
    private static final String FEED_A = FeedKeys.of("darty.com.yml",
            "https://productdata.awin.com/datafeed/download/apikey/" + SECRET + "/fid/1/format/csv");
    private static final String FEED_B = FeedKeys.of("darty.com.yml",
            "https://productdata.awin.com/datafeed/download/apikey/" + SECRET + "/fid/2/format/csv");
    private static final String FEED_C = FeedKeys.of("fnac.com.yml", "https://feeds.example.org/fnac.csv?token=" + SECRET);
    /** Another feed giving fnac.com, through a network. */
    private static final String FEED_D = FeedKeys.of("fnac-awin.yml",
            "https://productdata.awin.com/datafeed/download/apikey/" + SECRET + "/fid/3/format/csv");

    static ElasticsearchClient client;
    static ElasticsearchOperations operations;

    private final VerticalIndexCopier noCopy = (vertical, index, since) -> {
    };

    @BeforeAll
    static void connect() {
        ClientConfiguration configuration = ClientConfiguration.builder()
                .connectedTo(SharedElasticsearchContainer.httpHostAddress()).build();
        // Jackson writes the partial updates (JsonData), as the Spring Boot client does
        client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(configuration), null,
                new Jackson3JsonpMapper());
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        // The concrete index, which the runner creates (an absent alias is a failed attempt)
        mappingContext.setEnvironment(new MockEnvironment().withProperty(Product.INDEX_NAME_PROPERTY,
                Product.DEFAULT_REPO));
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
    }

    @AfterEach
    void deleteIndexes() throws IOException {
        List<String> indexes = new ArrayList<>(client.indices()
                .get(g -> g.index(Product.DEFAULT_REPO, VerticalIndexManager.ALIAS_PREFIX + "*", NEW,
                        ProductIndexWriter.REPLAY_INDEX)
                        .allowNoIndices(true).ignoreUnavailable(true))
                .indices().keySet());
        if (!indexes.isEmpty()) {
            client.indices().delete(d -> d.index(indexes));
        }
    }

    @Test
    void newIndexesMapTheFeedKeysOfTheOffers() throws IOException {
        assertThat(runner().applyMapping()).contains(Action.CREATED);
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.CREATED);

        assertSearchableKeyword(Product.DEFAULT_REPO);
        assertSearchableKeyword(concreteIndex(VerticalIndexManager.alias(VERTICAL)));
    }

    @Test
    void existingIndexesGetTheFieldAtStartupAndFindTheProductsOfAFeed() throws IOException {
        // Indexes as before GOU-4802: the production mappings without the two fields
        IndexOperations global = operations.indexOps(Product.class);
        global.create(global.createSettings(), withoutFeedKeys(global.createMapping()));
        VerticalIndexMappingFactory before = new VerticalIndexMappingFactory() {
            @Override
            public Document mapping(VerticalConfig vertical) {
                return withoutFeedKeys(super.mapping(vertical));
            }
        };
        assertThat(verticalManager(before).apply(vertical())).isEqualTo(VerticalIndexManager.Action.CREATED);
        String verticalIndex = concreteIndex(VerticalIndexManager.alias(VERTICAL));
        Product fromFeeds = product(1L, prices(offer("darty.com", 499.0, FEED_A), offer("darty.com", 489.0, FEED_B),
                offer("boulanger.com", 509.0, null)));
        // The strict root refuses the field until the api has put the mapping: deploy the api first
        assertThatThrownBy(() -> operations.save(fromFeeds)).hasMessageContaining("strict_dynamic_mapping_exception")
                .hasMessageMatching("(?s).*dynamic introduction of \\[(feedKey|offerFeedKeys)\\] within \\[price.*");
        // So is a product without any feed key, its empty list included, by a full write and by a partial update
        assertThatThrownBy(() -> operations.save(product(4L, prices(offer("ldlc.com", 999.0, null)))))
                .hasMessageContaining("dynamic introduction of [offerFeedKeys] within [price]");
        client.index(i -> i.index(Product.DEFAULT_REPO).id("5").withJson(new StringReader("{\"id\": 5}")));
        ProductPartialUpdateHolder withoutFeed = new ProductPartialUpdateHolder(5L, null);
        withoutFeed.addChange(ProductPartialUpdateField.PRICE, prices(offer("ldlc.com", 999.0, null)));
        assertThatThrownBy(() -> new ProductRepository(operations, List.of(VERTICAL))
                .bulkUpdateDocument(List.of(withoutFeed)))
                .hasMessageContaining("dynamic introduction of [offerFeedKeys] within [price]");

        // Next api startup: the field is added to both live indexes, no new vertical index
        assertThat(runner().applyMapping()).contains(Action.MAPPING_UPDATED);
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.MAPPING_UPDATED);
        assertThat(concreteIndex(VerticalIndexManager.alias(VERTICAL))).isEqualTo(verticalIndex);
        assertSearchableKeyword(Product.DEFAULT_REPO);
        assertSearchableKeyword(verticalIndex);

        // Full write (Spring Data converter) to both indexes, then the partial price update of the aggregation (Jackson)
        ProductRepository repository = new ProductRepository(operations, List.of(VERTICAL));
        Product updated = product(2L, prices());
        repository.store(List.of(fromFeeds, updated, product(3L, prices(offer("ldlc.com", 999.0, null)))));
        ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(updated.getId(), VERTICAL);
        partial.addChange(ProductPartialUpdateField.LAST_CHANGE, System.currentTimeMillis());
        AggregatedPrices fnac = prices(offer("fnac.com", 519.0, FEED_C));
        partial.addChange(ProductPartialUpdateField.PRICE, fnac);
        partial.addChange(ProductPartialUpdateField.OFFERS_COUNT, 1);
        repository.bulkUpdateDocument(List.of(partial));
        client.indices().refresh(r -> r.index(Product.DEFAULT_REPO, verticalIndex));

        for (String index : List.of(Product.DEFAULT_REPO, VerticalIndexManager.alias(VERTICAL))) {
            assertThat(idsWithFeed(index, FEED_A)).as(index).containsExactly("1");
            assertThat(idsWithFeed(index, FEED_B)).as(index).containsExactly("1");
            assertThat(idsWithFeed(index, FEED_C)).as(index).containsExactly("2");
            assertThat(idsWithFeed(index, FeedKeys.of("other.yml", "https://feeds.example.org/fnac.csv"))).isEmpty();
        }
        Product read = operations.get("1", Product.class);
        assertThat(read.getPrice().getOfferFeedKeys()).containsExactlyInAnyOrder(FEED_A, FEED_B);
        assertThat(read.getPrice().getMinPrice().getFeedKey()).isEqualTo(FEED_B);
        assertThat(read.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey)
                .containsExactlyInAnyOrder(FEED_A, FEED_B, null);
        assertThat(operations.get("2", Product.class).getPrice().getMinPrice().getFeedKey()).isEqualTo(FEED_C);
        assertThat(operations.get("3", Product.class).getPrice().getOfferFeedKeys()).isEmpty();
        assertThat(List.of(FEED_A, FEED_B, FEED_C)).allSatisfy(key -> assertThat(key).doesNotContain(SECRET));
    }

    @Test
    void theOffersOfTheOtherFeedsOfANameAreStoredWithoutBeingIndexed() throws IOException {
        // Indexes as before GOU-4803: the production mappings without price.feedOffers
        IndexOperations global = operations.indexOps(Product.class);
        global.create(global.createSettings(), withoutFeedOffers(global.createMapping()));
        VerticalIndexMappingFactory before = new VerticalIndexMappingFactory() {
            @Override
            public Document mapping(VerticalConfig vertical) {
                return withoutFeedOffers(super.mapping(vertical));
            }
        };
        assertThat(verticalManager(before).apply(vertical())).isEqualTo(VerticalIndexManager.Action.CREATED);
        String verticalIndex = concreteIndex(VerticalIndexManager.alias(VERTICAL));
        // darty.com given by two feeds: the cheapest offer shown, the other one kept apart
        AggregatedPrices darty = prices(offer("darty.com", 489.0, FEED_B));
        darty.getFeedOffers().add(offer("darty.com", 499.0, FEED_A));
        darty.refreshDatasources();
        assertThatThrownBy(() -> operations.save(product(1L, darty)))
                .hasMessageContaining("dynamic introduction of [feedOffers] within [price]");

        // Next api startup: the field is added to both live indexes
        assertThat(runner().applyMapping()).contains(Action.MAPPING_UPDATED);
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.MAPPING_UPDATED);

        // Full write, then the partial price update of the aggregation
        ProductRepository repository = new ProductRepository(operations, List.of(VERTICAL));
        repository.store(List.of(product(1L, darty), product(2L, prices())));
        AggregatedPrices fnac = prices(offer("fnac.com", 519.0, FEED_C));
        fnac.getFeedOffers().add(offer("fnac.com", 529.0, FEED_D));
        fnac.refreshDatasources();
        ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(2L, VERTICAL);
        partial.addChange(ProductPartialUpdateField.LAST_CHANGE, System.currentTimeMillis());
        partial.addChange(ProductPartialUpdateField.PRICE, fnac);
        repository.bulkUpdateDocument(List.of(partial));
        client.indices().refresh(r -> r.index(Product.DEFAULT_REPO, verticalIndex));

        for (String index : List.of(Product.DEFAULT_REPO, VerticalIndexManager.alias(VERTICAL))) {
            assertThat(idsWithFeed(index, FEED_A)).as(index).containsExactly("1");
            assertThat(idsWithFeed(index, FEED_D)).as(index).containsExactly("2");
            assertThat(client.search(s -> s.index(index).query(q -> q.term(t -> t.field("price.feedOffers.feedKey")
                    .value(FEED_A))), Map.class).hits().hits()).as(index + ": not indexed").isEmpty();
        }
        for (String index : List.of(Product.DEFAULT_REPO, verticalIndex)) {
            Property feedOffers = client.indices().getMapping(m -> m.index(index)).get(index).mappings().properties()
                    .get("price").object().properties().get("feedOffers");
            assertThat(feedOffers.object().enabled()).as(index).isFalse();
        }
        Product read = operations.get("1", Product.class);
        assertThat(read.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_B);
        assertThat(read.getPrice().getFeedOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_A);
        assertThat(operations.get("2", Product.class).getPrice().getFeedOffers()).extracting(AggregatedPrice::getFeedKey)
                .containsExactly(FEED_D);
    }

    @Test
    void theStockStateOfTheBestOfferIsSearchable() throws IOException {
        // Indexes as before GOU-4896: the production mappings without price.minPrice.stockStatus
        IndexOperations global = operations.indexOps(Product.class);
        global.create(global.createSettings(), withoutStockStatus(global.createMapping()));
        VerticalIndexMappingFactory before = new VerticalIndexMappingFactory() {
            @Override
            public Document mapping(VerticalConfig vertical) {
                return withoutStockStatus(super.mapping(vertical));
            }
        };
        assertThat(verticalManager(before).apply(vertical())).isEqualTo(VerticalIndexManager.Action.CREATED);
        // A product indexed before: its offer has no stock state, it is written and read as before
        ProductRepository repository = new ProductRepository(operations, List.of(VERTICAL));
        repository.store(List.of(product(1L, prices(offer("darty.com", 499.0, FEED_A)))));
        AggregatedPrice unknown = offer("fnac.com", 519.0, FEED_C);
        unknown.setStockStatus(InStock.UNKNOWN);
        assertThatThrownBy(() -> operations.save(product(2L, prices(unknown))))
                .hasMessageContaining("dynamic introduction of [stockStatus] within [price.minPrice]");

        // Next api startup: the field is added to both live indexes
        assertThat(runner().applyMapping()).contains(Action.MAPPING_UPDATED);
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.MAPPING_UPDATED);

        // Full write, then the partial price update of the aggregation
        repository.store(List.of(product(2L, prices(unknown)), product(3L, prices())));
        AggregatedPrice inStock = offer("ldlc.com", 529.0, null);
        inStock.setStockStatus(InStock.INSTOCK);
        ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(3L, VERTICAL);
        partial.addChange(ProductPartialUpdateField.LAST_CHANGE, System.currentTimeMillis());
        partial.addChange(ProductPartialUpdateField.PRICE, prices(inStock));
        // GOU-5306: the presumed stock needs no other mapping
        AggregatedPrice presumed = offer("darty.com", 539.0, FEED_A);
        presumed.setStockStatus(InStock.PRESUMED);
        repository.store(List.of(product(4L, prices())));
        ProductPartialUpdateHolder partialPresumed = new ProductPartialUpdateHolder(4L, VERTICAL);
        partialPresumed.addChange(ProductPartialUpdateField.LAST_CHANGE, System.currentTimeMillis());
        partialPresumed.addChange(ProductPartialUpdateField.PRICE, prices(presumed));
        repository.bulkUpdateDocument(List.of(partial, partialPresumed));
        String verticalAlias = VerticalIndexManager.alias(VERTICAL);
        client.indices().refresh(r -> r.index(Product.DEFAULT_REPO, verticalAlias));

        for (String index : List.of(Product.DEFAULT_REPO, verticalAlias)) {
            assertThat(idsWith(index, "price.minPrice.stockStatus", "UNKNOWN")).as(index).containsExactly("2");
            assertThat(idsWith(index, "price.minPrice.stockStatus", "INSTOCK")).as(index).containsExactly("3");
            assertThat(idsWith(index, "price.minPrice.stockStatus", "PRESUMED")).as(index).containsExactly("4");
        }
        assertThat(operations.get("1", Product.class).getPrice().getMinPrice().getStockStatus()).isNull();
        assertThat(operations.get("1", Product.class).getPrice().getOffers()).extracting(AggregatedPrice::getStockStatus)
                .containsOnlyNulls();
        assertThat(operations.get("2", Product.class).getPrice().getOffers()).extracting(AggregatedPrice::getStockStatus)
                .containsExactly(InStock.UNKNOWN);
        assertThat(operations.get("3", Product.class).getPrice().getMinPrice().getStockStatus())
                .isEqualTo(InStock.INSTOCK);
    }

    /** GOU-4370: the market of the offers is stored, and a product indexed before reads as France. */
    @Test
    void theMarketOfTheOffersIsStoredAndMissingReadsAsFrance() throws IOException {
        // Indexes as before GOU-4370: the production mappings without price.minPrice.market
        IndexOperations global = operations.indexOps(Product.class);
        global.create(global.createSettings(), withoutMarket(global.createMapping()));
        VerticalIndexMappingFactory before = new VerticalIndexMappingFactory() {
            @Override
            public Document mapping(VerticalConfig vertical) {
                return withoutMarket(super.mapping(vertical));
            }
        };
        assertThat(verticalManager(before).apply(vertical())).isEqualTo(VerticalIndexManager.Action.CREATED);
        String offerBefore = "{\"datasourceName\": \"darty.com\", \"price\": 499.0, \"currency\": \"EUR\"}";
        client.index(i -> i.index(Product.DEFAULT_REPO).id("1").withJson(new StringReader(
                "{\"id\": 1, \"price\": {\"minPrice\": " + offerBefore + ", \"offers\": [" + offerBefore + "]}}")));
        AggregatedPrice austrian = offer("mediamarkt.at", 519.0, FEED_C);
        austrian.setMarket(Market.AT);
        // Deploy the api first: until it has put the mapping, every write of a best offer is refused
        assertThatThrownBy(() -> operations.save(product(2L, prices(austrian))))
                .hasMessageContaining("dynamic introduction of [market] within [price.minPrice]");

        // Next api startup: the field is added to both live indexes
        assertThat(runner().applyMapping()).contains(Action.MAPPING_UPDATED);
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.MAPPING_UPDATED);

        // Full write, then the partial price update of the aggregation
        ProductRepository repository = new ProductRepository(operations, List.of(VERTICAL));
        repository.store(List.of(product(2L, prices(austrian)), product(3L, prices())));
        ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(3L, VERTICAL);
        partial.addChange(ProductPartialUpdateField.LAST_CHANGE, System.currentTimeMillis());
        partial.addChange(ProductPartialUpdateField.PRICE, prices(austrian));
        repository.bulkUpdateDocument(List.of(partial));

        for (String index : List.of(Product.DEFAULT_REPO, concreteIndex(VerticalIndexManager.alias(VERTICAL)))) {
            Property market = client.indices().getMapping(m -> m.index(index)).get(index).mappings().properties()
                    .get("price").object().properties().get("minPrice").object().properties().get("market");
            assertThat(market.keyword().index()).as(index).isFalse();
        }
        for (String id : List.of("2", "3")) {
            AggregatedPrices read = operations.get(id, Product.class).getPrice();
            assertThat(read.getMinPrice().getMarket()).as(id).isEqualTo(Market.AT);
            assertThat(read.getOffers()).as(id).extracting(AggregatedPrice::getMarket).containsExactly(Market.AT);
        }
        AggregatedPrices readBefore = operations.get("1", Product.class).getPrice();
        assertThat(readBefore.getMinPrice().getMarket()).isEqualTo(Market.FR);
        assertThat(readBefore.getOffers()).extracting(AggregatedPrice::getMarket).containsExactly(Market.FR);
    }

    /**
     * GOU-5438: the last pass of an offer read outside a pass is stored with the offers of the product and with those of
     * its other feeds, by a full write and by a partial update, without any new mapping: the best offer goes without it.
     * An offer indexed before has none.
     */
    @Test
    void theLastPassOfAnOfferReadAgainIsStoredWithoutANewMapping() throws IOException {
        assertThat(runner().applyMapping()).contains(Action.CREATED);
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.CREATED);
        String verticalIndex = concreteIndex(VerticalIndexManager.alias(VERTICAL));
        long lastPass = 1_766_000_000_000L;
        AggregatedPrice readAgain = offer("darty.com", 489.0, FEED_A);
        readAgain.setLastPassSeenAt(lastPass);
        AggregatedPrice otherFeed = offer("darty.com", 499.0, FEED_B);
        otherFeed.setLastPassSeenAt(lastPass);
        AggregatedPrices darty = prices(readAgain);
        darty.getFeedOffers().add(otherFeed);
        ProductRepository repository = new ProductRepository(operations, List.of(VERTICAL));

        repository.store(List.of(product(1L, darty), product(2L, prices()), product(3L, prices(offer("fnac.com", 519.0, FEED_C)))));
        ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(2L, VERTICAL);
        partial.addChange(ProductPartialUpdateField.LAST_CHANGE, System.currentTimeMillis());
        partial.addChange(ProductPartialUpdateField.PRICE, darty);
        repository.bulkUpdateDocument(List.of(partial));
        client.indices().refresh(r -> r.index(Product.DEFAULT_REPO, verticalIndex));

        for (String index : List.of(Product.DEFAULT_REPO, verticalIndex)) {
            assertThat(client.indices().getMapping(m -> m.index(index)).toString()).doesNotContain("lastPassSeenAt");
            for (String id : List.of("1", "2")) {
                Map<?, ?> source = client.get(g -> g.index(index).id(id), Map.class).source();
                Map<?, ?> price = (Map<?, ?>) source.get("price");
                assertThat(((Map<?, ?>) price.get("minPrice")).get("price")).as(index + " " + id).isEqualTo(489.0);
                assertThat(((Map<?, ?>) price.get("minPrice")).containsKey("lastPassSeenAt")).as(index + " " + id).isFalse();
            }
        }
        for (String id : List.of("1", "2")) {
            AggregatedPrices read = operations.get(id, Product.class).getPrice();
            assertThat(read.getOffers()).as(id).extracting(AggregatedPrice::getLastPassSeenAt).containsExactly(lastPass);
            assertThat(read.getFeedOffers()).as(id).extracting(AggregatedPrice::getLastPassSeenAt).containsExactly(lastPass);
            assertThat(read.getMinPrice().getFeedKey()).as(id).isEqualTo(FEED_A);
        }
        Map<?, ?> before = client.get(g -> g.index(Product.DEFAULT_REPO).id("3"), Map.class).source();
        assertThat(before.toString()).as("as indexed before").contains("fnac.com").doesNotContain("lastPassSeenAt");
        assertThat(operations.get("3", Product.class).getPrice().getOffers())
                .extracting(AggregatedPrice::getLastPassSeenAt).containsOnlyNulls();
    }

    /** GOU-5190: the import date of the offers is stored, and a product indexed before has none. */
    @Test
    void theImportDateOfTheOffersIsStored() throws IOException {
        // Indexes as before GOU-5190: the production mappings without price.minPrice.importedAt
        IndexOperations global = operations.indexOps(Product.class);
        global.create(global.createSettings(), withoutImportedAt(global.createMapping()));
        VerticalIndexMappingFactory before = new VerticalIndexMappingFactory() {
            @Override
            public Document mapping(VerticalConfig vertical) {
                return withoutImportedAt(super.mapping(vertical));
            }
        };
        assertThat(verticalManager(before).apply(vertical())).isEqualTo(VerticalIndexManager.Action.CREATED);
        ProductRepository repository = new ProductRepository(operations, List.of(VERTICAL));
        repository.store(List.of(product(1L, prices(offer("fnac.com", 499.0, FEED_C)))));
        long importedAt = 1_766_000_000_000L;
        AggregatedPrice awin = offer("darty.com", 519.0, FEED_A);
        awin.setImportedAt(importedAt);
        // Deploy the api first: until it has put the mapping, every write of a best offer with an import date is refused
        assertThatThrownBy(() -> operations.save(product(2L, prices(awin))))
                .hasMessageContaining("dynamic introduction of [importedAt] within [price.minPrice]");

        // Next api startup: the field is added to both live indexes
        assertThat(runner().applyMapping()).contains(Action.MAPPING_UPDATED);
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.MAPPING_UPDATED);

        // Full write, then the partial price update of the aggregation
        repository.store(List.of(product(2L, prices(awin)), product(3L, prices())));
        ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(3L, VERTICAL);
        partial.addChange(ProductPartialUpdateField.LAST_CHANGE, System.currentTimeMillis());
        partial.addChange(ProductPartialUpdateField.PRICE, prices(awin));
        repository.bulkUpdateDocument(List.of(partial));

        for (String index : List.of(Product.DEFAULT_REPO, concreteIndex(VerticalIndexManager.alias(VERTICAL)))) {
            Property field = client.indices().getMapping(m -> m.index(index)).get(index).mappings().properties()
                    .get("price").object().properties().get("minPrice").object().properties().get("importedAt");
            assertThat(field.date().index()).as(index).isFalse();
        }
        for (String id : List.of("2", "3")) {
            AggregatedPrices read = operations.get(id, Product.class).getPrice();
            assertThat(read.getMinPrice().getImportedAt()).as(id).isEqualTo(importedAt);
            assertThat(read.getMinPrice().getTimeStamp()).as(id).isEqualTo(awin.getTimeStamp());
            assertThat(read.getOffers()).as(id).extracting(AggregatedPrice::getImportedAt).containsExactly(importedAt);
        }
        AggregatedPrices readBefore = operations.get("1", Product.class).getPrice();
        assertThat(readBefore.getMinPrice().getImportedAt()).isNull();
        assertThat(readBefore.getOffers()).extracting(AggregatedPrice::getImportedAt).containsOnlyNulls();
    }

    /** GOU-4375: the prices of another market are written under price.markets, searchable there only. */
    @Test
    void thePricesOfAnotherMarketAreSearchableUnderTheirMarket() throws IOException {
        // Indexes as before GOU-4375: the production mappings without price.markets
        IndexOperations global = operations.indexOps(Product.class);
        global.create(global.createSettings(), withoutMarkets(global.createMapping()));
        VerticalIndexMappingFactory before = new VerticalIndexMappingFactory() {
            @Override
            public Document mapping(VerticalConfig vertical) {
                return withoutMarkets(super.mapping(vertical));
            }
        };
        assertThat(verticalManager(before).apply(vertical())).isEqualTo(VerticalIndexManager.Action.CREATED);
        // A product sold in France only has nothing new to write: accepted whatever the mapping
        operations.save(product(1L, prices(offer("darty.com", 499.0, FEED_A))));
        assertThatThrownBy(() -> operations.save(soldInAustria(2L)))
                .hasMessageContaining("dynamic introduction of [markets] within [price]");

        // Next api startup: the field is added to both live indexes
        assertThat(runner().applyMapping()).contains(Action.MAPPING_UPDATED);
        assertThat(verticalManager(new VerticalIndexMappingFactory()).apply(vertical()))
                .isEqualTo(VerticalIndexManager.Action.MAPPING_UPDATED);

        // Full write, then the partial price update of the aggregation
        ProductRepository repository = new ProductRepository(operations, List.of(VERTICAL));
        repository.store(List.of(product(1L, prices(offer("darty.com", 499.0, FEED_A))), soldInAustria(2L),
                product(3L, prices())));
        ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(3L, VERTICAL);
        partial.addChange(ProductPartialUpdateField.LAST_CHANGE, System.currentTimeMillis());
        partial.addChange(ProductPartialUpdateField.PRICE, soldInAustria(3L).getPrice());
        partial.addChange(ProductPartialUpdateField.OFFERS_COUNT, 0);
        repository.bulkUpdateDocument(List.of(partial));
        String verticalAlias = VerticalIndexManager.alias(VERTICAL);
        client.indices().refresh(r -> r.index(Product.DEFAULT_REPO, verticalAlias));

        for (String index : List.of(Product.DEFAULT_REPO, verticalAlias)) {
            for (Map.Entry<String, String> field : Map.of(MarketPriceFields.OFFERS_COUNT, "1",
                    MarketPriceFields.CONDITIONS, "NEW", MarketPriceFields.MIN_PRICE, "459.0",
                    MarketPriceFields.MIN_PRICE_CONDITION, "NEW").entrySet()) {
                assertThat(idsWith(index, MarketPriceFields.path(Market.AT, field.getKey()), field.getValue()))
                        .as(index + " " + field.getKey()).containsExactly("2", "3");
            }
            assertThat(client.search(s -> s.index(index).query(q -> q.exists(e -> e.field(
                    MarketPriceFields.path(Market.AT, MarketPriceFields.MIN_PRICE_TIMESTAMP)))), Map.class).hits().hits()).hasSize(2);
            // Never among the French prices
            assertThat(idsWith(index, MarketPriceFields.path(Market.FR, MarketPriceFields.OFFERS_COUNT), "1")).as(index)
                    .containsExactly("1");
            assertThat(idsWithFeed(index, FEED_C)).as(index).containsExactly("2", "3");
        }
        for (String id : List.of("2", "3")) {
            Product read = operations.get(id, Product.class);
            assertThat(read.getPrice().getOffers()).as(id).isEmpty();
            assertThat(read.offersCount(Market.FR)).as(id).isZero();
            assertThat(read.offersCount(Market.AT)).as(id).isEqualTo(1);
            AggregatedPrices austrian = read.getPrice().forMarket(Market.AT);
            assertThat(austrian.getMinPrice().getDatasourceName()).as(id).isEqualTo("mediamarkt.at");
            assertThat(austrian.getNewPricehistory()).as(id).extracting(PriceHistory::getPrice).containsExactly(459.0);
        }
        Map<?, ?> french = (Map<?, ?>) client.get(g -> g.index(Product.DEFAULT_REPO).id("1"), Map.class).source()
                .get("price");
        assertThat(french.containsKey("markets")).as("written only when the product has another market").isFalse();
    }

    /**
     * GOU-5237: the offer of a second market is written on the live mapping, which has none of its own fields: they are
     * in the prices of that market only, never in the French ones, whose strict mapping would refuse them.
     */
    @Test
    void theOfferOfASecondMarketIsWrittenWithoutANewMapping() throws IOException {
        IndexOperations global = operations.indexOps(Product.class);
        global.create();
        AggregatedPrice french = offer("cdiscount.com", 299.0, FEED_A);
        Product product = product(1L, prices(french));
        AggregatedPrice belgian = french.forSecondMarket(new SecondMarket(Market.BE, Set.of(VERTICAL)));
        belgian.setLanguage("nl");
        product.getPrice().addOffer(belgian);
        product.getPrice().forMarketToUpdate(Market.BE).setMinPrice(belgian);
        product.setOffersCount(Market.BE, 1);

        operations.save(product);
        client.indices().refresh(r -> r.index(Product.DEFAULT_REPO));

        assertThat(idsWith(Product.DEFAULT_REPO, MarketPriceFields.path(Market.BE, MarketPriceFields.OFFERS_COUNT), "1"))
                .containsExactly("1");
        AggregatedPrices read = operations.get("1", Product.class).getPrice();
        for (AggregatedPrice offer : List.of(read.forMarket(Market.BE).getMinPrice(),
                read.forMarket(Market.BE).getOffers().iterator().next())) {
            assertThat(offer.getHomeMarket()).isEqualTo(Market.FR);
            assertThat(offer.getDeclaredVerticals()).containsExactly(VERTICAL);
            assertThat(offer.getLanguage()).isEqualTo("nl");
        }
        Map<?, ?> source = client.get(g -> g.index(Product.DEFAULT_REPO).id("1"), Map.class).source();
        assertThat(((Map<?, ?>) ((Map<?, ?>) source.get("price")).get("minPrice")).keySet().stream().map(String::valueOf))
                .doesNotContain("homeMarket", "declaredVerticals", "language");
    }

    @Test
    void aRestartDuringACleanReindexPutsTheFieldsOnTheNewIndex() throws IOException {
        // The global index of this release, and the new index made by a startup before it (lean, without the fields)
        assertThat(runner().applyMapping()).contains(Action.CREATED);
        createNewIndex(withoutFeedKeys(leanMapping()));
        client.indices().putAlias(a -> a.index(NEW).name(ProductIndexWriter.NEXT_GLOBAL_ALIAS));
        IndexationRejections rejections = new IndexationRejections();
        ProductIndexWriter writer = new ProductIndexWriter(operations, List.of(), rejections, true);
        IndexCoordinates global = IndexCoordinates.of(Product.DEFAULT_REPO);

        // Until the restart, the new index refuses the double write, the global index keeps it
        writer.index(product(1L, prices(offer("darty.com", 499.0, FEED_A))), global);
        assertThat(rejections.snapshot().total()).isEqualTo(1);
        assertThat(exists(Product.DEFAULT_REPO, 1L)).isTrue();
        assertThat(exists(NEW, 1L)).isFalse();

        // Restart: the lean mapping is put on the new index, which stays lean
        GlobalReindexService service = reindexService();
        service.createTarget();
        assertThat(GlobalReindexService.isLean(operations.indexOps(IndexCoordinates.of(NEW)).getMapping())).isTrue();
        assertSearchableKeyword(NEW);

        // Recovery of the refused write (runbook): its id, read in the ERROR line, recorded by hand, then replayed
        client.index(i -> i.index(ProductIndexWriter.REPLAY_INDEX).id("1")
                .document(Map.of("at", System.currentTimeMillis())));
        assertThat(service.replay()).isEqualTo(new GlobalReindexService.Replay(1, 0, 0));
        client.indices().refresh(r -> r.index(NEW));
        assertThat(idsWithFeed(NEW, FEED_A)).containsExactly("1");

        writer.index(product(2L, prices(offer("darty.com", 489.0, FEED_B), offer("boulanger.com", 509.0, null))),
                global);
        assertThat(rejections.snapshot().total()).as("no new refusal").isEqualTo(1);
        client.indices().refresh(r -> r.index(NEW));
        assertThat(idsWithFeed(NEW, FEED_B)).containsExactly("2");
        assertThat(idsWithFeed(ProductIndexWriter.NEXT_GLOBAL_ALIAS, FEED_B)).containsExactly("2");
    }

    @Test
    void aMappingRefusedByTheNewIndexStillLetsTheRestartPutItsAlias() throws IOException {
        // A new index whose price.offerFeedKeys is a long: the lean mapping, a keyword there, is refused
        Document mapping = withoutFeedKeys(leanMapping());
        priceProperties(mapping).put("offerFeedKeys", Map.of("type", "long"));
        createNewIndex(mapping);

        reindexService().createTarget();

        assertThat(client.indices().getAlias(a -> a.name(ProductIndexWriter.NEXT_GLOBAL_ALIAS)).aliases())
                .containsOnlyKeys(NEW);
        assertThat(client.indices().exists(e -> e.index(ProductIndexWriter.REPLAY_INDEX)).value()).isTrue();
        assertThat(client.indices().getMapping(m -> m.index(NEW)).get(NEW).mappings().properties().get("price")
                .object().properties().get("offerFeedKeys").isLong()).as("left as it was").isTrue();
    }

    /** The startup of an api whose only vertical has its own index */
    private GlobalReindexService reindexService() {
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        when(verticals.getConfigsWithoutDefault()).thenReturn(List.of(vertical()));
        return new GlobalReindexService(operations, client, NEW, "", List.of(VERTICAL), verticals);
    }

    private ProductIndexMappingRunner runner() {
        return new ProductIndexMappingRunner(operations, client, Duration.ZERO);
    }

    private VerticalIndexManager verticalManager(VerticalIndexMappingFactory factory) {
        return new VerticalIndexManager(operations, mock(VerticalsConfigService.class), factory, noCopy, List.of(),
                Clock.systemUTC());
    }

    private static VerticalConfig vertical() {
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId(VERTICAL);
        return vertical;
    }

    /** The mapping without {@code price.offerFeedKeys} and {@code price.minPrice.feedKey}, as before GOU-4802. */
    @SuppressWarnings("unchecked")
    private static Document withoutFeedKeys(Document mapping) {
        Map<String, Object> priceProperties = priceProperties(mapping);
        assertThat(priceProperties.remove("offerFeedKeys")).isNotNull();
        Map<String, Object> minPrice = (Map<String, Object>) priceProperties.get("minPrice");
        assertThat(((Map<String, Object>) minPrice.get("properties")).remove("feedKey")).isNotNull();
        return mapping;
    }

    /** The mapping without {@code price.minPrice.stockStatus}, as before GOU-4896. */
    @SuppressWarnings("unchecked")
    private static Document withoutStockStatus(Document mapping) {
        Map<String, Object> minPrice = (Map<String, Object>) priceProperties(mapping).get("minPrice");
        assertThat(((Map<String, Object>) minPrice.get("properties")).remove("stockStatus")).isNotNull();
        return mapping;
    }

    /** The mapping without {@code price.minPrice.market}, as before GOU-4370. */
    @SuppressWarnings("unchecked")
    private static Document withoutMarket(Document mapping) {
        Map<String, Object> minPrice = (Map<String, Object>) priceProperties(mapping).get("minPrice");
        assertThat(((Map<String, Object>) minPrice.get("properties")).remove("market")).isNotNull();
        return mapping;
    }

    /** The mapping without {@code price.minPrice.importedAt}, as before GOU-5190. */
    @SuppressWarnings("unchecked")
    private static Document withoutImportedAt(Document mapping) {
        Map<String, Object> minPrice = (Map<String, Object>) priceProperties(mapping).get("minPrice");
        assertThat(((Map<String, Object>) minPrice.get("properties")).remove("importedAt")).isNotNull();
        return mapping;
    }

    /** The mapping without {@code price.markets}, as before GOU-4375. */
    private static Document withoutMarkets(Document mapping) {
        assertThat(priceProperties(mapping).remove("markets")).isNotNull();
        return mapping;
    }

    /** A product offered in Austria only, as the aggregation leaves it. */
    private static Product soldInAustria(long id) {
        AggregatedPrice offer = offer("mediamarkt.at", 459.0, FEED_C);
        offer.setMarket(Market.AT);
        Product product = product(id, prices());
        AggregatedPrices austrian = product.getPrice().forMarketToUpdate(Market.AT);
        austrian.getOffers().add(offer);
        austrian.setMinPrice(offer);
        austrian.getConditions().add(ProductCondition.NEW);
        austrian.getNewPricehistory().add(new PriceHistory(System.currentTimeMillis(), 459.0, "mediamarkt.at"));
        product.setOffersCount(Market.AT, 1);
        product.getPrice().refreshDatasources();
        return product;
    }

    /** The mapping without {@code price.feedOffers}, as before GOU-4803. */
    private static Document withoutFeedOffers(Document mapping) {
        assertThat(priceProperties(mapping).remove("feedOffers")).isNotNull();
        return mapping;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> priceProperties(Document mapping) {
        Map<String, Object> price = (Map<String, Object>) ((Map<String, Object>) mapping.get("properties")).get("price");
        return (Map<String, Object>) price.get("properties");
    }

    /** The lean mapping of a new global index (ADR 0026, section 6) */
    private static Document leanMapping() {
        return GlobalReindexService.leanMapping(operations.indexOps(Product.class).createMapping());
    }

    /** Creates {@link #NEW} as an earlier api startup did, with the given mapping */
    private static void createNewIndex(Document mapping) throws IOException {
        String settings = operations.indexOps(Product.class).createSettings().toJson();
        client.indices().create(r -> r.index(NEW).settings(s -> s.withJson(new StringReader(settings)))
                .mappings(m -> m.withJson(new StringReader(mapping.toJson()))));
    }

    private static boolean exists(String index, long id) throws IOException {
        return client.exists(e -> e.index(index).id(String.valueOf(id))).value();
    }

    /** @param index a concrete index */
    private static void assertSearchableKeyword(String index) throws IOException {
        Map<String, Property> price = client.indices().getMapping(m -> m.index(index)).get(index).mappings()
                .properties().get("price").object().properties();
        Property offerFeedKeys = price.get("offerFeedKeys");
        assertThat(offerFeedKeys).as(index).isNotNull();
        assertThat(offerFeedKeys.isKeyword()).as(index).isTrue();
        KeywordProperty keyword = offerFeedKeys.keyword();
        assertThat(keyword.index()).as(index).isNotEqualTo(Boolean.FALSE);
        Property minPriceFeedKey = price.get("minPrice").object().properties().get("feedKey");
        assertThat(minPriceFeedKey.isKeyword()).as(index).isTrue();
        assertThat(minPriceFeedKey.keyword().index()).as(index).isFalse();
    }

    private static List<String> idsWithFeed(String index, String feedKey) throws IOException {
        return idsWith(index, "price.offerFeedKeys", feedKey);
    }

    private static List<String> idsWith(String index, String field, String value) throws IOException {
        return client.search(s -> s.index(index).query(q -> q.term(t -> t.field(field).value(value))), Map.class).hits().hits().stream().map(hit -> hit.id()).sorted().toList();
    }

    private static String concreteIndex(String alias) throws IOException {
        return client.indices().getAlias(a -> a.name(alias)).aliases().keySet().iterator().next();
    }

    private static AggregatedPrice offer(String datasource, double price, String feedKey) {
        AggregatedPrice offer = new AggregatedPrice(price, Currency.EUR);
        offer.setTimeStamp(System.currentTimeMillis());
        offer.setDatasourceName(datasource);
        offer.setProductState(ProductCondition.NEW);
        offer.setFeedKey(feedKey);
        return offer;
    }

    /** The prices as the aggregation leaves them: the cheapest offer is the best one, the feed keys are listed. */
    private static AggregatedPrices prices(AggregatedPrice... offers) {
        AggregatedPrices prices = new AggregatedPrices();
        prices.setOffers(new HashSet<>(List.of(offers)));
        prices.setMinPrice(List.of(offers).stream().min(AggregatedPrice.DISPLAY_ORDER).orElse(null));
        prices.refreshDatasources();
        return prices;
    }

    private static Product product(long id, AggregatedPrices prices) {
        Product product = new Product(id);
        product.setVertical(VERTICAL);
        product.setLastChange(System.currentTimeMillis());
        product.setOffersCount(prices.getOffers().size());
        product.setPrice(prices);
        return product;
    }
}
