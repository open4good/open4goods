package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.resource.Resource;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

import co.elastic.clients.elasticsearch._types.query_dsl.MatchPhraseQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;

/**
 * Unit tests of the global search relevance rules (GOU-2029).
 */
class GlobalSearchRelevanceTest {

    private final GlobalSearchRelevance relevance = new GlobalSearchRelevance(
            properties(List.of("filtre", "télécommande", "chambre à air", "joint")),
            new OfferFreshnessService(new OfferFreshnessProperties()));

    @Test
    void queryNamingAnAccessoryIsDetectedWithPluralAndWithoutAccents() {
        assertThat(relevance.queryMentionsAccessory("filtre machine a cafe")).isTrue();
        assertThat(relevance.queryMentionsAccessory("filtres dyson")).isTrue();
        assertThat(relevance.queryMentionsAccessory("telecommande lg")).isTrue();
        assertThat(relevance.queryMentionsAccessory("Télécommande LG")).isTrue();
        assertThat(relevance.queryMentionsAccessory("chambre a air 10 pouces")).isTrue();
        assertThat(relevance.queryMentionsAccessory("machine a cafe")).isFalse();
        assertThat(relevance.queryMentionsAccessory("jointure")).isFalse();
        assertThat(relevance.queryMentionsAccessory("chambre froide")).isFalse();
        assertThat(relevance.queryMentionsAccessory(null)).isFalse();
    }

    @Test
    void accessoryQuerySearchesTheTermsAtTheHeadOfTheOfferName() {
        Query query = relevance.accessoryQuery("machine a cafe");

        assertThat(query).isNotNull();
        assertThat(query.isIntervals()).isTrue();
        assertThat(query.intervals().field()).isEqualTo("offerNames");
        String json = query.toString();
        assertThat(json).contains("interval.start < 3")
                .contains("\"filtre\"", "\"filtres\"", "\"telecommande\"", "\"telecommandes\"", "\"chambre a air\"",
                        "\"chambres a air\"")
                .contains("\"max_gaps\":0", "\"ordered\":true");
    }

    @Test
    void noAccessoryQueryWhenTheQueryAsksForAnAccessoryOrNoTermIsConfigured() {
        assertThat(relevance.accessoryQuery("filtre a eau")).isNull();
        GlobalSearchRelevance withoutTerms = new GlobalSearchRelevance(new GlobalSearchProperties(),
                new OfferFreshnessService(new OfferFreshnessProperties()));
        assertThat(withoutTerms.accessoryQuery("machine a cafe")).isNull();
    }

    @Test
    void realLongTailAccessoriesAreDetectedFromTheRequestedObject() {
        GlobalSearchRelevance configured = configured();

        assertThat(configured.isAccessoryName("lave-linge", "Beko moteur de lave-linge compatible")).isTrue();
        assertThat(configured.isAccessoryName("refrigerateur",
                "Thermostat refrigerateur pour réfrigérateur gorenje")).isTrue();
        assertThat(configured.isAccessoryName("televiseur", "Module T-CON pour televiseur lg")).isTrue();
        assertThat(configured.isAccessoryName("lg", "Meuble Tv Bas Blanc LG")).isTrue();
        assertThat(configured.isAccessoryName("lave-vaisselle bosch", "INSERTION POUR LAVE VAISSELLE BOSCH"))
                .isTrue();
        assertThat(configured.isAccessoryName("lave linge", "Joint de hublot pour LAVE-LINGE")).isTrue();
        assertThat(configured.isAccessoryName("lave-linge", "Moteur de la lave-linge Bosch")).isTrue();
    }

    @Test
    void germanQueriesUseTheGermanForOfAndFillerWords() {
        GlobalSearchRelevance german = new GlobalSearchRelevance(properties(List.of("filter", "trommel")),
                new OfferFreshnessService(new OfferFreshnessProperties()), SearchLanguage.DE);
        GlobalSearchRelevance french = new GlobalSearchRelevance(properties(List.of("filter", "trommel")),
                new OfferFreshnessService(new OfferFreshnessProperties()));

        assertThat(german.isAccessoryName("waschmaschine", "Bosch Motor für Waschmaschine")).isTrue();
        // The part name stands after the head words: only the "of" word "der" tells it
        assertThat(german.isAccessoryName("waschmaschine", "Bosch Serie 6 Trommel der Waschmaschine")).isTrue();
        assertThat(german.isAccessoryName("waschmaschine", "Bosch Waschmaschine 8 kg")).isFalse();
        assertThat(german.isAccessoryName("motor fur waschmaschine", "Bosch Motor für Waschmaschine")).isFalse();
        assertThat(german.accessoryQuery("waschmaschine").toString()).contains("\"fur waschmaschine\"")
                .doesNotContain("pour");
        assertThat(german.isForeignHeadName("waschmaschine", "Die Waschmaschine von Bosch", null)).isFalse();
        // The French rules stay the French ones
        assertThat(french.isAccessoryName("waschmaschine", "Bosch Motor für Waschmaschine")).isFalse();
        assertThat(french.isAccessoryName("waschmaschine", "Bosch Serie 6 Trommel der Waschmaschine")).isFalse();
        assertThat(french.accessoryQuery("waschmaschine").toString()).contains("\"pour waschmaschine\"");
        assertThat(french.isForeignHeadName("waschmaschine", "Die Waschmaschine von Bosch", null)).isTrue();
    }

