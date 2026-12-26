package org.open4goods.commons.helper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.exceptions.InvalidParameterException;
import org.open4goods.model.product.InStock;

/**
 * Tests merchant logistics parser aliases and unknown-value handling.
 */
class OfferLogisticsParserTest {

    /**
     * Verifies common shipping cost formats.
     *
     * @throws InvalidParameterException when parsing fails
     */
    @Test
    void parsesShippingCosts() throws InvalidParameterException {
        assertThat(ShippingCostParser.parse("4,99 EUR")).isEqualTo(4.99);
        assertThat(ShippingCostParser.parse("€ 0")).isEqualTo(0.0);
        assertThat(ShippingCostParser.parse("Livraison offerte")).isEqualTo(0.0);
    }

    /** GOU-5095: German labels. */
    @ParameterizedTest
    @ValueSource(strings = { "versandkostenfrei", "Versandkostenfrei!", "Kostenloser Versand", "kostenlose Lieferung",
            "Gratisversand", "Gratis", "frei Haus", "portofrei", "AT:::0,00 EUR" })
    void parsesFreeShippingInGerman(String value) throws InvalidParameterException {
        assertThat(ShippingCostParser.parse(value)).isEqualTo(0.0);
    }

    @Test
    void parsesAnAustrianShippingCost() throws InvalidParameterException {
        assertThat(ShippingCostParser.parse("AT:::4,99 EUR")).isEqualTo(4.99);
    }

    /** GOU-5095: a free delivery under a condition is not free. */
    @ParameterizedTest
    @ValueSource(strings = { "versandkostenfrei ab 50 €", "zzgl. Versandkosten", "nicht versandkostenfrei" })
    void refusesAnUnclearGermanShippingCost(String value) {
        assertThatThrownBy(() -> ShippingCostParser.parse(value)).isInstanceOf(InvalidParameterException.class);
    }

    /**
     * Verifies common shipping time formats.
     *
     * @throws InvalidParameterException when parsing fails
     */
    @Test
    void parsesShippingTimes() throws InvalidParameterException {
        assertThat(ShippingTimeParser.parse("Livraison sous 3 à 5 jours")).isEqualTo(5);
        assertThat(ShippingTimeParser.parse("48h")).isEqualTo(2);
        assertThat(ShippingTimeParser.parse("2 semaines")).isEqualTo(14);
    }

    /** GOU-4950: the unit is the one of the number, abbreviations included, and a range gives its upper bound in days. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            // Ranges
            "En stock sous 3 à 6 semaines | 42", "3 à 5 jours | 5", "24 à 48h | 2", "24h à 48h | 2", "24-48h | 2",
            "24/48h | 2", "24h/48h | 2", "24h/48 | 2", "3 ou 4 jours | 4", "1 à 2 mois | 60",
            "48h à 5 jours | 5", "5 jours ou 24h en express | 5", "Livré sous 3 jours à 19h | 3",
            "3 sem. à 6 sem. | 42", "2 semaines à 3 | 21", "Retrait sous 2/3 j | 3",
            "3 \u2013 5 jours | 5", "3 to 5 business days | 5", "Délai en semaines : 3 à 6 | 42",
            "3 à 5 jours (48h en express) | 5", "Commandé avant 16h, livré sous 3 à 5 jours | 5",
            // The number after a delay is a price, a date, a quantity or another duration, not the end of a range
            "Livraison 5 jours - 6,90 € | 5", "Livraison 5 jours - 6,90 | 5", "Livraison 3 semaines - 15 € | 21",
            "Livraison sous 2 semaines à 19€ | 14", "Expédié sous 2 semaines - 10 en stock | 14",
            "Expédié sous 2 semaines - 15/01/2027 | 14", "Expédié sous 3 jours - 14 janvier | 3",
            "Livré en 3 jours - 2 ans de garantie | 3", "48h - 10€ | 2", "48h - 10 | 2",
            "Livraison 5 jours - 15 | 5", "Livraison 5 jours - 2027 | 5", "5 jours / 7,90 € | 5",
            "5 jours et 14 jours de rétractation | 5", "3 jours - 14 jours de rétractation | 3",
            "Livraison 48h ou 30 jours de retour | 2", "Retour 30 jours, livraison 48h | 2",
            "48h, service client 9h-18h | 2", "48h (24h/24) | 2", "Livraison 5 jours / 7j/7 | 5",
            "Livraison garantie 24h | 1", "Garantie 12 mois, livraison 24h | 1", "3 working days, 30 days return | 3", "Livraison 3-5 (hors mois d'août) | 5",
            // One number
            "Livré sous 3 sem. | 21", "2 semaines | 14", "Expédié sous 5 j | 5", "Expédié sous 5 j. ouvrés | 5",
            "Expédié sous 24h | 1", "48h | 2", "Retrait en magasin sous 1h | 1", "2 mois | 60", "2 months | 60",
            "3\u00a0semaines | 21", "5 working days | 5", "Délai en jours : 5 | 5", "1,5 jour | 2", "0 jour | 0",
            // An "h" elsewhere in the text is no hour
            "5 jours chez vous | 5", "Acheminé en 2 semaines | 14",
            // Without any unit: a lone number or a range is in days, as before
            "7 | 7", "Livraison 3-5 | 5" })
    void readsTheUnitOfAShippingTime(String value, int days) throws InvalidParameterException {
        assertThat(ShippingTimeParser.parse(value)).isEqualTo(days);
    }

    /** GOU-4950: no delay is made up from a text that gives none, nor from a number without unit. */
    @ParameterizedTest
    @ValueSource(strings = { "Livré par Boutique Exemple", "Produit MarketPlace", "En pré-commande", "Livraison 7j/7",
            "Livraison 7 jours sur 7", "7 jours/7", "5j/7j", "6j/7j", "7j/7j", "7j7", "24h/7j", "24/7", "Retour sous 30 jours",
            "Disponible le 15 janvier", "Lot de 5 jouets", "Livraison J+3", "15/01/2027" })
    void readsNoDelayWithoutAUnit(String value) throws InvalidParameterException {
        assertThat(ShippingTimeParser.parse(value)).isNull();
    }

