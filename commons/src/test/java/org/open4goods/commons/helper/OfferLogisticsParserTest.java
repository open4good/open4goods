package org.open4goods.commons.helper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
            "preorder", " NON " })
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
    @ValueSource(strings = { "1", "12", "in stock", "Oui", "https://schema.org/InStock", "yes", "Disponible" })
    void parsesInStock(String value) throws InvalidParameterException {
        assertThat(InStockParser.parse(value)).isEqualTo(InStock.INSTOCK);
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
