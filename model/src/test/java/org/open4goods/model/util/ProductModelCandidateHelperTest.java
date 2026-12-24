package org.open4goods.model.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper.ModelCandidateSource;
import org.open4goods.model.util.ProductModelCandidateHelper.TitleModelExtraction;

class ProductModelCandidateHelperTest
{
    @Test
    void expandedCandidatesIncludesSeparatorVariants()
    {
        Product product = new Product(1L);
        product.addModel("WRIC 3C34 PE");
        product.setAkaModels(Set.of("W7X82O-W"));

        List<String> candidates = ProductModelCandidateHelper.expandedCandidates(product);

        assertTrue(candidates.contains("WRIC 3C34 PE"));
        assertTrue(candidates.contains("WRIC-3C34-PE"));
        assertTrue(candidates.contains("WRIC3C34PE"));
        assertTrue(candidates.contains("W7X82O-W"));
        assertTrue(candidates.contains("W7X82O W"));
        assertTrue(candidates.contains("W7X82OW"));
    }

    @Test
    void sanitiseRejectsInternalReferencesAndDimensionCodes()
    {
        List<String> candidates = ProductModelCandidateHelper.sanitise(List.of(
                "813276",
                "874538",
                "568X500X430MM",
                "W7X82OW",
                "WRIC 3C34 PE",
                "AB"), 3, 3);

        assertIterableEquals(List.of("WRIC 3C34 PE", "W7X82OW"), candidates);
    }

    @Test
    void normaliseAndCompactAreAsciiAndAlphanumeric()
    {
        assertEquals("cafe wric 3c34 pe", ProductModelCandidateHelper.normalizePhrase("Café WRIC-3C34 PE"));
        assertEquals("cafewric3c34pe", ProductModelCandidateHelper.compactModel("Café WRIC-3C34 PE"));
        assertNull(ProductModelCandidateHelper.normalizePhrase(" - "));
    }

    @Test
    void humanSearchCandidateRejectsBareNumericReferences()
    {
        assertFalse(ProductModelCandidateHelper.isHumanSearchCandidate("813276"));
        assertFalse(ProductModelCandidateHelper.isHumanSearchCandidate("568X500X430MM"));
        assertTrue(ProductModelCandidateHelper.isHumanSearchCandidate("IPHONE15PRO-256-BLUE"));
    }

    @Test
    void cleanForStorageKeepsConciseManufacturerModelCodes()
    {
        assertEquals("SM-S921B/DS", ProductModelCandidateHelper.cleanForStorage(" sm-s921b/ds "));
        assertEquals("NV7B4550VAS/U1", ProductModelCandidateHelper.cleanForStorage("NV7B4550VAS/U1"));
        assertEquals("FS1600H", ProductModelCandidateHelper.cleanForStorage("FS1600H"));
    }

    @Test
    void cleanForStorageRejectsNoisyMerchantTitlesAndWeakVariants()
    {
        assertNull(ProductModelCandidateHelper.cleanForStorage(
                "SMARTPHONE GT7 PRO 6,78 5G DOUBLE NANO SIM 512 GO GRIS"));
        assertNull(ProductModelCandidateHelper.cleanForStorage("12GO/512GO"));
        assertNull(ProductModelCandidateHelper.cleanForStorage("56X55X59"));
        assertNull(ProductModelCandidateHelper.cleanForStorage("6941764449275"));
        assertNull(ProductModelCandidateHelper.cleanForStorage(
                "Refrigerateur vitre professionnel grande capacite blanc"));
    }

    @Test
    void namedModelsRequireStrongEvidence()
    {
        assertNull(ProductModelCandidateHelper.cleanForStorage("My Time", ModelCandidateSource.DATASOURCE_REFERENTIAL));
        assertEquals("My Time", ProductModelCandidateHelper.cleanForStorage(" My Time ",
                ModelCandidateSource.OFFICIAL_TEXT));
    }

    @Test
    void detectsSiblingDriftFamilies()
    {
        assertTrue(ProductModelCandidateHelper.isSiblingDrift("4D 511", "4D 515"));
        assertFalse(ProductModelCandidateHelper.isSiblingDrift("SM-S921B/DS", "SM-S921B/DS"));
        assertFalse(ProductModelCandidateHelper.isSiblingDrift("WRIC 3C34 PE", "W7X82O-W"));
    }

