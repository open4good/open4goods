package org.open4goods.brand.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Versioned brand referential containing reviewed brand mappings and review
 * suggestions.
 *
 * <p>The optional {@code serviceBarometerEditions} array describes the editions
 * of the Fnac Darty Baromètre SAV referenced by the brands' notes, with their
 * family → vertical table (see {@link ServiceBarometerEdition}).
 */
public class BrandReferential {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandReferential.class);

    private int version = 3;
    private String updatedAt;
    private String companyNameSource;
    private List<BrandReferentialEntry> brands = new ArrayList<>();
    private List<BrandSuggestion> suggestions = new ArrayList<>();
    /** Baromètre SAV editions; display data only, never part of the ImpactScore. */
    private List<ServiceBarometerEdition> serviceBarometerEditions = new ArrayList<>();

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }

    public String getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(String updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getCompanyNameSource() {
        return companyNameSource;
    }

    public void setCompanyNameSource(String companyNameSource) {
        this.companyNameSource = companyNameSource;
    }

    public List<BrandReferentialEntry> getBrands() {
        return brands;
    }

    public void setBrands(List<BrandReferentialEntry> brands) {
        this.brands = brands == null ? new ArrayList<>() : brands;
    }

    public List<BrandSuggestion> getSuggestions() {
        return suggestions;
    }

    public void setSuggestions(List<BrandSuggestion> suggestions) {
        this.suggestions = suggestions == null ? new ArrayList<>() : suggestions;
    }

    /**
     * @param edition an edition id, e.g. {@code "2026"}
     * @return the Baromètre SAV edition, empty when unknown
     */
    public Optional<ServiceBarometerEdition> serviceBarometerEdition(String edition) {
        if (StringUtils.isBlank(edition)) {
            return Optional.empty();
        }
        return serviceBarometerEditions.stream()
                .filter(candidate -> edition.trim().equals(candidate.getEdition().trim()))
                .findFirst();
    }

    /**
     * @return Baromètre SAV editions, never {@code null}
     */
    public List<ServiceBarometerEdition> getServiceBarometerEditions() {
        return serviceBarometerEditions;
    }

    /**
     * @param serviceBarometerEditions editions read from the referential;
     *        entries without an {@code edition} id are dropped
     */
    public void setServiceBarometerEditions(List<ServiceBarometerEdition> serviceBarometerEditions) {
        List<ServiceBarometerEdition> kept = new ArrayList<>();
        if (serviceBarometerEditions != null) {
            for (ServiceBarometerEdition edition : serviceBarometerEditions) {
                if (edition == null || StringUtils.isBlank(edition.getEdition())) {
                    LOGGER.warn("Ignoring Baromètre SAV edition without id");
                    continue;
                }
                kept.add(edition);
            }
        }
        this.serviceBarometerEditions = kept;
    }
}