    @Test
    void englishQueriesUseTheEnglishForAndOfWords() {
        GlobalSearchRelevance english = new GlobalSearchRelevance(properties(List.of("filter", "drum")),
                new OfferFreshnessService(new OfferFreshnessProperties()), SearchLanguage.EN);

        assertThat(english.isAccessoryName("washing machine", "Bosch Motor for Washing Machine")).isTrue();
        assertThat(english.isAccessoryName("washing machine", "Bosch Series 6 Drum of washing machine")).isTrue();
        assertThat(english.isAccessoryName("washing machine", "Bosch Washing Machine 8 kg")).isFalse();
        assertThat(english.isAccessoryName("motor for washing machine", "Bosch Motor for Washing Machine")).isFalse();
        assertThat(english.accessoryQuery("washing machine").toString()).contains("\"for washing machine\"")
                .doesNotContain("pour");
    }

    @ParameterizedTest
    @EnumSource(org.open4goods.model.localization.Edition.class)
    void everyEditionHasASearchLanguage(org.open4goods.model.localization.Edition edition) {
        assertThat(SearchLanguage.of(edition).name()).isEqualToIgnoringCase(edition.language());
    }

    @Test
    void frenchKeepsTheWordsOfTheRulesBeforeLanguages() {
        // Lists of GlobalSearchRelevance before GOU-4418: the French search does not change
        assertThat(SearchLanguage.FR.forWord()).isEqualTo("pour");
        assertThat(SearchLanguage.FR.ofWords()).containsExactly("de", "du", "des", "d");
        assertThat(SearchLanguage.FR.queryStopWords()).containsExactlyInAnyOrder("pour", "de", "du", "des", "la", "le",
                "les", "et", "avec", "sans", "un", "une", "compatible", "compatibles");
        assertThat(SearchLanguage.FR.headFillerWords()).containsExactlyInAnyOrder("a", "au", "aux", "de", "d", "du",
                "des", "le", "la", "les", "l", "un", "une", "et", "the");
        assertThat(SearchLanguage.of(null)).isEqualTo(SearchLanguage.FR);
        assertThat(SearchLanguage.of(org.open4goods.model.localization.Edition.FR_FR)).isEqualTo(SearchLanguage.FR);
    }

    @Test
    void realProductsStayProducts() {
        GlobalSearchRelevance configured = configured();

        assertThat(configured.isAccessoryName("aspirateur", "Aspirateur pour animaux Dyson")).isFalse();
        assertThat(configured.isAccessoryName("lave-linge", "Lave-linge pour petits espaces Candy")).isFalse();
        assertThat(configured.isAccessoryName("thermostat", "Thermostat connecté Netatmo")).isFalse();
        assertThat(configured.isAccessoryName("refrigerateur", "Réfrigérateur combiné Samsung")).isFalse();
    }

    @Test
    void noAccessoryWhenTheQueryAsksForIt() {
        GlobalSearchRelevance configured = configured();

        assertThat(configured.isAccessoryName("moteur lave-linge", "Beko moteur de lave-linge compatible")).isFalse();
        assertThat(configured.accessoryQuery("moteur lave-linge")).isNull();
        assertThat(configured.isAccessoryName("lave-linge compatible", "Lave linge compatible Bosch")).isFalse();
        assertThat(configured.isAccessoryName("pour lave-linge", "Tuyau pour lave-linge")).isFalse();
    }

    @Test
    void accessoryQueryHoldsTheObjectClauses() {
        String json = configured().accessoryQuery("lave-linge").toString();

        assertThat(json).contains("\"pour lave linge\"", "\"pour linge\"", "\"compatible\"", "\"du\"",
                "\"max_gaps\":1");
        assertThat(configured().accessoryQuery("tuyau pour lave-linge compatible").toString())
                .doesNotContain("\"pour lave linge\"", "\"compatible\"");
    }

    @Test
    void longTailAccessoryQueryAddsTheNatureClauseWhichTheGroupQueryDoesNotHold() {
        assertThat(configured().accessoryQuery("lave-linge").toString()).doesNotContain("nature");
        String json = configured().longTailAccessoryQuery("lave-linge").toString();
        assertThat(json).contains("\"nature\"", "ACCESSORY", "SPARE_PART", "\"pour lave linge\"");
        assertThat(configured().longTailAccessoryQuery("joint lave-vaisselle")).isNull();
        GlobalSearchRelevance withoutTerms = new GlobalSearchRelevance(properties(List.of()),
                new OfferFreshnessService(new OfferFreshnessProperties()));
        assertThat(withoutTerms.longTailAccessoryQuery("lave-linge").toString()).contains("\"nature\"")
                .doesNotContain("intervals");
    }

