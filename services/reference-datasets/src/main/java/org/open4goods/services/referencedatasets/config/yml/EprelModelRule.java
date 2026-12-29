package org.open4goods.services.referencedatasets.config.yml;

/**
 * Exact EPREL model rule of one vertical of a source, bound from
 * {@code reference-datasets.<id>.eprel-model.<vertical>.*} (GOU-5621). The records of that vertical are not matched by
 * {@link ReferenceSourceProperties#getMatch()}: each product of the vertical takes the record whose model equals the
 * EPREL model identifier of the product. A product whose model no record names, nor a name near it, takes the
 * absence record of the provider when EPREL placed it on the market in {@link #getAbsentFromYear()} or after.
 */
public class EprelModelRule {

    /**
     * First year of EPREL placement on the market from which an absent product takes the absence record of the
     * provider; {@code null}, the default, never writes an absence.
     */
    private Integer absentFromYear;

    public Integer getAbsentFromYear() {
        return absentFromYear;
    }

    public void setAbsentFromYear(Integer absentFromYear) {
        this.absentFromYear = absentFromYear;
    }
}
