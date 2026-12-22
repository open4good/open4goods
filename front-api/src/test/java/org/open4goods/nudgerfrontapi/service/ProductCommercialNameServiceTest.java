package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelModelAlias;
import org.open4goods.model.eprel.EprelModelAliasTable;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.services.serialisation.service.SerialisationService;

/**
 * Unit tests for {@link ProductCommercialNameService} and the label built by
 * {@link ProductSeoMetaService#commercialLabel} (GOU-3016, network GOU-3024), on real smartphones of the production
 * index.
 */
class ProductCommercialNameServiceTest {

    /** galaxy-a17, GTIN 8806097651192: offer names copied from the production index on 2026-11-29. */
    private static final List<String> GALAXY_A17 = List.of(
            "Samsung Galaxy S25 FE 8/128 Go Noir 6,7 5G Double SIM Android 16",
            "Samsung Galaxy A17 4 Go 128 Go Noir",
            "Samsung Galaxy A17 17 cm (6.7\") Double SIM hybride 4G USB Type-C 4 Go 128 Go 5000 mAh Noir",
            "Samsung Galaxy A17 6.7\" Double SIM hybride 4G USB Type-C 4 Go 128 Go 5000 mAh Noir",
            "Samsung Galaxy A17 - smartphone - 128 Go - GSM",
            "Samsung Galaxy A17 - 4G smartphone",
            "Smartphone SAMSUNG GALAXYA17NOIR",
            "Galaxy A17 4G A17 4G 128 Go noir",
            "Samsung Galaxy A17 , 17 cm (6.7'), 1080 x 2340 pixels, 4 Go, 128 Go, 50 MP, Noir SM-A175FZKBEUB",
            "Smartphone Samsung Galaxy A17 Noir - 128 Go - 4 Go RAM",
            "Galaxy A17 Noir 128 Go",
            "SAMSUNG Galaxy A17 Smartphone 128 Go Noir - Version Française",
            "Galaxy A17 4G Noir 128 GO",
            "Smartphone Galaxy A17 4G 128 Go Noir SAMSUNG",
            "SAMSUNG Galaxy A17 Smartphone 128 Go Noir - Version Française",
            "Samsung Galaxy A17 17 cm (6.7\") Double SIM Android 15 4G USB Type-C 4 Go 128 Go 5000 mAh Noir",
            "Smartphone Samsung Galaxy A17 4g 128go Noir",
            "Smartphone SAMSUNG Galaxy A17 Noir 128Go 4G",
            "A17",
            "Samsung Galaxy A17",
            "SAMSUNG A17 Noir 128 Go",
            "SAMSUNG A17 Noir 128 Go",
            "SMARTPHONE SAMSUNG GALAXY A17 6,7 NANO SIM 128 GO NOIR",
            "Smartphone Samsung Galaxy A17 Noir 128 Go",
            "Samsung SM-A175F/DSB",
            "Samsung Galaxy A17 4G Noir (4 Go / 128 Go)",
            "Smartphone Samsung Galaxy A17 6,7\" Nano SIM 128 Go Noir",
            "Samsung Galaxy A17 Noir 128 Go",
            "SAMSUNG - GALAXYA17NOIR",
            "Samsung SM-A175F/DSB SM-A175FZKBEUB");

    /** s26-ultra, GTIN 8806097826897: offer names copied from the production index on 2026-11-29. */
    private static final List<String> S26_ULTRA = List.of(
            "Galaxy S26 Ultra",
            "Version internationale - Samsung - Galaxy S26 Ultra 5G 12Go 512Go – Blanc",
            "Smartphone Samsung Galaxy S26 Ultra 6,9\" 5G Nano SIM 512 Go Blanc",
            "Samsung Galaxy S26 Ultra 512 Go Blanc",
            "Samsung Galaxy S26 Ultra Blanc (12 Go / 512 Go)",
            "Samsung Galaxy S26 Ultra",
            "Galaxy S26 Ultra 512Go BLANC - SM-S948BZWGEUB",
            "Galaxy S26 Ultra 512 Go Blanc",
            "Smartphone SAMSUNG Galaxy S26 Ultra Blanc 512Go",
            "SAMSUNG - GALAXYS26ULTRABLANC512",
            "Smartphone Galaxy S26 Ultra 512Go BLANC SAMSUNG",
            "Smartphone Samsung Galaxy S26 Ultra 512 Go Blanc",
            "Samsung Galaxy S26 Ultra AI Smartphone 512 Go Blanc",
            "Samsung Galaxy S26 Ultra SM-S948B Blanc (12 Go / 512 Go)",
            "Smartphone SAMSUNG GALAXYS26ULTRABLANC512",
            "SAMSUNG Galaxy S26 Ultra AI Smartphone 512 Go Blanc",
            "Samsung Galaxy S26 Ultra 17,5 cm (6.9\") Double SIM Android 16.0 5G USB Type-C 12 Go 512 Go 5000 mAh Blanc",
            "SAMSUNG Galaxy S26 Ultra AI Smartphone 512 Go Blanc blanc");

    /** z-fold7, GTIN 8806097425120: offer names copied from the production index on 2026-11-29. */
    private static final List<String> Z_FOLD7 = List.of(
            "Smartphone Samsung Galaxy Z Fold7 8\" 5G Double nano SIM 256 Go Noir Absolu",
            "Samsung Galaxy Z Fold7 5G Smartphone 256 Go Noir Absolu",
            "Galaxy Z Fold7 5G IA 256Go Jetblack",
            "Galaxy Z Fold7",
            "Smartphone SAMSUNG GALAXYZFOLD7NOIR",
            "Samsung F966B Galaxy Z Fold 7 (8\" - 256 Go, 12 Go RAM) Noir",
            "Samsung Galaxy Z Fold 7 Noir Absolu (12 Go / 256 Go)",
            "SAMSUNG - GALAXYZFOLD7NOIR",
            "Samsung Galaxy Z Fold 7 Z Fold7",
            "Galaxy Z Fold7 5G Smartphone avec Galaxy AI 256Go Jet Noir",
            "Smartphone Samsung Galaxy Z Fold7 5G IA 256Go Jetblack",
            "Smartphone Galaxy Z Fold7 256 Go Noir SAMSUNG",
            "Samsung Galaxy Z Fold 7",
            "Smartphone Samsung Z Fold7 256 Go 12 Go de RAM Noir noir",
            "Galaxy Z Fold7 256 Go - Noir - Débloqué");

