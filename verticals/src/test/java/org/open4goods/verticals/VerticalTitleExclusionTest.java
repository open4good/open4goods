package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Products outside the perimeter of their vertical that only their titles reveal leave it through the
 * {@code excludingPatternsFromTitles} of the vertical YAML (GOU-3313, rest of GOU-3285): air conditioner units sold
 * alone, VRF units and covers, cool boxes, 12 V and beauty fridges. Offer names read in {@code products-moustik}
 * (beta) on 01/12/2026; the categories are a matching category of the vertical, so that only the titles decide.
 */
class VerticalTitleExclusionTest {

    private static final Map<String, String> AIR_CONDITIONER_CATEGORY = Map.of("ManoMano FR",
            "464 | HEATING & COOLING | PLOMBERIE CHAUFFAGE | PLOMBERIE CHAUFFAGE > CLIMATISEUR ET VENTILATEUR"
                    + " > CLIMATISEUR > CLIMATISEUR REVERSIBLE | CLIMATISEUR REVERSIBLE");

    private static final Map<String, String> REFRIGERATOR_CATEGORY = Map.of("Cdiscount FR",
            "ELECTROMENAGER | ELECTROMENAGER > FROID > MINI-BAR – MINI FRIGO POUR BOISSON – FRIGO USB | FROID"
                    + " | MINI-BAR – MINI FRIGO POUR BOISSON – FRIGO USB");

    private static VerticalsConfigService service;

    @BeforeAll
    static void setUp() throws Exception {
        service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
    }

    private static String airConditioner(String eprelGroup, String... titles) {
        return vertical(AIR_CONDITIONER_CATEGORY, eprelGroup, titles);
    }

    private static String refrigerator(String... titles) {
        return vertical(REFRIGERATOR_CATEGORY, null, titles);
    }

    private static String vertical(Map<String, String> categories, String eprelGroup, String... titles) {
        VerticalConfig vertical = service.getVerticalForProduct(categories, List.of(titles), eprelGroup);
        return vertical == null ? null : vertical.getId();
    }

    /** 3760424111023 (Airwell) and 3760424110743 (Thermor): a set names both units. */
    @Test
    void airConditionerSetsStay() {
        assertThat(airConditioner(null,
                "Ensemble Climatisation avec Unité extérieure ydaf et Unité intérieure Console xdlf 3,5 kW - AIRCONS3,5K"
                        + " - Airwell",
                "Airwell - Ensemble Climatisation avec Unité extérieure ydaf et Unité intérieure Console xdlf 3,5 kW"
                        + " - AIRCONS3,5K")).isEqualTo("air-conditioner");
        assertThat(airConditioner(null,
                "Thermor - Ensemble Climatisation réversible Mono-split Nagano Murale Pure - Unité extérieure 2 kW et"
                        + " Unité intérieure murale noire",
                "Climatisation Unité Extérieure 2 Kw Et Unité Intérieure Noire Nagano - Thermor")).isEqualTo(
                        "air-conditioner");
        // 761062321044 and 4062321861087: a multi-split set, a Bosch set
        assertThat(airConditioner(null, "BOSCH – Climatiseur Réversible Tri Split 7900W – 1 Unité Intérieure 3500W"
                + " + 2 Unités 2000W – Gaz R32")).isEqualTo("air-conditioner");
        assertThat(airConditioner(null, "Bosch Climatiseur split CL7000i-Set 53 E unité extérieure et intérieure,"
                + " 5,3 kW, A++, 7733703122")).isEqualTo("air-conditioner");
    }

    /** 3665626075237 (Airwell DRV), 4062321592127 (Bosch), 8855169034517 (Toshiba), 8058699187924 (cover). */
    @Test
    void airConditionerUnitsSoldAloneAndCoversLeave() {
        assertThat(airConditioner(null, "Airwell Hvva-050/045n-01m22 Unité Intérieure De Climatisation Blanc",
                "Airwell - Unité Intérieure drv Réversible Murale hvva 5 kW Monophasé - 7VF020003",
                "Airwell - Unité Intérieure Drv Réversible Murale Hvva 5 Kw Monophasé - 7vf020003")).isNull();
        assertThat(airConditioner(null, "Bosch - Unite Exterieure Trisplit Cl5000m 6,2kw 7733701934",
                "Bosch - unite exterieure trisplit CL5000M 6,2kW 7733701934")).isNull();
        assertThat(airConditioner(null, "Toshiba - Unité extérieure de climatisation 12KW Inverter di R410A mono 230V"
                + " pour unité intérieure (non incl)")).isNull();
        assertThat(airConditioner(null, "Bâche de protection unité intérieure - DIFF",
                "Bâche De Protection Unité Intérieure- Diff - 806357")).isNull();
    }

