package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Products outside the perimeter of their vertical leave it through the excluding tokens of the vertical YAML
 * (GOU-3285, analysis GOU-3271): mini-ovens and pizza ovens, air coolers, commercial refrigeration and cool boxes,
 * basic and landline phones. Categories read in {@code products-moustik} (beta) on 30/11/2026, in their indexed
 * order. The excluding tokens are votes against (GOU-2317), so a product filed in its vertical by more merchants
 * keeps it.
 */
class VerticalPerimeterExclusionTest {

    private static VerticalsConfigService service;

    @BeforeAll
    static void setUp() throws Exception {
        service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
    }

    private static String vertical(Map<String, String> categories, String eprelGroup) {
        VerticalConfig vertical = service.getVerticalForCategories(categories, eprelGroup);
        return vertical == null ? null : vertical.getId();
    }

    private static Map<String, String> categories(String... datasourceThenCategory) {
        Map<String, String> categories = new LinkedHashMap<>();
        for (int i = 0; i < datasourceThenCategory.length; i += 2) {
            categories.put(datasourceThenCategory[i], datasourceThenCategory[i + 1]);
        }
        return categories;
    }

    /** 8713016089618, Princess 112754 mini-oven 45 L. */
    private static final Map<String, String> PRINCESS_MINI_OVEN = categories(
            "ManoMano FR", "ELECTROMENAGER > GROS ELECTROMENAGER > MINI FOUR > MINI FOUR CHALEUR TOURNANTE",
            "Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > PETIT APPAREIL DE CUISSON > MINI-FOUR - ROTISSOIRE"
                    + " | PETIT APPAREIL DE CUISSON | MINI-FOUR - ROTISSOIRE",
            "Darty FR", "PETIT ELECTROMENAGER CUISINE / MINI-FOUR / RECHAUD / FOUR POSABLE / MINI FOUR / FOUR POSABLE"
                    + " | MINI-FOUR / RECHAUD / FOUR POSABLE | MINI FOUR / FOUR POSABLE",
            "Fnac FR", "362 | COOKING | PETIT MENAGER & CUISINE - CUISSON PEM",
            "RueDuCommerce FR", "FOUR",
            "Carrefour", "CUISINE > MINI-FOUR ET MICRO-ONDES > MINI FOURS",
            "Conrad FR", "MAISON ET LOISIRS > EQUIPEMENT DE LA MAISON & CUISINE > CUISSON & PATISSERIE > MINI-FOURS",
            "2echoix", "MAISON & CUISINE > CUISINE & ARTS DE LA TABLE > FOURS A MICRO-ONDES & PLAQUES DE CUISSON"
                    + " | MAISON & CUISINE > CUISINE & ARTS DE LA TABLE > FOURS A MICRO-ONDES & PLAQUES DE CUISSON");

    /** 8712184066612, Bestron AOV10 mini-oven 10 L. */
    private static final Map<String, String> BESTRON_MINI_OVEN = categories(
            "Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > PETIT APPAREIL DE CUISSON > MINI-FOUR - ROTISSOIRE"
                    + " | PETIT APPAREIL DE CUISSON | MINI-FOUR - ROTISSOIRE",
            "Conrad FR", "VOITURE & LOISIRS & AMENAGEMENT DE L'HABITAT > EQUIPEMENT DE LA MAISON & CUISINE"
                    + " > CUISSON & PATISSERIE > MINI-FOURS",
            "RueDuCommerce FR", "MINI-FOUR");

    @Test
    void miniOvensLeaveTheOvenVertical() {
        assertThat(vertical(PRINCESS_MINI_OVEN, null)).isNull();
        assertThat(vertical(BESTRON_MINI_OVEN, null)).isNull();
        assertThat(vertical(categories("Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > PETIT APPAREIL DE CUISSON"
                + " > FOUR A PIZZA | PETIT APPAREIL DE CUISSON | FOUR A PIZZA"), null)).isNull();
        assertThat(vertical(categories("ManoMano FR", "464 | HEATING & COOLING | PLOMBERIE CHAUFFAGE | PLOMBERIE"
                + " CHAUFFAGE > CHEMINEE ET POELE > POELE > CUISINIERE A BOIS | CUISINIERE A BOIS",
                "Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > GROS APPAREIL DE CUISSON > FOUR"
                        + " | GROS APPAREIL DE CUISSON | FOUR"), null)).isNull();
    }