    /** redmi-note-17-pro, GTIN 6939093009963: offer names copied from the production index on 2026-11-29. */
    private static final List<String> REDMI_NOTE_17_PRO = List.of(
            "XIAOMI - REDMINOTE17PRONOIR",
            "Xiaomi Redmi Note 17 Pro 5G RAM 6Go Stockage 256Go Noir - Version Française + Ecouteurs sans fil Xiaomi Redmi Buds 4 lite noir",
            "Smartphone - XIAOMI - Redmi Note 17 Pro 5G - 6Go RAM - 256Go - Noir",
            "Smartphone Redmi Note 17 Pro 5G 256 Go Noir XIAOMI",
            "Redmi Note 17 Pro 6,83\" 5G Double nano SIM 256 Go Noir",
            "Smartphone Xiaomi Redmi Note 17 Pro 6,83\" 5G Double nano SIM 256 Go Noir",
            "Smartphone Xiaomi Redmi Note 17 Pro 5g 256go",
            "Smartphone XIAOMI REDMINOTE17PRONOIR",
            "Smartphone Xiaomi Redmi Note 17 Pro 5G 256Go Noir",
            "Xiaomi Redmi Note 17 Pro 5G Noir (6 Go / 256 Go)");

    /** redminote17noir, GTIN 6939093021217: offer names copied from the production index on 2026-11-29. */
    private static final List<String> REDMI_NOTE_17 = List.of(
            "Smartphone XIAOMI REDMINOTE17NOIR",
            "Xiaomi Redmi Note 17 5G RAM 6Go Stockage 128Go Noir - Version Française + Ecouteurs sans fil Xiaomi Redmi Buds 4 lite noir",
            "Smartphone - XIAOMI - Redmi Note 17 5G - 6Go RAM - 128Go - Noir",
            "Smartphone - XIAOMI - REDMI Note 17 5G - 6Go RAM 128Go ROM - Noir",
            "Smartphone Xiaomi Redmi Note 17 6,99\" 5G Double nano SIM 128 Go Noir",
            "Smartphone Redmi Note 17 128 Go Noir XIAOMI",
            "Smartphone Xiaomi Redmi Note 17 5G 128Go Noir",
            "Smartphone Redmi Note 17 5G 128 Go - Noir XIAOMI",
            "Smartphone Xiaomi Redmi Note17 5g 128go Noir",
            "Redmi Note 17 6,99\" 5G Double nano SIM 128 Go Noir",
            "Xiaomi Redmi Note 17 5G Noir (6 Go / 128 Go)",
            "XIAOMI - REDMINOTE17NOIR");

    /** redmi174128n, GTIN 6939093018675: offer names copied from the production index on 2026-11-29. */
    private static final List<String> REDMI_17 = List.of(
            "Smartphone Redmi 17 128 Go Noir XIAOMI",
            "Smartphone Xiaomi Redmi 17 128Go Noir",
            "Smartphone 4G - REDMI - Redmi 17 - 4 Go RAM 128 Go - Batterie 7500 mAh - Charge 45W",
            "REDMI 17 Black 4G RAM 128G ROM",
            "Xiaomi Redmi 17 4G Noir (4 Go / 128 Go)",
            "Smartphone Redmi 17 128 Go - Noir XIAOMI",
            "XIAOMI - REDMI 17 - 4 Go RAM + 128 Go - Batterie 7500 mAh - Charge 45W - Noir",
            "Redmi 17 6.9\" Double nano SIM 128 Go Noir",
            "XIAOMI - Redmi 17 - 128 Go - Noir",
            "Smartphone XIAOMI REDMI174GNOIR",
            "Smartphone Xiaomi Redmi 17 6.9\" Double nano SIM 128 Go Noir",
            "XIAOMI - REDMI174GNOIR");

    /** spider-x1, GTIN 3700764700457: offer names copied from the production index on 2026-11-29. */
    private static final List<String> SPIDER_X1 = List.of(
            "Téléphone mobile - CROSSCALL - Spider X1 - Double SIM - Etanche et résistant - Lampe torche",
            "CROSSCALL Spider-X1 Noir",
            "crosscall spider-x1 noir",
            "Crosscall Spider-X1 Noir (SPX1.BO.NN000)",
            "Téléphone portable Spider X1 - Noir CROSSCALL",
            "Téléphone portable Crosscall Spider x1 noir",
            "Crosscall SpiderX1 Noir",
            "Téléphone mobile Crosscall Spider-X1 Noir",
            "Crosscall Spider- X1 Noir Anti-Choc");

    /** iphone-mu123, GTIN 195949041068: offer names copied from the production index on 2026-11-29. */
    private static final List<String> IPHONE_MU123 = List.of(
            "Apple iPhone 15 Plus - Jaune",
            "Apple iPhone 15 & 15 Pro 128Go - Jaune",
            "Apple iPhone 15 Plus 128Go - Jaune",
            "Apple iPhone 15 Plus - 128 Go - Jaune");