    @Test
    void accessoryPhrasesMatchAnywhereInTheName() {
        GlobalSearchProperties props = properties(List.of("moteur"));
        props.setAccessoryPhrases(List.of("meuble tv", "kit d'étanchéité", "pour pièces"));
        GlobalSearchRelevance withPhrases = new GlobalSearchRelevance(props,
                new OfferFreshnessService(new OfferFreshnessProperties()));

        assertThat(withPhrases.isAccessoryName("tv",
                "The Living Store Meuble Tv Rose 99x39x44 Cm Acier - Meubles Tv")).isTrue();
        assertThat(withPhrases.isAccessoryName("climatiseur", "Kit D'Étanchéité Pour Climatiseur Portable")).isTrue();
        assertThat(withPhrases.isAccessoryName("televiseur", "Platine Principale Lg Pour Pieces Televiseur")).isTrue();
        assertThat(withPhrases.isAccessoryName("tv", "Samsung Smart Tv 55 pouces")).isFalse();
        assertThat(withPhrases.isAccessoryName("meuble tv", "The Living Store Meuble Tv Rose")).isFalse();
        assertThat(withPhrases.accessoryQuery("tv").toString()).contains("meuble tv");
    }

    @Test
    void namesPuttingTheQueryObjectAfterAnotherHeadAreForeign() throws Exception {
        GlobalSearchRelevance shipped = shipped();

        assertThat(shipped.isForeignHeadName("lave-linge", "Ressort Lave-linge - Twinstar", "TWINSTAR")).isTrue();
        assertThat(shipped.isForeignHeadName("lave-linge", "Roulement Lave-Linge 6206ZZ - Blomberg", null)).isTrue();
        assertThat(shipped.isForeignHeadName("lave-linge", "Klixon (92212687) lave-linge candy", null)).isTrue();
        assertThat(shipped.isForeignHeadName("lave-linge", "Coussins Lave-linge, 4 Tapis Anti-vibrations", null))
                .isTrue();
        assertThat(shipped.isForeignHeadName("lave-linge", "Bouton Lave-linge Whirlpool 481010", null)).isTrue();
        for (String query : List.of("lave-vaisselle", "lave-vaisselle bosch", "Lave Vaisselle")) {
            assertThat(shipped.isForeignHeadName(query, "Roue Panier Lave-vaisselle Bosch", "BOSCH")).isTrue();
            assertThat(shipped.isForeignHeadName(query, "Vanne-aquastop Lave Vaisselle Bosch", null)).isTrue();
            assertThat(shipped.isForeignHeadName(query, "Palier Maintien Grille Lave Vaisselle Bosch", null)).isTrue();
            assertThat(shipped.isForeignHeadName(query, "Interrupteur Lave-vaisselle Bosch 00611463", null)).isTrue();
        }
    }

    @Test
    void namesStartingWithTheQueryObjectAreKept() throws Exception {
        GlobalSearchRelevance shipped = shipped();

        assertThat(shipped.isForeignHeadName("lave-linge", "Samsung Lave-linge WW10T654DLH", "SAMSUNG")).isFalse();
        assertThat(shipped.isForeignHeadName("lave-linge", "Samsung Lave-linge WW10T654DLH", null)).isFalse();
        assertThat(shipped.isForeignHeadName("lave-linge", "Lave-linge hublot Samsung WW10T654DLH", null)).isFalse();
        assertThat(shipped.isForeignHeadName("lave-linge", "WW10T654DLH Lave-linge Samsung", null)).isFalse();
        assertThat(shipped.isForeignHeadName("lave-linge", "Mini lave-linge pliable", null)).isFalse();
        assertThat(shipped.isForeignHeadName("lave-linge", "Lot de 2 lave-linge Candy", null)).isFalse();
        assertThat(shipped.isForeignHeadName("lave-vaisselle", "Lave-vaisselle Bosch SMS4HVI33E", "BOSCH")).isFalse();
        assertThat(shipped.isForeignHeadName("lave-vaisselle bosch", "Bosch Série 4 Lave-vaisselle SMS4HVI33E",
                "BOSCH")).isFalse();
        assertThat(shipped.isForeignHeadName("téléviseur", "Téléviseur LG OLED55C3", "LG")).isFalse();
        assertThat(shipped.isForeignHeadName("televiseurs", "Téléviseur LG OLED55C3", null)).isFalse();
        assertThat(shipped.isForeignHeadName("lave-linge", "Sèche-linge Bosch WTH85", null)).isFalse();
    }

