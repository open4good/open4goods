package org.open4goods.brand.model;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Reviewed canonical brand definition and its known aliases.
 *
 * <p>{@code company-id} is the brand-wide owning company. The optional
 * {@code manufacturers} array overrides it for the verticals it lists (see
 * {@link BrandManufacturer}); when absent or empty, every vertical resolves to
 * {@code company-id}.
 *
 * <p>The optional {@code serviceBarometer} array lists the notes of this
 * commercial brand (not of its company) in the Fnac Darty Baromètre SAV, per
 * edition and product family (see {@link ServiceBarometerRating}).
 *
 * <p>The optional {@code newsQuery} is the GDELT query of the brand, read by
 * the press collector of the referential; the validated articles themselves
 * live in the company file (see {@link BrandNews}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class BrandReferentialEntry {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandReferentialEntry.class);

    private String canonicalName;
    private String normalizedName;
    private String companyName;

    @JsonProperty("company-id")
    private String companyId;

    @JsonProperty("official-domains")
    private List<String> officialDomains = new ArrayList<>();

    private String status = "reviewed";
    private List<String> synonyms = new ArrayList<>();
    private List<BrandSourceEvidence> sources = new ArrayList<>();
    private List<BrandManufacturer> manufacturers = new ArrayList<>();
    /** Baromètre SAV notes of the brand per edition and family; only the reliability note feeds {@code BRAND_RELIABILITY}. */
    private List<ServiceBarometerRating> serviceBarometer = new ArrayList<>();
    /** GDELT query of the brand for the press collector, {@code null} when not set. */
    private String newsQuery;

    public String getCanonicalName() {
        return canonicalName;
    }

    public void setCanonicalName(String canonicalName) {
        this.canonicalName = canonicalName;
    }

    public String getNormalizedName() {
        return normalizedName;
    }

    public void setNormalizedName(String normalizedName) {
        this.normalizedName = normalizedName;
    }

    public String getCompanyName() {
        return companyName;
    }

    public void setCompanyName(String companyName) {
        this.companyName = companyName;
    }

    public String getCompanyId() {
        return companyId;
    }

    public void setCompanyId(String companyId) {
        this.companyId = companyId;
    }

    public List<String> getOfficialDomains() {
        return officialDomains;
    }

    public void setOfficialDomains(List<String> officialDomains) {
        this.officialDomains = officialDomains != null ? officialDomains : new ArrayList<>();
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public List<String> getSynonyms() {
        return synonyms;
    }

    public void setSynonyms(List<String> synonyms) {
        this.synonyms = synonyms == null ? new ArrayList<>() : synonyms;
    }

    public List<BrandSourceEvidence> getSources() {
        return sources;
    }

    public void setSources(List<BrandSourceEvidence> sources) {
        this.sources = sources == null ? new ArrayList<>() : sources;
    }

    /**
     * @return category-scoped manufacturers overriding {@code company-id}, never
     *         {@code null}
     */
    public List<BrandManufacturer> getManufacturers() {
        return manufacturers;
    }

    public void setManufacturers(List<BrandManufacturer> manufacturers) {
        this.manufacturers = manufacturers == null ? new ArrayList<>() : manufacturers;
    }

    /**
     * @return Baromètre SAV notes of the brand, never {@code null}
     */
    public List<ServiceBarometerRating> getServiceBarometer() {
        return serviceBarometer;
    }

    /**
     * @param serviceBarometer notes read from the referential; entries without
     *        {@code url}, {@code edition} or {@code family} are dropped (see
     *        {@link ServiceBarometerRating#isUsable()})
     */
    public void setServiceBarometer(List<ServiceBarometerRating> serviceBarometer) {
        List<ServiceBarometerRating> kept = new ArrayList<>();
        if (serviceBarometer != null) {
            for (ServiceBarometerRating rating : serviceBarometer) {
                if (rating == null || !rating.isUsable()) {
                    LOGGER.warn("Ignoring Baromètre SAV entry of brand {}: missing url, edition or family",
                            canonicalName);
                    continue;
                }
                kept.add(rating);
            }
        }
        this.serviceBarometer = kept;
    }

    public String getNewsQuery() {
        return newsQuery;
    }

    public void setNewsQuery(String newsQuery) {
        this.newsQuery = newsQuery;
    }
}