    /**
     * iphone-16-mye73, GTIN 195949821967: offer names copied from the production index on 2026-12-08. One feed
     * attaches iPhone 17, 17 Pro, 17 Pro Max and Air offers to this GTIN: no model has a majority (GOU-4032).
     */
    private static final List<String> IPHONE_16_MYE73 = List.of(
            "Apple - iPhone 17 - 256 Go - Reconditionné - Premium - Brume",
            "Apple - iPhone 17 - 256 Go - Reconditionné - Correct - Sauge",
            "Apple - iPhone 17 - 256 Go - Reconditionné - Très bon état - Sauge",
            "Apple - iPhone 17 - 256 Go - Reconditionné - Parfait état - Sauge",
            "Apple - iPhone 17 - 256 Go - Reconditionné - Premium - Sauge",
            "Apple - iPhone 17 - 256 Go - Reconditionné - Correct - Noir",
            "Apple - iPhone 17 - 256 Go - Reconditionné - Très bon état - Noir",
            "Apple - iPhone 17 - 256 Go - Reconditionné - Parfait état - Noir",
            "Apple - iPhone 17 - 256 Go - Reconditionné - Premium - Noir",
            "Apple - iPhone 17 - 512 Go - Reconditionné - Premium - Noir",
            "Apple - iPhone 17 - 256 Go - Reconditionné - Correct - Brume",
            "Apple - iPhone 17 - 256 Go - Reconditionné - Très bon état - Brume",
            "Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Parfait état - Argent",
            "Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Très bon état - Bleu intense",
            "Apple - iPhone Air - 256 Go - Reconditionné - Premium - Blanc nuage",
            "Apple - iPhone Air - 256 Go - Reconditionné - Parfait état - Blanc nuage",
            "APPLE iPhone 16 Noir - 128Go",
            "Apple iPhone 16 6,1\" 5G 128 Go Double SIM Noir",
            "iPhone Apple iPhone 16 128Go Noir",
            "Apple iPhone 16 128 Go Noir",
            "iPhone 16 128 Go Noir",
            "APPLE iPhone 16 128GB Black",
            "Apple - Smartphone Iphone 16 5g 128go Noir",
            "iPhone 16 128 Go - Noir - Débloqué",
            "iPhone 16 - 128Go - État quasi-parfait",
            "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Premium - Orange cosmique",
            "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Parfait état - Orange cosmique",
            "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Très bon état - Orange cosmique",
            "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Argent",
            "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Très bon état - Argent",
            "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Très bon état - Bleu intense",
            "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Correct - Bleu intense",
            "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Parfait état - Bleu intense",
            "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Premium - Argent",
            "Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Premium - Argent",
            "Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Parfait état - Orange cosmique",
            "Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Premium - Bleu intense",
            "Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Parfait état - Bleu intense",
            "Apple - iPhone 17 Pro Max - 512 Go - Reconditionné - Correct - Bleu intense",
            "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Parfait état - Argent",
            "Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Très bon état - Orange cosmique",
            "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Premium - Bleu intense",
            "Apple - iPhone 17 Pro Max - 256 Go - Reconditionné - Premium - Orange cosmique",
            "APPLE - MYE73ZD/A",
            "iPhone 16 128Go Noir",
            "Apple iPhone 16 15,5 cm (6.1\") Double SIM iOS 18 5G USB Type-C 128 Go Noir",
            "APPLE iPhone 16 128GB Black (2024) - Reconditionné - Excellent état",
            "APPLE iPhone 16 128GB Black (2024) - Reconditionné - Très bon état",
            "APPLE iPhone 16 128GB Black (2024) - Reconditionné - Etat correct",
            "APPLE iPhone 16 128GB Black - eSIM (2024) - Reconditionné - Excellent état");

    /** iphone-no-model, GTIN 2610100049090: offer names copied from the production index on 2026-11-29. */
    private static final List<String> IPHONE_NO_MODEL = List.of(
            "Apple iPhone 15 Plus 5G e-SIM 128 Go 6.7\" Jaune",
            "iPhone 15 Plus 5G e-SIM 128 Go 6.7\" Jaune");

    /** commercial-1, GTIN 810029937436: offer names copied from the production index on 2026-11-29. */
    private static final List<String> PIXEL_7_PRO = List.of(
            "GOOGLE Pixel 7 Pro - 128 Go - Blanc",
            "Google Pixel 7 Pro - 128 Go - Blanc",
            "Smartphone Google Pixel 7 Pro 6.7\" 5G Double SIM 128 Go Neige",
            "Pixel 7 Pro 128Go Blanc Neige 5G",
            "Google Pixel 7 Pro 128 Go - Blanc - Débloqué");

    /** Galaxy A17 5G, GTIN 8806097640226: offer names copied from the production index on 2026-11-29. */
    private static final List<String> GALAXY_A17_5G = List.of(
            "Samsung Galaxy A17 5G",
            "Smartphone Samsung Galaxy A17 5G 4/128Go 6.7 90Hz Sm-A176 1 Pc 5g",
            "Galaxy A17 5G Noir 128 Go BE",
            "Samsung Galaxy A17 5g 4 Go/128 Go Noir (black) Double Sim",
            "Samsung Galaxy A17 5G Noir 128 Go 4 Go",
            "Samsung Galaxy A17 5G 128 Go Noir",
            "Samsung Galaxy A17 5G 17 cm (6.7\") Double SIM hybride Android 15 USB Type-C 4 Go 128 Go 5000 mAh Noir",
            "Samsung Galaxy A17 5G 17 cm (6.7\") Double SIM hybride Android 15 USB Type-C 128 Go 5000 mAh Noir",
            "A17 5G",
            "Samsung Galaxy A17 5g 17 Cm (6.7\") Double Sim Hybride Android 15 Usb Type-c 4 Go 128 Go 5000 Mah Noir",
            "Samsung Galaxy A17 5G - 128 Go - Noir",
            "Samsung Galaxy A17 5G 4/128 Go Bleu Double SIM Android 15");

    /** Redmi 17 5G, GTIN 6939093008690: offer names copied from the production index on 2026-11-29. */
    private static final List<String> REDMI_17_5G = List.of(
            "Smartphone Xiaomi Redmi 17 6.9\" 5G Double nano SIM 128 Go Noir",
            "Smartphone XIAOMI REDMI175GNOIR",
            "Smartphone Xiaomi Redmi 17 5G 128Go Noir",
            "Xiaomi Redmi 17 5G Noir (4 Go / 128 Go)",
            "REDMI 17 5G - Smartphone - 4+128 Go - Batterie 7500 mAh - Charge 45 W - Noir",
            "Smartphone Redmi 17 5G 128 Go Noir XIAOMI",
            "XIAOMI - REDMI175GNOIR",
            "Smartphone - REDMI - REDMI 17 5G - 4 Go RAM/128 Go - Batterie 7500 mAh - Charge 45 W",
            "Redmi 17 6.9\" 5G Double nano SIM 128 Go Noir",
            "Smartphone Redmi 17 5G 128 Go - Noir XIAOMI",
            "Smartphone - XIAOMI - REDMI 17 5G - 4Go RAM 128Go ROM - Noir");