    @Test
    void nothingIsForeignWhenTheQueryNamesThePart() throws Exception {
        GlobalSearchRelevance shipped = shipped();

        assertThat(shipped.isForeignHeadName("ressort lave-linge", "Ressort Lave-linge - Twinstar", null)).isFalse();
        assertThat(shipped.isForeignHeadName("ressort lave-linge", "Lave-linge Samsung WW10T654DLH", null)).isFalse();
        assertThat(shipped.isForeignHeadName("roue panier lave-vaisselle", "Roue Panier Lave-vaisselle Bosch",
                "BOSCH")).isFalse();
        assertThat(shipped.isForeignHeadName("roue panier lave-vaisselle", "Lave-vaisselle Bosch SMS4HVI33E", null))
                .isFalse();
        assertThat(shipped.isForeignHeadName("moteur lave-linge", "Moteur Lave-linge Beko", null)).isFalse();
        assertThat(shipped.isForeignHeadName("samsung", "Coque Samsung Galaxy S23", "SAMSUNG")).isFalse();
    }

    /**
     * The 13 real products of the long tail survey (GOU-2226, releve-longue-traine and mesure 7.1), with their offer
     * names and merchant categories as indexed on 20/11/2026: the shipped rule checks categorized products since
     * GOU-2497 and keeps them all.
     */
    @Test
    void realProductsOfTheSurveyAreNeverForeign() throws Exception {
        GlobalSearchRelevance shipped = shipped();
        String washerCategory = "GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE HUBLOT | LAVE-LINGE | LAVE-LINGE HUBLOT";
        List<Product> washers = List.of(
                categorized(product(3615993792572L, "ELECTROLUX", "lave linge hublot electrolux EW7F3816DB",
                        "Lave linge hublot EW7F3816DB Reconditionné", "lave linge hublot EW7F3816DB",
                        "Lave linge hublot Electrolux EW7F3816DB Reconditionné"),
                        "363 | LAUNDRY & CLEANING | PETIT MENAGER & CUISINE LAVAGE", washerCategory),
                categorized(product(3615993777517L, "SAMSUNG", "Lave-linge Samsung WW10T654DLH",
                        "Lave-linge WW10T654DLH"), washerCategory),
                categorized(product(3615993764777L, "LG", "Lave-linge F964V42IXRS", "Lave-linge LG F964V42IXRS"),
                        "GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE SECHANT | LAVE-LINGE | LAVE-LINGE SECHANT"));
        String fridgeCategory = "GROS ELECTROMENAGER / REFRIGERATEUR / REFRIGERATEUR 1 PORTE | REFRIGERATEUR"
                + " | REFRIGERATEUR 1 PORTE";
        String kitchenFurniture = "MAISON ET DECORATION > MOBILIER ET DECORATION > CUISINE > MEUBLES DE CUISINE";
        List<Product> fridges = List.of(
                categorized(product(641094245375L, "TEFCOLD", "Réfrigérateur Médical MSU400 - TEFCOLD",
                        "Réfrigérateur Médical Msu400 - Tefcold", "Réfrigérateur Médical MSU400 TEFCOLD",
                        "Réfrigérateur Médical MSU400"), fridgeCategory, kitchenFurniture),
                categorized(product(641094916763L, "MATERIEL CHR PRO", "Réfrigérateur Vitré Fs890h - Tefcold",
                        "Réfrigérateur Vitré FS890H - TEFCOLD", "Réfrigérateur Vitré FS890H",
                        "Réfrigérateur Vitré FS890H TEFCOLD"), fridgeCategory, kitchenFurniture),
                categorized(product(641094212339L, "MATERIEL CHR PRO", "Réfrigérateur Vitré FS1202S TEFCOLD",
                        "Réfrigérateur Vitré FS1202S - TEFCOLD", "Réfrigérateur Vitré Fs1202s - Tefcold",
                        "Réfrigérateur Vitré FS1202S"), fridgeCategory, kitchenFurniture),
                categorized(product(641094319151L, "MATERIEL CHR PRO", "Réfrigérateur Vitré FSC1600H - TEFCOLD",
                        "Réfrigérateur Vitré FSC1600H TEFCOLD", "Réfrigérateur Vitré Fsc1600h - Tefcold",
                        "Réfrigérateur Vitré FSC1600H"),
                        "ELECTROMENAGER | ELECTROMENAGER > SERVICE - CONSERVATION > BUFFET REFRIGERE - VITRINE"
                                + " REFRIGEREE | SERVICE - CONSERVATION | BUFFET REFRIGERE - VITRINE REFRIGEREE",
                        kitchenFurniture),
                categorized(product(641094732769L, "TEFCOLD", "Réfrigérateur Vitré UR400G TEFCOLD",
                        "Réfrigérateur Vitré UR400G - TEFCOLD", "Réfrigérateur Vitré UR400G",
                        "Réfrigérateur Vitré Ur400g - Tefcold"), fridgeCategory, kitchenFurniture));
        String phoneCategory = "TELEPHONIE ET MOBILITE / TELEPHONE MOBILE / SMARTPHONE | TELEPHONE MOBILE | SMARTPHONE";
        List<Product> phones = List.of(
                categorized(product(3402203136888L, "XIAOMI",
                        "Smartphone C21 3Go/32Go Smartphone 6000mAh 6.5 Double carte SIM - Bleu",
                        "Smartphone Realme C21 3Go/32Go Smartphone 6000mAh 6.5 Double carte SIM - Bleu",
                        "xiaomi poco m5 smartphone 4go+128go noir"), phoneCategory),
                categorized(product(3770030120005L, "BINOM",
                        "Smartphone - Binom - SX1 - Interface simplifiée - Bouton dalerte - Écran 5 pouces",
                        "Smartphone pour sénior 4G SX1 - Noir - Binom", "Smartphone 4G Binom SX1",
                        "Smartphone 4G SX1"), phoneCategory),
                categorized(product(5908235978536L, "MAXCOM",
                        "Smartphone senior - telephone portable senior Smartphone pour seniors MS601 4G",
                        "Smartphone senior - telephone portable senior Maxcom Smartphone pour seniors MS601 4G",
                        "Smartphone senior - MAXCOM - MS601 - 4G LTE - Double SIM - Batterie 4000 mAh"),
                        phoneCategory),
                categorized(product(3666373808086L, "REALME", "Smartphone Telephone Realme 9 Pro 128Gb Sunrise Blue",
                        "Smartphone Telephone 9 Pro 128Gb Sunrise Blue",
                        "Smartphone Realme Smartphone Telephone 9 Pro 128Gb Sunrise Blue"), phoneCategory));
        String tvCategory = "TV - VIDEO - SON | TV - VIDEO - SON > TELEVISEUR > TELEVISEUR COMBINE | TELEVISEUR"
                + " | TELEVISEUR COMBINE";
        List<Product> televisions = List.of(
                categorized(product(5060750403310L, "CELLO",
                        "Téléviseur combiné - Cello - C3224WSF TRAV - 12 volts - Bluetooth - Haute résolution",
                        "Televiseur combine Cello - C3224WSF TRAV"), tvCategory),
                // Brand "MOBIL VISION" written in one word: kept through known-brands (GOU-2497).
                categorized(product(3700282202655L, "MOBIL VISION",
                        "MOBILVISION Téléviseur Camping-car DVD 18,5\"\" 47cm - TVWS19DVD",
                        "MOBILVISION Téléviseur Camping-car DVD 18 5 47cm - TVWS19DVD",
                        "MOBILVISION Téléviseur Camping-car DVD 185 47cm - TVWS19DVD"), tvCategory));

        washers.forEach(p -> assertThat(shipped.isForeignHeadProduct("lave-linge", p)).as(p.gtin()).isFalse());
        fridges.forEach(p -> assertThat(shipped.isForeignHeadProduct("réfrigérateur", p)).as(p.gtin()).isFalse());
        phones.forEach(p -> assertThat(shipped.isForeignHeadProduct("smartphone", p)).as(p.gtin()).isFalse());
        televisions.forEach(p -> {
            assertThat(shipped.isForeignHeadProduct("téléviseur", p)).as(p.gtin()).isFalse();
            assertThat(shipped.isForeignHeadProduct("tv", p)).as(p.gtin()).isFalse();
        });

        // False positives of the GOU-2497 measure, kept through known-brands (prefix "INN" of INNOVTEC, Tassimo).
        Product tablet = categorized(product(5437387340316L, "INNOVTEC",
                "INN Tablette 10,1 pouces 4 core 5G 3+32go android14,0 6000mah ordinateur tablette tablette tactile"
                        + " fineset légères tablette tactile"),
                "65 | INPUT DEVICES | INFORMATIQUE | INFORMATIQUE > TABLETTE > TABLETTE TACTILE | TABLETTE | TABLETTE");
        Product coffeeMachine = categorized(product(7016829437388L, "COMPTOIR DES PARISIENNES",
                "Tassimo Machine À Café Machine À Café Noir[J1]"),
                "ELECTROMENAGER | ELECTROMENAGER > PETIT DEJEUNER - CAFE > MACHINE A CAFE DOSETTE - CAPSULE");
        assertThat(shipped.isForeignHeadProduct("tablette", tablet)).isFalse();
        assertThat(shipped.isForeignHeadProduct("machine à café", coffeeMachine)).isFalse();
    }