    @Test
    void registeredOrBuiltInOvensStay() {
        // An EPREL-registered product keeps its vertical (GOU-1700)
        assertThat(vertical(PRINCESS_MINI_OVEN, "ovens")).isEqualTo("oven");
        assertThat(vertical(categories("Darty FR", "GROS ELECTROMENAGER / FOUR / FOUR ENCASTRABLE"
                + " | GROS ELECTROMENAGER>FOUR>FOUR ENCASTRABLE | FOUR | FOUR ENCASTRABLE",
                "Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > GROS APPAREIL DE CUISSON > FOUR"
                        + " | GROS APPAREIL DE CUISSON | FOUR"), null)).isEqualTo("oven");
    }

    /** 4052138017791, Trotec PAE 51 evaporative air cooler (pick 8 of the analysis). */
    @Test
    void airCoolersLeaveTheAirConditionerVertical() {
        Map<String, String> trotec = categories(
                "fnac.com", "PETIT MENAGER & CUISINE - VENTILATION - CHAUFFAGE",
                "manomano.fr", "464 | HEATING & COOLING | PLOMBERIE CHAUFFAGE | PLOMBERIE CHAUFFAGE > CLIMATISEUR ET"
                        + " VENTILATEUR > CLIMATISEUR MOBILE > RAFRAICHISSEUR D'AIR | RAFRAICHISSEUR D'AIR",
                "darty.com", "ENTRETIEN ET SOIN DE LA MAISON / VENTILATION / CHAUFFAGE / VENTILATEUR | ENTRETIEN ET"
                        + " SOIN DE LA MAISON>VENTILATION / CHAUFFAGE>VENTILATEUR | VENTILATION / CHAUFFAGE | VENTILATEUR",
                "rueducommerce.fr", "CLIMATISEUR",
                "cdiscount.com", "ELECTROMENAGER | ELECTROMENAGER > TRAITEMENT DE L AIR > VENTILATEUR"
                        + " | TRAITEMENT DE L AIR | VENTILATEUR",
                "rakuten.com-csv.yml", "BRICOLAGE | CLIMATISATION-VENTILATION | VENTILATEUR",
                "Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > TRAITEMENT DE L AIR > PACK APPAREILS TRAITEMENT"
                        + " DE L AIR | TRAITEMENT DE L AIR | PACK APPAREILS TRAITEMENT DE L AIR",
                "ManoMano FR", "464 | HEATING & COOLING | PLOMBERIE CHAUFFAGE | PLOMBERIE CHAUFFAGE > CLIMATISEUR ET"
                        + " VENTILATEUR > CLIMATISEUR MOBILE > RAFRAICHISSEUR D'AIR | RAFRAICHISSEUR D'AIR",
                "Darty FR", "ENTRETIEN ET SOIN DE LA MAISON / VENTILATION ET CLIMATISATION / VENTILATEUR | ENTRETIEN"
                        + " ET SOIN DE LA MAISON>VENTILATION ET CLIMATISATION>VENTILATEUR | VENTILATION ET"
                        + " CLIMATISATION | VENTILATEUR",
                "RueDuCommerce FR", "CLIMATISEUR",
                "Fnac FR", "426 | GENERAL HOUSEHOLD | PETIT MENAGER & CUISINE - VENTILATION - CHAUFFAGE");
        assertThat(vertical(trotec, null)).isNotEqualTo("air-conditioner");
        assertThat(vertical(categories("ManoMano FR", "464 | HEATING & COOLING | PLOMBERIE CHAUFFAGE | PLOMBERIE"
                + " CHAUFFAGE > CLIMATISEUR ET VENTILATEUR > CLIMATISEUR > CLIMATISEUR REVERSIBLE"
                + " | CLIMATISEUR REVERSIBLE"), null)).isEqualTo("air-conditioner");
    }

