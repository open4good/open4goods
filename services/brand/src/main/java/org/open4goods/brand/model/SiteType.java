package org.open4goods.brand.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Nature of a manufacturing site referenced by a company. A blank value reads
 * as {@link #FACTORY}; an unknown value reads as {@link #UNKNOWN} and the site
 * is kept (its country stays meaningful).
 */
public enum SiteType {

    FACTORY,
    ASSEMBLY,
    HQ,
    /** Unknown nature. */
    UNKNOWN;

    @JsonValue
    public String jsonValue() {
        return name().toLowerCase();
    }

    @JsonCreator
    public static SiteType fromValue(String value) {
        return LenientEnums.parse(SiteType.class, value, FACTORY, UNKNOWN);
    }
}
