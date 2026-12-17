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
            "New - sealed");

    private static final List<String> OCCASION_LABELS = List.of("VERY_GOOD", "Etat correct", "Très bon état", "used",
            "Occasion", "Occasion - Bon état", "Reconditionné - Très bon état", "Reconditionnée", "reconditionnés",
            "Seconde main", "Second hand", "second-hand phone", "Pre owned", "Refurb", "Reconditioned", "Refurbished",
            "Remis à neuf", "Parfait état", "Like new", "Open box", "Gebraucht", "Generalüberholt", "B-Ware",
            "Usato", "Ricondizionato", "Usado", "Reacondicionado", "Tweedehands", "Comme neuf", "comme-neuf",
            "http://schema.org/UsedCondition", "https://schema.org/RefurbishedCondition",
            "schema.org/DamagedCondition", "UsedCondition");

    private static final List<String> ABSENT_VALUES = java.util.Arrays.asList(null, "", "  ", "2500", "12,5", "NON",
            "oui", "EUR", "€", "N/A", "NA", "EN STOCK", "In stock", "Disponible", "Indisponible", "Rupture",
            "Rupture de stock", "Out of stock", "Available", "Sur commande", "PreOrder", "Unknown", "Inconnu",
            "Non spécifié", "Non renseigné", "?", "-", "CA", "TX", "fr");

    private static final List<String> UNKNOWN_VALUES = List.of("A", "B", "Grade A+", "Excellent plus", "Zorglub");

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
