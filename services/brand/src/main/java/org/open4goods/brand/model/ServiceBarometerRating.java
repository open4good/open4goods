package org.open4goods.brand.model;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Notes of a commercial brand for one product family in one edition of the
 * Fnac Darty Baromètre SAV, as listed in the {@code serviceBarometer} array of
 * a {@link BrandReferentialEntry}.
 *
 * <pre>{@code
 * "serviceBarometer": [
 *   { "edition": "2026", "family": "lave-linge", "reliability": 160, "repairability": 142,
 *     "durability": 151, "url": "...", "retrievedAt": "2026-12-07" }
 * ]
 * }</pre>
 *
 * <p>The three notes are integers from {@value #MIN_NOTE} to {@value #MAX_NOTE},
 * kept separately and each optional: a missing note stays {@code null}, never
 * {@code 0}. A note outside the bounds or not an integer is dropped alone, with
 * a warning. An entry without {@code url}, {@code edition} or {@code family} is
 * ignored when the brand is loaded (see
 * {@link BrandReferentialEntry#setServiceBarometer}).
 *
 * <p>Only the reliability note is read by the api, for the {@code BRAND_RELIABILITY}
 * criterion (GOU-4405); repairability and durability are display only.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ServiceBarometerRating {

    private static final Logger LOGGER = LoggerFactory.getLogger(ServiceBarometerRating.class);

    /** Lowest note of the barometer. */
    public static final int MIN_NOTE = 0;
    /** Highest note of the barometer. */
    public static final int MAX_NOTE = 200;

    /** Edition id, matching {@link ServiceBarometerEdition#getEdition()} (e.g. {@code "2026"}). */
    private String edition;
    /** Product family id, matching {@link ServiceBarometerFamily#getFamily()} of the edition. */
    private String family;
    /** Reliability note, {@code null} when not published. */
    private Integer reliability;
    /** Repairability note, {@code null} when not published. */
    private Integer repairability;
    /** Durability note, {@code null} when not published. */
    private Integer durability;
    /** Mandatory source URL. */
    private String url;
    /** Date the source was read (ISO {@code yyyy-MM-dd}). */
    private String retrievedAt;

    /**
     * @return true when the entry has an edition, a family and a source URL
     */
    @JsonIgnore
    public boolean isUsable() {
        return StringUtils.isNoneBlank(edition, family, url);
    }

    public String getEdition() {
        return edition;
    }

    public void setEdition(String edition) {
        this.edition = edition;
    }

    public String getFamily() {
        return family;
    }

    public void setFamily(String family) {
        this.family = family;
    }

    public Integer getReliability() {
        return reliability;
    }

    /**
     * @param reliability raw JSON value; kept only when it is an integer within the bounds
     */
    public void setReliability(Object reliability) {
        this.reliability = note("reliability", reliability);
    }

    public Integer getRepairability() {
        return repairability;
    }

    /**
     * @param repairability raw JSON value; kept only when it is an integer within the bounds
     */
    public void setRepairability(Object repairability) {
        this.repairability = note("repairability", repairability);
    }

    public Integer getDurability() {
        return durability;
    }

    /**
     * @param durability raw JSON value; kept only when it is an integer within the bounds
     */
    public void setDurability(Object durability) {
        this.durability = note("durability", durability);
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getRetrievedAt() {
        return retrievedAt;
    }

    public void setRetrievedAt(String retrievedAt) {
        this.retrievedAt = retrievedAt;
    }

    /**
     * Reads a note leniently: a value that is not an integer from
     * {@value #MIN_NOTE} to {@value #MAX_NOTE} is dropped with a warning rather
     * than failing the referential load.
     */
    private Integer note(String name, Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue())
                && number.doubleValue() >= MIN_NOTE && number.doubleValue() <= MAX_NOTE) {
            return number.intValue();
        }
        LOGGER.warn("Ignoring Baromètre SAV {} note '{}' (edition {}, family {}): not an integer from {} to {}",
                name, value, edition, family, MIN_NOTE, MAX_NOTE);
        return null;
    }
}