    /** 4548848793969, Daikin FTXM35A indoor unit registered in EPREL: EPREL keeps it (GOU-1700). */
    @Test
    void indoorUnitRegisteredInEprelStays() {
        String[] titles = { "Unité intérieure murale PERFERA - Puissance 3,5kW - DAIKIN - FGAZ : cerfa obligatoire",
                "Unité intérieure Perfera FTXM35A 3,5 kW - Daikin", "Unité Intérieure Perfera Ftxm35a 3,5 Kw - Daikin" };
        assertThat(airConditioner("airconditioners", titles)).isEqualTo("air-conditioner");
        assertThat(airConditioner(null, titles)).isNull();
    }

    /** 8021183024562, Olimpia Splendid Unico monobloc "sans unité extérieure". */
    @Test
    void monoblocWithoutOutdoorUnitStays() {
        assertThat(airConditioner(null, "Olimpia Splendid - 02456 Climatiseur fixe sans unité extérieure Unico Next 10"
                + " HP PVAN - avec pompe à chaleur, WiFi intégré")).isEqualTo("air-conditioner");
    }

    /** A majority of the distinct titles decides: 2 unit titles out of 3 leave, 1 out of 3 stays. */
    @Test
    void majorityOfTitlesDecides() {
        String unit = "Daikin - Unité extérieure de climatisation 3,5kW Emura Bluevolution - RXJ35M5V1B9";
        String otherUnit = "Unité extérieure Emura RXJ35M5V1B9 Daikin";
        String complete = "Climatiseur réversible Daikin Emura 3,5 kW";
        assertThat(airConditioner(null, unit, otherUnit, complete)).isNull();
        assertThat(airConditioner(null, unit, complete, "Daikin Emura 3,5 kW climatisation murale")).isEqualTo(
                "air-conditioner");
        // One unit title against one complete title is a tie: the product stays
        assertThat(airConditioner(null, unit, complete)).isEqualTo("air-conditioner");
        // Titles equal once normalised count once
        assertThat(airConditioner(null, unit, unit.toUpperCase(), complete, "Daikin Emura 3,5 kW")).isEqualTo(
                "air-conditioner");
    }

    /** 7372634484635 (4 L beauty fridge) and 4063425148548 (Woltu 40 L compressor cool box). */
    @Test
    void beautyFridgesAndCoolBoxesLeaveTheRefrigeratorVertical() {
        assertThat(refrigerator("mini réfrigérateur, réfrigérateur cosmétique abs pour voiture - 4l - rose 110027",
                "Mini Réfrigérateur, Mini Réfrigérateur Cosmétique Abs Pour Voiture - 4L - Rose 110027")).isNull();
        assertThat(refrigerator("Mini Frigo 4L 6 Canettes Prise 12V/220V Silencieux Noir")).isNull();
        assertThat(refrigerator(
                "Woltu - Glacière Électrique, Glacière à Compression, Mini Frigo Portable, 40 l, avec Roulettes",
                "Glacière Électrique WOLTU - 40 L - avec Roulettes et Port USB")).isNull();
        assertThat(refrigerator("MSW Frigo voiture - 28 L - -12 - 10 °C - 12/24 V (CC)")).isNull();
    }

    /** Mini-bars stay: Regulation 2019/2016 covers them. */
    @Test
    void miniBarsStay() {
        assertThat(refrigerator("Mini-bar 40 L silencieux 230 V porte réversible")).isEqualTo("refrigerator");
        // 3597154044051, a 31 L mini-bar listing cosmetics among its uses
        assertThat(refrigerator("LBGWP60-Minibar Vintage 31L TOAD8, Mini Frigo de Chambre Compact, Aliments, Boissons,"
                + " Cosmétiques, Design Vintage")).isEqualTo("refrigerator");
        // 7348110503282, a 43 L table-top fridge that a merchant calls "glacière"
        assertThat(refrigerator("Comfee RCD50WH2(E) Mini Réfrigérateur/Glacière 43L avec Compartiment"
                + " Congélateur/Petit Réfrigérateur pour Chambre et Bureau")).isEqualTo("refrigerator");
    }

