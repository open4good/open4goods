package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.TitleColorSuffixProperties;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.beans.factory.ObjectProvider;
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
 * GOU-4033: the products read by {@link ProductTitleCollisionService} through its limited source
 * ({@link ProductTitleCollisionService#SOURCE_FIELDS}) carry everything the page title label needs (GTIN, brand,
 * model, offer names, capacity, colour), against a real Elasticsearch with the production {@code product-mappings.json}.
 * Three colour variants of an iPhone named by its offers share their label; another capacity and another vertical do
 * not. Two Galaxy A17 named by their offers (commercial name), one with {@code "akaModels": [null]} as in production, share their
 * label too (GOU-4054). Run by failsafe (profile {@code it}): {@code mvn -Pit verify -pl front-api -Dit.test=ProductTitleCollisionServiceIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ProductTitleCollisionServiceIT {

    private static final long BLACK = 3_000_000_004_001L;
    private static final long BLUE = 3_000_000_004_002L;
    private static final long GREEN = 3_000_000_004_003L;
    private static final long LARGER = 3_000_000_004_004L;
    private static final long OTHER_VERTICAL = 3_000_000_004_005L;
    private static final long GALAXY_BLACK = 3_000_000_004_006L;
    private static final long GALAXY_BLUE = 3_000_000_004_007L;

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ElasticsearchOperations operations;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
        operations.indexOps(Product.class).createWithMapping();

        // "akaModels": [null], as 88 of 500 smartphones of the production index (GOU-4054)
        Product blueGalaxy = galaxyA17(GALAXY_BLUE, "BLEU");
        blueGalaxy.getAkaModels().add(null);
        operations.save(List.of(
                iPhone(BLACK, "smartphones", "NOIR", 128.0),
                iPhone(BLUE, "smartphones", "BLEU", 128.0),
                iPhone(GREEN, "smartphones", "VERT", 128.0),
                galaxyA17(GALAXY_BLACK, "NOIR"),
                blueGalaxy,
                iPhone(LARGER, "smartphones", "NOIR", 256.0),
                iPhone(OTHER_VERTICAL, "tablets", "NOIR", 128.0)),
                IndexCoordinates.of(Product.DEFAULT_REPO));
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();
    }

    @Test
    @SuppressWarnings("unchecked")
    void colourVariantsReadWithTheLimitedSourceShareTheirLabel() {
        VerticalConfig smartphones = new VerticalConfig();
        smartphones.setId("smartphones");
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        when(verticals.getConfigById("smartphones")).thenReturn(smartphones);
        TitleColorSuffixProperties properties = new TitleColorSuffixProperties();
        properties.getEnabledVerticals().add("smartphones");
        CommercialNameProperties commercialNames = new CommercialNameProperties();
        commercialNames.getEnabledVerticals().add("smartphones");
        ProductSeoMetaService[] seoMeta = new ProductSeoMetaService[1];
        ObjectProvider<ProductSeoMetaService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenAnswer(invocation -> seoMeta[0]);
        ProductTitleCollisionService collisions = new ProductTitleCollisionService(properties,
                new ProductRepository(operations), verticals, provider);
        seoMeta[0] = new ProductSeoMetaService(new OfferFreshnessService(new OfferFreshnessProperties()),
                new ProductCommercialNameService(commercialNames), collisions);

        collisions.refresh();

        Product black = iPhone(BLACK, "smartphones", "NOIR", 128.0);
        assertThat(collisions.isSharedTitle(black, smartphones)).isTrue();
        assertThat(collisions.isSharedTitle(iPhone(GREEN, "smartphones", "VERT", 128.0), smartphones)).isTrue();
        assertThat(collisions.isSharedTitle(iPhone(LARGER, "smartphones", "NOIR", 256.0), smartphones)).isFalse();
        assertThat(seoMeta[0].pageTitleLabel(black, null, smartphones, DomainLanguage.fr))
                .isEqualTo("Apple iPhone 15 128 Go Noir");
        Product blueGalaxy = galaxyA17(GALAXY_BLUE, "BLEU");
        assertThat(collisions.isSharedTitle(galaxyA17(GALAXY_BLACK, "NOIR"), smartphones)).isTrue();
        assertThat(collisions.isSharedTitle(blueGalaxy, smartphones)).isTrue();
        assertThat(seoMeta[0].pageTitleLabel(blueGalaxy, null, smartphones, DomainLanguage.fr))
                .startsWith("Samsung Galaxy A17").endsWith("Bleu");
    }

    /** Samsung Galaxy A17 named by its technical reference and its offers. */
    private static Product galaxyA17(long gtin, String colour) {
        Product product = new Product(gtin);
        product.setVertical("smartphones");
        product.setExcluded(false);
        product.setOfferNames(Set.of("Samsung Galaxy A17 4 Go 128 Go " + colour, "Smartphone Samsung Galaxy A17 128 Go",
                "Galaxy A17 4G 128 Go"));
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, String.valueOf(gtin));
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "SAMSUNG");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "SM-A175F/DSB");
        product.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", colour));
        return product;
    }

    /** iPhone 15 with a regulatory model ({@code A3090}), named by its offers. */
    private static Product iPhone(long gtin, String vertical, String colour, double gigabytes) {
        Product product = new Product(gtin);
        product.setVertical(vertical);
        product.setExcluded(false);
        product.setOfferNames(Set.of("Apple iPhone 15 " + (int) gigabytes + " Go"));
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, String.valueOf(gtin));
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "APPLE");
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "A3090");
        product.getAttributes().getIndexed().put("COLOR", new IndexedAttribute("COLOR", colour));
        IndexedAttribute capacity = new IndexedAttribute("STORAGE_CAPACITY", String.valueOf(gigabytes));
        capacity.setNumericValue(gigabytes);
        product.getAttributes().getIndexed().put("STORAGE_CAPACITY", capacity);
        return product;
    }
}