    /** Honor 400 Smart, GTIN 6936520880706: offer names copied from the production index on 2026-11-29. */
    private static final List<String> HONOR_400_SMART = List.of(
            "HONOR 400 smart 4G 8 Go RAM 256 Go ROM 6,77 pouces 6500 mAh Caméra IA 108 MP or",
            "Smartphone HONOR 400 smart 4G 8Go RAM 256Go Or Caméra AI 108MP 6500mAh Ecran6.77",
            "Smartphone 400 smart 4G 8Go RAM 256Go Or Caméra AI 108MP 6500mAh Ecran6.77",
            "Smartphone HONOR 400 Smart 4G 8Go RAM 256Go Doré Écran 6.77” 6500 mAh Caméra AI 108 Mpx - EU version");

    /** galaxy-a57, GTIN 8806099028282: offer names copied from the production index on 2026-12-07. */
    private static final List<String> GALAXY_A57 = List.of(
            "A57 5G",
            "Samsung Galaxy A57 - 128 Go - Bleu marine",
            "Samsung Galaxy A57 5G",
            "Samsung Galaxy A57 5G 17 cm (6.7\") Double SIM Android 16.0 USB Type-C 8 Go 128 Go 5000 mAh Marine",
            "Smartphone Samsung Galaxy A57 128 Go Bleu Marine naval",
            "Smartphone - SAMSUNG - Galaxy A57 SM-A576B - 8 Go RAM - 128 Go - 5G",
            "Samsung Galaxy A57 5g 17 Cm (6.7\") Double Sim Android 16.0 Usb Type-c 8 Go 128 Go 5000 Mah Marine");

    /** galaxy-s26, GTIN 8806097827436: offer names copied from the production index on 2026-12-07. */
    private static final List<String> S26 = List.of(
            "Galaxy S26",
            "Samsung Galaxy S26 - 512 Go - Noir",
            "SAMSUNG - GALAXYS26NOIR512",
            "Smartphone Samsung Galaxy S26 Noir 512go",
            "Samsung Galaxy S26 AI Smartphone 512 Go Noir",
            "Smartphone SAMSUNG Galaxy S26 Noir 512Go",
            "Smartphone SAMSUNG GALAXYS26NOIR512",
            "Samsung Galaxy S26 16 cm (6.3\") Double SIM Android 16.0 5G USB Type-C 12 Go 512 Go 4300 mAh Noir",
            "Smartphone Samsung Galaxy S26 512 Go, 12 Go de RAM Noir noir",
            "Samsung Galaxy S26",
            "Samsung Galaxy S26 SM-S942B Noir (12 Go / 512 Go)",
            "Smartphone Galaxy S26 512Go NOIR SAMSUNG",
            "Smartphone Samsung Galaxy S26 512 Go Noir",
            "Samsung Galaxy S26 512 Go Noir",
            "Smartphone Samsung Galaxy S26 6,3\" 5G Nano SIM 512 Go Noir",
            "Version internationale - Samsung - Galaxy S26 AI Smartphone 512 Go Noir Single SIM",
            "SAMSUNG Galaxy S26 AI Smartphone 512 Go Noir",
            "Samsung Galaxy S26 Noir (12 Go / 512 Go)",
            "Galaxy S26 512 Go Noir",
            "Samsung - Smartphone Galaxy S26 Noir 512go");

    /** s26-ultra black, GTIN 8806097827191: offer names copied from the production index on 2026-12-07. */
    private static final List<String> S26_ULTRA_BLACK = List.of(
            "Galaxy S26 Ultra",
            "SAMSUNG - GALAXYS26ULTRANOIR512",
            "Samsung Galaxy S26 Ultra",
            "Smartphone Samsung Galaxy S26 Ultra 5G, AMOLED Dynamique 2X 6,9 120Hz, Quadruple Appareil Photo 200MP, Processeur Octa-Core Haut de Gamme Snapdragon, 5000mAh 12RAM+512GO noir",
            "Samsung Galaxy S26 Ultra AI Smartphone 512 Go Noir",
            "Smartphone Samsung S26 Ultra 12 Go de RAM 512 Go Noir noir",
            "Smartphone SAMSUNG Galaxy S26 Ultra Noir 512Go",
            "Samsung Galaxy S26 Ultra 17,5 cm (6.9\") Double SIM Android 16.0 5G USB Type-C 12 Go 512 Go 5000 mAh Noir",
            "Samsung Galaxy S26 Ultra SM-S948B Noir (12 Go / 512 Go)",
            "Smartphone Samsung Galaxy S26 Ultra Noir 512go",
            "Smartphone SAMSUNG GALAXYS26ULTRANOIR512",
            "Smartphone Galaxy S26 Ultra 512Go NOIR SAMSUNG",
            "Smartphone Samsung Galaxy S26 Ultra 512 Go Noir",
            "Samsung Galaxy S26 Ultra 512 Go Noir",
            "Smartphone Samsung Galaxy S26 Ultra 6,9\" 5G Nano SIM 512 Go Noir",
            "Version internationale - Samsung - Galaxy S26 Ultra AI Smartphone 512 Go Noir Single SIM",
            "SAMSUNG Galaxy S26 Ultra AI Smartphone 512 Go Noir",
            "Samsung Galaxy S26 Ultra Noir (12 Go / 512 Go)",
            "Galaxy S26 Ultra 512 Go Noir",
            "Samsung - Smartphone Galaxy S26 Ultra Noir 512go");

    private CommercialNameProperties properties;
    private ProductCommercialNameService service;
    private ProductSeoMetaService seoMetaService;
    private VerticalConfig smartphones;

