package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceType;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.index.Settings;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-2960: since the projections reach Elasticsearch, the purge of scope {@code OFFERS} reads partial products. The
 * purge must still keep, after its pass, the vectors, the attributes and the offers of the other datasources, against
 * a real Elasticsearch with the production {@code product-mappings.json}.
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl api -am -Dit.test=DatasourcePurgeServiceIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class DatasourcePurgeServiceIT {

    private static final long OFFERS_PURGED = 3_000_000_000_011L;
    private static final long ALL_PURGED = 3_000_000_000_012L;

    static ElasticsearchOperations operations;
    static ProductRepository repository;

    @TempDir
    static Path statusFolder;

    @BeforeAll
    static void connect() throws Exception {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(SharedElasticsearchContainer.httpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        // The converter as Spring Boot builds it: without it, the float[] vectors are not read back.
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
        repository = new ProductRepository(operations);
        // Like the production index, created before Elasticsearch 9.1: its vectors stay in _source. A newer index
        // leaves them out of every read (index.mapping.exclude_source_vectors), the projection would prove nothing.
        IndexOperations index = operations.indexOps(Product.class);
        Settings settings = index.createSettings();
        settings.put("index.mapping.exclude_source_vectors", false);
        index.create(settings, index.createMapping());

        operations.save(List.of(product(OFFERS_PURGED, "fnac.com"), product(ALL_PURGED, "boulanger.com")),
                IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    /** A product with the vectors, attributes and resources the purge must keep, and offers of two datasources. */
    private static Product product(long id, String purgedDatasource) throws Exception {
        Product product = new Product(id);
        product.setVertical("tv");
        product.getOfferNames().add("Téléviseur OLED 55 pouces " + id);
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "ACME");
        float[] vector = new float[512];
        Arrays.fill(vector, 0.5f);
        product.setEmbedding(vector);
        Resource image = new Resource("https://img.example/" + id + ".jpg");
        image.setResourceType(ResourceType.IMAGE);
        ImageInfo imageInfo = new ImageInfo();
        imageInfo.setEmbedding(vector.clone());
        image.setImageInfo(imageInfo);
        product.getResources().add(image);
        product.getPrice().getOffers().add(offer(purgedDatasource, 399.0));
        product.getPrice().getOffers().add(offer("darty.com", 499.0));
        product.getPrice().setMinPrice(offer(purgedDatasource, 399.0));
        product.setOffersCount(2);
        // GOU-4375: the purged source sells in Austria too, next to an Austrian merchant
        AggregatedPrices austrian = product.getPrice().forMarketToUpdate(Market.AT);
        for (AggregatedPrice offer : List.of(offer(purgedDatasource, 389.0), offer("mediamarkt.at", 479.0))) {
            offer.setMarket(Market.AT);
            austrian.getOffers().add(offer);
            if (austrian.getMinPrice() == null) {
                austrian.setMinPrice(offer);
            }
        }
        product.setOffersCount(Market.AT, 2);
        // GOU-5237: the French offers of both sources are also given in Belgium
        for (AggregatedPrice offer : List.copyOf(product.getPrice().getOffers())) {
            product.getPrice().addOffer(offer.forSecondMarket(new SecondMarket(Market.BE, Set.of("tv"))));
        }
        product.setOffersCount(Market.BE, 2);
        product.getPrice().refreshDatasources();
        return product;
    }

    private static AggregatedPrice offer(String datasource, double price) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName(datasource);
        offer.setUrl("https://" + datasource + "/offer");
        offer.setOfferName("ACME OLED55");
        offer.setPrice(price);
        offer.setCurrency(Currency.EUR);
        offer.setTimeStamp(System.currentTimeMillis());
        return offer;
    }

    @Test
    void offersScopeKeepsTheVectorsAttributesAndOtherOffers() {
        purge("fnac.com", DatasourcePurgeScope.OFFERS);

        assertKeptAfterPurge(OFFERS_PURGED);
    }

    @Test
    void allScopeKeepsTheVectorsAttributesAndOtherOffers() {
        purge("boulanger.com", DatasourcePurgeScope.ALL);

        assertKeptAfterPurge(ALL_PURGED);
    }

    private static void purge(String datasource, DatasourcePurgeScope scope) {
        DatasourcePurgeService service = new DatasourcePurgeService(repository,
                statusFolder.resolve(scope + "-status.json"), 1);
        service.purge(datasource, scope, false);
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    private static void assertKeptAfterPurge(long id) {
        Product product = operations.get(String.valueOf(id), Product.class, IndexCoordinates.of(Product.INDEX_ALIAS));

        assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
                .containsExactly("darty.com");
        assertThat(product.getPrice().getMinPrice().getDatasourceName()).isEqualTo("darty.com");
        assertThat(product.getOffersCount()).isEqualTo(1);
        AggregatedPrices austrian = product.getPrice().forMarket(Market.AT);
        assertThat(austrian.getOffers()).extracting(AggregatedPrice::getDatasourceName).containsExactly("mediamarkt.at");
        assertThat(austrian.getMinPrice().getDatasourceName()).isEqualTo("mediamarkt.at");
        assertThat(product.offersCount(Market.AT)).isEqualTo(1);
        assertThat(product.getPrice().forMarket(Market.BE).getOffers())
                .extracting(AggregatedPrice::getDatasourceName, AggregatedPrice::getHomeMarket)
                .containsExactly(tuple("darty.com", Market.FR));
        assertThat(product.offersCount(Market.BE)).isEqualTo(1);
        assertThat(product.getPrice().getDatasources()).containsExactlyInAnyOrder("darty.com", "mediamarkt.at");
        assertThat(product.getEmbedding()).hasSize(512);
        assertThat(product.getResources()).singleElement()
                .satisfies(resource -> assertThat(resource.getImageInfo().getEmbedding()).hasSize(512));
        assertThat(product.getOfferNames()).isNotEmpty();
        assertThat(product.brand()).isEqualTo("ACME");
        assertThat(product.getVertical()).isEqualTo("tv");
    }
}
