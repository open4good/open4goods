package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-2956: the adaptive export reads every product once through a point in time, {@code _shard_doc} and
 * {@code search_after}, against a real Elasticsearch with the production {@code product-mappings.json}. The halving
 * and the skip are covered by {@link AdaptiveExportReaderTest}. GOU-4106: the projection of the laptop coverage report
 * keeps what its family key reads.
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl services/product-repository -Dit.test=ProductRepositoryAdaptiveExportIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ProductRepositoryAdaptiveExportIT {

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ProductRepository repository;

    /** The fields of {@code LaptopCoverageService.FIELDS} (api module), read for the family key of a laptop. */
    static final String[] LAPTOP_COVERAGE_FIELDS = { "id", "offersCount", "attributes.referentielAttributes",
            "offerNames", "akaBrands", "eprelDatas.supplierOrTrademark" };

    static final long LAPTOP = 3_000_000_000_100L;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchOperations operations = new ElasticsearchTemplate(client, ElasticsearchTestConverters.springBootConverter());
        repository = new ProductRepository(operations);
        operations.indexOps(Product.class).createWithMapping();

        operations.save(LongStream.rangeClosed(1, 23).mapToObj(id -> {
            Product p = new Product(3_000_000_000_000L + id);
            p.setVertical(id % 3 == 0 ? "tv" : "washing-machine");
            p.getOfferNames().add("Product " + id);
            return p;
        }).toList(), IndexCoordinates.of(Product.DEFAULT_REPO));
        operations.save(laptop(), IndexCoordinates.of(Product.DEFAULT_REPO));
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();
    }

    @Test
    void readsEveryProductOnceInPagesSmallerThanTheIndex() {
        ExportReadReport report = new ExportReadReport();
        List<Product> products;
        try (Stream<Product> stream = repository.exportAllAdaptive(new String[] { "id", "vertical" }, 4, report)) {
            products = stream.toList();
        }

        assertThat(products).extracting(Product::getId)
                .containsExactlyInAnyOrderElementsOf(Stream.concat(LongStream.rangeClosed(1, 23)
                        .mapToObj(id -> 3_000_000_000_000L + id), Stream.of(LAPTOP)).toList());
        // The projection applies (GOU-2956: customSourceFilter sends "_source": true): offerNames is not read
        assertThat(products).allSatisfy(p -> assertThat(p.getOfferNames()).isNullOrEmpty());
        assertThat(report.pageReductions()).isZero();
        assertThat(report.skippedProducts()).isZero();
    }

    @Test
    void readsTheProductsOfTheVerticalsOnly() {
        List<Long> ids;
        try (Stream<Product> stream = repository.exportAllInVerticalsAdaptive(Set.of("tv"), new String[] { "id" }, 3,
                new ExportReadReport())) {
            ids = stream.map(Product::getId).toList();
        }

        assertThat(ids).containsExactlyInAnyOrderElementsOf(LongStream.rangeClosed(1, 23).filter(id -> id % 3 == 0)
                .mapToObj(id -> 3_000_000_000_000L + id).toList());
    }

    @Test
    void theLaptopCoverageProjectionKeepsWhatTheFamilyKeyReads() {
        List<Product> products;
        try (Stream<Product> stream = repository.exportAllInVerticalsAdaptive(Set.of("laptop"),
                LAPTOP_COVERAGE_FIELDS, 500, new ExportReadReport())) {
            products = stream.toList();
        }

        assertThat(products).singleElement().satisfies(p -> {
            assertThat(p.getId()).isEqualTo(LAPTOP);
            assertThat(p.getOffersCount()).isEqualTo(3);
            assertThat(p.brand()).isEqualTo("ASUS");
            assertThat(p.model()).isEqualTo("X1605VA-MB123W");
            assertThat(p.getOfferNames()).containsExactly("ASUS Vivobook 16 X1605VA-MB123W Core i5");
            assertThat(p.getAkaBrands()).containsEntry("eprel", "ASUS");
            assertThat(p.getEprelDatas().getSupplierOrTrademark()).isEqualTo("ASUS");
            // The EPREL supplier names the brand, a shop too: without akaBrands, the brand would rest on EPREL alone
            assertThat(p.isBrandOnlyFromEprel()).isFalse();
            // Fields the report does not read stay out
            assertThat(p.getEprelDatas().getModelIdentifier()).isNull();
            assertThat(p.getVertical()).isNull();
        });
    }

    private static Product laptop() {
        Product p = new Product(LAPTOP);
        p.setVertical("laptop");
        p.setOffersCount(3);
        p.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, "ASUS");
        p.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, "X1605VA-MB123W");
        p.getOfferNames().add("ASUS Vivobook 16 X1605VA-MB123W Core i5");
        p.getAkaBrands().put("eprel", "ASUS");
        p.getAkaBrands().put("shop", "ASUS");
        EprelProduct eprel = new EprelProduct();
        eprel.setSupplierOrTrademark("ASUS");
        eprel.setModelIdentifier("X1605VA");
        p.setEprelDatas(eprel);
        return p;
    }
}
