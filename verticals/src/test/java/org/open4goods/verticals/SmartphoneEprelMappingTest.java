package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.model.eprel.EprelModelAlias;
import org.open4goods.model.eprel.EprelModelAliasTable;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-1891: the EPREL keys of the smartphones and tablets group (Reg. (EU) 2023/1669) resolve to the intended
 * attributes of the smartphones vertical, and the EU repairability scale is never mixed with the French index.
 */
class SmartphoneEprelMappingTest {

    private static VerticalConfig smartphones() throws Exception {
        VerticalsConfigService service = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        return service.getConfigsWithoutDefault().stream().filter(v -> "smartphones".equals(v.getId())).findFirst()
                .orElseThrow();
    }

    @Test
    void eprelKeysOfTheGroupResolveToTheIntendedAttributes() throws Exception {
        Map<String, String> eprel = smartphones().getAttributesConfig().synonyms().get("eprel");
        assertThat(eprel).isNotNull()
                .containsEntry("REPAIRABILITYCLASS", "EU_REPAIRABILITY_CLASS")
                .containsEntry("REPAIRABILITYINDEX", "EU_REPAIRABILITY_INDEX")
                .containsEntry("REPEATEDFREEFALLRELIABILITYCLASS", "FREE_FALL_RELIABILITY_CLASS")
                .containsEntry("BATTERYENDURANCECYCLES", "BATTERY_ENDURANCE_CYCLES")
                .containsEntry("BATTERYENDURANCEPERCYCLEINHOURS", "BATTERY_ENDURANCE_PER_CYCLE")
                .containsEntry("INGRESSPROTECTIONRATING", "IP_RATING")
                .containsEntry("BATTERYUSERREPLACEABLE", "BATTERY_USER_REPLACEABLE")
                .containsEntry("MINYEARSSOFTWAREUPDATES", "MINAVAILABILITYSOFTWAREUPDATESYEARS")
                .containsEntry("OPERATINGSYSTEM", "OPERATING_SYSTEM")
                // raw keys with a trap stay unmapped: cycles in hundreds, durations in minutes
                .doesNotContainKey("BATTERYENDURANCEINCYCLES")
                .doesNotContainKey("BATTERYENDURANCEPERCYCLE");
    }

    @Test
    void eprelWarrantyIsTheOnlySourceInSmartphonesOnly() throws Exception {
        VerticalsConfigService service = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        for (VerticalConfig vertical : service.getConfigsWithoutDefault()) {
            VerticalConfig.WarrantyParserConfig warranty = vertical.getParsers().getWarranty();
            assertThat(warranty.getEprelOnlyWhenPresent()).as("eprelOnlyWhenPresent of %s", vertical.getId())
                    .isEqualTo("smartphones".equals(vertical.getId()));
            // the bounds of _default.yml stay
            assertThat(warranty.getMinYears()).as("minYears of %s", vertical.getId()).isEqualTo(0.5);
            assertThat(warranty.getMaxYears()).as("maxYears of %s", vertical.getId()).isEqualTo(10.0);
        }
    }

    @Test
    void euRepairabilityIsNeverMappedToTheFrenchIndex() throws Exception {
        VerticalConfig vertical = smartphones();
        AttributeConfig french = vertical.getAttributesConfig().getAttributeConfigByKey("REPAIRABILITY_INDEX");
        assertThat(french).isNotNull();
        french.getSynonyms().values().forEach(labels -> assertThat(labels).doesNotContain("REPAIRABILITYINDEX",
                "REPAIRABILITYCLASS"));
    }

    @Test
    void classesUseAFixedStrictlyOrderedScale() throws Exception {
        for (String key : new String[] { "EU_REPAIRABILITY_CLASS", "FREE_FALL_RELIABILITY_CLASS" }) {
            AttributeConfig attribute = smartphones().getAttributesConfig().getAttributeConfigByKey(key);
            assertThat(attribute.getScoring().getNormalization().getMethod().name()).isEqualTo("MINMAX_FIXED");
            assertThat(attribute.getNumericMapping()).containsOnlyKeys("A", "B", "C", "D", "E");
            double previous = Double.MAX_VALUE;
            for (String label : new String[] { "A", "B", "C", "D", "E" }) {
                double score = attribute.getNumericMapping().get(label);
                assertThat(score).isLessThan(previous);
                previous = score;
            }
        }
    }

    private static EprelModelAliasTable appleTable() throws Exception {
        List<EprelModelAliasTable> tables = smartphones().getEprelModelAliases();
        assertThat(tables).extracting(EprelModelAliasTable::getBrand).containsExactlyInAnyOrder("APPLE", "SAMSUNG");
        return tables.stream().filter(table -> "APPLE".equals(table.getBrand())).findFirst().orElseThrow();
    }

    /**
     * GOU-2042: every Apple smartphone registered in EPREL (eprel-products, productGroup
     * smartphonestablets20231669, deviceType SMARTPHONE, read on 2026-11-10) is reachable from the table.
     */
    @Test
    void appleTableCoversEveryAppleSmartphoneRegisteredInEprel() throws Exception {
        assertThat(appleTable().getModels()).extracting(EprelModelAlias::eprelModel).contains("A3090", "A3094",
                "A3287", "A3290", "A3293", "A3296", "A3409", "A3517", "A3520", "A3523", "A3526", "A3634", "A3714",
                "A3717", "A3720");
    }

    /**
     * GOU-2042: titles and part numbers of real catalogue products (products-moustik, 2026-11-10).
     */
    @Test
    void appleTableResolvesRealCatalogueProducts() throws Exception {
        EprelModelAliasTable apple = appleTable();
        // 195949040702: no regulatory number, made-up model
        assertThat(apple.resolveEprelModel("APPLE", List.of("Smartphone Apple Iphone 15 Plus 6,7\" A16 128 Gb Noir",
                "iPhone 15 Plus Noir 128 Go", "Apple iPhone 15 Plus 6Go/128Go - Noir", "IPHONE15PLUS-128-BLK")))
                .contains("A3094");
        // 195949041273: part number and merchant MPN only
        assertThat(apple.resolveEprelModel("APPLE", List.of("MU163ZD/A", "iPhone 15 Plus 128Go Bleu 5G", "iPhone")))
                .contains("A3094");
        // 195950639216
        assertThat(apple.resolveEprelModel("APPLE", List.of("Apple iPhone 17 Pro Max 6.9\" 256GB Bleu Foncé",
                "Apple Iphone 17 Pro Max 17,5 Cm (6.9\") Double Sim Ios 26 5g Usb Type-c 256 Go Bleu")))
                .contains("A3526");
        // 195949822612: one merchant title names the 16 Plus, the majority names the iPhone 16
        assertThat(apple.resolveEprelModel("APPLE", List.of("iPhone 16 Plus 128 Go - Sarcelle - Débloqué",
                "Apple iPhone 16 8Go/128Go - Turquoise", "Apple iPhone 16 - 128 Go - Turquoise",
                "Apple Iphone 16 6.1\" 128 Go Teal"))).contains("A3287");
        // iPhone 15 Pro has no EPREL record: it must never resolve to the iPhone 15 (A3090)
        assertThat(apple.resolveEprelModel("APPLE", List.of("Apple iPhone 15 Pro 128 Go Titane naturel")))
                .contains("A3102");
        // older models are out of the table
        assertThat(apple.resolveEprelModel("APPLE", List.of("Apple iPhone 11 6.1\" 256 Go Double SIM Blanc V2",
                "MHDQ3F/A"))).isEmpty();
    }

    private static EprelModelAliasTable samsungTable() throws Exception {
        try (InputStream in = new ClassPathResource("eprel-model-aliases/smartphones/samsung.yml").getInputStream()) {
            return new SerialisationService().fromYaml(in, EprelModelAliasTable.class);
        }
    }

    /** GOU-4692: the Samsung table, shipped disabled by GOU-4685, is enabled and loaded by the vertical loader. */
    @Test
    void samsungTableIsEnabledAndLoaded() throws Exception {
        assertThat(samsungTable().isEnabled()).isTrue();
        assertThat(smartphones().getEprelModelAliases()).extracting(EprelModelAliasTable::getBrand)
                .contains("SAMSUNG");
    }