    // --- extractModelsFromTitles ---

    @Test
    void extractModelsFromTitlesReturnsEmptyForNullOrBlankInput()
    {
        assertTrue(ProductModelCandidateHelper.extractModelsFromTitles(null).isEmpty());
        assertTrue(ProductModelCandidateHelper.extractModelsFromTitles(List.of()).isEmpty());
        assertTrue(ProductModelCandidateHelper.extractModelsFromTitles(List.of("  ", "")).isEmpty());
    }

    @Test
    void extractModelsFromTitlesPicksBestTvModel()
    {
        TitleModelExtraction result = ProductModelCandidateHelper.extractModelsFromTitles(
                List.of("Samsung HG32EJ690WE television"));
        assertFalse(result.isEmpty());
        assertEquals("HG32EJ690WE", result.best());
    }

    @Test
    void extractModelsFromTitlesPrefixPreservationSmG991b()
    {
        // SM- prefix must survive; without it EPREL compact matching is weaker
        TitleModelExtraction result = ProductModelCandidateHelper.extractModelsFromTitles(
                List.of("Samsung Galaxy SM-G991B 128Go smartphone"));
        assertFalse(result.isEmpty());
        assertTrue(result.ranked().contains("SM-G991B"),
                "Expected SM-G991B in ranked candidates but got: " + result.ranked());
    }

    @Test
    void extractModelsFromTitlesElectsByFrequencyThenShortest()
    {
        // HG32EJ690WE appears twice, AB1234XY once — frequency wins
        TitleModelExtraction result = ProductModelCandidateHelper.extractModelsFromTitles(List.of(
                "Samsung HG32EJ690WE TV",
                "HG32EJ690WE 32 pouces",
                "AB1234XY display"));
        assertEquals("HG32EJ690WE", result.best());
    }

    @Test
    void extractModelsFromTitlesRejectsMeasureAndUnitTokens()
    {
        // All of these should be rejected as false positives
        assertTrue(ProductModelCandidateHelper.extractModelsFromTitles(
                List.of("TV 55POUCES", "Ecran 144HZ", "Ampli 1000W")).isEmpty());
    }

    @Test
    void extractModelsFromTitlesRejectsResolutions()
    {
        assertTrue(ProductModelCandidateHelper.extractModelsFromTitles(
                List.of("dalle 1920x1080", "panel 3840X2160")).isEmpty());
    }

    @Test
    void extractModelsFromTitlesRejectsStorageVariants()
    {
        assertTrue(ProductModelCandidateHelper.extractModelsFromTitles(
                List.of("Smartphone 256GO", "Disque 12GO/512GO")).isEmpty());
    }

    @Test
    void extractModelsFromTitlesRejectsCategoryWords()
    {
        assertTrue(ProductModelCandidateHelper.extractModelsFromTitles(
                List.of("SMARTPHONE", "TELEVISEUR", "REFRIGERATEUR")).isEmpty());
    }

    @Test
    void extractModelsFromTitlesRejectsDegenerateAndGtinCodes()
    {
        assertTrue(ProductModelCandidateHelper.extractModelsFromTitles(
                List.of("dimension 568X500X430MM", "ref 813276", "gtin 6941764449275")).isEmpty());
    }

    @Test
    void extractModelsFromTitlesApplianceTitle()
    {
        TitleModelExtraction result = ProductModelCandidateHelper.extractModelsFromTitles(
                List.of("Bosch SMV4HVX31E lave-vaisselle integrable"));
        assertFalse(result.isEmpty());
        assertEquals("SMV4HVX31E", result.best());
    }

    /** GOU-4248: the EPREL identifiers of attached records read in production (GOU-4247), all rejected before. */
    private static final List<String> EPREL_RECORD_MODELS = List.of("C69", "C26", "G6", "G5", "T8", "A50", "V50",
            "CONSTRUCTION 3 5G", "CONSTRUCTION 3 THERMAL 5G", "02428");