    /** 5708181755300 (back-bar cooler) and 3701735609854 (beverage cooler), commercial refrigeration. */
    @Test
    void commercialRefrigerationLeavesTheRefrigeratorVertical() {
        String beverageCooler = "ELECTROMENAGER | ELECTROMENAGER > FROID > ARMOIRE A BOISSON - ARRIERE-BAR - DESSOUS DE"
                + " COMPTOIR | FROID | ARMOIRE A BOISSON - ARRIERE-BAR - DESSOUS DE COMPTOIR";
        assertThat(vertical(categories("ManoMano FR", "ELECTROMENAGER > MATERIEL PROFESSIONNEL DE CUISINE > MATERIEL"
                + " FRIGORIFIQUE > ARRIERE BAR REFRIGERE", "Cdiscount FR", beverageCooler), null)).isNull();
        assertThat(vertical(categories("Cdiscount FR", beverageCooler), null)).isNull();
        assertThat(vertical(categories("Darty FR", "GROS ELECTROMENAGER / FROID CHR / VITRINE DE PRESENTATION PRO"
                + " | FROID CHR | VITRINE DE PRESENTATION PRO", "Fnac FR", "PETIT MENAGER & CUISINE - FROID"), null))
                        .isNull();
        assertThat(vertical(categories("Darty FR", "PETIT ELECTROMENAGER CUISINE / EAU ET BOISSON / GLACIERE"
                + " ELECTRIQUE | EAU ET BOISSON | GLACIERE ELECTRIQUE", "Fnac FR", "PETIT MENAGER & CUISINE - FROID"),
                null)).isNull();
    }

    /** Mini-bars are covered by Regulation 2019/2016: they stay. */
    @Test
    void miniBarsStayRefrigerators() {
        assertThat(vertical(categories("Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > FROID > MINI-BAR – MINI"
                + " FRIGO POUR BOISSON – FRIGO USB | FROID | MINI-BAR – MINI FRIGO POUR BOISSON – FRIGO USB"), null))
                        .isEqualTo("refrigerator");
    }

    /** 3483070030981, Logicom Fleep 460 basic flip phone, and a landline phone. */
    @Test
    void basicAndLandlinePhonesLeaveTheSmartphoneVertical() {
        assertThat(vertical(categories("Darty FR", "TELEPHONIE ET MOBILITE / TELEPHONE MOBILE / TELEPHONE PORTABLE"
                + " BASIQUE | TELEPHONE MOBILE | TELEPHONE PORTABLE BASIQUE",
                "Cdiscount FR", "TELEPHONIE - GPS | TELEPHONIE - GPS > SMARTPHONE - MOBILE > TELEPHONE PORTABLE"
                        + " | SMARTPHONE - MOBILE | TELEPHONE PORTABLE"), null)).isNull();
        assertThat(vertical(categories("Cdiscount FR", "TELEPHONIE - GPS | TELEPHONIE - GPS > TELEPHONIE FIXE"
                + " > TELEPHONE FIXE - PACK TELEPHONES | TELEPHONIE FIXE | TELEPHONE FIXE - PACK TELEPHONES",
                "RueDuCommerce FR", "SMARTPHONE ANDROID"), null)).isNull();
        assertThat(vertical(categories("Boulanger", "SMARTPHONE - TELEPHONIE>TELEPHONE PORTABLE>TELEPHONE PORTABLE"
                + " POUR SENIOR | TELEPHONE PORTABLE POUR SENIOR"), null)).isNull();
    }

    /**
     * 8806086949217, Samsung smartphone that Darty files as a basic phone: the other merchants keep it a smartphone.
     * Senior smartphones stay too.
     */
    @Test
    void smartphonesFiledAsBasicByOneMerchantStay() {
        assertThat(vertical(categories(
                "darty.com", "TELEPHONIE ET MOBILITE / TELEPHONE MOBILE / TELEPHONE PORTABLE | TELEPHONIE ET"
                        + " MOBILITE>TELEPHONE MOBILE>TELEPHONE PORTABLE | TELEPHONE MOBILE | TELEPHONE PORTABLE",
                "fnac.com", "GPS & EBOOK & TELEPHONES TELEPHONE MOBILE | APPAREILS ELECTRONIQUES > COMMUNICATIONS"
                        + " > TELEPHONIE > TELEPHONES MOBILES > SMARTPHONES",
                "Cdiscount FR", "TELEPHONIE - GPS | TELEPHONIE - GPS > SMARTPHONE - MOBILE > SMARTPHONE"
                        + " | SMARTPHONE - MOBILE | SMARTPHONE",
                "Darty FR", "TELEPHONIE ET MOBILITE / TELEPHONE MOBILE / TELEPHONE PORTABLE BASIQUE | TELEPHONE"
                        + " MOBILE | TELEPHONE PORTABLE BASIQUE",
                "icecat.biz.yml", "SMARTPHONES"), null)).isEqualTo("smartphones");
        assertThat(vertical(categories("Boulanger", "SMARTPHONE - TELEPHONIE>SMARTPHONE>SMARTPHONE SENIOR"
                + " | SMARTPHONE SENIOR"), null)).isEqualTo("smartphones");
    }
}