    /**
     * GOU-4685: every Samsung smartphone registered in EPREL (eprel-products, productGroup smartphonestablets20231669,
     * SM-A, SM-F, SM-G and SM-S models, read on 2026-12-20) is reachable from the table.
     */
    @Test
    void samsungTableCoversEverySamsungSmartphoneRegisteredInEprel() throws Exception {
        assertThat(samsungTable().getModels()).extracting(EprelModelAlias::eprelModel).contains("SM-A165F/DSB",
                "SM-A166B/DS", "SM-A175F/DSB", "SM-A176B/DS", "SM-A185F/DS", "SM-A266B/DS", "SM-A276B/DS",
                "SM-A366B/DS", "SM-A376B/DS", "SM-A566B/DS", "SM-A576B/DS", "SM-F761B", "SM-F766B", "SM-F776B",
                "SM-F966B/DS", "SM-F971B", "SM-F976B", "SM-G556B", "SM-G766B", "SM-S721B/DS", "SM-S731B/DS",
                "SM-S741B/DS", "SM-S921B/DS", "SM-S931B/DS", "SM-S936B/DS", "SM-S937B/DS", "SM-S938B/DS",
                "SM-S942B/DS", "SM-S947B/DS", "SM-S948B/DS");
    }

    /** GOU-4685: titles of real catalogue products without EPREL data (products-moustik, prod, 2026-12-20). */
    @Test
    void samsungTableResolvesRealCatalogueProducts() throws Exception {
        EprelModelAliasTable samsung = samsungTable();
        // 3619995212144, refurbished, no model
        assertThat(samsung.resolveEprelModel("SAMSUNG",
                List.of("SAMSUNG Galaxy S24 Smartphone 256 Go Noir - Reconditionné - Excellent état")))
                .contains("SM-S921B/DS");
        // 3619994948952
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of(
                "SAMSUNG Galaxy S25 Ultra AI Smartphone 512 Go Gris Titane (2025) - Reconditionné - Très bon état")))
                .contains("SM-S938B/DS");
        // 8008661652677: no "Galaxy" in the title
        assertThat(samsung.resolveEprelModel("SAMSUNG",
                List.of("SAMSUNG A17 5G Noir 128 Go Single SIM - Version US (États-Unis)"))).contains("SM-A176B/DS");
        // 3619994234369
        assertThat(samsung.resolveEprelModel("SAMSUNG",
                List.of("Samsung Galaxy S26 AI Smartphone 256 Go Noir (2026) - Reconditionné - Excellent état")))
                .contains("SM-S942B/DS");
        // 3619995211918: the S24 Plus has no EPREL record and must not fall back to the S24
        assertThat(samsung.resolveEprelModel("SAMSUNG",
                List.of("SAMSUNG Galaxy S24 Plus Smartphone 256 Go Indigo - Reconditionné - Très bon état")))
                .contains("SM-S926B/DS");
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("Samsung Galaxy S24+ 256 Go Noir")))
                .contains("SM-S926B/DS");
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("Galaxy S25+ 512Go Bleu"))).contains("SM-S936B/DS");
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("Samsung Galaxy Z Fold7 256 Go")))
                .contains("SM-F966B/DS");
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("Galaxy Z Flip7 FE 128Go"))).contains("SM-F761B");
        // 4G and 5G under one name: a title without the network gives no match
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("Samsung Galaxy A16 128 Go Noir"))).isEmpty();
        // older models (2007853555310, 3619995171588, 3619998623305) and accessories
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("samsung galaxy s21 128go gris - reconditionné")))
                .isEmpty();
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("SAMSUNG Galaxy A54 5G Lavande 128 Go (2024)")))
                .isEmpty();
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("SAMSUNG GALAXY S22 Ultra 256Go Blanc"))).isEmpty();
        assertThat(samsung.resolveEprelModel("SAMSUNG", List.of("Coque pour Samsung Galaxy S25 Ultra"))).isEmpty();
        assertThat(samsung.resolveEprelModel("APPLE", List.of("Galaxy S25 Ultra"))).isEmpty();
    }

    private static EprelModelAliasTable xiaomiTable() throws Exception {
        try (InputStream in = new ClassPathResource("eprel-model-aliases/smartphones/xiaomi.yml").getInputStream()) {
            return new SerialisationService().fromYaml(in, EprelModelAliasTable.class);
        }
    }

    /** GOU-4693: the Xiaomi table is shipped disabled, so the vertical loader skips it until its activation PR. */
    @Test
    void xiaomiTableIsShippedDisabledAndSkipped() throws Exception {
        assertThat(xiaomiTable().isEnabled()).isFalse();
        assertThat(xiaomiTable().getOtherBrands()).containsExactly("REDMI", "POCO", "XIAOMI REDMI");
        assertThat(smartphones().getEprelModelAliases()).extracting(EprelModelAliasTable::getBrand)
                .doesNotContain("XIAOMI");
    }

    /**
     * GOU-4693: every Xiaomi, Redmi and POCO smartphone registered in EPREL (eprel-products, productGroup
     * smartphonestablets20231669, deviceType SMARTPHONE, read on 2026-12-20; the 9 tablets are left out) is in the
     * table, once.
     */
    @Test
    void xiaomiTableCoversEveryXiaomiSmartphoneRegisteredInEprel() throws Exception {
        List<String> codes = xiaomiTable().getModels().stream().map(EprelModelAlias::eprelModel)
                .filter(java.util.Objects::nonNull).toList();
        assertThat(codes).doesNotHaveDuplicates().containsExactlyInAnyOrder(
                // Xiaomi
                "24129PN74G", "25010PN30G", "25069PTEBG", "2506BPN68G", "25113PN0EG", "2512BPNDAG", "2602DPT53G",
                "2602EPTC0G", "2609BPN61G", "2611FPNFAG", "25128PNA1G",
                // Redmi
                "24117RN76E", "24094RAD4G", "24116RACCG", "24090RA29G", "24115RA8EG", "2510DRA23E", "25098RA98G",
                "25100RA69G", "25080RABDG", "2510ERA8BG", "26012RN62Y", "26081RA18G", "2607DRA18G", "2609FRA74G",
                "25062RN2DE", "25057RN09E", "25078RA3EE", "2508CRN2BE", "2606FRN72Y", "26062RN92G", "2607FRNEAG",
                "25028RN03Y", "25128RN17Y",
                // POCO
                "24095PCADG", "2412DPC0AG", "2511FPC34G", "2602BPC18G", "2607DPC18G", "2609CPC5FG", "25053PC47G",
                "24117RK2CG", "24122RKC7G", "2510DPC44G", "25102PCBEG", "2607APCA5G", "26077PC53G", "25062PC34E",
                "2409FPCC4G", "25118PC98G", "2510EPC8BG", "25078PC3EE", "25128PC17Y", "2606FPC72Y");
        // tablets of the same group stay out of the smartphones vertical
        assertThat(codes).doesNotContain("2410CRP4CG", "25040RP0AE", "2505DRP06E", "25091RP04G", "25097RP43G",
                "25099RP13G", "2509ARPBDG", "2509BRP2DG", "2603ARP14G");
    }

    /** GOU-4693: titles of real catalogue products without EPREL data (products-moustik, prod, 2026-12-20). */
    @Test
    void xiaomiTableResolvesRealCatalogueProducts() throws Exception {
        EprelModelAliasTable xiaomi = xiaomiTable();
        // 6932554400330, brand XIAOMI, the Redmi name in the title
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of("Xiaomi Redmi Note 14 Pro 5G 8/128 Go 50MP Blanc")))
                .contains("24090RA29G");
        // 4151249563255: "Pro+" is the Pro Plus, not the Pro 5G
        assertThat(xiaomi.resolveEprelModel("XIAOMI",
                List.of("Smartphone - XIAOMI - Redmi Note 14 Pro+ - 16GB RAM - 512GB ROM - 5G Vert")))
                .contains("24115RA8EG");
        // 190997043644
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of("Xiaomi Redmi Note 15 Pro+ 12Go/512Go - Bleu")))
                .contains("2510ERA8BG");
        // 754197827406: the Pro Max, not the Note 17 Pro 5G
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of(
                "Smartphone - XIAOMI - Redmi Note 17 Pro Max 5G - 8 Go RAM - 512 Go ROM - Blanc Avec Xiaomi 120W Hypercharge")))
                .contains("2609FRA74G");
        // 739067029753, brand REDMI
        assertThat(xiaomi.resolveEprelModel("REDMI",
                List.of("Smartphone - XIAOMI - REDMI Note 17 Pro 5G - 8Go RAM 512Go ROM - Batterie 8340 mAh - Noir")))
                .contains("2607DRA18G");
        // 6939093016268, brand POCO
        assertThat(xiaomi.resolveEprelModel("POCO", List.of(
                "POCO F9 Ultra - 12 Go RAM + 256 Go - Snapdragon 8 Elite Gen 5 - Batterie 8050 mAh - Charge 100W - Noir")))
                .contains("26077PC53G");
        // 3603402079093, brand XIAOMI REDMI: "- 4G -" names the 4G version
        assertThat(xiaomi.resolveEprelModel("XIAOMI REDMI",
                List.of("Smartphone - XIAOMI REDMI - Redmi 15C - 4G - 4 Go RAM - 128 Go ROM - Noir")))
                .contains("25078RA3EE");
        // 6932554447427 and 6932554448806: the 15T Pro and the 15T, not the Xiaomi 15
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of(
                "Smartphone Xiaomi 15T Pro 5G 12Go 512Go Gris Écran 683” 144 Hz MediaTek Dimensity 9400+ - Globale version")))
                .contains("2506BPN68G");
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of("Smartphone Xiaomi 15T 5G 12Go 256Go Noir-EU version")))
                .contains("25069PTEBG");
        // 5025813984021: the Redmi A5 is sold in 4G only
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of("Smartphone Xiaomi Redmi A5 128Go 4Go RAM")))
                .contains("25028RN03Y");
        // 6932554451868: POCO M7 4G, explicit network
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of(
                "Smartphone Xiaomi POCO M7 4G 8Go RAM 256Go Noir Écran 69 7000 mAh caméra IA - Globale version")))
                .contains("25062PC34E");
        // 4372568885334 and 6939093035979: the X8 and the X8s
        assertThat(xiaomi.resolveEprelModel("XIAOMI",
                List.of("XIAOMI POCO X8 8+256 Go Noir Smartphone Batterie 8340 mAh Charge 67 W"))).contains("2607DPC18G");
        assertThat(xiaomi.resolveEprelModel("POCO",
                List.of("POCO X8s - Smartphone - 12+512Go - Batterie 6330 mAh Écran haut de gamme - Noir")))
                .contains("2609CPC5FG");

        // 4G and 5G under one name: a title without the network gives no match (3603402078850 says 5G after the RAM)
        assertThat(xiaomi.resolveEprelModel("XIAOMI",
                List.of("Redmi Note 14 Pro Smartphone 5G 8Go RAM 256Go ROM - Vert"))).isEmpty();
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of("Xiaomi Redmi 15 128 Go Violet"))).isEmpty();
        // 722402685424: one wrong "Xiaomi 15" title among Redmi 15C offers does not win
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of("Xiaomi redmi 15c stockage 256 Go noir",
                "Smartphone Xiaomi 15 noir 6.9 pouces RAM 4 Go stockage 256 Go",
                "Smartphone - XIAOMI - Redmi 15C - 69 - 256 Go - 6000 mAh"))).isEmpty();
        // 3619995218627: a laptop title and an older Redmi on the same GTIN
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of(
                "XIAOMI Redmi Note 12 Pro 128Go 5G Noir - Reconditionné - Excellent état",
                "PC Portable Xiaomi 17 stockage 128 Go RAM 6 Go"))).isEmpty();
        // older models (6934177740633, 129882306601, 699972821807) and accessories
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of("Xiaomi Redmi Note 10 5G 64 Go - Bleu - Débloqué")))
                .isEmpty();
        assertThat(xiaomi.resolveEprelModel("REDMI",
                List.of("Xiaomi Redmi Note 7 Pro - 6GB RAM 128GB ROM - Smartphone 6.3 - Rouge"))).isEmpty();
        assertThat(xiaomi.resolveEprelModel("XIAOMI",
                List.of("Smartphone Xiaomi Mi Note 10 Lite noir 6.47 stockage 128 Go"))).isEmpty();
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of("Xiaomi 14T Pro 512 Go Noir"))).isEmpty();
        assertThat(xiaomi.resolveEprelModel("XIAOMI", List.of("Coque pour Xiaomi Redmi Note 14 Pro 5G"))).isEmpty();
        assertThat(xiaomi.resolveEprelModel("SAMSUNG", List.of("Xiaomi Redmi Note 14 Pro 5G"))).isEmpty();
    }

    private static EprelModelAliasTable motorolaTable() throws Exception {
        try (InputStream in = new ClassPathResource("eprel-model-aliases/smartphones/motorola.yml").getInputStream()) {
            return new SerialisationService().fromYaml(in, EprelModelAliasTable.class);
        }
    }

    /** GOU-4694: the Motorola table is shipped disabled, so the vertical loader skips it until its activation PR. */
    @Test
    void motorolaTableIsShippedDisabledAndSkipped() throws Exception {
        assertThat(motorolaTable().isEnabled()).isFalse();
        assertThat(smartphones().getEprelModelAliases()).extracting(EprelModelAliasTable::getBrand)
                .doesNotContain("MOTOROLA");
    }

    /**
     * GOU-4694: every Motorola smartphone registered in EPREL (eprel-products, productGroup smartphonestablets20231669,
     * supplierOrTrademark motorola, read on 2026-12-20) is in the table, identifier copied as is (the search is exact),
     * except the records of a name with two different records (g05, edge 70 fusion, razr 60, signature 27) and the
     * equivalent records of the g06 and g06 power.
     */
    @Test
    void motorolaTableCoversEveryMotorolaSmartphoneRegisteredInEprel() throws Exception {
        assertThat(motorolaTable().getModels()).extracting(EprelModelAlias::eprelModel).filteredOn(model -> model != null)
                .containsExactlyInAnyOrder("e15 (XT2523-6)", "Moto Edge 50 (XT2407-1)", "edge 50 fusion (XT2429-2)",
                        "edge 50 neo (XT2409-1)", "edge 60 (XT2505-1)", "edge 60 fusion (XT2503-4)",
                        "edge 60 neo (XT2509-1)", "edge 60 pro (XT2507-1)", "edge 70 (XT2601-2)",
                        "edge 70 max (XT2611-3)", "edge 70 plus (XT2627-6)", "edge 70 pro (XT2607-1)", "g06 (XT2535-3)",
                        "g06 power   (XT2535-9)", "g15 (XT2521-3)", "g15 power (XT2521-5)", "g17 (XT2623-2)",
                        "g17 power  (XT2623-4)", "g35 5G (XT2433-5)", "g37 (XT2625-4)", "g37 power (XT2625-3)",
                        "g47 (XT2625-2)", "g47 power (XT2625-15)", "g55 5G (XT2435-2)", "g56 5G (XT2529-2)",
                        "g57 (XT2537-2)", "g57 power  (XT2537-5)", "g67 (XT2621-2)", "g75 5G (XT2437-3)",
                        "g77 (XT2621-4)", "g86 5G (XT2527-2)", "g86 power 5G (XT2527-7)", "g87 (XT2621-6)",
                        "razr 60 ultra (XT2551-6)", "razr 70 (XT2657-1)", "razr 70 plus (XT2659-3)",
                        "razr 70 ultra (XT2655-1)", "razr fold (XT2651-1)", "signature  (XT2603-2)",
                        "ThinkPhone25 (XT2409-6)");
    }

    /** GOU-4694: titles of real catalogue products without EPREL data (products-moustik, prod, 2026-12-20). */
    @Test
    void motorolaTableResolvesRealCatalogueProducts() throws Exception {
        EprelModelAliasTable motorola = motorolaTable();
        // 840023295843
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Motorola edge 60 fusion", "edge 60 fusion",
                "Smartphone Motorola Edge 60 fusion 8 256 Amazonite", "MOTOEDGE60FUS8256B", "TECHCARRE4")))
                .contains("edge 60 fusion (XT2503-4)");
        // 840493603728: one title says "edge 60" only, the others "edge 60 Neo"
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of(
                "Smartphone Motorola edge 60 bleu 6.36 pouces RAM 12 Go stockage 256 Go", "Motorola edge 60 Neo",
                "edge 60 Neo", "Mobile Phone - Motorola - Edge 60 Neo - 12 GB RAM - 256 GB - Grisaille", "GO/256",
                "PBA80003SE"))).contains("edge 60 neo (XT2509-1)");
        // 840493609355
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Moto Edge 60 Pro 5G DS 8/256 Go Vert Ombre",
                "edge 60 pro", "Motorola Edge 60 Pro 5g 8 Go/256 Go Vert (shadow Green) Double Sim Xt2507", "XT2507")))
                .contains("edge 60 pro (XT2507-1)");
        // 840023287213
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Motorola Edge 60 12/512 Go Vert", "edge 60")))
                .contains("edge 60 (XT2505-1)");
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Motorola Moto G86 Power 5G 8/256 Go")))
                .contains("g86 power 5G (XT2527-7)");
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Motorola moto g06 power 4/64Go")))
                .contains("g06 power   (XT2535-9)");
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Motorola Razr 60 Ultra 512 Go")))
                .contains("razr 60 ultra (XT2551-6)");
        // a regulatory code given by a feed
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("XT2503-4"))).contains("edge 60 fusion (XT2503-4)");
        // names without a single record do not fall back to a shorter name
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Motorola Edge 50 Pro 512 Go"))).isEmpty();
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Motorola edge 70 fusion 256 Go"))).isEmpty();
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Motorola Signature 27 512 Go"))).isEmpty();
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Motorola moto g05 128 Go"))).isEmpty();
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Motorola razr 60 256 Go"))).isEmpty();
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Motorola Razr 50 Ultra 5G"))).isEmpty();
        assertThat(motorola.resolveEprelModel("MOTOROLA", List.of("Coque pour Motorola Moto G86"))).isEmpty();
        assertThat(motorola.resolveEprelModel("SAMSUNG", List.of("Motorola edge 60 fusion"))).isEmpty();
    }

    private static EprelModelAliasTable googleTable() throws Exception {
        try (InputStream in = new ClassPathResource("eprel-model-aliases/smartphones/google.yml").getInputStream()) {
            return new SerialisationService().fromYaml(in, EprelModelAliasTable.class);
        }
    }

    /** GOU-4694: the Google table is shipped disabled, so the vertical loader skips it until its activation PR. */
    @Test
    void googleTableIsShippedDisabledAndSkipped() throws Exception {
        assertThat(googleTable().isEnabled()).isFalse();
        assertThat(smartphones().getEprelModelAliases()).extracting(EprelModelAliasTable::getBrand)
                .doesNotContain("GOOGLE");
    }

    /**
     * GOU-4694: every Google smartphone registered in EPREL (eprel-products, productGroup smartphonestablets20231669,
     * supplierOrTrademark Google, read on 2026-12-20) is in the table, under the name of the Google page "Pixel phone
     * hardware tech specs".
     */
    @Test
    void googleTableCoversEveryGoogleSmartphoneRegisteredInEprel() throws Exception {
        assertThat(googleTable().getModels()).extracting(EprelModelAlias::eprelModel).filteredOn(model -> model != null)
                .containsExactlyInAnyOrder("G6GPR", "GUR25", "GEC77", "GZC4K", "GTF7P", "GK2MP", "GEHN3", "G45RY",
                        "GU0NP", "G4H7L", "GUJ0N", "GM45K", "G4HCD", "GZDQ6");
    }

    /** GOU-4694: titles of real catalogue products without EPREL data (products-moustik, prod, 2026-12-20). */
    @Test
    void googleTableResolvesRealCatalogueProducts() throws Exception {
        EprelModelAliasTable google = googleTable();
        assertThat(google.resolveEprelModel("GOOGLE", List.of("Google Pixel 9 Pro 128 Go - Noir - Débloqué",
                "Smartphone Google Pixel 9 Pro 6,3\" 5G Double nano SIM 128 Go Noir Obsidienne",
                "Google Pixel 16Go/128Go - Noir"))).contains("GEC77");
        assertThat(google.resolveEprelModel("GOOGLE", List.of("GOOGLE Pixel 9 Pro XL 512Go Noir")))
                .contains("GZC4K");
        assertThat(google.resolveEprelModel("GOOGLE", List.of("Smartphone GOOGLE Pixel 9 Pro XL 128Go Noir",
                "GOOGLE Pixel9ProXL 128Go Noir"))).contains("GZC4K");
        assertThat(google.resolveEprelModel("GOOGLE", List.of("Google Pixel 8A 128Go Noir"))).contains("G6GPR");
        assertThat(google.resolveEprelModel("GOOGLE", List.of("Google Pixel 9A 128Go Violet Iris"))).contains("GTF7P");
        assertThat(google.resolveEprelModel("GOOGLE", List.of("Google - Smartphone Pixel 10 Pro 5g 128 Go Noir")))
                .contains("GEHN3");
        assertThat(google.resolveEprelModel("GOOGLE", List.of("Smartphone GOOGLE Pixel 10 Pro Fold Quartz Gris 1To")))
                .contains("GU0NP");
        assertThat(google.resolveEprelModel("GOOGLE", List.of(
                "Téléphone portable - GOOGLE - Pixel 10a - 128 Go - 8 Go RAM - 5G - Lavande doccasion")))
                .contains("G4H7L");
        assertThat(google.resolveEprelModel("GOOGLE", List.of(
                "Pack Pixel 11 256 Go Noir Volcanique + Enceinte JBL Grip Noir"))).contains("GUJ0N");
        assertThat(google.resolveEprelModel("GOOGLE", List.of(
                "Google - Smartphone Pack Pixel 11 Pro Xl Noir Volcanique 256 Go 5g + Enceinte B&O Explore")))
                .contains("G4HCD");
        assertThat(google.resolveEprelModel("GOOGLE", List.of(
                "Smartphone Google Pixel 11 Pro Fold 256 Go 5g Double Sim Noir Volcanique")))
                .contains("GZDQ6");
        // a hardware model given by a feed
        assertThat(google.resolveEprelModel("GOOGLE", List.of("GUR25"))).contains("GUR25");
        // the Pixel 9 Pro Fold has no record and does not fall back to the Pixel 9 Pro
        assertThat(google.resolveEprelModel("GOOGLE", List.of("Google Pixel 9 Pro Fold 512 Go - Noir - Débloqué")))
                .isEmpty();
        // older Pixels without record resolve nothing, and outvote a registered Pixel merged with them
        assertThat(google.resolveEprelModel("GOOGLE", List.of("Google Pixel 8 Pro 128 Go - Noir - Débloqué")))
                .isEmpty();
        assertThat(google.resolveEprelModel("GOOGLE", List.of("Google Pixel 7a - 8/128 Go - Bleu"))).isEmpty();
        // 9345872465337: offers of three phones merged under one GTIN
        assertThat(google.resolveEprelModel("GOOGLE", List.of(
                "Smartphone Google Pixel 8 Pro 12G/256Go 5G Noir Volcanique",
                "Smartphone Google Pixel 10 Pro 12G/256Go 5G Noir Volcanique",
                "Smartphone Google Pixel 9 Pro 12G/256Go 5G Noir Volcanique",
                "Smartphone - GOOGLE - Pixel 8 Pro - 12 Go RAM - 256 Go - 5G Noir Volcanique"))).isEmpty();
        assertThat(google.resolveEprelModel("GOOGLE", List.of("Coque pour Google Pixel 9"))).isEmpty();
        assertThat(google.resolveEprelModel("SAMSUNG", List.of("Google Pixel 9"))).isEmpty();
    }

    private static EprelModelAliasTable honorTable() throws Exception {
        try (InputStream in = new ClassPathResource("eprel-model-aliases/smartphones/honor.yml").getInputStream()) {
            return new SerialisationService().fromYaml(in, EprelModelAliasTable.class);
        }
    }

    /** GOU-4694: the HONOR table is shipped disabled, so the vertical loader skips it until its activation PR. */
    @Test
    void honorTableIsShippedDisabledAndSkipped() throws Exception {
        assertThat(honorTable().isEnabled()).isFalse();
        assertThat(smartphones().getEprelModelAliases()).extracting(EprelModelAliasTable::getBrand)
                .doesNotContain("HONOR");
    }

    /**
     * GOU-4694: every HONOR smartphone registered in EPREL (eprel-products, productGroup smartphonestablets20231669,
     * supplierOrTrademark HONOR, deviceType SMARTPHONE, read on 2026-12-20) is in the table.
     */
    @Test
    void honorTableCoversEveryHonorSmartphoneRegisteredInEprel() throws Exception {
        assertThat(honorTable().getModels()).extracting(EprelModelAlias::eprelModel).filteredOn(model -> model != null)
                .containsExactlyInAnyOrder("ABR-NX1", "BKQ-N49", "BRP-NX1M", "DNP-NX9", "DNY-NX9", "LGN-LX1",
                        "LGN-NX1", "LNA-NX1", "MBH-N49", "MRK-NX1", "MTN-NX1M", "NLA-LX1", "PNM-N49", "PTP-N49",
                        "VKJ-NX9", "VKP-NX9");
    }

    /** GOU-4694: titles of real catalogue products without EPREL data (products-moustik, prod, 2026-12-20). */
    @Test
    void honorTableResolvesRealCatalogueProducts() throws Exception {
        EprelModelAliasTable honor = honorTable();
        assertThat(honor.resolveEprelModel("HONOR", List.of("400 5G", "Honor 400 5G"))).contains("DNY-NX9");
        assertThat(honor.resolveEprelModel("HONOR", List.of("400 Pro",
                "Smartphone - HONOR - 400 Pro 5G - 12 Go RAM - 512 Go - Caméra 200 MP"))).contains("DNP-NX9");
        assertThat(honor.resolveEprelModel("HONOR", List.of("Smartphone Vodafone 400 lite noir 6.7 pouces RAM 8 Go"
                + " stockage 256 Go", "Honor 400 Lite 5G 8GB-256GB Negro (Velvet Black) Dual SIM")))
                .contains("ABR-NX1");
        assertThat(honor.resolveEprelModel("HONOR", List.of(
                "Honor 400 Smart 5g 4 Go/128 Go Argent (meteor Silver) Double Sim"))).contains("LGN-NX1");
        assertThat(honor.resolveEprelModel("HONOR", List.of("Smartphone HONOR 400 Smart 4G 8Go RAM 256Go Doré")))
                .contains("LGN-LX1");
        assertThat(honor.resolveEprelModel("HONOR", List.of("HONOR 600 5G Smartphone 12G RAM 256G ROM Noir")))
                .contains("VKJ-NX9");
        assertThat(honor.resolveEprelModel("HONOR", List.of(
                "Smartphone HONOR 600 Pro 5G Double nano SIM 12Go RAM 512Go 6.57'' Noir"))).contains("VKP-NX9");
        assertThat(honor.resolveEprelModel("HONOR", List.of("Smartphone 600 Lite Double nano SIM 256 Go 6.6\" Or")))
                .contains("LNA-NX1");
        assertThat(honor.resolveEprelModel("HONOR", List.of("Smartphone 600 Smart Double SIM 128 Go 6.87'' Argent")))
                .contains("MRK-NX1");
        assertThat(honor.resolveEprelModel("HONOR", List.of("HONOR 600 Lite S"))).contains("MRK-NX1");
        assertThat(honor.resolveEprelModel("HONOR", List.of(
                "Smartphone HONOR X5c Plus 4G 4Go Ram 128Go Noir - Reconditionné - Très bon état"))).contains("NLA-LX1");
        assertThat(honor.resolveEprelModel("HONOR", List.of("Smartphone Honor Magic 7 Pro bleu RAM 12 Go stockage"
                + " 512 Go", "Honor Magic7 Pro 5G 12 Go/512 Go Bleu (Breeze Blue) Double SIM"))).contains("PTP-N49");
        assertThat(honor.resolveEprelModel("HONOR", List.of("Smartphone HONOR Magic 7 Lite Noir 256Go")))
                .contains("BRP-NX1M");
        assertThat(honor.resolveEprelModel("HONOR", List.of("Magic 8 Pro - 12/512GB - Noir"))).contains("BKQ-N49");
        assertThat(honor.resolveEprelModel("HONOR", List.of("Smartphone Honor magic8 lite noir 6.79 pouces RAM 8 Go"
                + " 256 Go"))).contains("MTN-NX1M");
        assertThat(honor.resolveEprelModel("HONOR", List.of("Smartphone Honor Magic V5 16 Go/512 Go - Double NanoSim"
                + " 5G - Écran LTPO OLED 795 pouces - Global Version Glod"))).contains("MBH-N49");
        assertThat(honor.resolveEprelModel("HONOR", List.of("Smartphone HONOR Magic V6 Double nano SIM 512 Go 7.95''"
                + " Noir"))).contains("PNM-N49");
        // a regulatory code given by a feed
        assertThat(honor.resolveEprelModel("HONOR", List.of("DNY-NX9"))).contains("DNY-NX9");
        // the HONOR 400 Smart without network resolves nothing and does not fall back to the HONOR 400
        assertThat(honor.resolveEprelModel("HONOR", List.of("Honor 400 Smart"))).isEmpty();
        // offers of the 4G and 5G versions merged under one GTIN
        assertThat(honor.resolveEprelModel("HONOR", List.of("400 Smart 5G", "Smartphone HONOR 400 Smart 4G 8Go RAM"
                + " 256Go Doré", "Honor 400 Smart", "Smartphone Honor 400 Smart 6,77\" Double nano SIM 8/256 Go"
                + " Velvet Or"))).isEmpty();
        // a merchant title of another phone is outvoted
        assertThat(honor.resolveEprelModel("HONOR", List.of("Smartphone HONOR X5c Plus Dual SIM 4+256GB 6.74 90Hz",
                "Smartphone HONOR Magic8 lite 5G 8/512Go Noir 6.79\" AMOLED 7500mAh 66W Version Européenne",
                "Smartphone Magic8 lite 5G 8/512Go Noir 6.79\" AMOLED 7500mAh 66W Version Européenne")))
                .contains("MTN-NX1M");
        assertThat(honor.resolveEprelModel("HONOR", List.of("Honor Magic6 Pro 5G Double nano SIM 512 Go Vert")))
                .isEmpty();
        assertThat(honor.resolveEprelModel("HONOR", List.of("Coque pour Honor 400 Lite"))).isEmpty();
        assertThat(honor.resolveEprelModel("SAMSUNG", List.of("Honor 400 Lite"))).isEmpty();
    }

    private static EprelModelAliasTable table(String file) throws Exception {
        try (InputStream in = new ClassPathResource("eprel-model-aliases/smartphones/" + file).getInputStream()) {
            return new SerialisationService().fromYaml(in, EprelModelAliasTable.class);
        }
    }

    /** GOU-4694: the OPPO and OnePlus tables are shipped disabled, so the vertical loader skips them. */
    @Test
    void oppoAndOnePlusTablesAreShippedDisabledAndSkipped() throws Exception {
        assertThat(table("oppo.yml").isEnabled()).isFalse();
        assertThat(table("oneplus.yml").isEnabled()).isFalse();
        assertThat(smartphones().getEprelModelAliases()).extracting(EprelModelAliasTable::getBrand)
                .doesNotContain("OPPO", "ONEPLUS");
    }

    /**
     * GOU-4694: every OPPO and OnePlus smartphone registered in EPREL (eprel-products, productGroup
     * smartphonestablets20231669, deviceType SMARTPHONE, read on 2026-12-20) is in its table.
     */
    @Test
    void oppoAndOnePlusTablesCoverEverySmartphoneRegisteredInEprel() throws Exception {
        assertThat(table("oppo.yml").getModels()).extracting(EprelModelAlias::eprelModel)
                .filteredOn(model -> model != null)
                .containsExactlyInAnyOrder("CPH2689", "CPH2695", "CPH2697", "CPH2699", "CPH2711", "CPH2725",
                        "CPH2727", "CPH2735", "CPH2737", "CPH2743", "CPH2781", "CPH2783", "CPH2791", "CPH2797",
                        "CPH2801", "CPH2813", "CPH2817", "CPH2819", "CPH2825", "CPH2831", "CPH2841", "CPH2859",
                        "CPH2863", "CPH2865", "CPH2891", "CPH2909", "CPH2911", "CPH2913", "CPH2931");
        assertThat(table("oneplus.yml").getModels()).extracting(EprelModelAlias::eprelModel)
                .filteredOn(model -> model != null)
                .containsExactlyInAnyOrder("CPH2645", "CPH2653", "CPH2709", "CPH2719", "CPH2747", "CPH2769",
                        "OnePlus Nord 6", "OnePlus Nord CE 6");
    }

    /** GOU-4694: titles of real catalogue products without EPREL data (products-moustik, prod, 2026-12-20). */
    @Test
    void oppoTableResolvesRealCatalogueProducts() throws Exception {
        EprelModelAliasTable oppo = table("oppo.yml");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Smartphone Oppo Reno 13 6,59\" 5G Double nano SIM 256 Go"
                + " Bleu saphir"))).contains("CPH2689");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Smartphone Oppo Reno 13 Pro 6,83\" 5G Double nano SIM"
                + " 512 Go Violet papillon"))).contains("CPH2697");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Smartphone Oppo Reno13 F 256 Go Bleu bleu",
                "OPPO Reno13 F 5G - 8GB RAM 256GB 667 AMOLED Bleu Luminous Dual SIM IP69",
                "OPPO Reno13 F 5G 8GB-256GB Azul (Luminous Blue) Dual SIM"))).contains("CPH2699");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("OPPO Reno14 F 5G 8GB-256GB Verde (Luminous Green) Dual SIM")))
                .contains("CPH2743");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("OPPO Reno15 5G 8GB-512GB Blanco (Aurora White) Dual SIM")))
                .contains("CPH2825");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Smartphone OPPO Reno15 FS 5G 8Go RAM 512Go Chargeur"
                + " SuperVOOC 80W inclus"))).contains("CPH2801");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Oppo - Smartphone Pack Reno 16 Fs Noir 512go 5g + Enco Air5"
                + " Pro"))).contains("CPH2859");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Smartphone - OPPO - Reno16 Pro 5G - Blanc - 12 Go RAM -"
                + " 512 Go"))).contains("CPH2863");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("OPPO A6 Pro 5G 8GB-256GB Plata (Lunar Titanium) Dual SIM",
                "Smartphone Oppo A6 Pro 8 Go de RAM 256 Go Titane Lunaire gris",
                "OPPO A6 Pro 5G – 8GB RAM 256GB Lunar Titanium (gris) – Dual SIM IP69 AMOLED 120Hz")))
                .contains("CPH2781");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Smartphone OPPO Find X9 Pro 5G 16Go 512Go Blanc EU version")))
                .contains("CPH2791");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Smartphone OPPO Find X9 Ultra 1 To"))).contains("CPH2841");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("OPPO Find X10 5G Mist Grey 12+512 Go 80w chargeur et Enco"
                + " Clip2 inclus"))).contains("CPH2911");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("OPPO Find X10 Pro Max 16Go/512 Blanc"))).contains("CPH2913");
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Smartphone Oppo A6x 4G 4 Go/128 Go Noir Violet noir")))
                .contains("CPH2819");
        // a regulatory code given by a feed
        assertThat(oppo.resolveEprelModel("OPPO", List.of("CPH2689"))).contains("CPH2689");
        // sold as 4G and 5G: without network, nothing
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Smartphone Oppo Reno13 F 256 Go Bleu bleu"))).isEmpty();
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Smartphone Oppo A6 Pro 8 Go de RAM 256 Go"))).isEmpty();
        assertThat(oppo.resolveEprelModel("OPPO", List.of("OPPO A5 128 Go Noir"))).isEmpty();
        // other phones whose name contains a registered one
        assertThat(oppo.resolveEprelModel("OPPO", List.of("SMARTPHONE - Oppo Reno14 Pro 5G Blanc 12Go 512Go",
                "Oppo Reno 14 Pro Blanc 12/512GB"))).isEmpty();
        assertThat(oppo.resolveEprelModel("OPPO", List.of("OPPO Reno15 Pro Max 5G", "Oppo Reno 15 Pro Max 12/512GB"
                + " Doré"))).isEmpty();
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Smartphone Oppo Find X9S 12/512GB Orange", "Oppo Find X9S")))
                .isEmpty();
        assertThat(oppo.resolveEprelModel("OPPO", List.of("OPPO A54 5G 64Go Noir"))).isEmpty();
        assertThat(oppo.resolveEprelModel("OPPO", List.of("Coque pour OPPO Reno13 F 5G"))).isEmpty();
        assertThat(oppo.resolveEprelModel("ONEPLUS", List.of("OPPO Reno13 F 5G"))).isEmpty();
    }

    /** GOU-4694: titles of real catalogue products without EPREL data (products-moustik, prod, 2026-12-20). */
    @Test
    void onePlusTableResolvesRealCatalogueProducts() throws Exception {
        EprelModelAliasTable onePlus = table("oneplus.yml");
        assertThat(onePlus.resolveEprelModel("ONEPLUS", List.of("OnePlus 15 5G 256 Go Infinite Black")))
                .contains("CPH2747");
        assertThat(onePlus.resolveEprelModel("ONEPLUS", List.of("OnePlus 15R 5G Dual-SIM 256 Go Noir",
                "Smartphone Oneplus 15r 12 Gb Ram 512 Gb Charcoal"))).contains("CPH2769");
        assertThat(onePlus.resolveEprelModel("ONEPLUS", List.of("Smartphone OnePlus 13R 5G Débloqué Double SIM 12 Go/16"
                + " Go de RAM 256 Go/512 Go 12/512GB noir"))).contains("CPH2645");
        assertThat(onePlus.resolveEprelModel("ONEPLUS", List.of("OnePlus 13 5G 12 Go/256 Go Noir"))).contains("CPH2653");
        assertThat(onePlus.resolveEprelModel("ONEPLUS", List.of("Smartphone - ONEPLUS - OnePlus Nord 5 - 8 Go RAM -"
                + " 256 Go - AMOLED 144 Hz"))).contains("CPH2709");
        assertThat(onePlus.resolveEprelModel("ONEPLUS", List.of("OnePlus Nord CE5 5G 8+256GB Batterie 5200mAh")))
                .contains("CPH2719");
        assertThat(onePlus.resolveEprelModel("ONEPLUS", List.of("OnePlus Nord CE 6 5G 8/256 Go")))
                .contains("OnePlus Nord CE 6");
        // other phones whose name contains a registered one
        assertThat(onePlus.resolveEprelModel("ONEPLUS", List.of("Smartphone OnePlus 13s Double nano SIM 512 Go 6.32''"
                + " Noir"))).isEmpty();
        assertThat(onePlus.resolveEprelModel("ONEPLUS", List.of("OnePlus Nord 5G 12Go/256Go Bleu (Blue Marble) Dual"
                + " SIM", "Smartphone Nord 5G 128 Go Double SIM Gris onyx"))).isEmpty();
        assertThat(onePlus.resolveEprelModel("ONEPLUS", List.of("OnePlus Nord CE 5G 128 Go"))).isEmpty();
        assertThat(onePlus.resolveEprelModel("OPPO", List.of("OnePlus 15 5G 256 Go"))).isEmpty();
    }

    /** GOU-4694: the realme, Nothing and Fairphone tables are shipped disabled, so the vertical loader skips them. */
    @Test
    void realmeNothingAndFairphoneTablesAreShippedDisabledAndSkipped() throws Exception {
        assertThat(table("realme.yml").isEnabled()).isFalse();
        assertThat(table("nothing.yml").isEnabled()).isFalse();
        assertThat(table("fairphone.yml").isEnabled()).isFalse();
        assertThat(smartphones().getEprelModelAliases()).extracting(EprelModelAliasTable::getBrand)
                .doesNotContain("REALME", "NOTHING", "FAIRPHONE");
    }

    /**
     * GOU-4694: every realme, Nothing and Fairphone smartphone registered in EPREL (eprel-products, productGroup
     * smartphonestablets20231669, read on 2026-12-20) is in its table, except the realme codes whose name has two
     * records with different attributes (RMX5051 and RMX5054, RMX5056 and RMX5057, RMX5074 and RMX5078, RMX5070 and
     * RMX5079 for the P3 5G, RMX3943 and RMX3963 for the C75 5G, the two RMX5253 records): listed in comments.
     */
    @Test
    void realmeNothingAndFairphoneTablesCoverEverySmartphoneRegisteredInEprel() throws Exception {
        assertThat(table("realme.yml").getModels()).extracting(EprelModelAlias::eprelModel)
                .filteredOn(model -> model != null)
                .containsExactlyInAnyOrder("RMX3780", "RMX3834", "RMX3840", "RMX3842", "RMX3851", "RMX3853", "RMX3867",
                        "RMX3910", "RMX3933", "RMX3939", "RMX3941", "RMX3943", "RMX3997", "RMX5011", "RMX5061",
                        "RMX5061 Dream Edition", "RMX5070", "RMX5085", "RMX5107", "RMX5120", "RMX5131", "RMX5171",
                        "RMX5210", "RMX5258", "RMX5300", "RMX5303", "RMX5313", "RMX5363", "RMX5366", "RMX5378",
                        "RMX5399", "RMX5555");
        assertThat(table("nothing.yml").getModels()).extracting(EprelModelAlias::eprelModel)
                .filteredOn(model -> model != null)
                .containsExactlyInAnyOrder("A001T", "A009P", "A024", "A059", "A059P", "A069", "A069P");
        assertThat(table("fairphone.yml").getModels()).extracting(EprelModelAlias::eprelModel)
                .filteredOn(model -> model != null)
                .containsExactlyInAnyOrder("Fairphone 5 5G - Model: FP5", "Fairphone 5 5G - Model: FP5 /e/OS",
                        "The Fairphone (Gen.6) Model: FP6", "The Fairphone (Gen.6) Model: FP6 /e/OS",
                        "The Fairphone (Gen.6+) Model: FP6", "The Fairphone (Gen.6+) Model: FP6 /e/OS");
    }

    /** GOU-4694: titles of real catalogue products without EPREL data (products-moustik, prod, 2026-12-20). */
    @Test
    void realmeTableResolvesRealCatalogueProducts() throws Exception {
        EprelModelAliasTable realme = table("realme.yml");
        assertThat(realme.resolveEprelModel("REALME", List.of("Smartphone Realme 16 Pro 5G 8Go+256Go Violet Orchid"
                + " 200MP 6500mAh IP69 AMOLED 144Hz"))).contains("RMX5120");
        assertThat(realme.resolveEprelModel("REALME", List.of("Smartphone realme 16 5G - 256 Go / 6 Go RAM - Couleur"
                + " Blanc"))).contains("RMX5171");
        assertThat(realme.resolveEprelModel("REALME", List.of("SMARTPHONE Realme 14 5G StormTitanium 8Go Ram 256Go")))
                .contains("RMX5070");
        assertThat(realme.resolveEprelModel("REALME", List.of("Realme 14X 5G 6GB/128GB Verde (Peridot Green) Dual SIM")))
                .contains("RMX3943");
        assertThat(realme.resolveEprelModel("REALME", List.of("Realme GT 7 Pro 5G Dual-Sim 512 Go Gris Galaxie",
                "REALME GT7PRO 512GB GALAXY GREY"))).contains("RMX5011");
        assertThat(realme.resolveEprelModel("REALME", List.of("realme GT8 Pro 16Go+512Go Charge rapide 120W"
                + " Smartphone 5G"))).contains("RMX5210");
        assertThat(realme.resolveEprelModel("REALME", List.of("Smartphone Realme 12 Pro+ 5G Bleu 8Go 256Go")))
                .contains("RMX3840");
        assertThat(realme.resolveEprelModel("REALME", List.of("realme 12+ 5G 8 Go 256 Go"))).contains("RMX3867");
        assertThat(realme.resolveEprelModel("REALME", List.of("Smartphone realme C100 5G 4 Go RAM + 128 Go Batterie"
                + " 6600mAh Blooming Purple"))).contains("RMX5258");
        assertThat(realme.resolveEprelModel("REALME", List.of("Realme C71 4g 4 Go/256 Go Blanc Cygne (white Swan)"
                + " Double Sim"))).contains("RMX5303");
        assertThat(realme.resolveEprelModel("REALME", List.of("realme C75 17,1 cm (6.72\") Double SIM Android 14 4G"
                + " USB Type-C 8 Go 128 Go 5828 mAh Or"))).contains("RMX3941");
        assertThat(realme.resolveEprelModel("REALME", List.of("realme C63 17 cm (6.7\") Double SIM Android 14 4G USB"
                + " Type-C 8 Go 256 Go 5000 mAh Bleu"))).contains("RMX3939");
        assertThat(realme.resolveEprelModel("REALME", List.of("Realme Note 70t 4g 4 Go/64 Go Or (gold) Double Sim")))
                .contains("RMX5313");
        assertThat(realme.resolveEprelModel("REALME", List.of("Smartphone realme Note 60 en couleur Marble Black avec"
                + " écran 6.74 90Hz HD+, 720 x 1600 pixels, 6GB RAM + 128GB"))).contains("RMX3933");
        assertThat(realme.resolveEprelModel("REALME", List.of("Smartphone - REALME - Realme P4 Lite - 674 IPS 90Hz -"
                + " 4Go/64Go - 6300mAh IP54 MIL-STD-810H"))).contains("RMX5378");
        assertThat(realme.resolveEprelModel("REALME", List.of("realme GT 7 Dream Edition 16 Go 512 Go")))
                .contains("RMX5061 Dream Edition");
        assertThat(realme.resolveEprelModel("REALME", List.of("realme GT 7 12 Go 256 Go"))).contains("RMX5061");
        // two codes with different batteries: the name resolves nothing and does not fall back to a shorter one
        assertThat(realme.resolveEprelModel("REALME", List.of("realme 14 Pro+ 5G 8GB+256GB 6.83-inch FHD+ 120Hz"
                + " AMOLED screen 6000mAh battery"))).isEmpty();
        assertThat(realme.resolveEprelModel("REALME", List.of("Realme 14 Pro 5G 8 Go 256 Go"))).isEmpty();
        assertThat(realme.resolveEprelModel("REALME", List.of("realme 14T 5G 256 Go"))).isEmpty();
        assertThat(realme.resolveEprelModel("REALME", List.of("realme C75 5G 128 Go"))).isEmpty();
        // a name sold as 4G and 5G, or naming several phones, resolves with its network or suffix only
        assertThat(realme.resolveEprelModel("REALME", List.of("realme C65 128 Go"))).isEmpty();
        assertThat(realme.resolveEprelModel("REALME", List.of("realme C65 4G 128 Go"))).contains("RMX3910");
        assertThat(realme.resolveEprelModel("REALME", List.of("realme C100 128 Go"))).isEmpty();
        // phones without record whose name contains a registered one do not fall back to it
        assertThat(realme.resolveEprelModel("REALME", List.of("realme Note 60x 64 Go"))).isEmpty();
        assertThat(realme.resolveEprelModel("REALME", List.of("realme C63 5G 128 Go"))).isEmpty();
        assertThat(realme.resolveEprelModel("REALME", List.of("realme C75x 128 Go"))).isEmpty();
        // "Android 14 5G" in an Icecat title is not the realme 14 5G
        assertThat(realme.resolveEprelModel("REALME", List.of("realme 14x 5G 17,1 cm (6.67\") Double SIM Android 14 5G"
                + " USB Type-C 8 Go 256 Go 6000 mAh"))).contains("RMX3943");
        assertThat(realme.resolveEprelModel("REALME", List.of("realme GT 6 17,2 cm (6.78\") Double SIM Android 14 5G USB"
                + " Type-C 12 Go 256 Go 5500 mAh"))).isEmpty();
        assertThat(realme.resolveEprelModel("REALME", List.of("realme 15 Pro 5G 17,4 cm (6.8\") Double SIM Android 16 5G"
                + " USB Type-C 12 Go 256 Go 7000 mAh"))).isEmpty();
        // a capacity in Go is not the realme 16
        assertThat(realme.resolveEprelModel("REALME", List.of("realme GT 8Go/256Go - Blanc"))).isEmpty();
        assertThat(realme.resolveEprelModel("REALME", List.of("Coque pour realme 16 Pro 5G"))).isEmpty();
        assertThat(realme.resolveEprelModel("XIAOMI", List.of("realme 16 Pro 5G"))).isEmpty();
    }

    /** GOU-4694: titles of real catalogue products without EPREL data (products-moustik, prod, 2026-12-20). */
    @Test
    void nothingTableResolvesRealCatalogueProducts() throws Exception {
        EprelModelAliasTable nothing = table("nothing.yml");
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("Smartphone Nothing Phone (4a) Pro Black 12+256gb",
                "Nothing 4a Pro 17,4 Cm (6.83\") Double Sim Android 16.0 5g 12 Go 256 Go 5080 Mah Noir",
                "Smartphone Nothing Phone 4a Pro 12 Go 256 Go Noir Corning Gorilla Glass 7i"))).contains("A069P");
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("Smartphone - NOTHING - Nothing Phone (4a) 5G - Blanc -"
                + " 8 Go RAM 256 Go- Triple Caméra Snapdragon 7s Gen 4 AMOLED 1 5K 120Hz"))).contains("A069");
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("Nothing Phone (3) 5G Dual-SIM 256 Go Noir",
                "Smartphone Nothing Phone 3 256gb Noir", "Phone 3 256GB Noir"))).contains("A024");
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("Smartphone NOTHING Phone 3A Lite Noir 128Go",
                "Nothing Phone (3a) Lite 8GB 128GB 6.77 AMOLED 5G Dual SIM"))).contains("A001T");
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("Smartphone Nothing PHONE (3A) 8/128GB NOIR",
                "Nothing Phone (3a) Noir (8 Go / 128 Go)"))).contains("A059");
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("Smartphone Nothing PHONE (3A) PRO 12/256GB GRIS")))
                .contains("A059P");
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("Smartphone - NOTHING - Phone (4b) - 128 Go - Bleu")))
                .contains("A009P");
        // phones without EPREL record
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("Nothing Phone (2a) 5G Dual-SIM 128 Go Blanc",
                "Smartphone Nothing Phone 2a 6,7\" 5G Double nano SIM 128 Go Blanc"))).isEmpty();
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("Nothing Phone (1) 128 Go - Noir - Débloqué")))
                .isEmpty();
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("CMF Phone 3 Pro 256 Go"))).isEmpty();
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("CMF by Nothing Phone 3 Pro 8 Go 256 Go"))).isEmpty();
        assertThat(nothing.resolveEprelModel("NOTHING", List.of("Coque pour Nothing Phone (3)"))).isEmpty();
        assertThat(nothing.resolveEprelModel("REALME", List.of("Nothing Phone (3)"))).isEmpty();
    }

    /** GOU-4694: titles of real catalogue products without EPREL data (products-moustik, prod, 2026-12-20). */
    @Test
    void fairphoneTableResolvesRealCatalogueProducts() throws Exception {
        EprelModelAliasTable fairphone = table("fairphone.yml");
        assertThat(fairphone.resolveEprelModel("FAIRPHONE", List.of("Fairphone (Gen. 6) 256 Go Vert",
                "Smartphone - FAIRPHONE - Fairphone 6 - 8 Go RAM - 256 Go - Vert Forêt - 5G",
                "Fairphone The (Gen 6), 16 cm (6.31'), 8 Go, 256 Go, 50 MP, Android 15, Vert F6FPHN-2GR-EU1",
                "Smartphone FAIRPHONE Durable Génération 6 - Vert 256Go 5G")))
                .contains("The Fairphone (Gen.6) Model: FP6");
        // the Gen. 6+ is another phone: its "+" is read, so it never falls back to the Gen. 6
        assertThat(fairphone.resolveEprelModel("FAIRPHONE", List.of("Smartphone Fairphone 6+ 6,31\" 5G Double SIM 256"
                + " Go Bleu Cobalt", "The Fairphone (Gen 6+)", "Le Fairphone (Gen. 6+)",
                "Fairphone (Gen. 6+) Bleu Cobalt (12 Go / 256 Go)", "6+ 6,31\" 5G Double SIM 256 Go Bleu Cobalt")))
                .contains("The Fairphone (Gen.6+) Model: FP6");
        assertThat(fairphone.resolveEprelModel("FAIRPHONE", List.of("Fairphone 5 128 Go Noir mat",
                "Smartphone Fairphone 5 6,46\" 5G Double SIM 128 Go Noir mat", "Fairphone 5")))
                .contains("Fairphone 5 5G - Model: FP5");
        assertThat(fairphone.resolveEprelModel("FAIRPHONE", List.of("The Fairphone (Gen. 6) with /e/OS")))
                .contains("The Fairphone (Gen.6) Model: FP6 /e/OS");
        assertThat(fairphone.resolveEprelModel("FAIRPHONE", List.of("Fairphone (Gen. 6+) /e/OS 256 Go")))
                .contains("The Fairphone (Gen.6+) Model: FP6 /e/OS");
        assertThat(fairphone.resolveEprelModel("FAIRPHONE", List.of("Fairphone 5 /e/OS 256 Go")))
                .contains("Fairphone 5 5G - Model: FP5 /e/OS");
        assertThat(fairphone.resolveEprelModel("FAIRPHONE", List.of("Fairphone 6 /e/OS 256 Go",
                "Fairphone (Gen. 6) avec /e/OS"))).contains("The Fairphone (Gen.6) Model: FP6 /e/OS");
        assertThat(fairphone.resolveEprelModel("FAIRPHONE", List.of("Coque pour Fairphone 5"))).isEmpty();
        // offers of a Fairphone 4 and a Fairphone 5 merged under one GTIN resolve nothing
        assertThat(fairphone.resolveEprelModel("FAIRPHONE", List.of("Smartphone Fairphone 4 noir RAM 8 Go stockage"
                + " 256 Go", "Fairphone 5 5G 8 Go 256 Go"))).isEmpty();
        assertThat(fairphone.resolveEprelModel("NOTHING", List.of("Fairphone 5"))).isEmpty();
    }

    /**
     * GOU-4694: a {@code +} glued to a number is read "Plus" in the enabled Apple and Samsung tables too; a capacity
     * such as {@code 8+ 256 Go} names no phone.
     */
    @Test
    void plusAfterANumberResolvesInEnabledTables() throws Exception {
        assertThat(appleTable().resolveEprelModel("APPLE", List.of("iPhone 15+ 128 Go"))).contains("A3094");
        assertThat(samsungTable().resolveEprelModel("SAMSUNG", List.of("Galaxy S 24+ 256 Go")))
                .contains("SM-S926B/DS");
        assertThat(appleTable().resolveEprelModel("APPLE", List.of("8+ 256 Go"))).isEmpty();
        assertThat(samsungTable().resolveEprelModel("SAMSUNG", List.of("8+ 256 Go"))).isEmpty();
    }
}