    @Test
    void storageRulesRejectTheEprelRecordModelsOfGou4247() {
        // the behaviour of main, kept for every source and for the flag off
        EPREL_RECORD_MODELS.forEach(model -> assertNull(
                ProductModelCandidateHelper.cleanForStorage(model, ModelCandidateSource.EPREL), model));
    }

    @Test
    void eprelRecordModelIsKeptAsIs() {
        EPREL_RECORD_MODELS.forEach(model -> assertEquals(model,
                ProductModelCandidateHelper.cleanEprelRecordModel(model), model));
        assertEquals("C69", ProductModelCandidateHelper.cleanEprelRecordModel("  c69. "));
        assertEquals("CONSTRUCTION 3 5G",
                ProductModelCandidateHelper.cleanEprelRecordModel("Construction\u00a0 3   5G"));
        assertEquals("SM-A566B/DS", ProductModelCandidateHelper.cleanEprelRecordModel("SM-A566B/DS"));
    }

    @Test
    void eprelRecordModelNeedsTwoLettersOrDigitsAndTheStoredModelLimits() {
        assertNull(ProductModelCandidateHelper.cleanEprelRecordModel(null));
        assertNull(ProductModelCandidateHelper.cleanEprelRecordModel("  "));
        assertNull(ProductModelCandidateHelper.cleanEprelRecordModel("-"));
        assertNull(ProductModelCandidateHelper.cleanEprelRecordModel("X"));
        assertNull(ProductModelCandidateHelper.cleanEprelRecordModel("A B C D E F"));
        assertNull(ProductModelCandidateHelper.cleanEprelRecordModel("A".repeat(49)));
    }

