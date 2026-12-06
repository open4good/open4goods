package org.open4goods.brand.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Category of a generic sourced fact ({@link XMeta}) stored on a company for
 * further enrichment and front-end exposure. A blank value reads as
 * {@link #FACT}; an unknown value reads as {@link #UNKNOWN} and the entry is
 * ignored when the company is loaded (see {@link Company#setXmetas}).
 */
public enum XMetaType {

    CERTIFICATION,
    CONTROVERSY,
    FACT,
    NEWS,
    /** Unknown type: the entry is ignored at load time. */
    UNKNOWN;

    @JsonValue
    public String jsonValue() {
        return name().toLowerCase();
    }

    @JsonCreator
    public static XMetaType fromValue(String value) {
        return LenientEnums.parse(XMetaType.class, value, FACT, UNKNOWN);
    }
}
