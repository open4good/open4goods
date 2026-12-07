package org.open4goods.model.attribute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class SourcableAttributeTest {


        @Test
        void normalizesValuesBeforeCounting() {
                ProductAttribute attribute = buildAttribute("COLOR",
                                sourced("COLOR", "Noir", "sourceA"),
                                sourced("COLOR", "  noir  ", "sourceB"));

                assertThat(attribute.getValue()).isEqualTo("Noir");
        }

        @Test
        void resolvesTiesLexicographically() {
                ProductAttribute attribute = buildAttribute("TYPE",
                                sourced("TYPE", "Beta", "sourceA"),
                                sourced("TYPE", "Alpha", "sourceB"));

                assertThat(attribute.getValue()).isEqualTo("Alpha");
        }

        @Test
        void rejectsMismatchedAttributeNames() {
                ProductAttribute attribute = new ProductAttribute();
                attribute.setName("COLOR");

                assertThatThrownBy(() -> attribute.addSourceAttribute(sourced("MODEL", "123", "sourceA")))
                                .isInstanceOf(IllegalArgumentException.class)
                                .hasMessageContaining("expected COLOR");
        }

        @Test
        void preferredSourcesOverrideTheVoteCount() {
                ProductAttribute attribute = buildAttribute("INDEX",
                                sourced("INDEX", "5", "shopA"),
                                sourced("INDEX", "5", "shopB"),
                                sourced("INDEX", "5", "shopC"),
                                sourced("INDEX", "8", "regulator"));

                assertThat(attribute.bestValue()).isEqualTo("5");
                assertThat(attribute.bestValue(List.of("regulator"))).isEqualTo("8");
                assertThat(attribute.bestValue(List.of())).isEqualTo("5");
                assertThat(SourcableAttribute.trustedSourcePriority("regulator", List.of("x", "regulator"))).isEqualTo(1);
        }

        /** ADR 0024: a governed matrix [MERCHANT, ICECAT] compiles to ["*", "icecat.biz"]: the merchants win. */
        @Test
        void otherSourcesRankEveryDatasourceTheOrderDoesNotName() {
                ProductAttribute attribute = buildAttribute("INDEX",
                                sourced("INDEX", "9", "icecat.biz"),
                                sourced("INDEX", "5", "shop-a.com"));

                assertThat(attribute.bestValue(List.of(SourcableAttribute.OTHER_SOURCES, "icecat.biz"))).isEqualTo("5");
                assertThat(attribute.bestValue(List.of("icecat.biz", SourcableAttribute.OTHER_SOURCES))).isEqualTo("9");
                assertThat(SourcableAttribute.trustedSourcePriority("eprel", List.of("*", "icecat.biz"))).isZero();
                assertThat(SourcableAttribute.trustedSourcePriority("eprel", List.of("icecat.biz"))).isEqualTo(Integer.MAX_VALUE);
        }

        @Test
        void defaultOrderKeepsEprelThenIcecat() {
                ProductAttribute attribute = buildAttribute("INDEX",
                                sourced("INDEX", "5", "shopA"),
                                sourced("INDEX", "5", "shopB"),
                                sourced("INDEX", "7", "icecat.biz"),
                                sourced("INDEX", "9", "eprel"));

                assertThat(attribute.bestValue()).isEqualTo("9");
                assertThat(SourcableAttribute.trustedSourcePriority("eprel")).isZero();
                assertThat(SourcableAttribute.trustedSourcePriority("icecat.biz")).isEqualTo(1);
        }

        @Test
        void flagsDivergentRepairabilityIndexesAsConflicting() {
                // Product 8806095815572 (GOU-3248): the aggregated attribute holds both sources.
                IndexedAttribute attribute = new IndexedAttribute("REPAIRABILITY_INDEX", "3.2");
                attribute.getSource().add(sourced("L’INDICE DE REPARABILITE", "3.2", "icecat.biz"));
                attribute.getSource().add(sourced("REPAIRABILITY INDEX", "8.5", "rakuten.com"));

                assertThat(attribute.hasConflicts()).isTrue();
                assertThat(attribute.bestValue()).isEqualTo("3.2");
        }

        @Test
        void agreeingSourcesAreNotConflicting() {
                IndexedAttribute attribute = new IndexedAttribute("REPAIRABILITY_INDEX", "8.5");
                attribute.getSource().add(sourced("L’INDICE DE REPARABILITE", "8.5", "icecat.biz"));
                attribute.getSource().add(sourced("REPAIRABILITY INDEX", "8.5", "rakuten.com"));

                assertThat(attribute.hasConflicts()).isFalse();
        }

        private ProductAttribute buildAttribute(String name, SourcedAttribute... sourcedAttributes) {
                ProductAttribute attribute = new ProductAttribute();
                attribute.setName(name);
                for (SourcedAttribute sourcedAttribute : sourcedAttributes) {
                        attribute.addSourceAttribute(sourcedAttribute);
                }
                return attribute;
        }

        private SourcedAttribute sourced(String name, String value, String datasource) {
                SourcedAttribute attribute = new SourcedAttribute();
                attribute.setName(name);
                attribute.setValue(value);
                attribute.setDataSourcename(datasource);
                return attribute;
        }
}