    /**
     * Intruders of the prod survey after v1.0.87 (GOU-2495): parts and accessories whose merchant category carries no
     * accessory marker, with their offer names and categories as indexed on 20/11/2026.
     */
    @Test
    void categorizedPartsOfTheProdSurveyAreForeign() throws Exception {
        GlobalSearchRelevance shipped = shipped();
        Product stackingKit = categorized(product(1794897165957L, "TTLIFE",
                "Kit de superposition lave-linge seche-linge unite de rangement au-dessus du lave-linge support"
                        + " lave-linge etagere lave-linge"),
                "ELECTROMENAGER | ELECTROMENAGER > LAVAGE-SECHAGE > KIT DE SUPERPOSITION | LAVAGE-SECHAGE"
                        + " | KIT DE SUPERPOSITION");
        Product button = categorized(product(3380585685395L, "OCE", "ocean, bouton lave-linge poussoir",
                "Ocean - bouton Lave-Linge poussoir", "Bouton Lave-Linge poussoir - Ocean",
                "Ocean, Bouton Lave-linge Poussoir", "bouton lave-linge poussoir - ocean"),
                "ELECTRICITE ET DOMOTIQUE > INTERRUPTEURS ET PRISES > INTERRUPTEUR COMPOSABLE > BOUTON D'ARRET"
                        + " D'URGENCE COMPOSABLE");
        Product tap = categorized(product(8435196712345L, "INYECTOMETAL", "Robinet Lave-vaisselle - Inyectometal",
                "Robinet lave-vaisselle Inyectometal", "Robinet Lave-vaisselle Inyectometal"),
                "422 | BATHROOMS & ACCESSORIES | SALLE DE BAIN ET WC | SALLE DE BAIN ET WC > ROBINETTERIE > ROBINET"
                        + " DE MACHINE A LAVER | ROBINET DE MACHINE A LAVER");
        Product connector = categorized(product(3615610054717L, "WE", "Wewoo Connecteur TV", "Antenne Connecteur TV",
                "antenne tv / tnt wewoo antenne connecteur tv", "Antenne TV / TNT Wewoo Antenne connecteur tv"),
                "ANTENNE");
        Product cabinet = categorized(product(6949821506084L, "LEFT GIRL",
                "Armoire TV armoire TV suspendue Lowboard armoire TV 160x305x34cm noir Meuble TVTable TVArmoire TV"
                        + " pour salon"),
                "MEUBLE | MEUBLE > MEUBLE DE SEJOUR - ENTREE > MEUBLE TV - MEUBLE HI-FI | MEUBLE DE SEJOUR - ENTREE"
                        + " | MEUBLE TV - MEUBLE HI-FI");
        Product receiver = categorized(product(8912360480915L, "ALLAUVE",
                "Récepteur Audio Bluetooth Pour Avion Et Téléviseur"),
                "ELECTRICITE ET DOMOTIQUE > GAINES ET CABLES ELECTRIQUES > COURANT FAIBLE > ADAPTATEUR ET CONNECTEUR"
                        + " POUR CABLE COURANT FAIBLE");
        Product organiser = categorized(product(4811630258305L, "WOVTE",
                "Organisateur de réfrigérateur, tiroir de réfrigérateur, réfrigérateur transparent suspendu coulissant"
                        + " pour congélateur, cuisine,",
                "Organisateur de réfrigérateur tiroir de réfrigérateur réfrigérateur transparent suspendu coulissant"
                        + " pour congélateur cuisine"),
                "ELECTROMENAGER | ELECTROMENAGER > FROID > REFRIGERATEUR TIROIR | FROID | REFRIGERATEUR TIROIR");

        assertThat(shipped.isForeignHeadProduct("lave-linge", stackingKit)).isTrue();
        assertThat(shipped.isForeignHeadProduct("lave-linge", button)).isTrue();
        assertThat(shipped.isForeignHeadProduct("lave-vaisselle", tap)).isTrue();
        assertThat(shipped.isForeignHeadProduct("tv", connector)).isTrue();
        assertThat(shipped.isForeignHeadProduct("tv", cabinet)).isTrue();
        assertThat(shipped.isForeignHeadProduct("téléviseur", receiver)).isTrue();
        assertThat(shipped.isForeignHeadProduct("réfrigérateur", organiser)).isTrue();
        // A query naming an accessory is not touched (queryMentionsAccessory).
        Product cover = categorized(product(3380585000001L, "QILIVE", "Housse de climatiseur mobile Qilive"), // illustrative name
                "CLIMATISATION > ACCESSOIRES CLIMATISEUR");
        assertThat(shipped.queryMentionsAccessory("housse climatiseur")).isTrue();
        assertThat(shipped.isForeignHeadProduct("housse climatiseur", cover)).isFalse();
        assertThat(shipped.isForeignHeadProduct("housse climatiseur", stackingKit)).isFalse();
        // foreign-head-uncategorized-only: true restores the GOU-2474 scope.
        GlobalSearchProperties uncategorizedOnly = configuredProperties();
        uncategorizedOnly.setForeignHeadUncategorizedOnly(true);
        GlobalSearchRelevance previous = new GlobalSearchRelevance(uncategorizedOnly,
                new OfferFreshnessService(new OfferFreshnessProperties()));
        assertThat(previous.isForeignHeadProduct("lave-linge", stackingKit)).isFalse();
        assertThat(previous.isForeignHeadProduct("tv", connector)).isFalse();
    }