    @BeforeEach
    void setUp() throws Exception {
        properties = new CommercialNameProperties();
        properties.getEnabledVerticals().add("smartphones");
        service = new ProductCommercialNameService(properties);
        seoMetaService = new ProductSeoMetaService(new OfferFreshnessService(new OfferFreshnessProperties()), service);
        smartphones = new VerticalConfig();
        smartphones.setId("smartphones");
        try (InputStream apple = getClass().getResourceAsStream("/eprel-model-aliases/smartphones/apple.yml")) {
            smartphones.getEprelModelAliases().add(new SerialisationService().fromYaml(apple, EprelModelAliasTable.class));
        }
    }

    /** GOU-4694: names of the brand tables that hold the brand, read by the vertical loader once enabled. */
    @Test
    void aliasTableNameDoesNotRepeatTheBrand() throws Exception {
        for (String table : List.of("fairphone", "honor", "motorola", "oneplus", "oppo", "realme", "xiaomi")) {
            try (InputStream in = getClass().getResourceAsStream("/eprel-model-aliases/smartphones/" + table + ".yml")) {
                smartphones.getEprelModelAliases().add(new SerialisationService().fromYaml(in, EprelModelAliasTable.class));
            }
        }
        assertThat(label(product("XIAOMI", null, 512.0, List.of("Smartphone Xiaomi 15 Ultra 512 Go"), List.of())))
                .isEqualTo("Xiaomi 15 Ultra 512 Go");
        assertThat(label(product("REDMI", null, 256.0, List.of("REDMI Note 17 5G 256 Go"), List.of())))
                .isEqualTo("Redmi Note 17 5G 256 Go");
        assertThat(label(product("REALME", null, 256.0, List.of("realme 14 5G 256 Go"), List.of())))
                .isEqualTo("Realme 14 5G 256 Go");
        assertThat(label(product("MOTOROLA", null, 256.0, List.of("Motorola edge 60 fusion 256 Go"), List.of())))
                .isEqualTo("Motorola Edge 60 Fusion 256 Go");

        for (EprelModelAliasTable table : smartphones.getEprelModelAliases()) {
            String brand = table.getBrand();
            for (EprelModelAlias alias : table.getModels()) {
                if (alias.eprelModel() == null || alias.names().isEmpty()) {
                    continue;
                }
                String label = label(product(brand, null, null, alias.names().subList(0, 1), List.of()));
                assertThat(label.toUpperCase(Locale.ROOT)).startsWith(brand + " ")
                        .doesNotStartWith(brand + " " + brand);
            }
        }
    }

    @Test
    void nullAlternateModelIsIgnored() {
        // "akaModels": [null] in the production index (GOU-4054): the alias tables are read without it
        Product product = product("SAMSUNG", "SM-A175F/DSB", 128.0, GALAXY_A17, List.of("SM-A175FZKBEUB"));
        product.getAkaModels().add(null);

        assertThat(label(product)).isEqualTo("Samsung Galaxy A17 4G 128 Go");
    }

    @Test
    void samsungReferencesTakeTheCommercialNameAndCapacity() {
        assertThat(label(product("SAMSUNG", "SM-A175F/DSB", 128.0, GALAXY_A17, List.of("SM-A175FZKBEUB", "TECHCARRE4", "GALAXYA17NOIR", "CA8304983", "EET_8806097651192", "YG01010005418"))))
                .isEqualTo("Samsung Galaxy A17 4G 128 Go");
        assertThat(label(product("SAMSUNG", "SM-S948B/DS", 512.0, S26_ULTRA, List.of("YG01010003905", "SM-S948B", "SM-S948BZWGEUB", "CA8392729", "TECHCARRE4", "GALAXYS26ULTRABLANC512"))))
                .isEqualTo("Samsung Galaxy S26 Ultra 5G 512 Go");
        assertThat(label(product("SAMSUNG", "SM-F966B/DS", null, Z_FOLD7, List.of("SM-F966BZKBEUB", "F966B", "SM-F956BZAEEUB", "TECHCARRE4", "GALAXYZFOLD7NOIR"))))
                .isEqualTo("Samsung Galaxy Z Fold7 5G");
    }

    @Test
    void xiaomiReferencesTakeTheCommercialName() {
        assertThat(label(product("XIAOMI", "RN17PRO5G6256N", 256.0, REDMI_NOTE_17_PRO, List.of("REDMINOTE17PRONOIR", "80902 / MZB0OVIEU", "CA8478150", "2607DRA18G"))))
                .isEqualTo("Xiaomi Redmi Note 17 Pro 5G 256 Go");
        assertThat(label(product("XIAOMI", "REDMINOTE17NOIR", 128.0, REDMI_NOTE_17, List.of("RN175G6128N", "82814 / MZB0PT6EU", "CA8478152", "MS2 DIGITAL"))))
                .isEqualTo("Xiaomi Redmi Note 17 5G 128 Go");
        assertThat(label(product("XIAOMI", "REDMI174128N", 128.0, REDMI_17, List.of("MZB0PJGEU", "REDMI174GNOIR", "CA8464874", "TECHCARRE4"))))
                .isEqualTo("Xiaomi Redmi 17 4G 128 Go");
    }

    @Test
    void networkSeparatesTheFourGAndFiveGVariants() {
        String a17FourG = label(product("SAMSUNG", "SM-A175F/DSB", 128.0, GALAXY_A17, List.of("SM-A175FZKBEUB", "TECHCARRE4", "GALAXYA17NOIR", "CA8304983", "EET_8806097651192", "YG01010005418")));
        String a17FiveG = label(product("SAMSUNG", "SM-A176BZKAEUE", 128.0, GALAXY_A17_5G, List.of("TECHCARRE4", "MS2 DIGITAL", "GO/128", "EET_8806097640226", "SUPERLASH_8806097640226", "SM-A176")));
        String redmiFourG = label(product("XIAOMI", "REDMI174128N", 128.0, REDMI_17, List.of("MZB0PJGEU", "REDMI174GNOIR", "CA8464874", "TECHCARRE4")));
        String redmiFiveG = label(product("XIAOMI", "REDMI175G4128N", 128.0, REDMI_17_5G, List.of("REDMI175GNOIR", "MZB0PCDEU", "CA8464896", "RAM/128", "TECHCARRE4", "MZB0PC8EU")));

        // The 5G offer of another model (Galaxy S25 FE) among the Galaxy A17 4G offers is outweighed
        assertThat(a17FourG).isEqualTo("Samsung Galaxy A17 4G 128 Go");
        assertThat(a17FiveG).isEqualTo("Samsung Galaxy A17 5G 128 Go");
        assertThat(redmiFourG).isEqualTo("Xiaomi Redmi 17 4G 128 Go");
        assertThat(redmiFiveG).isEqualTo("Xiaomi Redmi 17 5G 128 Go");
    }

