package org.open4goods.brand.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One edition of the Fnac Darty Baromètre SAV, as listed in the
 * {@code serviceBarometerEditions} array of the {@link BrandReferential}.
 *
 * <pre>{@code
 * "serviceBarometerEditions": [
 *   { "edition": "2026", "number": 9, "period": "...", "publishedAt": "2026-...", "url": "...",
 *     "methodologyUrl": "...", "publisherBrands": ["PROLINE"],
 *     "families": [ { "family": "lave-linge", "verticalIds": ["washing-machine"],
 *                     "routing": { "attribute": "LOADING_TYPE", "values": ["FRONT"] } } ] }
 * ]
 * }</pre>
 *
 * <p>A family without a {@code family} id is ignored with a warning.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ServiceBarometerEdition {

    private static final Logger LOGGER = LoggerFactory.getLogger(ServiceBarometerEdition.class);

    /** Edition id, referenced by {@link ServiceBarometerRating#getEdition()} (e.g. {@code "2026"}). */
    private String edition;
    /** Ordinal number of the edition (e.g. {@code 9}). */
    private Integer number;
    /** Period covered by the edition, as written by the publisher. */
    private String period;
    /** Publication date (ISO {@code yyyy-MM-dd}). */
    private String publishedAt;
    /** Public URL of the edition. */
    private String url;
    /** Public URL of the methodology. */
    private String methodologyUrl;
    /**
     * Brands of the distributor that publishes the barometer (e.g. Darty's
     * {@code PROLINE}), shown with that mention.
     */
    private List<String> publisherBrands = new ArrayList<>();
    /** Families of the edition and their verticals. */
    private List<ServiceBarometerFamily> families = new ArrayList<>();

    /**
     * @param familyId a family id, case-insensitive
     * @return the family of this edition, empty when unknown
     */
    public Optional<ServiceBarometerFamily> family(String familyId) {
        if (StringUtils.isBlank(familyId)) {
            return Optional.empty();
        }
        return families.stream().filter(family -> familyId.trim().equalsIgnoreCase(family.getFamily().trim()))
                .findFirst();
    }

    public String getEdition() {
        return edition;
    }

    public void setEdition(String edition) {
        this.edition = edition;
    }

    public Integer getNumber() {
        return number;
    }

    public void setNumber(Integer number) {
        this.number = number;
    }

    public String getPeriod() {
        return period;
    }

    public void setPeriod(String period) {
        this.period = period;
    }

    public String getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(String publishedAt) {
        this.publishedAt = publishedAt;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getMethodologyUrl() {
        return methodologyUrl;
    }

    public void setMethodologyUrl(String methodologyUrl) {
        this.methodologyUrl = methodologyUrl;
    }

    public List<String> getPublisherBrands() {
        return publisherBrands;
    }

    public void setPublisherBrands(List<String> publisherBrands) {
        this.publisherBrands = publisherBrands == null ? new ArrayList<>() : publisherBrands;
    }

    public List<ServiceBarometerFamily> getFamilies() {
        return families;
    }

    /**
     * @param families families read from the referential; entries without a
     *        {@code family} id are dropped
     */
    public void setFamilies(List<ServiceBarometerFamily> families) {
        List<ServiceBarometerFamily> kept = new ArrayList<>();
        if (families != null) {
            for (ServiceBarometerFamily family : families) {
                if (family == null || StringUtils.isBlank(family.getFamily())) {
                    LOGGER.warn("Ignoring Baromètre SAV family without id in edition {}", edition);
                    continue;
                }
                kept.add(family);
            }
        }
        this.families = kept;
    }
}
