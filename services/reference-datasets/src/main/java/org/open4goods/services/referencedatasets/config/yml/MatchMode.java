package org.open4goods.services.referencedatasets.config.yml;

/**
 * How the projection finds the product of a record.
 */
public enum MatchMode {
    /** Exact GTIN only. */
    GTIN_ONLY,
    /** Exact GTIN, then brand and model within the vertical of the record. */
    GTIN_THEN_BRAND_MODEL,
    /**
     * Brand and family key of the record (P0-12): every product of its vertical in that family. Each pass links every
     * record again; a product named by several records takes the first by
     * {@code ReferenceDatasetProvider.familyPrecedence()}.
     */
    FAMILY
}