    /** A long run of digits is read once, not once per digit: it took 37 s. */
    @ParameterizedTest
    @ValueSource(strings = { " x", " jours", " - 5 x" })
    void readsALongRunOfDigitsInLinearTime(String suffix) {
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            try {
                ShippingTimeParser.parse("9".repeat(20_000) + suffix);
            } catch (ArithmeticException e) {
                // Too large for a delay
            }
        });
    }

    @Test
    void refusesAShippingTimeTooLargeForANumberOfDays() {
        assertThatThrownBy(() -> ShippingTimeParser.parse("99999999999 jours")).isInstanceOf(ArithmeticException.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "null", value = { "En pré-commande | true", "Précommande : 3 semaines | true",
            "PRE COMMANDE | true", "Expédié sous 24h après commande | false", "Livré par Boutique Exemple | false",
            "'' | false", "null | false" })
    void recognisesADelayThatAnnouncesAPreOrder(String value, boolean expected) {
        assertThat(ShippingTimeParser.announcesPreOrder(value)).isEqualTo(expected);
    }

    /**
     * Verifies common stock quantity formats.
     *
     * @throws InvalidParameterException when parsing fails
     */
    @Test
    void parsesStockQuantities() throws InvalidParameterException {
        assertThat(StockQuantityParser.parse("12")).isEqualTo(12);
        assertThat(StockQuantityParser.parse("12+")).isEqualTo(12);
        assertThat(StockQuantityParser.parse("En stock (7)")).isEqualTo(7);
    }

    /** GOU-4907: only a negative number is refused, never the dash of a range or of a sentence. */
    @ParameterizedTest
    @CsvSource({ "1-3, 1", "10-20, 10", "1 -3, 1", ">10, 10", "en stock - 5 pieces, 5", "lot-5, 5", "-0, 0", "0, 0" })
    void readsAQuantityWithADashThatIsNotAMinus(String value, int expected) throws InvalidParameterException {
        assertThat(StockQuantityParser.parse(value)).isEqualTo(expected);
        assertThat(StockQuantityParser.isNegative(value)).isFalse();
    }

    /** GOU-4907: {@code -1} was read 1, an offer in stock. */
    @ParameterizedTest
    @ValueSource(strings = { "-1", " - 1 ", "(-1)", "-10", "-1.0", "\u22121", "En stock (-1)" })
    void refusesANegativeStockQuantity(String value) {
        assertThat(StockQuantityParser.isNegative(value)).isTrue();
        assertThatThrownBy(() -> StockQuantityParser.parse(value)).isInstanceOf(InvalidParameterException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = { "0", "http://schema.org/OutOfStock", "https://schema.org/OutOfStock",
            "http://schema.org/PreOrder", "https://schema.org/PreOrder", "http://schema.org/Discontinued",
            "https://schema.org/Discontinued", "non", "no", "Rupture", "Rupture de stock", "Indisponible",
            "preorder", " NON ",
            // GOU-5095
            "nicht auf Lager", "Nicht verfügbar", "nicht verfuegbar", "Derzeit nicht lieferbar", "ausverkauft",
            "Vergriffen", "Nein", "Vorbestellung" })
    void parsesOutOfStock(String value) throws InvalidParameterException {
        assertThat(InStockParser.parse(value)).isEqualTo(InStock.OUTOFSTOCK);
    }

    /** GOU-4896: an item on back order can still be ordered, but it is not in stock. */
    @ParameterizedTest
    @ValueSource(strings = { "unknown", "backorder", "onbackorder", "http://schema.org/BackOrder",
            "https://schema.org/BackOrder", "http://schema.org/OnBackOrder", "https://schema.org/OnBackOrder" })
    void parsesBackOrderAsUnknownStock(String value) throws InvalidParameterException {
        assertThat(InStockParser.parse(value)).isEqualTo(InStock.UNKNOWN);
    }

    @ParameterizedTest
    @ValueSource(strings = { "1", "12", "in stock", "Oui", "https://schema.org/InStock", "yes", "Disponible", "En stock",
            // GOU-5095
            "auf Lager", " Auf Lager ", "Lagernd", "vorrätig", "vorraetig", "Verfügbar", "sofort lieferbar", "Ja" })
    void parsesInStock(String value) throws InvalidParameterException {
        assertThat(InStockParser.parse(value)).isEqualTo(InStock.INSTOCK);
    }

    /** GOU-5095: refused, so that the offer keeps an unknown stock. */
    @ParameterizedTest
    @ValueSource(strings = { "auf Anfrage", "auf Bestellung", "Lieferbar in 3 Wochen", "bald wieder verfügbar", "Lagerware?" })
    void refusesAnUnknownGermanStockLabel(String value) {
        assertThatThrownBy(() -> InStockParser.parse(value)).isInstanceOf(InvalidParameterException.class);
    }

    /**
     * Verifies that unknown logistics values are rejected after being logged.
     *
     * @throws InvalidParameterException when parsing fails
     */
    @Test
    void rejectsUnknownLogisticsValues() throws InvalidParameterException {
        assertThatThrownBy(() -> ShippingCostParser.parse("contact us"))
                .isInstanceOf(InvalidParameterException.class);
        assertThat(ShippingTimeParser.parse("soonish")).isNull();
        assertThatThrownBy(() -> StockQuantityParser.parse("many"))
                .isInstanceOf(InvalidParameterException.class);
    }
}
