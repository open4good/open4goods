package org.open4goods.services.referencedatasets.config.yml;

/**
 * What the projection does with an identifier unknown to the products index.
 */
public enum ProjectionMode {
    /** Enriches existing products only; an unknown identifier stays pending and is retried. */
    ENRICH_EXISTING,
    /** Creates the product (P0-11 prerequisites, under {@code max-created-per-run}). */
    CREATE
}