    /**
     * GOU-3417: three products still in their vertical after the beta batch of 02/12/2026, with their categories and
     * titles as indexed. They leave: the batch never loaded them, the rule is not the cause.
     */
    @Test
    void productsLeftInBetaLeaveWithTheirIndexedCategories() {
        Map<String, String> manomanoRefrigerator = Map.of(
                "manomano.fr", "ELECTROMENAGER | ELECTROMENAGER > GROS ELECTROMENAGER > REFRIGERATEUR | REFRIGERATEUR",
                "ManoMano FR", "ELECTROMENAGER | ELECTROMENAGER > GROS ELECTROMENAGER > REFRIGERATEUR | REFRIGERATEUR");
        // 6902601895280
        assertThat(vertical(manomanoRefrigerator, null,
                "Maerex - Glaciere Voiture 45 l Glaciere Congelateur Portable 12/24V 100-240V 69.1x39.0x44.3cm Mini"
                        + " Frigo Voiture - 20 ℃ - 20 ℃ Controle Precis",
                "Glaciere Voiture 45 L Glaciere Congelateur Portable 12/24V 100-240V 69.1x39.0x44.3cm Mini Frigo Voiture"
                        + " - 20 ℃ - 20 ℃ Controle Precis Refrigeration",
                "Glaciere Voiture 45 l Glaciere Congelateur Portable 12/24V 100-240V 69.1x39.0x44.3cm Mini Frigo Voiture"
                        + " - 20 ℃ - 20 ℃ Controle Precis Refrigeration")).isNull();
        // 962063410502
        assertThat(vertical(manomanoRefrigerator, null,
                "Glacière électrique 32 l (Gris) Mini réfrigérateur 230 v et 12 v pour voiture camping Froid & Chaud"
                        + " Mode eco - Einfeben",
                "EINFEBEN Glacière électrique 32 L (Gris) Mini réfrigérateur 230 V et 12 V pour voiture camping Froid &"
                        + " Chaud Mode ECO",
                "Einfeben - Glacière électrique 32 l (Gris) Mini réfrigérateur 230 v et 12 v pour voiture camping Froid"
                        + " & Chaud Mode eco")).isNull();
        // 3665626075237
        assertThat(vertical(Map.of(
                "Carrefour", "ENTRETIEN DE LA MAISON > VENTILATION ET CLIMATISATION > CLIMATISEURS",
                "ManoMano FR", AIR_CONDITIONER_CATEGORY.get("ManoMano FR")), null,
                "Airwell Hvva-050/045n-01m22 Unité Intérieure De Climatisation Blanc",
                "Airwell - Unité Intérieure drv Réversible Murale hvva 5 kW Monophasé - 7VF020003",
                "Airwell - Unité Intérieure Drv Réversible Murale Hvva 5 Kw Monophasé - 7vf020003")).isNull();
    }

