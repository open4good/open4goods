package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Products of the smartphones vertical that are not smartphones leave it through the
 * {@code excludingPatternsFromTitles} of {@code smartphones.yml} (GOU-4695, cause C of GOU-4685): feature, senior and
 * mini phones, landline phones, spare parts, cases, screen protectors, tablets. Offer names read in
 * {@code products-moustik} (prod) on 21/12/2026, with their GTIN; the category is a matching category of the vertical,
 * so that only the titles decide.
 */
class SmartphoneTitleExclusionTest {

    private static final Map<String, String> SMARTPHONE_CATEGORY = Map.of("Cdiscount FR",
            "TELEPHONIE - GPS | TELEPHONIE - GPS > SMARTPHONE - MOBILE > SMARTPHONE | SMARTPHONE - MOBILE | SMARTPHONE");

    private static VerticalsConfigService service;

    @BeforeAll
    static void setUp() throws Exception {
        service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
    }

    private static String verticalWithEprel(String eprelGroup, String... titles) {
        VerticalConfig vertical = service.getVerticalForProduct(SMARTPHONE_CATEGORY, List.of(titles), eprelGroup);
        return vertical == null ? null : vertical.getId();
    }

    private static String vertical(String... titles) {
        return verticalWithEprel(null, titles);
    }

    /** 4255781909028, 5908235977416, 4260117674433, 3483070030974, 3615617075982. */
    @Test
    void featurePhonesLeave() {
        assertThat(vertical("Téléphone mobile GIGASET GL40NOIR", "GIGASET - GL40NOIR",
                "Téléphone à clapet Gigaset GL40 noir")).isNull();
        assertThat(vertical("Téléphone mobile - MAXCOM - MM135 - Double SIM - Écran 177 - Batterie 600 mAh",
                "Maxcom MM135 Light", "Teléfono móvil Maxcom MM135L Dual SIM Negro/Azul", "Maxcom MM135L - Noir/Bleu"))
                .isNull();
        assertThat(vertical("Doro Primo 368 5,84 cm (2.3``) 92 g Noir, Graphite Téléphone pour Seniors - 360084",
                "Doro Primo 368 2.3\" 92 g Noir, Graphite Téléphone pour seniors", "Doro Primo 368")).isNull();
        assertThat(vertical("Téléphone portable LOGICOM Fleep 460 Noir", "Feature phone - FLEEP_460_BK",
                "Logicom FLEEP 460", "Logicom Fleep 460 Noir")).isNull();
        assertThat(vertical("Téléphone Portable 4G Clapet Écran Double", "Yonis téléphone portable 4G clapet - Noir",
                "Téléphone Portable 4G Clapet Écran Double Batterie Longue Durée SOS 24 Touches Noir YONIS",
                "Yonis Téléphone portable - Noir")).isNull();
    }

    /** 191578333796 (mini phone), 4030152022922 (corded phone). */
    @Test
    void miniAndLandlinePhonesLeave() {
        assertThat(vertical("Mini téléphone - MOONMINI - BM10 - Double carte SIM - Numéroteur Bluetooth - Changeur"
                + " de voix")).isNull();
        assertThat(vertical("Téléphone Filiaire Grand Bouton Olympia 2292 4500 Noir", "OLYMPIA 2292 4500")).isNull();
    }

    /** 5292409391116, 3615616892191, 6914237956006, 3760041139615: a screen under 3 inches or a 2G network alone. */
    @Test
    void smallScreenAndTwoGPhonesLeave() {
        assertThat(vertical("Téléphone à fonctions noir - eSTAR - Écran TFT 177 - Résolution 128 x 160 - Batterie 600"
                + " mAh - Mémoire intégré")).isNull();
        assertThat(vertical("Téléphone Portable Ultra Mince Léger Batterie 1000mah Écran 1.44 Pouces Dual Sim - Bleu -"
                + " Yonis")).isNull();
        assertThat(vertical("Pro Téléphone à fonction rabattable à double carte SIM 2G - Bleu")).isNull();
        // 3760041139615: a senior phone whose band list (4G/3G/2G) no longer counts, named by its range.
        assertThat(vertical("CLASSIC INITIAL Noir 4G/3G/2G. Le seul qui réunit les solutions : Audition, vision,"
                + " préhension, dextérité, fausses manip.", "Mobiho Essentiel Le Classic Initial Noir", "Le Classic"
                + " Initial Noir", "Classic Initial - Noir", "Téléphone portable CLASSIC INITIAL Noir -"
                + " Mobiho-Essentiel - 2,4 po - Couleur principale: Noir")).isNull();
    }

    /** 3666339171643, 5903396204395, 3667075053521, 727198757676, 3619998787823. */
    @Test
    void accessoriesSparePartsAndTabletsLeave() {
        assertThat(vertical("Coque de Protection pour iPhone 15 Pro à Motif 4G Marron", "Guess Coque iPhone 15 Pro -"
                + " Marron", "Coque pour iPhone 15 Pro - Hardcase 4G Charms Collection (GUHCP15LGF4GBR) - Marron"))
                .isNull();
        assertThat(vertical("Smartphone Blue star Verre trempé - pour Xiaomi Redmi Note 12 5G",
                "Verre Trempé Pour Xiaomi Redmi Note 12 5G (9H, 0.33mm) - Blister", "Verre Trempé Xiaomi Redmi Note 12"
                        + " 5G", "Protection d'écran en verre trempé")).isNull();
        assertThat(vertical("Ecran Complet iPhone 14 Pro Max (LTPS)", "Ecran Complet - UTOPYA - iPhone 14 Pro Max -"
                + " LTPS - LCD - Qualité daffichage exceptionnelle")).isNull();
        assertThat(vertical("Carte SIM prépayée BizGlobeLink International 5 Go 30 jours - EIOTCLUB")).isNull();
        assertThat(vertical("Apple - iPad mini (2021) - 8,3\" WiFi - 64 Go - Gris Sidéral - Reconditionné - Etat"
                + " correct")).isNull();
    }