    @Test
    void networkNeedsTheOffersToAgree() {
        // No offer names a network
        assertThat(service.commercialName(product("CROSSCALL", "SPX1.BO.NN000", null, SPIDER_X1, List.of()),
                smartphones)).isEqualTo("Spider-X1");
        // As many 4G as 5G offers
        assertThat(service.commercialName(product("SAMSUNG", "SM-A17XX", 128.0,
                List.of("Samsung Galaxy A17 4G 128 Go Noir", "Galaxy A17 4G Noir", "Samsung Galaxy A17 5G 128 Go Noir",
                        "Smartphone Galaxy A17 5G Noir"), List.of()), smartphones)).isEqualTo("Galaxy A17");
        // Two 5G offers against one 4G offer are not three quarters
        assertThat(ProductCommercialNameService.consensusNetwork(List.of("Galaxy A17 5G", "Galaxy A17 5G Noir",
                "Galaxy A17 4G"))).isNull();
        assertThat(ProductCommercialNameService.consensusNetwork(List.of("Galaxy A17 5G", "Galaxy A17 5G Noir",
                "Galaxy A17 5g bleu", "Galaxy A17 4G"))).isEqualTo("5G");
        // A single offer is not a consensus
        assertThat(ProductCommercialNameService.consensusNetwork(List.of("Galaxy A17 5G", "Galaxy A17 Noir")))
                .isNull();
        // A memory (4G RAM), an offer naming both networks and a glued reference (REDMI174GNOIR) are not a network
        assertThat(ProductCommercialNameService.consensusNetwork(List.of("Redmi 17 Black 4G RAM 128G ROM",
                "Redmi 17 5G compatible 4G", "XIAOMI REDMI174GNOIR", "Redmi 17 5G Noir", "Redmi 17 5G Bleu")))
                .isEqualTo("5G");
    }

    @Test
    void germanOfferNamesTakeTheCommercialName() {
        assertThat(service.commercialName(product("SAMSUNG", "SM-A17XX", 128.0,
                List.of("Samsung Galaxy A17 Handy 128 GB Schwarz ohne Vertrag", "Galaxy A17 Schwarz",
                        "Samsung Galaxy A17 generalüberholt sehr gut"), List.of()), smartphones))
                .isEqualTo("Galaxy A17");
        // "Weiß" is the colour "weiss": the sharp s is not an accent
        assertThat(service.commercialName(product("SAMSUNG", "SM-A17XX", 128.0,
                List.of("Samsung Galaxy A17 Weiß", "Galaxy A17 Weiß"), List.of()), smartphones))
                .isEqualTo("Galaxy A17");
    }

    @Test
    void lowerCaseWordsTakeACapital() {
        assertThat(label(product("HONOR", "11521", 256.0, HONOR_400_SMART, List.of("ECRAN6.77"))))
                .isEqualTo("Honor 400 Smart 4G 256 Go");
        assertThat(service.commercialName(product("MOTOROLA", "PB9W0005PL", null,
                List.of("Motorola moto g06 power Noir", "moto g06 power 64 Go", "Smartphone Motorola moto g06 power"),
                List.of()), smartphones)).isEqualTo("Moto G06 Power");
    }

    @Test
    void crosscallReferenceTakesTheHyphenatedName() {
        assertThat(label(product("CROSSCALL", "SPX1.BO.NN000", null, SPIDER_X1, List.of())))
                .isEqualTo("Crosscall Spider-X1");
    }

    @Test
    void applePartNumberAndMissingModelUseTheAliasTable() {
        assertThat(service.commercialName(product("APPLE", "MU123SX/A", null, IPHONE_MU123, List.of()), smartphones))
                .isEqualTo("iPhone 15 Plus");
        assertThat(label(product("APPLE", "MU123SX/A", 128.0, IPHONE_MU123, List.of())))
                .isEqualTo("Apple iPhone 15 Plus 128 Go");
        assertThat(label(product("APPLE", null, null, IPHONE_NO_MODEL, List.of())))
                .isEqualTo("Apple iPhone 15 Plus");
    }

    @Test
    void applePartNumberWinsOverOffersOfOtherModels() {
        List<String> akaModels = List.of("TECHCARRE4", "MYE73QN/A");
        Product iphone16 = product("APPLE", "MYE73ZD/A", 128.0, IPHONE_16_MYE73, akaModels);
        assertThat(pageTitle(iphone16)).isEqualTo(label(iphone16)).isEqualTo("Apple iPhone 16 128 Go");
        // Without its part number, the offer names alone do not agree on a model
        assertThat(service.commercialName(product("APPLE", null, null, IPHONE_16_MYE73, List.of()), smartphones))
                .isNull();
    }

    @Test
    void commercialModelIsKept() {
        Product pixel = product("GOOGLE", "GOOGLE PIXEL 7 PRO", 128.0, PIXEL_7_PRO, List.of("GA03463-GB"));
        Product galaxy = product("SAMSUNG", "Galaxy A17", 128.0, GALAXY_A17, List.of());

        assertThat(service.commercialName(pixel, smartphones)).isNull();
        assertThat(service.commercialName(galaxy, smartphones)).isNull();
        assertThat(seoMetaService.resolveProductLabel(pixel, null, smartphones, DomainLanguage.fr))
                .isEqualTo("Google PIXEL 7 PRO");
    }

