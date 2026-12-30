package org.open4goods.commons.helper;

import static org.assertj.core.api.Assertions.assertThat;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.helper.ProductConditionParser.Kind;
import org.open4goods.model.product.ProductCondition;

/**
 * Tests merchant condition classification.
 */
class ProductConditionParserTest {

    private static final List<String> NEW_LABELS = List.of("NEUF", "neuf", "neuve", "Neufs", "Neuves", "new", "Brand New", "NEW_ITEM",
            "New item", "etat neuf", "Neu", "Nuevo", "Nuovo", "Nieuw", "http://schema.org/NewCondition",
            "https://schema.org/NewCondition", "schema.org/NewCondition", "NewCondition", "Neuf sous blister",
            "New - sealed", "https://www.schema.org/NewCondition",
            "Neuf, sous blister", "Neuf,", "Neuf;", "New,", "\"new\"", "'neuf'", "Article neuf", "Produit neuf sous blister",
            "Etat : Neuf", "Neuware", "Neuf couleur or", "Neuf - Grade A",
            "Neuf - sans défaut",
            // GOU-5095
            "NEU", "Brandneu", "fabrikneu", "Neues Produkt", "Zustand: Neu", "Neu, OVP", "Neu (originalverpackt)");

    private static final List<String> OCCASION_LABELS = List.of("VERY_GOOD", "Etat correct", "Très bon état", "used",
            "Occasion", "occasion", "Occasion - Bon état", "Seconde main", "Second hand", "second-hand phone", "Pre owned",
            "Parfait état", "Like new", "Open box", "Gebraucht", "B-Ware", "Usato", "Usado", "Tweedehands", "Comme neuf",
            "comme-neuf", "http://schema.org/UsedCondition", "schema.org/DamagedCondition", "UsedCondition",
            // used-grade prefixes, with or without a grade (round 3, session choice)
            "Très bon état - Grade A", "Comme neuf - Grade A", "Bon état Grade B", "Etat correct - Grade C",
            "Parfait état Grade A", "https://www.schema.org/UsedCondition",
            // a used indicator beats the leading "new" word
            "New (open box)", "Neuf déballé", "Neuf avec défaut",
            // round 4: punctuation, prefixes, indicator anywhere, wider vocabulary
            "Occasion, très bon état", "Produit d'occasion", "Article d'occasion", "Etat : Occasion", "Etat : Comme neuf",
            "État : Très bon", "Gebraucht - sehr gut", "Gebruikt", "Come nuovo", "Como nuevo", "Wie neu",
            "Very good condition",
            "Excellent - Grade A", "Correct - Grade C", "Occasions", "Seconde vie",
            // round 5: used half first, near-new phrase after the joiner
            "Used/Like New", "Used / Like new", "Occasion / Comme neuf", "Seconde main / Comme neuf", "Démo",
            "Exposition", "Produit d'exposition",
            // GOU-4580: used, but not said to be refurbished: denied, not chosen, or another word
            "Non reconditionné", "Occasion non reconditionné", "Occasion (pas reconditionné)", "Used, not refurbished",
            "Occasion / Reconditionné", "Occasion ou reconditionné", "Reconditionné/Occasion", "Used or refurbished",
            "Reconditionnement", "Reconditionneur",
            // GOU-5095
            "Gebrauchtware", "Gebrauchtes Gerät", "Gebraucht - sehr guter Zustand", "Neuwertig", "Gebraucht, neuwertig",
            "Sehr gut", "Gut", "guter Zustand", "Zustand: Sehr gut", "Akzeptabel", "Aus zweiter Hand",
            "Neu - Ausstellungsstück", "Vorführgerät", "Gebraucht, nicht generalüberholt",
            "Gebraucht oder generalüberholt");

