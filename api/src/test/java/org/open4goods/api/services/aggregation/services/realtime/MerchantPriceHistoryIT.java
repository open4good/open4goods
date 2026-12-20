package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-3211 against a real Elasticsearch with the production {@code product-mappings.json} ({@code dynamic: strict}):
 * a product is aggregated, indexed and read back once a day for three days. fnac.com, never the cheapest, changes
 * its price each day; the merchant history read back holds its three prices, enough for a usual price of fnac.com,
 * while the best price history keeps darty.com's price only. Run it with
 * {@code mvn -Pit verify -pl api -Dit.test=MerchantPriceHistoryIT -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false}
 * (rootless Docker required).
 */
@Testcontainers
class MerchantPriceHistoryIT {

    private static final long ID = 3_000_000_003_211L;
    private static final long DAY = Duration.ofDays(1).toMillis();

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ElasticsearchClient client;
    static ElasticsearchOperations operations;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
        operations.indexOps(Product.class).createWithMapping();
    }

    @Test
    void merchantThatIsNotTheCheapestGetsItsOwnPricesAfterThreeChanges() throws Exception {
        PriceAggregationService aggregation = new PriceAggregationService(LoggerFactory.getLogger(getClass()));
        long firstDay = System.currentTimeMillis() - 2 * DAY;
        double[] fnac = { 649.0, 629.0, 619.0 };

        for (int day = 0; day < fnac.length; day++) {
            long seenAt = firstDay + day * DAY;
            Product product = day == 0 ? newProduct()
                    : operations.get(String.valueOf(ID), Product.class, IndexCoordinates.of(Product.DEFAULT_REPO));
            product.getPrice().getOffers().add(offer("darty.com", 399.0, seenAt));
            product.getPrice().getOffers().add(offer("fnac.com", fnac[day], seenAt));

            aggregation.refreshPrices(product, seenAt);

            operations.save(product, IndexCoordinates.of(Product.DEFAULT_REPO));
            operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();
        }

        Product stored = operations.get(String.valueOf(ID), Product.class, IndexCoordinates.of(Product.DEFAULT_REPO));
        assertThat(stored.getPrice().getMinPrice().getDatasourceName()).isEqualTo("darty.com");
        assertThat(stored.getPrice().getNewMerchantPricehistory())
                .filteredOn(entry -> "fnac.com".equals(entry.datasourceName()))
                .extracting(PriceHistory::getPrice).containsExactly(649.0, 629.0, 619.0);
        assertThat(stored.getPrice().getNewMerchantPricehistory())
                .filteredOn(entry -> "darty.com".equals(entry.datasourceName()))
                .extracting(PriceHistory::getPrice).containsExactly(399.0);
        assertThat(stored.getPrice().getNewPricehistory())
                .extracting(PriceHistory::getPrice, PriceHistory::datasourceName)
                .containsExactly(tuple(399.0, "darty.com"));

        // The field is in the stored document itself, under the strict mapping
        Map<?, ?> source = client.get(g -> g.index(IndexCoordinates.of(Product.DEFAULT_REPO).getIndexName())
                .id(String.valueOf(ID)), Map.class).source();
        assertThat(((Map<?, ?>) source.get("price")).keySet()).anyMatch("newMerchantPricehistory"::equals);
    }

    private static Product newProduct() {
        Product product = new Product(ID);
        product.setVertical("smartphone");
        product.getOfferNames().add("Realme GT 7");
        product.getGtinInfos().setNormalizedGtin14(String.format("%014d", ID));
        return product;
    }

    private static AggregatedPrice offer(String datasource, double price, long seenAt) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName(datasource);
        offer.setUrl("https://" + datasource + "/offer");
        offer.setOfferName("Realme GT 7");
        offer.setPrice(price);
        offer.setCurrency(Currency.EUR);
        offer.setProductState(ProductCondition.NEW);
        offer.setTimeStamp(seenAt);
        return offer;
    }
}
