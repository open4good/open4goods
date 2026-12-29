package org.open4goods.services.brandsites.model;

/** Outcome of the reading of one product page (ADR 0028, section 4). */
public enum PageOutcome {
    /** The page holds a valid GTIN and the reference of its address: a product. */
    PRODUCT,
    /** The page answers 404 or 410. The values of an earlier reading are kept. */
    GONE,
    /** The category of the page is not kept. */
    OUT_OF_SCOPE,
    /** The page answers 200 without the proof (valid GTIN and reference of the address). */
    UNPROVEN
}