    @Test
    void foreignHeadProductNeedsNoNameWithTheObjectAtItsHead() throws Exception {
        GlobalSearchRelevance shipped = shipped();
        Product spring = product(3380585143031L, "TWINSTAR", "Ressort Lave-linge - Twinstar");
        Product categorized = categorized(product(3380585143032L, "TWINSTAR", "Ressort Lave-linge - Twinstar"),
                "ELECTROMENAGER > LAVAGE");
        Product mixed = product(3402203136888L, "XIAOMI", "xiaomi poco m5 smartphone 4go+128go noir",
                "Smartphone C21 3Go/32Go");

        assertThat(shipped.isForeignHeadProduct("lave-linge", spring)).isTrue();
        assertThat(shipped.isForeignHeadProduct("lave-linge", categorized)).isTrue();
        assertThat(shipped.isForeignHeadProduct("smartphone", mixed)).isFalse();
        assertThat(shipped.isForeignHeadProduct("ressort lave-linge", spring)).isFalse();
        GlobalSearchProperties disabled = configuredProperties();
        disabled.setForeignHeadEnabled(false);
        assertThat(new GlobalSearchRelevance(disabled, new OfferFreshnessService(new OfferFreshnessProperties()))
                .isForeignHeadProduct("lave-linge", spring)).isFalse();
    }

