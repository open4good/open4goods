package org.open4goods.commons.helper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.helper.ProductConditionParser.Kind;
import org.open4goods.model.product.ProductCondition;

/**
 * Tests merchant condition classification.
 */
class ProductConditionParserTest {

    private static final List<String> NEW_LABELS = List.of("NEUF", "neuve", "Neufs", "Neuves", "new", "Brand New", "NEW_ITEM",
            "New item", "etat neuf", "Neu", "Nuevo", "Nuovo", "Nieuw", "http://schema.org/NewCondition",
            "https://schema.org/NewCondition", "schema.org/NewCondition", "NewCondition", "Neuf sous blister",
            "New - sealed", "https://www.schema.org/NewCondition",
            "Neuf, sous blister", "Neuf,", "Neuf;", "New,", "\"new\"", "'neuf'", "Article neuf", "Produit neuf sous blister",
            "Etat : Neuf", "Neuware", "Neuf couleur or", "Neuf - Grade A",
            "Neuf - sans défaut");

    private static final List<String> OCCASION_LABELS = List.of("VERY_GOOD", "Etat correct", "Très bon état", "used",
            "Occasion", "Occasion - Bon état", "Reconditionné - Très bon état", "Reconditionnée", "reconditionnés",
            "Seconde main", "Second hand", "second-hand phone", "Pre owned", "Refurb", "Reconditioned", "Refurbished",
            "Remis à neuf", "Parfait état", "Like new", "Open box", "Gebraucht", "Generalüberholt", "B-Ware",
            "Usato", "Ricondizionato", "Usado", "Reacondicionado", "Tweedehands", "Comme neuf", "comme-neuf",
            "http://schema.org/UsedCondition", "https://schema.org/RefurbishedCondition",
            "schema.org/DamagedCondition", "UsedCondition",
            // used-grade prefixes, with or without a grade (round 3, session choice)
            "Très bon état - Grade A", "Comme neuf - Grade A", "Bon état Grade B", "Etat correct - Grade C",
            "Parfait état Grade A", "https://www.schema.org/UsedCondition",
            // a used indicator beats the leading "new" word
            "Neuf - reconditionné", "New - refurbished", "New (open box)", "Neuf déballé", "Neuf avec défaut",
            // round 4: punctuation, prefixes, indicator anywhere, wider vocabulary
            "Occasion, très bon état", "Produit d'occasion", "Article d'occasion", "Etat : Occasion", "Etat : Comme neuf",
            "État : Très bon", "Grade A - Reconditionné", "Certified Refurbished", "Smartphone reconditionné",
            "Gebraucht - sehr gut", "Gebruikt", "Come nuovo", "Como nuevo", "Wie neu", "Renewed", "Very good condition",
            "Excellent - Grade A", "Correct - Grade C", "Occasions", "Seconde vie",
            // round 5: used half first, near-new phrase after the joiner
            "Used/Like New", "Used / Like new", "Refurbished/Like new", "Occasion / Comme neuf",
            "Reconditionné / Comme neuf", "Seconde main / Comme neuf", "Remis à neuf / Garantie", "Démo", "Exposition",
            "Produit d'exposition");

    private static final List<String> ABSENT_VALUES = java.util.Arrays.asList(null, "", "  ", "2500", "12,5", "NON",
            "oui", "EUR", "€", "N/A", "NA", "EN STOCK", "In stock", "Disponible", "Indisponible", "Rupture",
            "Rupture de stock", "Out of stock", "Available", "Sur commande", "PreOrder", "Unknown", "Inconnu",
            "Non spécifié", "Non renseigné", "?", "-", "CA", "TX", "fr",
            "None", "none", "Aucun", "aucune", "N/C", "n.c.", "N.D.", "#N/A", "nan", "NaN", "undefined", "vide",
            "Non communiqué", "Non applicable", "sans");

    private static final List<String> UNKNOWN_VALUES = List.of("A", "B", "Grade A+", "Excellent plus", "Zorglub",
            // present but ambiguous: the offer is skipped
            "Neuf ou occasion", "New other (see details)", "Grade B", "Grade A",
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
            "Neuf très bon état", "Neuf - Bon état", "Neuf - état correct");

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
