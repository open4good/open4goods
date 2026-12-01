package org.open4goods.services.referencedatasets.config.yml;

/**
 * Part of a product a source may write (P0-10 whitelist). There is deliberately no price and
 * no category: a reference source never writes them.
 */
public enum ProjectionPart {
    ATTRIBUTES,
    NAMES,
    BRAND,
    RESOURCES,
    RECALLS,
    LABELS,
    /** Writes nothing; cannot be combined with another part. */
    NONE
}
