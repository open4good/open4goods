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
 * GOU-3283, GOU-5622: {@link EprelSearchService#searchModelsBySupplier} against a real Elasticsearch with the mapping of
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
    private static final String DISPLAYS = "electronicdisplays";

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
                record("2391862", "DOOGEE", "Tab A9 Pro", SMARTPHONES),
                record("2391875", "DOOGEE", "Tab A9 Pro+", SMARTPHONES),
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
                record("22001", "OLIMPIA SPLENDID", "OS-CENEH09EI / OS-SENEH09EI", AIR_CONDITIONERS),
                // Monitors of GOU-5622, eprel-products prod (29/12/2026): HP registers as "HP, Inc.".
                record("363612", "HP, Inc.", "E24 G4 HSD-0054-W", DISPLAYS),
                record("361681", "HP, Inc.", "HP Z22n G2(HSTND-9641-L)", DISPLAYS),
                record("1138389", "HP, Inc.", "Z24q G3(HSD-0122-W)", DISPLAYS),
                // Synthetic: the model that Z24q G3 prolongs.
                record("900801", "HP, Inc.", "Z24q (HSD-0035-K)", DISPLAYS),
                record("2429491", "Lenovo", "L27-45(A24270FL0)", DISPLAYS),
                record("2262201", "Lenovo", "T34WD-40(A253403T0)", DISPLAYS),
                record("1402456", "Lenovo", "L24e-40(F23238FL0)", DISPLAYS),
                record("1402656", "Lenovo", "L24i-40(F23238FL0)", DISPLAYS)));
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

    /*
     * GOU-5622: HP and Lenovo monitors whose EPREL model carries a regulatory code after the commercial name, labels and
     * titles as in products (prod, 29/12/2026).
     */

    @Test
    void hpModelIsMatchedWithoutItsRegulatoryCode() {
        assertThat(monitorOf("3540260188539", "HP", "E24 G4", List.of("9VF99AA#ABB", "E24G4"),
                "HP E24 G4 - E-Series - écran LED - 23.8\" - 1920 x 1080 Full HD (1080p) @ 60 Hz - IPS - 250",
                "HP E24 G4 - E-Series - écran LED - 23.8\" (23.8\" visualisable) - 1920 x 1080 Full HD (1080p"))
                .isEqualTo("363612");
    }

    /** The catalogue model is the part number: only the titles name the model, beside the brand. */
    @Test
    void hpModelIsReadInTheTitlesWithoutItsParenthesizedCode() {
        assertThat(monitorOf("9582618434091", "HP", "1JS05A4ABB", List.of(),
                "ecran ordinateur - hp - hp z22n g2 1920x1080 1js05a4abb 1js05a4abb",
                "Ecran Ordinateur - HP - HP Z22n G2 1920x1080 1JS05A4ABB 1JS05A4ABB"))
                .isEqualTo("361681");
    }

    @Test
    void lenovoModelIsReadInTheTitlesWithoutItsMachineType() {
        assertThat(monitorOf("0199272056171", "LENOVO", "67E4KAC1EU", List.of("L27-45"),
                "Ecran Pc Lenovo L27-45", "Écran 27\" L27-45 Gaming Ips Argent/blanc 27\" Lenovo",
                "Ecran PC - LENOVO - L27-45 - 27 pouces Full HD (1920x1080) - 144Hz - AMD FreeSync 1 ms",
                "Lenovo Ecran Pc Lenovo L27-45"))
                .isEqualTo("2429491");
        assertThat(monitorOf("5715328278493", "LENOVO", "T34WD-40", List.of(),
                "Moniteur LED Lenovo ThinkVision T34WD-40 3440x1440 34 pouces"))
                .isEqualTo("2262201");
    }

    /** Without their codes, Z24q G3 still prolongs Z24q: each title gives its own model. */
    @Test
    void hpZ24qAndZ24qG3StayTwoModels() {
        assertThat(monitorOf("0196188122938", "HP", "HDR400", List.of("Z24Q G3", "4Q8N4AA#ABB", "4Q8N4AA"),
                "HP HP Z24Q G3 IPS 2560X1400 1000:1",
                "HP Z24q G3 - Écran LED - 23.8\" - 2560 x 1440 QHD @ 90 Hz - IPS - 400 cd/m² - 1000:1 - 5 ms",
                "Hp Z24q G3"))
                .isEqualTo("1138389");
        assertThat(monitorOf("9900000000017", "HP", "1JS09A4", List.of(),
                "HP Z24q - écran LED - 23.8\" - 2560 x 1440 QHD", "Ecran HP Z24q 24 pouces QHD"))
                .isEqualTo("900801");
    }

    /** L24-40 is no L24e-40 once the machine types are removed. */
    @Test
    void lenovoL2440DoesNotTakeL24e40() {
        assertThat(monitorOf("9900000000024", "LENOVO", "L24-40", List.of(),
                "Lenovo L24-40 - Écran 23,8\" Full HD", "Ecran PC Lenovo L24-40 23.8 pouces"))
                .isNull();
    }

    /** Two models named, by two titles or by one: no match, though their machine type is the same. */
    @Test
    void titlesNamingTwoModelsMatchNothing() {
        assertThat(monitorOf("9900000000031", "LENOVO", "66CBKAC6EU", List.of(),
                "Lenovo L24e-40 - Écran 23,8\" Full HD", "Lenovo L24i-40 - Écran 23,8\" Full HD"))
                .isNull();
        assertThat(monitorOf("9900000000048", "HP", "PACK2X24", List.of(),
                "Pack de deux écrans HP E24 G4 et HP Z22n G2"))
                .isNull();
    }

    /** Without the suffixes of GOU-5622 the closed list gives none to HP: no title names its full EPREL model. */
    @Test
    void hpTitleIsNotMatchedWhenTheSuffixesAreOff() {
        EprelMatchingProperties matching = new EprelMatchingProperties();
        matching.setReferenceSuffixes(false);

        assertThat(monitorOf(matching, "9582618434091", "HP", "1JS05A4ABB", List.of(),
                "Ecran Ordinateur - HP - HP Z22n G2 1920x1080 1JS05A4ABB 1JS05A4ABB"))
                .isNull();
    }

    /** GOU-5914: the "+" of the model identifier is found by the exact search, and no other rule reads it. */
    @Test
    void theTitlesTellTheModelWithAPlusFromTheOther() {
        assertThat(tabletOf("6923740279106", "DOOGEE TAB A9 PRO+ Tablette Android 16 36 Go+ 128 Go"))
                .isEqualTo("2391875");
        assertThat(tabletOf("6923740258194", "DOOGEE Tablette Tab A9 Pro 10 Pouces Android 15 20Go+128Go"))
                .isEqualTo("2391862");
        assertThat(tabletOf("6923740258194", "DOOGEE Tablette Tactile 10 Pouces Android 15")).isNull();
    }

    private static String tabletOf(String gtin, String offerName) {
        Product product = EprelTitleReferenceMatchingTest.product(gtin, "DOOGEE", "TABA9PRO", offerName);

        EprelTitleReferenceMatchingTest.service(new EprelMatchingProperties(), service)
                .processProduct(EprelTitleReferenceMatchingTest.vertical(SMARTPHONES), product);

        return product.getExternalIds().getEprel();
    }

    private static String monitorOf(String gtin, String brand, String model, List<String> akaModels,
            String... offerNames) {
        return monitorOf(new EprelMatchingProperties(), gtin, brand, model, akaModels, offerNames);
    }

    private static String monitorOf(EprelMatchingProperties matching, String gtin, String brand, String model,
            List<String> akaModels, String... offerNames) {
        Product product = new Product(Long.valueOf(gtin));
        product.getAttributes().addReferentielAttribute(ReferentielKey.GTIN, gtin);
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
        product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
        product.getAkaModels().addAll(akaModels);
        product.getOfferNames().addAll(List.of(offerNames));
        VerticalConfig monitors = new VerticalConfig();
        monitors.setEprelGroupNames(List.of(DISPLAYS));

        EprelTitleReferenceMatchingTest.service(matching, service).processProduct(monitors, product);

        return product.getExternalIds().getEprel();
    }

    /** HP is read under its EPREL supplier name "HP, Inc." (eprel-matching.brand-suppliers). */
    @Test
    void listsTheModelsOfTheSupplierName() {
        assertThat(service.searchModelsBySupplier(List.of("HP"), List.of(DISPLAYS), 100)).contains(List.of());
        assertThat(service.searchModelsBySupplier(List.of("HP", "hp, inc."), List.of(DISPLAYS), 100).orElseThrow())
                .extracting(EprelProduct::getEprelRegistrationNumber)
                .containsExactlyInAnyOrder("363612", "361681", "1138389", "900801");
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
