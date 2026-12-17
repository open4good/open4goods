package org.open4goods.commons.helper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.open4goods.model.exceptions.InvalidParameterException;
import org.open4goods.model.product.ProductCondition;

/**
 * Tests merchant condition parsing aliases.
 */
class ProductConditionParserTest {

    /**
     * Verifies that marketplace enum spellings are normalized before matching.
     *
     * @throws InvalidParameterException when parsing fails
     */
    @Test
    void parsesMarketplaceUsedConditionAliases() throws InvalidParameterException {
        assertThat(ProductConditionParser.parse("VERY_GOOD")).isEqualTo(ProductCondition.OCCASION);
        assertThat(ProductConditionParser.parse("Etat correct")).isEqualTo(ProductCondition.OCCASION);
        assertThat(ProductConditionParser.parse("Très bon état")).isEqualTo(ProductCondition.OCCASION);
    }

    /**
     * Verifies that new condition variants are accepted.
     *
     * @throws InvalidParameterException when parsing fails
     */
    @Test
    void parsesNewConditionAliases() throws InvalidParameterException {
        assertThat(ProductConditionParser.parse("http://schema.org/NewCondition")).isEqualTo(ProductCondition.NEW);
        assertThat(ProductConditionParser.parse("etat neuf")).isEqualTo(ProductCondition.NEW);
    }

    /**
     * "Comme neuf" is a used or refurbished grade, never new.
     *
     * @throws InvalidParameterException when parsing fails
     */
    @Test
    void parsesCommeNeufAsOccasion() throws InvalidParameterException {
        assertThat(ProductConditionParser.parse("comme-neuf")).isEqualTo(ProductCondition.OCCASION);
        assertThat(ProductConditionParser.parse("Comme neuf")).isEqualTo(ProductCondition.OCCASION);
    }

    /**
     * Recognised labels, genuine unknown labels and non-condition values are told apart without exception.
     */
    @Test
    void classifiesRecognisedUnknownAndAbsentValues() {
        assertThat(ProductConditionParser.classify("Occasion").kind()).isEqualTo(ProductConditionParser.Kind.RECOGNISED);
        assertThat(ProductConditionParser.classify("Occasion").condition()).isEqualTo(ProductCondition.OCCASION);
        for (String unknown : new String[] { "GEBRAUCHT", "Like New", "A", "Open box" }) {
            assertThat(ProductConditionParser.classify(unknown).kind()).as(unknown).isEqualTo(ProductConditionParser.Kind.UNKNOWN);
        }
        for (String absent : new String[] { null, "", "  ", "2500", "12,5", "NON", "oui", "EUR", "N/A", "NA" }) {
            assertThat(ProductConditionParser.classify(absent).kind()).as(String.valueOf(absent)).isEqualTo(ProductConditionParser.Kind.ABSENT);
        }
    }

    /**
     * Verifies that unrelated feed values are still rejected.
     */
    @Test
    void rejectsUnknownValues() {
        assertThatThrownBy(() -> ProductConditionParser.parse("NON"))
                .isInstanceOf(InvalidParameterException.class);
        assertThatThrownBy(() -> ProductConditionParser.parse("2500"))
                .isInstanceOf(InvalidParameterException.class);
    }
}
