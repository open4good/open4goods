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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

    private static final Map<String, String> OVEN_CATEGORY = Map.of("ManoMano FR",
            "ELECTROMENAGER > GROS ELECTROMENAGER > FOUR ENCASTRABLE > FOUR TRADITIONNEL");

    private static final Map<String, String> DISHWASHER_CATEGORY = Map.of("darty.com",
            "GROS ELECTROMENAGER / LAVE-VAISSELLE / LAVE-VAISSELLE POSE LIBRE | GROS ELECTROMENAGER>LAVE-VAISSELLE"
                    + ">LAVE-VAISSELLE POSE LIBRE | LAVE-VAISSELLE | LAVE-VAISSELLE POSE LIBRE");

    private static final Map<String, String> WINE_COOLER_CATEGORY = Map.of("Darty FR",
            "GROS ELECTROMENAGER / CAVE A VIN / CAVE DE SERVICE | CAVE A VIN | CAVE DE SERVICE");

    private static final Map<String, String> TABLET_CATEGORY = Map.of("Carrefour",
            "INFORMATIQUE ET BUREAU > TABLETTE ET IPAD > TABLETTE TACTILE");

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

    /**
     * Professional equipment filed under a household category (GOU-5072): one real title per pattern, products with
     * offers in production on 2026-12-24.
     */
    @Test
    void professionalEquipmentLeavesTheHouseholdVerticals() {
        assertAllLeave("washing-machine", Map.of("Fnac FR", "PETIT MENAGER & CUISINE - LAVAGE"),
                "Lave-verres Pour Bar Fast Affichage Digital - Panier 390x390 Mm",
                "Lave Batterie Compact Inox Double Paroi Série LB 4",
                "Lave-ustensiles Avec Pompe De Vidange Intégrée - Isotech",
                "Lave-vaisselle Pro - Contrôle Electromécanique - Hendi",
                "Lave-vaisselle À Capot Niagara - Elettrobar",
                "Lave-vaisselle Triphasé Professionnel T500 - Mec",
                "Lave-vaisselle Frontal Revêtement Simple 35 X 35 - 230 V Qqi 37 - Redfox",
                "Lave-vaisselle Avec Adoucisseur - Panier 50x50 Cm - 3,5 Kw - Elettrobar",
                "Lave-vaisselle Surélevé - 7,9 Kw - Panier 500 X 600 Mm - Elettrobar",
                "Lave-Vaisselle L2G EM-LV40-A2P 17L Acier Inoxydable Argent",
                "Lave-linge Industriel Electrique À Cuve Suspendue 11kg - Schulthess",
                "Lave Linge Aseptique - Imesa",
                "Lave-linge Semi-professionnel Avec Pompe De Vidange - 11 Kg - LG",
                "Lave-linge À Super Essorage 23 Kg - Diamond",
                "Lave-linge Super Essorage + Séchoir Rotatif - 18 Kg - Diamond",
                "Lave Linge Gamme D2w 11-12kg - Imesa");
        assertAllLeave("dishwasher", DISHWASHER_CATEGORY,
                "Lave-verres 400 - Casselin",
                "Lave-vaisselle à Capot EVOLINE Triphase - Adler",
                "Lave-vaisselle professionnel avec commande numérique 3600 W - Hendi",
                "Lave-vaisselle encastrable - 50 x 50 cm - avec pompe de produit de rinçage - 230V - Maxima",
                "Lave-vaisselle encastrable - 50 x 60 cm - 400V - Maxima");
        assertAllLeave("freezer", Map.of("RueDuCommerce FR", "CONGELATEUR"),
                "Cellule De Refroidissement 5 Niveaux - Cr5-2 - Sofraca",
                "Refroidisseur 5x GN 1/1, avec roulettes SHFN 0511 KL Redfox",
                "Mini Chambre Frigorifique Négative Isolation 80 Mm - 1300 L",
                "Congélateurs verticaux de vitrine UF400VGB",
                "Armoire Négative Porte Pleine - 268 L - Finition Inox - Afi Collin-lucy",
                "Armoire Vitrée Négative Tropicalisée 1390 L - Atosa",
                "Table Réfrigérée Négative 2 Portes - Atosa",
                "Congélateur Statique 525l Gn2/1 -22°c Réversible Digital Blanc - Diamond",
                "Congélateur Vitré Statique 525l - 600x400 - Inox Aisi 441 - Diamond",
                "Congélateur Professionnel Couvercle Coulissant Vitré Blanc - Tensai",
                "VEVOR Congélateur Commercial 570 L",
                "Congélateur de Laboratoire SE10-45",
                "Congélateur Table Top UF100G - TEFCOLD",
                "Congélateur Coffre 700 Litres Cf 708 - Cool Head");
        assertAllLeave("refrigerator", REFRIGERATOR_CATEGORY,
                "Cellule De Refroidissement Rapide 5 Niveaux - Casselin",
                "Vitrine Congélateur à Glace Modèle IDA W1+ Tefcold",
                "Vitrine Fromagerie - Positive Ventilée - 427 L - Isotech",
                "Congélateur de crème glacée IC SCEB Tefcold",
                "Congélateur coffre avec couvercles coulissants vitrés plats 165 Litres Tefcold",
                "Congélateur Coffre Avec Portes Vitrées Coulissantes - L2g",
                "Congélateur Vitré Portes Coulissantes - 528 À 965 Litres - Afi Collin Lucy",
                "VEVOR Congélateur Commercial 1100 L",
                "Congélateur De Supermarché Ssf200 - Tefcold",
                "Refroidisseur De Fût Ckc2 - Tefcold",
                "Refroidisseur À Bouteilles Et Cannettes Série Fond Plat - Docriluc",
                "Refroidisseur De Bouteilles Et De Cannettes Fond Plat - Docriluc");
        assertAllLeave("wine-cooler", WINE_COOLER_CATEGORY,
                "Vitrine Réfrigérée pour Vin Série PAK Accès Porte Arrière - Sayl",
                "Armoire de Maturation Sec Professionnelle 900 L Stagionello",
                "Mini Armoiresréfrigérée Négative Vitrée 140 L Blanche - Casselin");
        assertAllLeave("oven", OVEN_CATEGORY,
                "Four pâtissier à convection avec vapeur - Casselin",
                "Piano de Cuisson sur Four Electrique - Combisteel - 4 Plaques",
                "Four Convection 87 L - 3000 W - Furnotel",
                "Cuisinière électrique GOLDINOX - Gamme PREMIUM - 2 plaques rondes",
                "Four à Convection Manuel 4 Niveaux Porte Battante L2G",
                "Four À Convection Électrique, Contrôle, 4 435x350 Mm - Mastro",
                "Four pour préparation rapide SO 4 - Redfox",
                "Cuisinière Gaz Sur Four Gaz Statique Maxi, 6 Brûleurs- Virtus");
    }

    /** Household products close to the patterns of GOU-5072, and professional ones that EPREL confirms, stay. */
    @Test
    void householdProductsStayDespiteTheProfessionalEquipmentPatterns() {
        // 7333394153384, 758167131340, and a countertop dishwasher with its three dimensions
        for (String title : List.of(
                "Lave-vaisselle intégrable - Electrolux - Commande tactile - Système d'aspersion 360Clean Pro",
                "Lave-verres électrique Lave-tasses à thé Un bouton Silencieux",
                "Lave-vaisselle compact 6 couverts 55 x 50 x 44 cm", "Lave-vaisselle compact 44 x 50 x 50 cm")) {
            assertThat(vertical(DISHWASHER_CATEGORY, null, title)).as(title).isEqualTo("dishwasher");
        }
        assertThat(vertical(Map.of("RueDuCommerce FR", "CONGELATEUR"), null, "Congélateur armoire 260 L No Frost blanc"))
                .isEqualTo("freezer");
        // Wine coolers for professionals fall under Regulation 2019/2016, as the household ones
        assertThat(vertical(WINE_COOLER_CATEGORY, null,
                "Cave À Vin Professionnelle Tfw400-f - 165 Bouteilles - Tefcold")).isEqualTo("wine-cooler");
        // Miele PWM 1108 EL DP is registered in EPREL
        assertThat(vertical(Map.of("Fnac FR", "PETIT MENAGER & CUISINE - LAVAGE"), "washingmachines2019",
                "Miele - Lave Linge Professionnel PWM 1108 EL DP")).isEqualTo("washing-machine");
    }

    /** Each title alone takes the product out of a vertical that its category gives. */
    private static void assertAllLeave(String expected, Map<String, String> categories, String... titles) {
        assertThat(vertical(categories, null, "Titre neutre")).isEqualTo(expected);
        for (String title : titles) {
            assertThat(vertical(categories, null, title)).as(title).isNull();
        }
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

    /** GOU-4944, titles read in the short ManoMano categories (production) on 23/12/2026: one per new pattern. */
    @ParameterizedTest
    @ValueSource(strings = {
            "Réfrigérateur Professionnel 562 Litres Modèle Hk 601 S/s - Saro",
            "Armoire Semi Professionnel Positive Porte Pleine 600l - 775 X 720 X 1885 Mm - Ref Ebf60rs - Atosa",
            "Armoire Frigorifique Ventilée 400l Inox Aisi 441 Classe D Porte Réversible - Diamond",
            "Armoire pâtissière 1 porte pleine 700L 710x800x2030mm Gris",
            "Réfrigérateur Portable – Refroidisseur D'Insuline 2-8°c – Autonomie 6h",
            "Mini Réfrigérateur À Médicaments Pour Les Voyages",
            "Mini-réfrigérateur/frigo Beauté, Capacité 4 L, 20,3 X 26,3 X 28 Cm, Rose",
            "Mini Réfrigérateur Evvo F6 Beauty Thermoelectrique Led",
            "Mini Frigo 6l Maquillage Avec Miroir Led, 3 Luminosités, Silencieux 26db, Rose",
            "Mini-réfrigérateur 15 L, Refroidissement Et Chauffage 2 En 1, Ac/dc, Noir, Fohere",
            "Mini Réfrigérateur Evvo F10 Refroidissement Chauffage 10 Litres",
            "Petit Frigo Extra Silencieux 4l 9v/240v, Rose",
            "Mini réfrigérateur portable Yashe 6 L violet",
            "Muvip 44 Litres Réfrigérateur Portable À Compresseur - Double Zone",
            "Indelb Cruise 130 - 130l Frigo, 12/24vdc - 60w, Vanlife" })
    void refrigeratorsOutOfScopeOfTheShortManoManoFormatLeave(String title) {
        assertThat(refrigerator(title)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Mini Réfrigérateur 44l - Petit Frigo Pour 46 Canettes - Thermostat Réglable",
            "Réfrigérateur Minibar - Tm42 - Tefcold",
            "Mini-réfrigérateur Portable Mf1050, Capacité 50 Litres - 43 X 46 X H 48 Cm",
            "Mini Réfrigérateur Portable 40L, Mini Frigo de Chambre ou Hôtel - Silencieux",
            "Refrigerateur - Frigo Armoire - Indesit - Mlins1411w4e - Classe E - 367 L",
            "Bosch – Réfrigérateur Pose-libre 1 Porte 324 L – Froid Ventilé",
            "Petit Réfrigérateur 46 L, Pour Boissons, Fruits Et Produits De Beauté" })
    void householdRefrigeratorsOfTheShortManoManoFormatStay(String title) {
        assertThat(refrigerator(title)).isEqualTo("refrigerator");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Fourneau Électrique 4 Plaques - Four Convection - Diamond",
            "Fourneaux Gaz Sur Four Gaz (8 À 13 Kw) - 6 Brûleurs - Série 900 - Afi Collin Lucy",
            "Four à Convection Professionnel 21L",
            "Four Remise En Température 7 Niveaux Gn 1/1 - Série Rrs",
            "Four Mixte À Vapeur Silverteam 2 Tactile - 5x 2/3 Gn",
            "Four À Convection - 16 Niveaux 600 X 400 - Manuel, Numérique Ou Tactile - Vesta",
            "Four À Haute Vitesse Combiturbo - 3500 W - Hendi",
            "Four À Bois D'Extérieur En Pierre Stromboli – Isolé Liège Et Céramique",
            "Fervi – Four De Forgeage Lpg 668 – Température 1300-1400° C",
            "Mini Four Électrique 32l, Température 100-230°c, Minuteur 60min, 3 Modes De Cuisson" })
    void ovensOutOfScopeOfTheShortManoManoFormatLeave(String title) {
        assertThat(vertical(OVEN_CATEGORY, null, title)).isNull();
        assertThat(vertical(OVEN_CATEGORY, "ovens", title)).as("registered in EPREL").isEqualTo("oven");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Four Encastrable Bosch Hba214eb3 71 L, 3400 W, Noir",
            "Four À Convection Beko Bbima13300xs 3300w 72l",
            "Four Électrique Foster Ke Multifunzione 90x60 103 Litres",
            "Four Encastrable Vitrokitchen Hg602nn, Gaz, 60 L, Noir",
            "Electrolux LOE8F38X, Four Multifonction 72l Avec Commandes Précises Pour Une Cuisson Professionnelle",
            "Beko - Mini Four Électrique BBIS13300XMSE 72 L 3000 W" })
    void builtInOvensOfTheShortManoManoFormatStay(String title) {
        assertThat(vertical(OVEN_CATEGORY, null, title)).isEqualTo("oven");
    }

    /** 3760256649565 (Gree) and 4573535482147 (Daikin): outdoor units that do not say "unité extérieure" (GOU-4944). */
    @Test
    void airConditionerOutdoorGroupsSoldAloneLeave() {
        assertThat(airConditioner(null, "Groupe Extérieur Climatiseur Multi-split Gree 5,0 Kw - 2 Unités Intérieures"
                + " Max, R32 (gwhd(18)nk6oo)")).isNull();
        assertThat(airConditioner(null, "Daikin Multi 2 Sorties 6.8kw R32 Unité Extérieure Multi-split Performante Et"
                + " Économe. - Daikin", "Daikin – Climatiseur Multi-split 2 Sorties 6.8 Kw R32 – Technologie Inverter"
                + " – Économie D'Énergie – Fonctionnement Silencieux")).isNull();
    }

    /** 4062321486884 (Bosch) and 3665626075206 (Airwell): a set and a monobloc. */
    @ParameterizedTest
    @ValueSource(strings = {
            "Ensemble mono-spli 5,3kW CLIMATE 6000I (groupe extérieur + unité intérieure) - BOSCH - 7733701845",
            "Climatiseur mono-split 5,3kW (groupe extérieur + unité intérieure) - BOSCH",
            "Climatiseur bi-split 5,3kW, groupe extérieur et 2 unités murales",
            "Climatiseur bi-split, 2 unités intérieures + groupe extérieur",
            "Climatiseur bi-split, groupe extérieur 2 sorties + 2 unités murales",
            "Airwell - Climatiseur sans groupe extérieur Monobloc 2,5kW Froid Seul - 7MB050001" })
    void airConditionerSetsNamingTheOutdoorGroupStay(String title) {
        assertThat(airConditioner(null, title)).isEqualTo("air-conditioner");
    }

    /** GOU-5218, 685071030899: professional L2G dishwasher, beta titles and categories of 25/12/2026. */
    @Test
    void professionalL2gDishwasherLeaves() {
        assertThat(vertical(Map.of("Darty FR",
                "GROS ELECTROMENAGER / LAVE-VAISSELLE / LAVE-VAISSELLE ENCASTRABLE | LAVE-VAISSELLE"
                        + " | LAVE-VAISSELLE ENCASTRABLE",
                "Fnac FR", "PETIT MENAGER & CUISINE - LAVAGE",
                "Carrefour", "GROS ELECTROMENAGER > LAVE-VAISSELLE > LAVE-VAISSELLE 60 CM"), null,
                "Lave-vaisselle Professionnel 400x400 Pompe De Vidange Et Pompe À Détergent - L2g",
                "Lave-Vaisselle L2G EM-LV40-A2P 17L Acier Inoxydable Argent",
                "Lave-Vaisselle EM-LV40-A2P 17L Acier Inoxydable Argent",
                "Lave-vaisselle Commandes Electromecaniques - L2g - Em-lv40-a2p",
                "Lave Vaisselle Professionnel 400x400 Pompe de Vidange et Pompe à Détergent L2G",
                "Lave Vaisselle Professionnel 400x400 Pompe de Vidange et Pompe à Détergent")).isNull();
    }

    /** GOU-5218, 685071467015: "600x400mm", with "mm" attached. */
    @Test
    void bakerSizeOvenWithAttachedUnitLeaves() {
        assertThat(vertical(Map.of("ManoMano FR",
                "ELECTROMENAGER > GROS ELECTROMENAGER > FOUR ENCASTRABLE > FOUR TRADITIONNEL",
                "Darty FR", "GROS ELECTROMENAGER / FOUR / FOUR ENCASTRABLE | FOUR | FOUR ENCASTRABLE",
                "Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > GROS APPAREIL DE CUISSON > FOUR"
                        + " | GROS APPAREIL DE CUISSON | FOUR"), null,
                "Four à Convection Manuel 3 x 600x400mm Porte Basculante",
                "Four à Convection Manuel - 3 x 600x400mm - Porte Basculante - L2G",
                "Four À Convection Manuel - 3 X 600x400mm - Porte Basculante - L2g")).isNull();
    }

    /** GOU-5218, 650414753759: "600 × 400 mm", with a multiplication sign. */
    @Test
    void bakerSizeOvenWithMultiplicationSignLeaves() {
        assertThat(vertical(Map.of("Darty FR",
                "GROS ELECTROMENAGER / FOUR / FOUR ENCASTRABLE | FOUR | FOUR ENCASTRABLE"), null,
                "Four à convection PB FCONV 3EUR - 3 niveaux 600 × 400 mm - porte battante")).isNull();
    }

    /** GOU-5218: the same baker size pattern in freezer.yml. */
    @ParameterizedTest
    @ValueSource(strings = { "Congélateur armoire 600x400", "Congélateur armoire 600x400mm",
            "Congélateur armoire 600 x 400 mm", "Congélateur armoire 600 × 400 mm" })
    void bakerSizeFreezersLeave(String title) {
        Map<String, String> category = Map.of("Boulanger",
                "GROS ELECTROMENAGER>CONGELATEUR>CONGELATEUR ARMOIRE | CONGELATEUR ARMOIRE");
        assertThat(vertical(category, null, title)).isNull();
        assertThat(vertical(category, null, "Congélateur armoire 260 L")).isEqualTo("freezer");
    }

    private static final Map<String, String> WASHING_MACHINE_CATEGORY = Map.of("RueDuCommerce FR",
            "ELECTROMENAGER > LAVAGE & SECHAGE > LAVE-LINGE");

    /** Tumble dryers filed as washing machines (GOU-5690): titles of the open dataset of 27/12/2026. */
    @Test
    void tumbleDryersLeaveTheWashingMachineVertical() {
        // 4242005386093, 8059019037967, 8003437613036, 3666373791470, 8690842475788, 8690842217616, 7332543733385,
        // 8436546188599, 7332543699421
        assertAllLeave("washing-machine", WASHING_MACHINE_CATEGORY,
                "Sèche-linge frontal BOSCH WQG135DMFR",
                "Sèche-linge Frontal Candy Csec9dgs",
                "Seche-Linge Pompe À Chaleur WHIRLPOOL FFTBM229X2BFR",
                "Sechelinge a condensation CSoe C10TBGBS Smart Pro 10 kg Classe B Connecté Noir",
                "beko secheuse a chargement frontal dh10413gao",
                "Beko DCU 8230 N tumble dryer",
                "Séchoir à condensation AEG T9DEB979 9 kg",
                "Séchoir d'évacuation SD-7AV - 7 kg",
                "Asciug. 9kg a++",
                // 8059019023076, a dryer whose title gives the speed of its drum
                "Sèche-Linge Candy RAPIDO ROE H8A2TCEX-S 8kg 1000RPM 230V 67dB Wi-Fi Acier Inoxydable Blanc",
                // 8806090603709, 8698902518307: a slash in the model, a number after the capacity
                "Samsung DV90T5240TW/S3 tumble dryer", "Daewoo Sèche-linge pompe à chaleur 8KG 15 programmes",
                // Forms without a title in the dataset yet: a non-breaking hyphen, Spanish, German
                "Sèche\u2011linge pompe à chaleur 8 kg", "Secadora con bomba de calor 8 kg",
                "Wärmepumpentrockner 8 kg", "Wäschetrockner 8 kg", "Waeschetrockner 8 kg");
        // 8690842714375 (Beko): two dryer titles against one bare model
        assertThat(vertical(WASHING_MACHINE_CATEGORY, null,
                "Sèche linge hublot pompe à chaleur blanc 59.8 cm BMGT4122SBI",
                "BEKO BMGT4122SBI: Asciugatrice 12KG, Classe E, Motore Inverter", "BMGT4122SBI")).isNull();
    }

    /** Washer-dryers, sets, mini-machines, accessories and every product that EPREL confirms stay (GOU-5690). */
    @ParameterizedTest
    @ValueSource(strings = {
            "Lave-linge séchant Smeg LSF147E Blanc E",
            "- Lave-linge Lavante-séchante 3, HCUW4106TWME1S, Blanc, L:60cm, H:85cm, P:54cm, Classe énergétique : D",
            "Laveuse - Sécheuse Samsung WD11DG5B15BBEC 1400 rpm 6 Kg 11 Kg",
            "Serie 9000 machine à laver avec sèche linge Autoportante Charge avant Blanc C",
            "Beko HTV8736XS-IT washer dryer",
            "Bolero Wash&Dry 10680 Inverter B",
            "Bosch - Serie 6, Einbau-Waschtrockner, 7/4 kg, WKD28543",
            "Samsung WD90DG5G34BEEC Lavasecadora blanc 9kg lavage 5kg séchage",
            "Beko BMM5DFO5741WPB Lavadora secadora independiente de carga frontal color blanco",
            "haier ll sechant - hwd80-bp14636nfr",
            // 8059019022291, a built-in washer-dryer (44 L per wash) that two merchants call a dryer
            "Sèche-Linge Candy CBD 485TWME/1-S 8kg 75dB Charge Frontale Télécommande 1400RPM Acier Inoxydable Blanc",
            "PACK Lave-linge hublot 9kg 1400trs/min + Sèche-linge Pompe à chaleur 8kg",
            "pack lavelinge frontal 9kg 1400trsmin sèchelinge 8kg pompe à chaleur",
            "(violet) Machine À Laver De 4 Litres, Fonction Lumière Bleue, Laveuse Et Sécheuse Combinées Automatiques.",
            "Soubassement avec compresseur pour seche-linge 136447141" })
    void washerDryersAndSetsStayInTheWashingMachineVertical(String title) {
        assertThat(vertical(WASHING_MACHINE_CATEGORY, null, title)).isEqualTo("washing-machine");
    }

    /**
     * Washer-dryers and sets that only a spin speed, two capacities or an uncommon word tell from a dryer (GOU-5690):
     * plausible titles, none in the dataset yet. The last ones hold a single sign each.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "Samsung WD90T534DBW combiné sèche-linge intégré 1400 tours/min",
            "Machine 9 kg avec sèche-linge 1 400 tr/min",
            "Pack LL 9 kg + sèche-linge 8 kg",
            "Lessiveuse-sécheuse 10 kg",
            "Combinata asciugatrice 9+6 1400 giri",
            "Frontlader mit Trockner 9/6kg 1400 U/min",
            "Waschen & Trockner 9/6 kg",
            "LG F4DV710 9/6 combo tumble dryer",
            "Combinata asciugatrice 1400 giri", "Frontlader mit Trockner 1400 U/min", "Frontlader mit Trockner 9/6kg",
            "Combinata asciugatrice 9 kg + 6 kg", "Combinata asciugatrice 10+7", "Waschen & Trockner 9 kg" })
    void washerDryersWithoutAWashingWordStay(String title) {
        assertThat(vertical(WASHING_MACHINE_CATEGORY, null, title)).isEqualTo("washing-machine");
    }

    /** GOU-5690: EPREL keeps a washer-dryer that merchants call a dryer, and half of the titles is not a majority. */
    @Test
    void aDryerTitleAloneDoesNotOutvoteEprelNorTheOtherTitles() {
        String dryer = "Sèche-linge Pompe à Chaleur 9 kg";
        for (String group : List.of("washingmachines", "washingmachines2019", "washerdriers", "washerdriers2019")) {
            assertThat(vertical(WASHING_MACHINE_CATEGORY, group, dryer)).as(group).isEqualTo("washing-machine");
        }
        assertThat(vertical(WASHING_MACHINE_CATEGORY, null, dryer, "Lave-linge séchant 9 kg"))
                .isEqualTo("washing-machine");
    }

    /**
     * GOU-5916: branded accessories and toys filed by the merchants among the tablets (GOU-5902), with their offer names
     * in {@code products} (prod) on 01/01/2027. Cases and screen protectors (3303170069950, 3303170104323,
     * 3303170105894, 4058154094266, 3380743085333), styluses (4549980346464), docking stations and stands
     * (4056572742684, 5704174080206, 5704174087977, 5704174253488, 5704174092674, 5704174200147, 8000130591890).
     */
    @Test
    void brandedTabletAccessoriesLeaveTheTabletVertical() {
        assertNoTablet("Folio galaxy tab pro 8' noir");
        assertNoTablet("TNB Protection en verre trempé pour iPad 7ème/8ème génération - transparent");
        assertNoTablet("T'nB Regular - Etui à rabat pour tablette - universel - Argent foncé - 10.4\"");
        assertNoTablet("Lenovo - Étui protecteur pour tablette - vert - 8\" - pour Yoga Tablet 2-830");
        assertNoTablet("Lexibook Super Mario - Étui à rabat pour tablette - 7\" - 10\"",
                "Pochette Pour Tablettes Universelle 7-10'' Super Mario");
        assertNoTablet("FZ-VNP551U - Stylet pour notebook - pour Toughbook 55",
                "Panasonic FZ-VNP551U - Stylet pour notebook - pour Toughbook 55");
        assertNoTablet("Support et station d'accueil pour tablette Datalogic BC9130 Base/Dual Charger with Spare Battery"
                + " Slot - Station d'accueil - RS-232 / USB - pour PowerScan PBT9500",
                "Station De Charge Datalogic Bc9130 Pour Lecteur Code-barres");
        assertNoTablet("DOCKINGSTATION SURFACE PRO 3-4 AND PRO 5-6-7 AND PRO X ACE DOCK MICRO",
                "Microsoft Surface Dock - Station d'accueil - 2 x Mini DP - GigE - commercial - pour Surface Book 2");
        assertNoTablet("Dolphin CT50-EB Ethernet HomeBase - Station d'accueil - USB - 10Mb LAN - Europe - pour Dolphin"
                + " CT50, CT50h");
        assertNoTablet("HONEYWELL BOOTED ETHERNET BASE - STATION D'ACCUEIL",
                "BASE ETHERNET HONEYWELL DOCKING CRADLE", "HONEYWELL CT40-EB-UVB-2 - HONEYWELL - CT40 - NOIR");
        assertNoTablet("Triple Slot Dock - Station d'accueil - pour Memor 10",
                "Datalogic Single Slot Wired Dock Avec Chargeur De Batterie De Rechange Pour Skorpio X5 Noir");
        assertNoTablet("Zebra Healthcare Single Slot Charge/USB ShareCradle - Station d'accueil - USB - pour Zebra"
                + " TC51-HC, TC52-HC");
        assertNoTablet("Support pour ordinateur portable HAMLET - Notebook de base Tablette Stand - Métal",
                "Hamlet XZPADTMS support Support passif Tablette / UMPC Gris, Blanc",
                "Hamlet Aluminium Tablet Stand supporto universale in metallo per tablet");
    }

    /** GOU-5916: toys, drawing boards and e-readers, 3380743045764 to 3380743084183 and 8096303893595. */
    @Test
    void toysAndEReadersLeaveTheTabletVertical() {
        assertNoTablet("Housse Tablette Lexibook BT 010 Enceintes PC / Stations MP3 RMS 3 W",
                "Lexibook La Reine des Neiges - Enceinte Bluetooth", "Enceinte Sans Fil Reine Des Neiges - Lexibook");
        assertNoTablet("Tablette Éducative Bilingue la Reine des Neiges (FR/EN)",
                "Lexibook Tablette La Reine des Neiges", "Lexibook Tablette Éducat Biling Rdn (Fr/En)");
        assertNoTablet("Tablette tactile Lexibook - to be Updated JCPAD002UNIi2",
                "Tablette Éducative Bilingue Licorne En Espagnol Et En Anglais");
        assertNoTablet("Tablette E-ink - Lexibook - La Pat’ Patrouille - Pochoirs - Bleu Bleu",
                "Tablette à dessin électronique Paw Patrol Pat'patrouille avec pochoirs");
        assertNoTablet("Tablette Epapier Boox Go 7 Epapier 7.0 Pouce 300 Ppi 64 Go Android 13 Noir");
    }

    /** GOU-5916: 4003136348165, 8096304704517, 8096304704623, 8096304704944; bundles are built cases. */
    @ParameterizedTest
    @ValueSource(strings = {
            "Tablette Tactile XIAOMI PAD 7 8 Go 256 Go Gris - 8850mAh Batterie - HyperAI (Chargeur Non Inclus)",
            "Tablette Blackview Active 8 Pro 10.0 Pouces 24 Go Ram 256 Go Rom 22000 Mah",
            "Tablette Boox Tab X C 13,3” 128 Go Android 13",
            "Tablette Ulefone Armor Pad 4 Ultra 10,36\" 2,4k 16go 256go",
            "Samsung Galaxy Tab S10 FE 128 Go avec stylet S Pen et coque",
            "Apple iPad Air 11 pouces 128 Go" })
    void tabletsStayInTheTabletVertical(String title) {
        assertThat(vertical(TABLET_CATEGORY, null, title)).isEqualTo("tablet");
    }

    /** The category files the product among the tablets; its offer names exclude it. */
    private static void assertNoTablet(String... titles) {
        assertThat(vertical(TABLET_CATEGORY, null)).as("without title").isEqualTo("tablet");
        assertThat(vertical(TABLET_CATEGORY, null, titles)).as("%s", List.of(titles)).isNull();
    }
}