    /** GOU-4580: refurbished goods, split from the used ones. */
    private static final List<String> REFURBISHED_LABELS = List.of("Reconditionné", "reconditionne", "Reconditionnée",
            "reconditionnés", "Reconditionnées", "RECONDITIONNE", "Produit reconditionné", "Refurbished", "refurbushed",
            "Refurb", "Reconditioned", "Renewed", "Remis à neuf", "Generalüberholt", "Ricondizionato", "Reacondicionado",
            "http://schema.org/RefurbishedCondition", "https://schema.org/RefurbishedCondition", "RefurbishedCondition",
            // composite labels: the more precise word wins over "new", "used" and the grade, in any order
            "Neuf - reconditionné", "New - refurbished", "Occasion reconditionné", "Occasion - Reconditionné",
            "Used - Refurbished", "Reconditionné - Très bon état", "Reconditionné - Bon état", "Grade A - Reconditionné",
            "Excellent - Refurbished", "Comme neuf - reconditionné", "Reconditionné à neuf", "Reconditionné(e)",
            "Certified Refurbished", "Smartphone reconditionné", "Refurbished/Like new", "Reconditionné / Comme neuf",
            "Remis à neuf / Garantie", "Etat : Reconditionné", "Canon reconditionné",
            // GOU-5095
            "generalüberholt", "Generalueberholt", "Generalüberholtes Gerät", "Gebraucht - generalüberholt",
            "Neu - generalüberholt", "Wie neu, generalüberholt", "Wiederaufbereitet", "refurbed");

    private static final List<String> ABSENT_VALUES = java.util.Arrays.asList(null, "", "  ", "2500", "12,5", "NON",
            "oui", "EUR", "€", "N/A", "NA", "EN STOCK", "In stock", "Disponible", "Indisponible", "Rupture",
            "Rupture de stock", "Out of stock", "Available", "Sur commande", "PreOrder", "Unknown", "Inconnu",
            "Non spécifié", "Non renseigné", "?", "-", "CA", "TX", "fr",
            "None", "none", "Aucun", "aucune", "N/C", "n.c.", "N.D.", "#N/A", "nan", "NaN", "undefined", "vide",
            "Non communiqué", "Non applicable", "sans",
            // GOU-5095
            "ja", "nein", "auf Lager", "nicht verfügbar", "ausverkauft", "unbekannt", "keine Angabe", "k. A.");

    private static final List<String> UNKNOWN_VALUES = List.of("A", "B", "Grade A+", "Excellent plus", "Zorglub",
            // present but ambiguous: the offer is skipped
            "Neuf ou occasion", "Neuf ou reconditionné", "New or refurbished", "Neuf / Reconditionné", "Remise à neuf",
            "New other (see details)", "Grade B", "Grade A",
            // known grade abbreviations must not fall in the two-letter rule (ABSENT, hence the NEW default)
            "BE", "TB", "TBE", "HS", "LN", "OB",
            // alternatives are ambiguous whatever the joiner; "or" alone is the French gold
            "Neuf/Occasion", "Neuf / occasion", "New or used", "Damaged", "Nouveauté", "Premium",
            // round 5: new half + joiner + near-new phrase or grade
            "Neuf ou comme neuf", "Neuf, ou comme neuf", "Neuf/Comme neuf", "New or like new", "Neuf ou très bon état",
            "Neuf ou bon état", "Neuf ou état neuf",
            // long texts are shifted rows or descriptions, not conditions
            "Can be used for indoor and outdoor", "Widely used in kitchens", "Idéal pour toute occasion",
            "Exposition au soleil déconseillée", "Neuf (pas d'occasion)", "Outlet",
            "Neuf - Comme neuf", "Neuf comme neuf", "New - Like new", "New (like new)", "Neuf - Très bon état",
            "Neuf très bon état", "Neuf - Bon état", "Neuf - état correct",
            // GOU-5095
            "Neu oder gebraucht", "Neu/Gebraucht", "Neu oder generalüberholt", "Neu oder neuwertig", "Neu - neuwertig",
            "Neu - sehr gut", "Neu: Sonstige", "Neu verpackt", "defekt");

    @Test
    void newLabelsAreNew() {
        for (String label : NEW_LABELS) {
            assertThat(ProductConditionParser.classify(label).condition()).as(label).isEqualTo(ProductCondition.NEW);
        }
    }

    @Test
    void usedLabelsAreOccasion() {
        for (String label : OCCASION_LABELS) {
            assertThat(ProductConditionParser.classify(label).condition()).as(label).isEqualTo(ProductCondition.OCCASION);
            assertThat(ProductConditionParser.classify(label).kind()).as(label).isEqualTo(Kind.RECOGNISED);
        }
    }

    @Test
    void refurbishedLabelsAreRefurbished() {
        for (String label : REFURBISHED_LABELS) {
            assertThat(ProductConditionParser.classify(label).condition()).as(label).isEqualTo(ProductCondition.REFURBISHED);
            assertThat(ProductConditionParser.classify(label).kind()).as(label).isEqualTo(Kind.RECOGNISED);
        }
    }