    /**
     * Professional refrigeration (GOU-3468): a plain "REFRIGERATEUR" row of another merchant outvotes the FROID CHR
     * row, the titles take the product out. Real products of {@code products-moustik} on 2026-12-03.
     */
    @Test
    void professionalRefrigerationLeaves() {
        String pro = "professionalrefrigeratedstoragecabinets";
        // 5050984640056, filed by Rakuten only, under a plain fridge category
        Map<String, String> rakuten = Map.of("rakuten.com-csv.yml", "ELECTROMENAGER | REFRIGERATEUR");
        assertThat(vertical(rakuten, null)).isEqualTo("refrigerator");
        assertThat(vertical(rakuten, pro, "Arrière-bar 1 Porte Battante 138 Litres Noir, 180 W, 220v - Mono",
                "Arrière-bar Une Porte Pleine Noir Série G 900mm 138l - Polar")).isNull();
        // 3611630083232, Casselin saladette
        assertThat(vertical(Map.of("RueDuCommerce FR", "REFRIGERATEUR"), pro, "Saladette 3 Portes Gn 1/1 - Casselin"))
                .isNull();
        // 5050984815805: three merchants, two plain rows for, one FROID CHR row against
        Map<String, String> threeMerchants = Map.of("Fnac FR", "PETIT MENAGER & CUISINE - FROID", "Darty FR",
                "GROS ELECTROMENAGER / REFRIGERATEUR / REFRIGERATEUR TOP | GROS ELECTROMENAGER>REFRIGERATEUR>REFRIGERATEUR"
                        + " TOP | REFRIGERATEUR | REFRIGERATEUR TOP",
                "Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > FROID > REFRIGERATEUR TIROIR | FROID"
                        + " | REFRIGERATEUR TIROIR");
        assertThat(vertical(threeMerchants, pro, "Table Inox Réfrigérée Tropicalisée Positive 476 Litres 2 Portes,"
                + " 4 Tiroirs, 220 V - Mono", "Armoire Positive de Stockage 1300 L")).isNull();
        // 7422242896822, Combisteel wine cabinet: only the brand says it
        assertThat(vertical(Map.of("Fnac FR", "PETIT MENAGER & CUISINE - FROID"), pro,
                "Cave à Vin 115 Bouteilles Zone Unique - 325 L - Combisteel - R600a")).isNull();
    }

    /** Household fridges and the CHR-brand mini-bars registered under Regulation 2019/2016 stay (GOU-3468). */
    @Test
    void householdFridgesStayDespiteTheProfessionalPatterns() {
        assertThat(refrigerator("Réfrigérateur armoire - INDESIT - SIN6A2QW - 322 L - Froid brassé")).isEqualTo(
                "refrigerator");
        assertThat(refrigerator("Réfrigérateur 1 porte - BRANDT - BST551ESW - Blanc - 109 L - Table Top")).isEqualTo(
                "refrigerator");
        assertThat(refrigerator("Réfrigérateur combiné blanc polaire 300 L")).isEqualTo("refrigerator");
        // 698142810931, Tefcold mini-bar registered in EPREL
        assertThat(vertical(REFRIGERATOR_CATEGORY, "refrigeratingappliances2019",
                "Mini Armoire Réfrigérée Minibar Tm35c - Tefcold")).isEqualTo("refrigerator");
    }

    /** Without patterns, the vertical is the one of the categories, whatever the titles. */
    @Test
    void emptyConfigurationKeepsTheCategoryResult() {
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId("air-conditioner");
        List<String> titles = List.of("Unité extérieure seule", "Unité intérieure seule");
        assertThat(service.isExcludedByTitles(vertical, titles)).isFalse();
        vertical.setExcludingPatternsFromTitles(null);
        assertThat(service.isExcludedByTitles(vertical, titles)).isFalse();

        // The other verticals have no title pattern: their result is the one of the categories
        Map<String, String> tv = Map.of("Boulanger", "TV - IMAGE - SON>TELEVISEUR");
        assertThat(service.getVerticalForProduct(tv, List.of("Unité extérieure", "Glacière 12V"), null).getId())
                .isEqualTo("tv");
        assertThat(service.getVerticalForProduct(AIR_CONDITIONER_CATEGORY, List.of(), null).getId())
                .isEqualTo("air-conditioner");
        assertThat(service.getVerticalForProduct(AIR_CONDITIONER_CATEGORY, null, null).getId())
                .isEqualTo("air-conditioner");
    }

    /** Every pattern of every vertical compiles: a bad expression would fail the aggregation of its products. */
    @Test
    void everyTitlePatternCompiles() {
        for (VerticalConfig vertical : service.getConfigsWithoutDefault()) {
            Set<String> patterns = new HashSet<>();
            if (vertical.getExcludingPatternsFromTitles() != null) {
                patterns.addAll(vertical.getExcludingPatternsFromTitles());
            }
            if (vertical.getKeepingPatternsFromTitles() != null) {
                patterns.addAll(vertical.getKeepingPatternsFromTitles());
            }
            patterns.forEach(Pattern::compile);
        }
        assertThat(service.getConfigById("refrigerator").getEprelGroupNames())
                .doesNotContain("professionalrefrigeratedstoragecabinets");
    }
}