    @Test
    void contradictoryOffersKeepTheCurrentName() {
        // Two names as frequent as each other
        Product split = product("SAMSUNG", "SM-A165F/DSN", 128.0,
                List.of("Samsung Galaxy A16 128 Go Noir", "Galaxy A16 Noir", "Samsung Galaxy A17 128 Go Noir",
                        "Smartphone Galaxy A17 Noir"), List.of());
        // A series shared by every offer, each going on with another model
        Product series = product("XIAOMI", "MZB0ABCEU", 128.0,
                List.of("Xiaomi Redmi Note 13 128 Go", "Xiaomi Redmi Note 14 128 Go", "Redmi Note 15 Noir"), List.of());
        // A single offer is not a consensus
        Product single = product("CROSSCALL", "SPX1.BO.NN000", 128.0, List.of("Crosscall Spider-X1 128 Go noir"),
                List.of());
        // A single word without digit is not a commercial name
        Product word = product("SAMSUNG", "SM-X000", 128.0, List.of("Samsung Galaxy Noir", "Galaxy Blanc"), List.of());

        for (Product product : List.of(split, series, single, word)) {
            assertThat(service.commercialName(product, smartphones)).isNull();
            assertThat(seoMetaService.commercialLabel(product, null, smartphones, DomainLanguage.fr)).isNull();
        }
        assertThat(seoMetaService.resolveProductLabel(split, null, smartphones, DomainLanguage.fr))
                .isEqualTo("Samsung SM-A165F/DSN");
    }

    @Test
    void disabledVerticalChangesNothing() {
        Product galaxy = product("SAMSUNG", "SM-A175F/DSB", 128.0, GALAXY_A17, List.of("SM-A175FZKBEUB", "TECHCARRE4", "GALAXYA17NOIR", "CA8304983", "EET_8806097651192", "YG01010005418"));
        String enabledTitle = seoMetaService.buildMetaTitle(galaxy, "SAMSUNG SM-A175F/DSB", smartphones,
                DomainLanguage.fr);
        properties.getEnabledVerticals().clear();

        assertThat(service.isEnabled(smartphones)).isFalse();
        assertThat(service.commercialName(galaxy, smartphones)).isNull();
        assertThat(seoMetaService.commercialLabel(galaxy, "SAMSUNG SM-A175F/DSB", smartphones, DomainLanguage.fr))
                .isNull();
        assertThat(seoMetaService.resolveProductLabel(galaxy, "SAMSUNG SM-A175F/DSB", smartphones, DomainLanguage.fr))
                .isEqualTo("Samsung SM-A175F/DSB");
        assertThat(enabledTitle).startsWith("Samsung Galaxy A17 4G 128 Go");
        assertThat(seoMetaService.buildMetaTitle(galaxy, "SAMSUNG SM-A175F/DSB", smartphones, DomainLanguage.fr))
                .startsWith("Samsung SM-A175F/DSB");
        // The regulatory Apple number of GOU-3003 does not depend on the switch
        Product iphone = product("APPLE", "A3094", 128.0, List.of("Apple iPhone 15 Plus 128 Go Jaune"), List.of());
        assertThat(seoMetaService.commercialLabel(iphone, null, smartphones, DomainLanguage.fr))
                .isEqualTo("Apple iPhone 15 Plus 128 Go");
    }

    @Test
    void smallCapacityIsNotShown() {
        // Nokia 2660 Flip: 128 Mo read as 12 Go
        Product flip = product("NOKIA", "1GF011NPC1A04", 12.0,
                List.of("Nokia 2660 Flip", "Nokia 2660 Flip 4G Rose (Pop Pink) Double SIM",
                        "Téléphone portable basique Nokia 2660 Flip 2,8\" Double SIM 128 Mo Rose"), List.of());

        assertThat(label(flip)).isEqualTo("Nokia 2660 Flip");
    }

    @Test
    void englishCapacityUnit() {
        assertThat(seoMetaService.commercialLabel(product("SAMSUNG", "SM-S948B/DS", 1024.0, S26_ULTRA, List.of()), null,
                smartphones, DomainLanguage.en)).isEqualTo("Samsung Galaxy S26 Ultra 5G 1 TB");
    }

    @Test
    void technicalModelDetection() {
        assertThat(ProductCommercialNameService.isTechnicalModel(null, List.of("Galaxy A17"))).isTrue();
        assertThat(ProductCommercialNameService.isTechnicalModel("SPX1.BO.NN000",
                ProductCommercialNameService.distinctOfferNames(SPIDER_X1))).isTrue();
        assertThat(ProductCommercialNameService.isTechnicalModel("Spider-X1", List.of("Crosscall Spider X1 noir",
                "Spider-X1 Noir", "SpiderX1"))).isFalse();
        assertThat(ProductCommercialNameService.distinctOfferNames(List.of("SAMSUNG A17 Noir 128 Go",
                "SAMSUNG A17  Noir 128 Go", "samsung a17 noir 128 go"))).hasSize(1);
    }

