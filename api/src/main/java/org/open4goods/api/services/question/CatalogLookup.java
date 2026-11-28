package org.open4goods.api.services.question;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/**
 * Port to the Nudger catalog for the article validator and the prompts. Hides Elasticsearch and the verticals
 * configuration, so tests use a fake.
 */
public interface CatalogLookup {

    /**
     * Facts of a product that the validator checks.
     *
     * @param gtin        GTIN
     * @param verticalId  vertical of the product, {@code null} when none
     * @param activeOffer whether the product has at least one active offer
     * @param impactScore ImpactScore out of 20, {@code null} when not rated (never zero)
     * @param bestPrice   best price, {@code null} when none (never zero)
     */
    record ProductFacts(String gtin, String verticalId, boolean activeOffer, Double impactScore, BigDecimal bestPrice) {
        /** @return whether the product holds an ImpactScore */
        public boolean rated() {
            return impactScore != null;
        }
    }

    /**
     * An enabled category and its sub-categories.
     *
     * @param id             category id, as given by {@code list_categories}
     * @param name           display name
     * @param subcategoryIds ids of its sub-categories
     */
    record Category(String id, String name, List<String> subcategoryIds) {
    }

    /**
     * @param gtin GTIN as text
     * @return the facts, empty when the product does not exist
     */
    Optional<ProductFacts> product(String gtin);

    /** @return the enabled categories */
    List<Category> categories();
}
