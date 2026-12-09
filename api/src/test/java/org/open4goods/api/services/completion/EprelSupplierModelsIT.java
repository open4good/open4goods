package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.services.eprelservice.config.EprelServiceProperties;
import org.open4goods.services.eprelservice.service.EprelSearchService;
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

/**
 * GOU-3283: {@link EprelSearchService#searchModelsBySupplier} against a real Elasticsearch with the mapping of
 * {@link EprelProduct} ({@code supplierOrTrademark} and {@code productGroup} are keywords with doc values but no
 * index): case-insensitive supplier spellings, group filter, withdrawn records left out, reduced source, and no list
 * beyond the limit, the default limit within the {@code index.max_result_window} of Elasticsearch. Not picked up by
 * surefire (IT suffix): the PR CI runs it in "Integration tests (apps)". Run it locally with
 * {@code mvn -pl api test -Dtest=EprelSupplierModelsIT -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker
 * required).
 */
@Testcontainers
class EprelSupplierModelsIT {

    private static final String SMARTPHONES = "smartphonestablets20231669";

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ElasticsearchOperations operations;
    static EprelSearchService service;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(
                Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
        operations.indexOps(EprelProduct.class).createWithMapping();

        EprelProduct withdrawn = record("2648999", "OUKITEL", "G8", SMARTPHONES);
        withdrawn.setWithdrawn(true);
        operations.save(List.of(
                record("2648920", "OUKITEL", "G7", SMARTPHONES),
                record("2648894", "Oukitel", "G6", SMARTPHONES),
                withdrawn,
                record("2466010", "GOODTEL", "G7", SMARTPHONES),
                record("2083217", "OUKITEL", "G7", "lightsources"),
                record("2368936", "ulefone", "Armor X31 Pro", SMARTPHONES)));
        operations.indexOps(EprelProduct.class).refresh();
        service = new EprelSearchService(operations, new EprelServiceProperties());
    }

    @Test
    void listsTheRecordsOfTheSupplierInTheGroupsWhateverTheCase() {
        Optional<List<EprelProduct>> records = service.searchModelsBySupplier(List.of("OUKITEL", "oukitel"),
                List.of(SMARTPHONES), 100);

        assertThat(records).isPresent();
        assertThat(records.get()).extracting(EprelProduct::getEprelRegistrationNumber)
                .containsExactlyInAnyOrder("2648920", "2648894");
        assertThat(records.get()).extracting(EprelProduct::getModelIdentifier).containsExactlyInAnyOrder("G7", "G6");
    }

    @Test
    void readsOnlyTheFieldsTheTitlesNeed() {
        EprelProduct record = service.searchModelsBySupplier(List.of("ulefone"), List.of(SMARTPHONES), 100)
                .orElseThrow().getFirst();

        assertThat(record.getSupplierOrTrademark()).isEqualTo("ulefone");
        assertThat(record.getProductGroup()).isEqualTo(SMARTPHONES);
        assertThat(record.getEnergyClass()).isNull();
        assertThat(record.getProductModelCoreId()).isNull();
    }

    @Test
    void givesNoListBeyondTheLimit() {
        assertThat(service.searchModelsBySupplier(List.of("oukitel"), List.of(SMARTPHONES), 1)).isEmpty();
        assertThat(service.searchModelsBySupplier(List.of("unknown"), List.of(SMARTPHONES), 1)).contains(List.of());
    }

    @Test
    void readsWithTheDefaultLimit() {
        int limit = new EprelMatchingProperties().getTitleReferenceBrandModelLimit();

        assertThat(service.searchModelsBySupplier(List.of("OUKITEL"), List.of(SMARTPHONES), limit)).hasValueSatisfying(
                records -> assertThat(records).extracting(EprelProduct::getEprelRegistrationNumber)
                        .containsExactlyInAnyOrder("2648920", "2648894"));
        assertThat(service.searchModelsBySupplier(List.of("OUKITEL"), List.of(SMARTPHONES), 10_000)).isPresent();
    }

    /** GOU-4048: the curated table reads a record by its registration number, the document id. */
    @Test
    void readsARecordByItsRegistrationNumberInTheGroups() {
        assertThat(service.searchByRegistrationNumber("2648920", List.of(SMARTPHONES)))
                .extracting(EprelProduct::getModelIdentifier).containsExactly("G7");
        assertThat(service.searchByRegistrationNumber("2083217", List.of(SMARTPHONES))).isEmpty();
        assertThat(service.searchByRegistrationNumber("2648999", List.of(SMARTPHONES))).as("withdrawn").isEmpty();
        assertThat(service.searchByRegistrationNumber("1", List.of(SMARTPHONES))).isEmpty();
    }

    private static EprelProduct record(String number, String supplier, String model, String group) {
        EprelProduct record = new EprelProduct();
        record.setEprelRegistrationNumber(number);
        record.setSupplierOrTrademark(supplier);
        record.setModelIdentifier(model);
        record.setProductGroup(group);
        record.setProductModelCoreId(Long.valueOf(number));
        record.setEnergyClass("A");
        return record;
    }
}