    /** 2026051200129, 716841788334, 3540260235806, 737055665167: a phone sold with an accessory stays. */
    @Test
    void bundlesStay() {
        assertThat(vertical("Samsung Galaxy A16 Noir (4 Go / 128 Go) + Akashi Coque TPU Angles Renforcés",
                "Samsung Galaxy A16 Noir (4 Go / 128 Go) + Akashi Coque Transparente OFFERTE !"))
                .isEqualTo("smartphones");
        assertThat(vertical("Xiaomi 17 Ultra 512 Noir + kit photo professionnel")).isEqualTo("smartphones");
        assertThat(vertical("Pack Pixel 11 256 Go Noir Volcanique + Enceinte JBL Grip Noir")).isEqualTo("smartphones");
        assertThat(vertical("Blackview BL9000 Pro - Smartphone 5G incassable 678 double écran 512 Go 12+12Go/24Go"
                + " 8800mAh avec montre W60")).isEqualTo("smartphones");
    }

    /**
     * 739483368399, 739483369020, 3664766020046, 6221300251112, 3619995171243, 3615617739730, 802975057481: rugged,
     * senior, keypad and foldable smartphones, and titles that do not say "smartphone", stay.
     */
    @Test
    void smartphonesThatLookLikeOtherPhonesStay() {
        assertThat(vertical("Blackview XPLORE X1, 12 Go / 256 Go, noir ou orange")).isEqualTo("smartphones");
        assertThat(vertical("OUKITEL WP6, 36 Go (12 + 24 Go) / 512 Go, Noir")).isEqualTo("smartphones");
        assertThat(vertical("Konrow Touch 55 (Double SIM - 4G - Écran 5.5'' - 16 Go, 2 Go RAM) Noir - Tout"
                + " Opérateurs", "Konrow Touch 55 - Noir", "Konrow 16Go - Noir")).isEqualTo("smartphones");
        assertThat(vertical("Smart500 Téléphone Portable Noir-3Go/32Go Ecran 5 Bouton SOS 2550mAh Grandes Icônes 4G"))
                .isEqualTo("smartphones");
        assertThat(vertical("SAMSUNG Galaxy Z Flip5 256Go Graphite (2024) - Reconditionné - Etat correct"))
                .isEqualTo("smartphones");
        assertThat(vertical("Téléphone Portable à Clavier T9 Tactile 4G Double SIM Android 11 32 Go 2.8'' Blanc",
                "Téléphone 4G à Clavier et Écran Tactile")).isEqualTo("smartphones");
        assertThat(vertical("BlackBerry Passport 32 Go Noir", "BlackBerry Passeport - SQQ 100-1 Black - QWERTY"))
                .isEqualTo("smartphones");
        assertThat(vertical("Apple iPhone 15 128 Go 6,1'' Noir", "Motorola razr 60 écran externe 3,6\" 256 Go"))
                .isEqualTo("smartphones");
        // Review of PR #4511: a decimal size is not read as 24 inches, a band list is not a 2G phone, a screen
        // named first with a phone size is the phone.
        assertThat(vertical("Google Pixel 9 128 Go 6,24 pouces Obsidienne")).isEqualTo("smartphones");
        assertThat(vertical("Xiaomi Redmi A3 64Go Noir 2G/3G/4G", "Xiaomi Redmi A3 64Go Noir 4G/3G/2G"))
                .isEqualTo("smartphones");
        assertThat(vertical("Ecran 6.21 pouces Ulefone Note 16")).isEqualTo("smartphones");
    }

    /**
     * 774539976289, 774539976272, 7320289062432, 18581682931916: old Nokia Symbian smartphones
     * stay; 3700968001329, a Nokia feature phone of the same range, leaves.
     */
    @Test
    void symbianSmartphonesStay() {
        assertThat(vertical("Téléphone Portable Nokia N95 8 Go Original Reconditionné Avec 1 Carte SIM 1 Battery 1"
                + " Charger noir")).isEqualTo("smartphones");
        assertThat(vertical("Téléphone Portable Nokia Original Reconditionné Nokia 6600 Avec 1 Carte SIM 1 Battery 1"
                + " Charger noir")).isEqualTo("smartphones");
        assertThat(vertical("nokia 6220 classic violet", "Téléphone portable NOKIA 6220 Classic violet - UMTS (3G) - 5"
                + " mégapixels avec Flash Xénon - GPS intégré")).isEqualTo("smartphones");
        assertThat(vertical("Téléphone Portable Reconditionné Nokia Original Nokia 7610 Symbian 7.0 Avec 1 Carte SIM"
                + " No charger rose")).isEqualTo("smartphones");
        assertThat(vertical("Téléphone mobile NOKIA 7230 Noir - Coulissant - Batterie 860 - 3 mégapixels - Bluetooth"
                + " 2.1")).isNull();
    }

    /** A product registered in EPREL as a smartphone stays, whatever its titles (GOU-1700). */
    @Test
    void productRegisteredInEprelStays() {
        String[] titles = { "Téléphone mobile GIGASET GL40NOIR", "GIGASET - GL40NOIR" };
        assertThat(verticalWithEprel("smartphonestablets20231669", titles)).isEqualTo("smartphones");
        assertThat(vertical(titles)).isNull();
    }
}
