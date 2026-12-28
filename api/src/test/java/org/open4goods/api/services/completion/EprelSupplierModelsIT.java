package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.eprelservice.config.EprelServiceProperties;
import org.open4goods.services.eprelservice.service.EprelSearchService;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-3283: {@link EprelSearchService#searchModelsBySupplier} against a real Elasticsearch with the mapping of
 * {@link EprelProduct} ({@code supplierOrTrademark} and {@code productGroup} are keywords with doc values but no
 * index): case-insensitive supplier spellings, group filter, withdrawn records left out, reduced source, and no list
 * beyond the limit, the default limit within the {@code index.max_result_window} of Elasticsearch. Not picked up by
 * surefire (IT suffix): the PR CI runs it in "Integration tests (apps)". Run it locally with
 * {@code mvn -Pit verify -pl api -am -Dit.test=EprelSupplierModelsIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class EprelSupplierModelsIT {

    private static final String SMARTPHONES = "smartphonestablets20231669";
    private static final String WASHERS = "washingmachines2019";
    private static final String WASHER_DRIERS = "washerdriers2019";
    private static final String AIR_CONDITIONERS = "airconditioners";

    static ElasticsearchOperations operations;
    static EprelSearchService service;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(SharedElasticsearchContainer.httpHostAddress())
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
                record("2368936", "ulefone", "Armor X31 Pro", SMARTPHONES),
                record("1450128", "VALBERG", "978931 WF 714 A W566C", WASHERS),
                record("2459082", "VALBERG", "10012651 WD 12814 A/E W566C ", WASHER_DRIERS),
                record("218083", "Daikin", "FTXZ25NV1B / RXZ25NV1B", AIR_CONDITIONERS),
                record("1842276", "Daikin", "FTXZ25NV1B / RXZ25NV1B9", AIR_CONDITIONERS),
                record("1177859", "Daikin", "FTXC60CV1B / RXC60CV1B", AIR_CONDITIONERS),
                record("1685827", "Daikin", "FTXF20E5V1B / RXF20E5V1B", AIR_CONDITIONERS),
                record("2645959", "Daikin", "FTXF20E5V1B / RXF20C5V1B", AIR_CONDITIONERS),
                record("1685823", "Daikin", "FTXF20E5V1B / RXF20D5V1B", AIR_CONDITIONERS),
                record("2686408", "Daikin", "FTXF20E5V1B / RXF20F5V1B", AIR_CONDITIONERS),
                record("2773110", "HISENSE", "ADT71UX4RCL8/AUW71U4RJ7", AIR_CONDITIONERS),
                record("2009600", "HISENSE", "ACT71UR4RJC8 / AUW71U4RJ7", AIR_CONDITIONERS),
                record("1892393", "OLIMPIA SPLENDID", "OS-KENEH09EI / OS-SENEH09EI", AIR_CONDITIONERS),
                record("22001", "OLIMPIA SPLENDID", "OS-CENEH09EI / OS-SENEH09EI", AIR_CONDITIONERS)));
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

    /**
     * GOU-4943: the wrong record a finish code gave is replaced by the one the title names, read by prefix because EPREL
     * keeps the trailing space of some models (added here to 2459082).
     */
    @Test
    void replacesTheMatchOfAFinishCodeByTheModelOfTheTitle() {
        Product product = EprelTitleReferenceMatchingTest.valbergAsInProd("3497670126517",
                "Lave-linge Sechant 12 Kg / 8 Kg Valberg Wd 12814 A/e W566c");

        EprelTitleReferenceMatchingTest.service(new EprelMatchingProperties(), service)
                .processProduct(EprelTitleReferenceMatchingTest.washers(), product);

        assertThat(product.getExternalIds().getEprel()).isEqualTo("2459082");
        assertThat(product.getEprelDatas().getProductGroup()).isEqualTo(WASHER_DRIERS);
        assertThat(product.model()).isEqualTo("W566C");
    }

    /*
     * GOU-5430: split air conditioners left without match in prod, labels and titles as in products (prod connector,
     * 28/12/2026).
     */

    /** One title elides the outdoor unit ("Unité Intérieure Ftxf20e Et Extérieure Rxf20e"): still a set. */
    @Test
    void splitNamedByItsTwoUnitsTakesTheRecordOfTheIdenticalModel() {
        assertThat(eprelOf("761062321211", "DAIKIN", "FTXF20E5V1B / RXF20E5V1B", List.of("FTXF20E", "RXF20E"),
                "Daikin - Climatiseur réversible Mono-split FTXF20E + RXF20E + kit de pose 3 mètres bluevolution a++",
                "Daikin – Climatiseur Réversible Mono-split 2000w A++ – Unité Intérieure Ftxf20e Et Extérieure Rxf20e – Kit De Pose 3 Mètres Inclus – Niveau Sonore 20db"))
                .isEqualTo("1685827");
    }

    @Test
    void splitNamedWithoutMarketSuffixTakesTheOnlyRecordHoldingItsTwoUnits() {
        assertThat(eprelOf("3770022905009", "DAIKIN", "RXC60C", List.of("FTXC60C"),
                "Climatiseur Réversible Mono-split Daikin Sensira Ftxc60c + Rxc60c - 6400w - A++/a+",
                "Daikin – Climatiseur Réversible 6400w – A++/a+ – Pour 40 À 65 M² – Technologie Wi-fi – Unité Intérieure Ftxc60c Et Extérieure Rxc60c"))
                .isEqualTo("1177859");
    }

    /** The titles name the indoor unit only and EPREL registers it with two outdoor units: no record is the product. */
    @Test
    void splitWithTwoPossibleSystemsStaysWithoutMatch() {
        assertThat(eprelOf("4548848246953", "DAIKIN", "FTXZ25N", List.of(),
                "Daikin - Bluevolution Rèversible Air Conditioner Series Ururu Sarara 9000 Btu Ftxz25n R-32 Wi-fi Classe Optionnelle A+++ Garantie Europèenne",
                "Daikin – Climatiseur Réversible 9000 Btu Ftxz25n – R-32 Wi-fi – Classe A+++ – Humidification Et Déshumidification – Efficacité Énergétique Seer 9,54"))
                .isNull();
    }

    /** One title describes the indoor unit, another names both references of the record: a set. */
    @Test
    void splitWhoseTitleNamesBothPartsOfTheRecordTakesIt() {
        assertThat(eprelOf("6946087364793", "HISENSE", "ADT71UX4RFCL4", List.of("AUW71U4RJ7", "ADT71UX4RCL8"),
                "Hisense – Climatiseur Réversible Gainable 7,2 Kw – Silencieux 32 Db – Classe A++ – R32 – Unité Intérieure Ultra-plate 190mm",
                "Climatiseur Gainable Hisense Modèle: Adt71ux4rcl8 + Auw71u4rj7 - 7,2 Kw, Silencieux, A++, R-32"))
                .isEqualTo("2773110");
    }

    /**
     * An indoor unit sold alone (GOU-3279) whose MODEL still holds the system model of its former match: the model is
     * identical to 1892393, no title names the outdoor unit.
     */
    @Test
    void indoorUnitSoldAloneStaysWithoutMatchDespiteAnIdenticalSystemModel() {
        assertThat(eprelOf("8021183114928", "OLIMPIA SPLENDID", "OS-KENEH09EI / OS-SENEH09EI",
                List.of("FREDDO-2.93", "OS-SENEH09EI"),
                "Olimpia Splendid - Unita' Interna 'nexya S4 E' 9 2.64 Kw Freddo-2.93 Kw Caldo",
                "Unité Intérieure Nexya S4 E 9, 2,64 Kw Froid - 2,93 Kw Chaud"))
                .isNull();
    }

    private static String eprelOf(String gtin, String brand, String model, List<String> akaModels,
            String... offerNames) {
        Product product = new Product(Long.valueOf(gtin));
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
        product.getAkaBrands().put("manomano.fr", brand);
        product.getAkaModels().addAll(akaModels);
        product.getOfferNames().addAll(List.of(offerNames));
        VerticalConfig airConditioners = new VerticalConfig();
        airConditioners.setEprelGroupNames(List.of(AIR_CONDITIONERS));

        EprelTitleReferenceMatchingTest.service(new EprelMatchingProperties(), service)
                .processProduct(airConditioners, product);

        return product.getExternalIds().getEprel();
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
