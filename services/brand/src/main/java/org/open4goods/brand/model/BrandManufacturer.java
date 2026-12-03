package org.open4goods.brand.model;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Category-scoped manufacturer of a brand, as declared in the
 * {@code manufacturers} array of a {@link BrandReferentialEntry}.
 *
 * <p>A brand is not always built by its owning company: Philips TVs are made by
 * TP Vision while Philips shavers are made by Philips. Each entry maps a set of
 * open4goods vertical ids to the {@code company-id} of the real manufacturer for
 * those verticals, backed by at least one source.
 *
 * <pre>{@code
 * "manufacturers": [
 *   { "categories": ["tv"], "company-id": "tp-vision",
 *     "sources": [{ "url": "...", "label": "...", "retrievedAt": "2026-12-03" }] }
 * ]
 * }</pre>
 *
 * <p>Unlike {@link ManufacturingSite}, an entry with no category applies to no
 * vertical: the brand-wide manufacturer stays the entry's {@code company-id}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class BrandManufacturer {

    private List<String> categories = new ArrayList<>();

    @JsonProperty("company-id")
    private String companyId;

    private List<SourcedReference> sources = new ArrayList<>();

    /**
     * @param verticalId an open4goods vertical id
     * @return true when this entry explicitly lists the given vertical
     */
    public boolean appliesTo(String verticalId) {
        return verticalId != null && categories.contains(verticalId);
    }

    public List<String> getCategories() {
        return categories;
    }

    public void setCategories(List<String> categories) {
        this.categories = categories == null ? new ArrayList<>() : categories;
    }

    public String getCompanyId() {
        return companyId;
    }

    public void setCompanyId(String companyId) {
        this.companyId = companyId;
    }

    public List<SourcedReference> getSources() {
        return sources;
    }

    public void setSources(List<SourcedReference> sources) {
        this.sources = sources == null ? new ArrayList<>() : sources;
    }
}