    private static GlobalSearchRelevance shipped() throws Exception {
        return new GlobalSearchRelevance(configuredProperties(),
                new OfferFreshnessService(new OfferFreshnessProperties()));
    }

    private static GlobalSearchRelevance configured() {
        return new GlobalSearchRelevance(
                properties(List.of("moteur", "module", "insertion", "meuble tv", "thermostat pour",
                        "thermostat réfrigérateur", "joint", "support")),
                new OfferFreshnessService(new OfferFreshnessProperties()));
    }

    @Test
    void rankAddsThePhraseBonusAndTheOffersCountToTheTextScore() {
        Query base = Query.of(q -> q.matchAll(m -> m));

        Query ranked = relevance.rank(base, "machine a cafe", Market.FR);

        assertThat(ranked.isFunctionScore()).isTrue();
        String json = ranked.toString();
        assertThat(json).contains("\"match_phrase\"", "\"machine a cafe\"", "\"offersCount\"", "\"log1p\"",
                "\"boost_mode\":\"sum\"");
    }

    /**
     * Measured case (prod v1.0.80): {@code sèche-linge} has no vertical and brought back washing machines matching
     * only on « linge ». The exact expression bonus ranks the offer names holding « sèche-linge » first, and the
     * query is not read as an accessory request, so real accessories stay demoted.
     */
    @Test
    void secheLingeGetsTheExactExpressionBonusAndIsNotAnAccessoryRequest() throws Exception {
        GlobalSearchProperties configured = configuredProperties();
        GlobalSearchRelevance configuredRelevance = new GlobalSearchRelevance(configured,
                new OfferFreshnessService(new OfferFreshnessProperties()));
        Query base = Query.of(q -> q.matchAll(m -> m));

        Query ranked = configuredRelevance.rank(base, "sèche-linge", Market.FR);

        assertThat(ranked.isFunctionScore()).isTrue();
        Query scored = ranked.functionScore().query();
        assertThat(scored.isBool()).isTrue();
        assertThat(scored.bool().must()).containsExactly(base);
        assertThat(scored.bool().should()).hasSize(1);
        MatchPhraseQuery phrase = scored.bool().should().get(0).matchPhrase();
        assertThat(phrase.field()).isEqualTo("offerNames");
        assertThat(phrase.query()).isEqualTo("sèche-linge");
        assertThat(configured.getPhraseBoost()).isPositive();
        assertThat(phrase.boost()).isEqualTo((float) configured.getPhraseBoost());
        assertThat(phrase.slop()).isEqualTo(configured.getPhraseSlop());

        assertThat(configured.getAccessoryTerms()).isNotEmpty();
        assertThat(configuredRelevance.queryMentionsAccessory("sèche-linge")).isFalse();
        assertThat(configuredRelevance.queryMentionsAccessory("seche linge")).isFalse();
        assertThat(configuredRelevance.accessoryQuery("sèche-linge")).isNotNull();
    }

    @Test
    void rankWithoutQueryOrSignalsKeepsTheBaseQuery() {
        Query base = Query.of(q -> q.matchAll(m -> m));
        GlobalSearchProperties disabled = new GlobalSearchProperties();
        disabled.setOffersCountWeight(0);
        disabled.setPhraseBoost(0);
        GlobalSearchRelevance noSignals = new GlobalSearchRelevance(disabled,
                new OfferFreshnessService(new OfferFreshnessProperties()));

        assertThat(noSignals.rank(base, "machine a cafe", Market.FR)).isSameAs(base);
        assertThat(relevance.rank(base, null, Market.FR).toString()).doesNotContain("match_phrase");
    }

