package org.open4goods.brand.model;

import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A single sourcing reference backing a fact stored in the company referential.
 * Every enriched datum (manufacturing site, score, x-meta) must carry at least
 * one of these so the information remains auditable.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SourcedReference {

    private String url;
    private String label;
    private String retrievedAt;
    /** Licence of the source, short text such as {@code CC0-1.0} or {@code Licence Ouverte 2.0}; optional. */
    private String license;
    /** Page of the licence, optional. */
    private String licenseUrl;

    public SourcedReference() {
    }

    public SourcedReference(String url, String label, String retrievedAt) {
        this.url = url;
        this.label = label;
        this.retrievedAt = retrievedAt;
    }

    /**
     * @return true when the source has both an {@link #url} and a {@link #license},
     *         the minimum for a fact displayed with its source
     */
    @JsonIgnore
    public boolean isLicensed() {
        return StringUtils.isNotBlank(url) && StringUtils.isNotBlank(license);
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getRetrievedAt() {
        return retrievedAt;
    }

    public void setRetrievedAt(String retrievedAt) {
        this.retrievedAt = retrievedAt;
    }

    public String getLicense() {
        return license;
    }

    public void setLicense(String license) {
        this.license = license;
    }

    public String getLicenseUrl() {
        return licenseUrl;
    }

    public void setLicenseUrl(String licenseUrl) {
        this.licenseUrl = licenseUrl;
    }
}