    @Test
    void eprelRecordModelIsNeverASearchKey() {
        // the EPREL searches by model (expandedCandidates) clean the stored model with the strict rules
        EPREL_RECORD_MODELS.forEach(model -> {
            Product product = new Product(1L);
            product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, model);
            assertTrue(ProductModelCandidateHelper.hardenedCandidates(product).isEmpty(), model);
            assertTrue(ProductModelCandidateHelper.expandedCandidates(product).isEmpty(), model);
        });
    }

    /** Technical tokens stored as laptop models in beta (GOU-4316), and their neighbours. */
    private static final List<String> TECHNICAL_TOKENS = List.of(
            "DDR5-SDRAM", "DDR3-SDRAM", "LPDDR5X", "LPDDR5-SDRAM", "DDR4-3200", "GDDR6", "RAM-512GO", "8192MO",
            "802.11BE", "802.11AX", "802.11AC", "802.11AC/AX", "WIFI6E", "WI-FI 7",
            "SSD512GO", "SSD512", "256SSD", "480SSD", "512GB SSD", "HDD1TO",
            "I5-6300U", "I7-1255U", "I5-1145G7", "I9-13905H", "I5-GEN12", "I7-11E", "I5-7Y54", "I3-1000NG4",
            "M3-8100Y", "1135G7", "N100/N150", "X1E-80-100", "RYZEN 7 7730U", "ULTRA 7 155H", "CORE ULTRA 5 125U",
            "4.7GHZ", "2.4 GHZ", "14C/20T", "8C/16T", "WIN11PRO", "WIN10RP", "WINDOWS 11",
            // a memory, Wi-Fi or storage prefix, whatever follows
            "DDR4-3200MHZ", "DDR5-5600MT/S", "DDR4-SODIMM", "LPDDR5X-8533MT/S", "LPDDR5X-RAM", "GDDR6X-8GB",
            "SSDNVME512GO", "SSD512GB-NVME", "SSD-M.2", "802.11AX-WIFI6", "802.11AX/BT5.2",
            // bare processor, graphics, connectors, operating system and combined memory
            "7840HS", "7535HS", "13420H", "8940HX", "1255U", "N4020", "N100", "R5-5500U", "CORE I7-1255U",
            "CELERON N4500", "RTX4060", "RTX3050TI", "RTX 4070", "GTX1650", "UHD620", "UHD GRAPHICS 620", "MX550",
            "HDMI2.1", "USB3.2", "USB-C", "BT5.3", "W11-PRO", "W10PRO", "16GBDDR4", "8GO-DDR5", "PC4-25600",
            // title fragments glued to a technical token, elected once the stored token was removed (beta)
            "I7-6600U-NVIDIA", "I5/8/250SSD", "14C/20TJUSQU", "6C-12T", "1.6GHZCORE", "64.98WH", "15.6FHD-INTEL",
            "156FHD", "11PRO-RJ45-ORDINATEUR", "PRO-RJ45-ORDINATEUR", "RJ45HDMI", "WIN10PRO64",
            // processor with the HQ suffix and bare graphics card, still elected on beta (GOU-4687)
            "7700HQ", "7820HQ", "6700HQ", "5070TI", "5070 TI", "4060TI", "4070SUPER", "7900XT", "RTX5070TI",
            "GTX1050TI",
            // processors, whole or truncated, still elected on beta (GOU-4881)
            "4800MQ", "4810MQ", "2670QM", "4940MX", "920XM", "4750GE", "I3-N305", "I3-N355", "CORE I3-N305",
            "U5-226V", "U9-185H", "U7-255U", "C9-270H", "CORE5-120U", "7-7840HS", "PRO-125H", "PRO-2500U",
            "A4-3310MX", "M3-6Y30", "X5-Z8350", "E-2276M", "X1P-26", "X1P-42-100", "X2E-78-100", "MTK6769",
            "INTEL6500Y", "CORE2DUO", "10-CORE", "6500Y-8GO", "6500Y-WINDOWS11", "7430U-16GO", "M3-8100Y-DDR3",
            "N95-16GO", "N510516GO", "3500U/3200U/N150/N95", "N5095/N4200", "3200U-360", "GO/256", "6600H-16", "R3-3200U16GB", "I316GO",
            "N95-NVIDIA",
            // screen, storage, battery, connectors and Wi-Fi glued to another word (GOU-4881)
            "FHD-16", "FHD-16GO", "FHD1920", "15.6IPS", "15.6-INTEL", "16-INTEL", "156-INTEL", "GAMER-156FHD",
            "PORTABLE15.6FHD-INTEL", "1000GO", "512GO", "RAM1TB", "STOCKAGE512GO", "256SSDW11", "1TOSSDW11",
            "256GB/SSD", "512GOROM", "PRO-5000MAH", "HDMI/USB3.2/JACK3.5", "PRO-HDMI/USB3.2/JACK3.5",
            "WIFI5-WINDOWS", "WIFI/BT5.0/GPS", "USB3.2BT5WIFI5", "BT5.0HDMI", "11PROWIFI5HDMI", "11PRO-AZERTY",
            "2-EN-1-INTEL",
            // processors, graphics cards and title fragments still elected on beta (GOU-5026)
            "AMD RYZEN3 3200U 2", "X2P-42-100/4", "MX330-16", "MX330-RAM", "2050-DDR5", "URS/16", "URS-16", "URS/12",
            "ZEN38C-16TJUSQU", "15,6\" FHD", "BT5WIFI5USB3.2", "CHER24GO", "5000MAHX2");

    /** Real models close to the tokens, which must stay accepted. */
    private static final List<String> REAL_MODELS = List.of(
            "82XV00ABFR", "UX3405MA", "15-FD0047NF", "83UU001CFR", "83V4002FIX", "82YU00U8FR", "T470S", "X543BA",
            "15AMN8", "W4Z03AW", "SM-G991B", "HG32EJ690WE", "I5-SERIES-1", "AX3000-PRO", "WW90T534DAW",
            "FA506NFR", "G614PM", "R31831EI", "R31842I", "W11 PRO",
            "15-FA1010SF", "17-CN3002NF", "16ARP10", "90NB0TY6-M02ZP0", "A15-TUF506NFR-HN004W", "55UHD7000",
            "43FHD20", "UX3405CA", "X1704VA", "R5-SERIES", "N4020X1", "USB3BOX", "W1100-PRO",
            "QE55Q80C", "OLED55C3", "KD-65X85L", "SMS4HVI33E", "GF63 THIN 12VE",
            // neighbours of the GOU-4687 tokens
            "83GW00HUFR", "FA608UMI", "FA608WV", "7J0V2EA", "8F0X5EA",
            // neighbours of the GOU-4881 tokens, all read on beta or production except the last line
            "X9-15P", "A315-54K-55YJ", "AG15-72P-5045", "S340-15API", "15IAN8", "16IRX10", "14-IIL", "PRO 14 PC14250",
            "EP2-08256", "ZGM-00012", "98N87ET", "MT645 G8", "RX16-6900HX", "CORE-M5", "CORE-X5", "N17C8SL512S/1", "BT5X0EA",
            "15.6-SERIES", "FHD-S240", "WIFI-C200", "4800MQX", "U5-SERIES", "X1P-SERIES",
            // battery and test strips read in the open data, then neighbours of the GOU-5026 tokens, read on production
            // except the last line
            "MX420-1", "URS-14",
            "MX303FN/A", "MX313Y/A", "MX2J3Y/A", "MX570A", "BT5W9EA", "BT6S8EA", "BT8G0EA",
            "MX330-16IML", "2050-DDR5X1", "URSA-16", "X2P-42-100/4FR", "ZEN38C-16", "CHER24GO1", "5000MAHX2-FR");

    @Test
    void technicalTokensAreNeverModels()
    {
        TECHNICAL_TOKENS.forEach(token -> {
            assertTrue(ProductModelCandidateHelper.isTechnicalSpecToken(token), token);
            assertFalse(ProductModelCandidateHelper.isPersistableModelCandidate(token), token);
            for (ModelCandidateSource source : ModelCandidateSource.values()) {
                assertNull(ProductModelCandidateHelper.cleanForStorage(token, source), token + " " + source);
            }
        });
    }

    @Test
    void realModelsCloseToTechnicalTokensStayAccepted()
    {
        REAL_MODELS.forEach(model -> {
            assertFalse(ProductModelCandidateHelper.isTechnicalSpecToken(model), model);
            assertEquals(model, ProductModelCandidateHelper.cleanForStorage(model), model);
        });
    }

    @Test
    void extractModelsFromTitlesSkipsTechnicalTokensOfLaptopTitles()
    {
        TitleModelExtraction result = ProductModelCandidateHelper.extractModelsFromTitles(List.of(
                "Lenovo IdeaPad Slim 3 83UU001CFR Intel Core i5-13420H 16 Go DDR5-SDRAM 512 Go SSD Wi-Fi 6 (802.11ax)",
                "PC portable Lenovo i5-13420H DDR5-SDRAM 802.11AX 15,6 pouces",
                "Lenovo 83UU001CFR DDR5-SDRAM 802.11ax"));

        assertEquals("83UU001CFR", result.best());
        assertIterableEquals(List.of("83UU001CFR"), result.ranked());
    }

    /** Manufacturer references read as a dimension or a measure before GOU-4335. */
    private static final List<String> REFERENCES_CLOSE_TO_DIMENSIONS = List.of(
            "21X0000TFR", "21X00011FR", "21X2003JFR", "21K5000AFR", "A515-58M", "A315-59", "A514-54G",
            "A515-51G-538N", "SF314-58G-55WG", "98X11K");

    /** Dimensions and measures that stay rejected. */
    private static final List<String> DIMENSIONS = List.of(
            "55X32", "1920X1080", "60X60", "2M", "5KG", "56X55X59", "568X500X430MM", "60x60cm", "L60XP60XH85CM",
            "1920X1080P", "2X400ML", "2X8GB", "2X20W", "GF1150ND1-1KG", "B590/I3-2328M", "CABLE-2M");

    @Test
    void manufacturerReferencesAreNotDimensions()
    {
        REFERENCES_CLOSE_TO_DIMENSIONS.forEach(model -> {
            assertTrue(ProductModelCandidateHelper.isPersistableModelCandidate(model), model);
            assertEquals(model, ProductModelCandidateHelper.cleanForStorage(model), model);
            assertTrue(ProductModelCandidateHelper.isHumanSearchCandidate(model), model);
        });
    }

    @Test
    void dimensionsStayRejected()
    {
        DIMENSIONS.forEach(dimension -> {
            assertFalse(ProductModelCandidateHelper.isPersistableModelCandidate(dimension), dimension);
            assertNull(ProductModelCandidateHelper.cleanForStorage(dimension), dimension);
        });
    }

    @Test
    void extractModelsFromTitlesKeepsLenovoAndAcerReferences()
    {
        assertEquals("21X0000TFR", ProductModelCandidateHelper.extractModelsFromTitles(List.of(
                "Lenovo ThinkPad P14s Gen 7 21X0 - 14\" Ryzen AI 7 PRO 450 32 Go RAM 1 To SSD AMD Radeon 860M",
                "Lenovo ThinkPad P14s Gen 7 (21X0000TFR)")).best());
        assertEquals("A515-58M", ProductModelCandidateHelper.extractModelsFromTitles(List.of(
                "Acer Aspire 5 A515-58M 15,6 pouces Intel Core i5-1335U 16 Go 512 Go SSD")).best());
    }

    @Test
    void eprelRecordModelIsNeverATechnicalToken()
    {
        assertNull(ProductModelCandidateHelper.cleanEprelRecordModel("DDR5-SDRAM"));
        assertNull(ProductModelCandidateHelper.cleanEprelRecordModel(" lpddr4x "));
        assertNull(ProductModelCandidateHelper.cleanEprelRecordModel("802.11ax"));
        assertEquals("G614PM", ProductModelCandidateHelper.cleanEprelRecordModel("g614pm"));
    }

    /** Category words and shop names stored as laptop models on beta (GOU-4328, 17/12/2026). */
    private static final List<String> CATEGORY_OR_SHOP_NAMES = List.of(
            "PC PORTABLE", "ORDINATEUR PORTABLE", "ULTRABOOK", "PORTABLE-15.6", "123CONSOMMABLES", "PC",
            "LAPTOP", "NOTEBOOK", "PC PORTABLE 15", "Ordinateur portable", "ULTRABOOKS", "PORTABLE 14.0");

    /** Named models and references that contain a category word elsewhere than at the start. */
    private static final List<String> NAMED_MODELS = List.of(
            "OMEN Transcend 14", "Galaxy Book4", "ThinkPad X1 Carbon", "Surface Laptop 7", "ZenBook 14");

    @Test
    void categoryWordsAndShopNamesAreNeverModels()
    {
        CATEGORY_OR_SHOP_NAMES.forEach(value -> {
            assertFalse(ProductModelCandidateHelper.isPersistableModelCandidate(value), value);
            assertFalse(ProductModelCandidateHelper.isNamedModel(value), value);
            assertNull(ProductModelCandidateHelper.cleanEprelRecordModel(value), value);
            for (ModelCandidateSource source : ModelCandidateSource.values()) {
                assertNull(ProductModelCandidateHelper.cleanForStorage(value, source), value + " " + source);
            }
        });
    }

    @Test
    void referenceAfterCategoryWordsIsKept()
    {
        for (ModelCandidateSource source : ModelCandidateSource.values()) {
            assertEquals("T460", ProductModelCandidateHelper.cleanForStorage("ORDINATEUR PORTABLE T460", source), source.name());
            assertEquals("15S-FQ5000NF", ProductModelCandidateHelper.cleanForStorage("PC Portable - 15s-fq5000nf", source), source.name());
            assertNull(ProductModelCandidateHelper.cleanForStorage("PC PORTABLE DDR5-SDRAM", source), source.name());
        }
        assertEquals("T460", ProductModelCandidateHelper.cleanForStorage("ORDINATEUR PORTABLE T460"));
        assertFalse(ProductModelCandidateHelper.isPersistableModelCandidate("ORDINATEUR PORTABLE T460"));
    }

    @Test
    void namedModelsWithCategoryWordsStayAccepted()
    {
        NAMED_MODELS.forEach(model -> {
            assertFalse(ProductModelCandidateHelper.isCategoryOrShopName(model), model);
            assertEquals(model.toUpperCase(java.util.Locale.ROOT), ProductModelCandidateHelper.cleanForStorage(model, ModelCandidateSource.OFFICIAL_METADATA).toUpperCase(java.util.Locale.ROOT), model);
        });
        REAL_MODELS.forEach(model -> assertFalse(ProductModelCandidateHelper.isCategoryOrShopName(model), model));
    }
}