    @Test
    void readableTitleNeedsThreeWordsAndAWordOtherThanTheBrand() {
        assertThat(relevance.hasReadableTitle(product(1, "SAMSUNG", "Machine à café Delonghi Magnifica"))).isTrue();
        assertThat(relevance.hasReadableTitle(product(2, "SAMSUNG", "SAMSUNG UE55AU7105"))).isFalse();
        assertThat(relevance.hasReadableTitle(product(3, "SAMSUNG", "SAMSUNG UE55 AU7105"))).isFalse();
        assertThat(relevance.hasReadableTitle(product(4, "SAMSUNG", "TV 4K"))).isFalse();
        assertThat(relevance.hasReadableTitle(product(5, "SAMSUNG", "SAMSUNG UE55AU7105", "Téléviseur Samsung 55 pouces")))
                .isTrue();
        assertThat(relevance.hasReadableTitle(new Product(6L))).isFalse();
    }

    @Test
    void imageIsACoverOrAMerchantImageThatIsNotAPlaceholder() throws Exception {
        Product cover = product(1, null, "Machine à café Delonghi");
        cover.setCoverImagePath("/images/cover.webp");
        Product merchantImage = product(2, null, "Machine à café Delonghi");
        merchantImage.setResources(Set.of(new Resource("https://cdn.example/machine.jpg")));
        Product placeholder = product(3, null, "Machine à café Delonghi");
        placeholder.setResources(Set.of(new Resource("https://images2.productserve.com/noimage.gif")));
        Product none = product(4, null, "Machine à café Delonghi");

        assertThat(relevance.hasImage(cover)).isTrue();
        assertThat(relevance.hasImage(merchantImage)).isTrue();
        assertThat(relevance.hasImage(placeholder)).isFalse();
        assertThat(relevance.hasImage(none)).isFalse();
    }

    @Test
    void displayableNeedsAFreshOffer() throws Exception {
        Product fresh = displayable(1, "Machine à café Delonghi Magnifica", System.currentTimeMillis());
        Product stale = displayable(2, "Machine à café Delonghi Magnifica",
                System.currentTimeMillis() - java.time.Duration.ofDays(20).toMillis());

        assertThat(relevance.isDisplayable(fresh, Market.FR)).isTrue();
        assertThat(relevance.isDisplayable(stale, Market.FR)).isFalse();
        assertThat(relevance.isDisplayable(null, Market.FR)).isFalse();
    }

    @Test
    void longTailCandidatesAreBoundedAndDrivePageReach() {
        assertThat(relevance.longTailCandidates(0, 20)).isEqualTo(60);
        assertThat(relevance.longTailCandidates(2, 20)).isEqualTo(180);
        assertThat(relevance.longTailCandidates(100, 20)).isEqualTo(1200);
        assertThat(relevance.longTailReachablePages(20)).isEqualTo(20);
        assertThat(relevance.longTailReachablePages(100)).isEqualTo(4);
    }

    /**
     * Global search properties bound from the shipped {@code application.yml}.
     */
    static GlobalSearchProperties configuredProperties() throws Exception {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader().load("application.yml",
                new ClassPathResource("application.yml"));
        return new Binder(ConfigurationPropertySources.from(sources.get(0)))
                .bind("front.global-search", GlobalSearchProperties.class)
                .orElseThrow(() -> new IllegalStateException("front.global-search missing from application.yml"));
    }

    static GlobalSearchProperties properties(List<String> accessoryTerms) {
        GlobalSearchProperties properties = new GlobalSearchProperties();
        properties.setAccessoryTerms(accessoryTerms);
        return properties;
    }

    static Product product(long id, String brand, String... offerNames) {
        Product product = new Product(id);
        if (brand != null) {
            product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
        }
        product.setOfferNames(new java.util.LinkedHashSet<>(List.of(offerNames)));
        return product;
    }

    static Product categorized(Product product, String... categories) {
        product.setDatasourceCategories(new java.util.LinkedHashSet<>(List.of(categories)));
        return product;
    }

    /**
     * Product passing the long tail filter when its offer is fresh.
     */
    static Product displayable(long id, String offerName, long offerTimestamp) throws Exception {
        Product product = product(id, "DELONGHI", offerName);
        product.setResources(Set.of(new Resource("https://cdn.example/" + id + ".jpg")));
        product.setPrice(new AggregatedPrices());
        product.getPrice().getOffers().add(OfferFreshnessServiceTest.offer("fnac", 99.0, ProductCondition.NEW,
                offerTimestamp));
        return product;
    }

    @Test
    void candidateSourceFilterReadsTheDisplayabilityFieldsOnly() {
        var filter = GlobalSearchRelevance.candidateSourceFilter(Market.FR);

        // fetchSource set would make Spring Data send "_source": true and drop the includes (GOU-2960)
        assertThat(filter.fetchSource()).isNull();
        assertThat(filter.getExcludes()).isNull();
        assertThat(filter.getIncludes()).containsExactlyInAnyOrder("id", "offerNames", "coverImagePath",
                "resources.url", "attributes.referentielAttributes.BRAND", "price.offers", "vertical", "datasourceCategories");
        // Listed by its Austrian offers, or as part of the French catalogue
        assertThat(GlobalSearchRelevance.candidateSourceFilter(Market.AT).getIncludes())
                .contains("price.markets.AT.offers", "price.offers");
    }
}
