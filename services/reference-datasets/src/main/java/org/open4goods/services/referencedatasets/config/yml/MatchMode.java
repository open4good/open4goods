package org.open4goods.services.referencedatasets.config.yml;

/**
 * How the projection finds the product of a record.
 */
public enum MatchMode {
    /** Exact GTIN only. */
    GTIN_ONLY,
    /** Exact GTIN, then brand and model within the vertical of the record. */
    GTIN_THEN_BRAND_MODEL
}
