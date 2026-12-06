package org.open4goods.brand.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * How reliably a {@link ManufacturingSite} is tied to the products of a
 * category. Absent, blank or unknown values read as {@link #UNKNOWN}.
 */
public enum SiteConfidence {

    /** A factory of the group for this category. */
    GROUP_FACTORY,
    /** Only the country declared by the merchant is known. */
    MERCHANT_DECLARED_COUNTRY,
    /** Unknown confidence. */
    UNKNOWN;

    @JsonValue
    public String jsonValue() {
        return name().toLowerCase();
    }

    @JsonCreator
    public static SiteConfidence fromValue(String value) {
        return LenientEnums.parse(SiteConfidence.class, value, UNKNOWN, UNKNOWN);
    }
}