    /** GOU-4580: names as fnac.com, darty.com, certideal.com or amazon.fr write them. */
    @Test
    void namesThatAnnounceARefurbishedItem() {
        for (String name : List.of("iPhone 12 Comme neuf / Reconditionné", "iPhone 13 batterie neuve et reconditionné",
                "TV Tcl 65P635 165 cm Reconditionné", "TV Tcl 58P635 146 cm 4K UHD RECONDITIONNE",
                "Apple - iPhone 17 Pro - 256 Go - Reconditionné - Très bon état - Argent",
                "Lave-linge hublot 8 kg reconditionné Thomson TW148A", "Table de cuisson reconditionnée",
                "Lot de 2 enceintes reconditionnées", "iPhone 12 64 Go Noir - Reconditionné - avec BATTERIE NEUVE",
                "Galaxy S23 128 Go (Reconditionné)", "Galaxy S23 [reconditionné]", "Galaxy S23 reconditionné(e)",
                "Dell Latitude 7490 Refurbished", "Dell Latitude 7490 refurbished_grade_A",
                "Apple iPhone 12 64 Go Noir (Renewed)", "Apple iPhone 12 [renewed]", "Apple iPhone 12 (Renewed Premium)",
                "Appareil photo (Reconditioned)", "iPhone 13 (Generalüberholt)", "iPhone 13 generalueberholt",
                "Generalüberholtes iPhone 13", "iPhone 13 wie neu / generalüberholt", "Cellulare ricondizionato",
                "iPhone 13 Reacondicionado", "iPhone 12 or reconditionné",
                // last letters of a brand or a word that look like a denial or an article
                "Appareil photo Canon reconditionné", "Ampli Denon reconditionné", "PC portable reconditionné")) {
            assertThat(ProductConditionParser.announcesRefurbished(name)).as(name).isTrue();
        }
    }

    /** GOU-4580: a feed holds books, spare parts and tools; a doubtful name keeps the datasource default. */
    @Test
    void namesThatDoNotAnnounceARefurbishedItem() {
        for (String name : java.util.Arrays.asList(null, "", " ", "Galaxy A70 128 Go", "iPhone 12 comme neuf",
                "iPhone 12 d'occasion", "iPhone 12 - Très bon état",
                "Reconditionneur de batterie 12V", "Chargeur reconditionneur de batterie", "Kit de reconditionnement",
                "Pièce pour reconditionnement de moteur", "Reconditionner sa batterie soi-même",
                "iPhone 12 neuf non reconditionné", "iPhone 12 non-reconditionné", "iPhone 12 NON RECONDITIONNÉ",
                "iPhone 12 neuf, pas reconditionné", "iPhone 12 jamais reconditionné", "iPhone 12 not refurbished",
                "iPhone 12 neuf ou reconditionné", "iPhone 12 reconditionné ou neuf",
                "iPhone 12 neuf et reconditionné", "iPhone 12 - Neuf / Reconditionné", "iPhone 12 reconditionnés/neufs",
                "iPhone 12 new or refurbished", "iPhone 12 neu oder generalüberholt",
                "iPhone 12 generalüberholt oder neu", "iPhone 12 neu / generalüberholt", "iPhone 12 nicht generalüberholt",
                "iPhone 12 gebraucht", "Le guide du reconditionné", "Le reconditionné pour les nuls",
                "Vows Renewed", "Renewed: Finding Your Inner Happy", "A Renewed Hope (Book 2)",
                "Reconditioned hearts", "Refurbishment manual", "Joy-Con refurb kit",
                "Kit de remise à neuf pour cuir", "Phares remis à neuf : polish")) {
            assertThat(ProductConditionParser.announcesRefurbished(name)).as(String.valueOf(name)).isFalse();
        }
    }

