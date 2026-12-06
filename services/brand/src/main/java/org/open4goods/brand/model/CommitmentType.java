package org.open4goods.brand.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Kind of a public climate or sustainability commitment of a company
 * ({@link CompanyCommitment}). Absent, blank or unknown values read as
 * {@link #UNKNOWN}; such entries are ignored when a company is loaded.
 */
public enum CommitmentType {

    /** Targets validated by the Science Based Targets initiative. */
    SBTI_VALIDATED,
    /** Score published by CDP. */
    CDP_SCORE,
    /** Sustainability report under the EU Corporate Sustainability Reporting Directive. */
    CSRD_REPORT,
    /** B Corp certification. */
    BCORP,
    /** Absent or unknown type: the entry is ignored at load time. */
    UNKNOWN;

    @JsonValue
    public String jsonValue() {
        return name().toLowerCase();
    }

    @JsonCreator
    public static CommitmentType fromValue(String value) {
        return LenientEnums.parse(CommitmentType.class, value, UNKNOWN, UNKNOWN);
    }
}