    @Test
    void samsungPageTitleKeepsTheReference() {
        properties.getReferenceSuffixBrands().add("samsung");
        Product a57 = product("SAMSUNG", "SM-A576B/DS", 128.0, GALAXY_A57, List.of("SM-A576BDBBEUE", "TECHCARRE4", "SM-A576B"));
        Product s26 = product("SAMSUNG", "SM-S942B/DS", 512.0, S26, List.of("YG01010003920", "SM-S942B", "SM-S942BZKHEUB", "CA8392700", "TECHCARRE4", "GALAXYS26NOIR512"));
        Product s26Ultra = product("SAMSUNG", "SM-S948B/DS", 512.0, S26_ULTRA_BLACK, List.of("YG01010003902", "SM-S948B", "SM-S948BZKGEUB", "TECHCARRE4", "CA8392734", "GALAXYS26ULTRANOIR512", "AMSUNGALAXY26LTRA512512LACK"));

        assertThat(pageTitle(a57)).isEqualTo("Samsung Galaxy A57 5G 128 Go SM-A576B/DS");
        assertThat(pageTitle(s26)).isEqualTo("Samsung Galaxy S26 5G 512 Go SM-S942B/DS");
        assertThat(pageTitle(s26Ultra)).isEqualTo("Samsung Galaxy S26 Ultra 5G 512 Go SM-S948B/DS");
        for (Product product : List.of(a57, s26, s26Ultra)) {
            // Display and card names stay short
            assertThat(pageTitle(product)).isEqualTo(label(product) + " " + product.model());
            // The meta title holds the reference and stays within the SERP limit, suffix shortened if needed
            String metaTitle = seoMetaService.buildMetaTitle(product, null, smartphones, DomainLanguage.fr);
            assertThat(metaTitle).startsWith(pageTitle(product)).hasSizeLessThanOrEqualTo(ProductSeoMetaService.MAX_TITLE_LENGTH);
            // The meta description keeps the short label
            assertThat(seoMetaService.buildMetaDescription(product, null, smartphones, DomainLanguage.fr))
                    .contains(label(product)).doesNotContain(product.model());
        }
        assertThat(seoMetaService.buildMetaTitle(a57, null, smartphones, DomainLanguage.fr))
                .isEqualTo("Samsung Galaxy A57 5G 128 Go SM-A576B/DS – prix et impact");
        assertThat(seoMetaService.buildMetaTitle(s26Ultra, null, smartphones, DomainLanguage.fr))
                .isEqualTo("Samsung Galaxy S26 Ultra 5G 512 Go SM-S948B/DS");
    }

    @Test
    void referenceIsKeptOnlyForListedBrandsAndOfferConsensus() {
        properties.getReferenceSuffixBrands().addAll(List.of(" Samsung ", "apple"));
        Product redmi = product("XIAOMI", "RN17PRO5G6256N", 256.0, REDMI_NOTE_17_PRO, List.of("REDMINOTE17PRONOIR", "80902 / MZB0OVIEU", "CA8478150", "2607DRA18G"));
        Product moto = product("MOTOROLA", "PB9W0005PL", null,
                List.of("Motorola moto g06 power Noir", "moto g06 power 64 Go", "Smartphone Motorola moto g06 power"),
                List.of());
        // Apple is listed: the alias table name and the regulatory number label still take no reference
        Product partNumber = product("APPLE", "MU123SX/A", 128.0, IPHONE_MU123, List.of());
        Product regulatory = product("APPLE", "A3094", 128.0, List.of("Apple iPhone 15 Plus 128 Go Jaune"), List.of());

        assertThat(pageTitle(redmi)).isEqualTo("Xiaomi Redmi Note 17 Pro 5G 256 Go");
        assertThat(pageTitle(moto)).isEqualTo("Motorola Moto G06 Power");
        assertThat(pageTitle(partNumber)).isEqualTo("Apple iPhone 15 Plus 128 Go");
        assertThat(pageTitle(regulatory)).isEqualTo("Apple iPhone 15 Plus 128 Go");
        for (Product product : List.of(redmi, moto, partNumber, regulatory)) {
            assertThat(pageTitle(product)).isEqualTo(label(product));
            assertThat(seoMetaService.buildMetaTitle(product, null, smartphones, DomainLanguage.fr))
                    .doesNotContain(product.model());
        }
    }

    @Test
    void referenceIsNotAddedTwiceNorWhenTheModelIsEmpty() {
        properties.getReferenceSuffixBrands().add("samsung");
        // Empty model: commercial name from the offers, no reference
        Product noModel = product("SAMSUNG", null, 128.0, GALAXY_A57, List.of());
        // Brand at the head of the model is dropped
        Product brandedModel = product("SAMSUNG", "SAMSUNG SM-A576B/DS", 128.0, GALAXY_A57, List.of("SM-A576B"));

        assertThat(pageTitle(noModel)).isEqualTo(label(noModel)).isEqualTo("Samsung Galaxy A57 5G 128 Go");
        assertThat(pageTitle(brandedModel)).isEqualTo("Samsung Galaxy A57 5G 128 Go SM-A576B/DS");
    }

    @Test
    void emptyPropertiesChangeNothing() {
        Product a57 = product("SAMSUNG", "SM-A576B/DS", 128.0, GALAXY_A57, List.of("SM-A576BDBBEUE", "TECHCARRE4", "SM-A576B"));
        properties.getEnabledVerticals().clear();

        assertThat(pageTitle(a57)).isNull();
        assertThat(seoMetaService.buildMetaTitle(a57, "SAMSUNG SM-A576B/DS", smartphones, DomainLanguage.fr))
                .isEqualTo("Samsung SM-A576B/DS – avis, prix et impact");
        // The brand alone does nothing outside the enabled verticals
        properties.getReferenceSuffixBrands().add("samsung");
        assertThat(pageTitle(a57)).isNull();
        assertThat(seoMetaService.buildMetaTitle(a57, "SAMSUNG SM-A576B/DS", smartphones, DomainLanguage.fr))
                .isEqualTo("Samsung SM-A576B/DS – avis, prix et impact");
        // The vertical alone keeps the short form
        properties.getReferenceSuffixBrands().clear();
        properties.getEnabledVerticals().add("smartphones");
        assertThat(pageTitle(a57)).isEqualTo(label(a57)).isEqualTo("Samsung Galaxy A57 5G 128 Go");
    }

    private String pageTitle(Product product) {
        return seoMetaService.pageTitleLabel(product, null, smartphones, DomainLanguage.fr);
    }

    private String label(Product product) {
        return seoMetaService.commercialLabel(product, null, smartphones, DomainLanguage.fr);
    }

    private static Product product(String brand, String model, Double storage, List<String> offerNames,
            List<String> akaModels) {
        Product product = new Product(1L);
        product.setVertical("smartphones");
        product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
        if (model != null) {
            product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
        }
        if (storage != null) {
            IndexedAttribute capacity = new IndexedAttribute("STORAGE_CAPACITY", String.valueOf(storage));
            capacity.setNumericValue(storage);
            product.getAttributes().getIndexed().put("STORAGE_CAPACITY", capacity);
        }
        product.setOfferNames(new LinkedHashSet<>(offerNames));
        product.setAkaModels(new LinkedHashSet<>(akaModels));
        return product;
    }
}