    /** GOU-5200: names read in production, still NEW because their wording was not known. */
    @Test
    void otherWordingsOfARefurbishedPhoneOrComputer() {
        for (String name : List.of("Smartphone Galaxy S22 6.1\" Double SIM 5G 8 Go RAM 128 Go Rose Reconditioné",
                "Enceintes reconditionées", "Lenovo T14 G1 14 FHD/i5 10310U/16Go/256Go/11P Recondit.",
                "Téléphone Mobile Nokia N96 Original Nokia Remis à Neuf Avec 1 SIM Simple Set noir",
                "Remis à neuf Sony Original Sony Xperia 10 Plus I3213 simple SIM 64 Go de ROM téléphone portable",
                "Sony Xperia XA1 Ultra G3221 simple SIM / G3212 double SIM 32 Go de ROM remis à neuf G3226 2 SIM",
                "PC portable Dell remis à neuf", "MacBook Air 13 - remise à neuf", "Lot de 2 smartphones remis à neuf",
                "REBORN - IP1164W", "REBORN - IP12PRO128BL", "REBORN - B-IPSE2020128W", "REBORN - IPSE264WNB",
                "REBORN - B-IPSE264BNB", "Smartphone REBORN B-IP13MINI128B", "Iphone 14 Reborn 128Go Noir",
                "Reborn Galaxy S23 128 Go", "iPhone 13 Reborn 128 Go avec coque", "iPhone 13 Reborn + chargeur")) {
            assertThat(ProductConditionParser.announcesRefurbished(name)).as(name).isTrue();
        }
    }

    /** GOU-5200: the same words on other goods, denied, or left open with new. */
    @Test
    void otherWordingsThatDoNotAnnounceARefurbishedItem() {
        for (String name : List.of("Poupée reborn 55 cm", "Bébé Poupée Arias Reborn 45 Cm", "Reborn",
                "Poupée reborn avec smartphone jouet", "Sinners T01 - Gui - Reborn - broché - Manga",
                "Reborn in the Galaxy", "Masque lavable Reborn MK10 Blanc", "Montre Reborn étanche IP68",
                "Accessoire TV vidéo Reborn CABLE STEREO 3,0 M", "Coque iPhone 13 Reborn Phoenix",
                "Batterie Reborn pour iPhone 11", "Câble Reborn iPhone 1 m", "Smartphone neuf ou Reborn",
                "Smartphone neuf non remis à neuf", "iPhone 12 neuf ou remis à neuf", "iPhone 12 remis à neuf ou neuf",
                "iPhone 12 jamais remis à neuf", "Kit de remise à neuf pour téléphone",
                "Service de remise à neuf iPhone 12", "Remise à neuf écran iPhone 12",
                "Polish écran : smartphone remis à neuf", "Volant sim racing remis à neuf", "Canapé remis à neuf",
                "iPhone 12 non reconditioné", "iPhone 12 neuf ou reconditioné", "iPhone 12 non recondit.",
                "iPhone 12 neuf ou recondit.", "iPhone 12 recondit. ou neuf", "Chargeur de batterie recondit...")) {
            assertThat(ProductConditionParser.announcesRefurbished(name)).as(name).isFalse();
        }
    }

    /** GOU-5664: every indicator gets past the list of fragments read before the expressions, however it is written. */
    @Test
    void everyIndicatorOfANameIsReadInAnySpelling() {
        for (String name : List.of("iPhone 12 reconditionné", "iPhone 12 reconditionnée", "iPhone 12 reconditionnés",
                "iPhone 12 reconditionnées", "iPhone 12 reconditioné", "iPhone 12 recondit.", "iPhone 12 refurbished",
                "iPhone 12 generalüberholt", "iPhone 12 generalueberholt", "iPhone 12 generalüberholtes",
                "iPhone 12 ricondizionato", "iPhone 12 ricondizionata", "iPhone 12 ricondizionati",
                "iPhone 12 ricondizionate", "iPhone 12 reacondicionado", "iPhone 12 reacondicionadas",
                "iPhone 12 (renewed)", "iPhone 12 (renewed premium)", "iPhone 12 [reconditioned]",
                "iPhone 12 remis à neuf", "iPhone 12 remise à neuf", "iPhone 12 remises à neuf", "iPhone 12 reborn")) {
            for (String spelling : List.of(name, name.toUpperCase(Locale.ROOT), name.replace(' ', '-'),
                    name.replace(' ', '_'), name.replace(" ", " \u00a0"),
                    Normalizer.normalize(name, Normalizer.Form.NFD),
                    Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", ""))) {
                assertThat(ProductConditionParser.announcesRefurbished(spelling)).as(spelling).isTrue();
            }
        }
    }

    @Test
    void valuesThatAreNotAConditionAreAbsent() {
        for (String value : ABSENT_VALUES) {
            assertThat(ProductConditionParser.classify(value).kind()).as(String.valueOf(value)).isEqualTo(Kind.ABSENT);
        }
    }

    @Test
    void genuineUnknownLabelsAreUnknown() {
        for (String value : UNKNOWN_VALUES) {
            assertThat(ProductConditionParser.classify(value).kind()).as(value).isEqualTo(Kind.UNKNOWN);
        }
    }
}
