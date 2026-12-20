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
}
