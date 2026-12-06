package org.open4goods.brand.model;

import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A sourced public commitment of a company (SBTi, CDP, CSRD, B Corp). It is
 * displayed as information only and never enters the ImpactScore.
 *
 * <p>An entry without {@link #url} or with an unknown {@link #type} is ignored
 * when the company is loaded (see {@link Company#setCommitments}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class CompanyCommitment {

    /** Kind of commitment. */
    private CommitmentType type = CommitmentType.UNKNOWN;
    /** Whether the company holds the commitment (yes / no); {@code null} when not stated. */
    private Boolean value;
    /** Optional short text, e.g. the published CDP grade {@code "A-"}. */
    private String detail;
    /** Mandatory source URL. */
    private String url;
    /** Date the source was read (ISO {@code yyyy-MM-dd}). */
    private String retrievedAt;
    /** Optional expiry date of the commitment (ISO {@code yyyy-MM-dd}). */
    private String validUntil;

    /**
     * @return true when the entry has a known type and a source URL
     */
    @JsonIgnore
    public boolean isUsable() {
        return type != CommitmentType.UNKNOWN && StringUtils.isNotBlank(url);
    }

    public CommitmentType getType() {
        return type;
    }

    public void setType(CommitmentType type) {
        this.type = type == null ? CommitmentType.UNKNOWN : type;
    }

    public Boolean getValue() {
        return value;
    }

    public void setValue(Boolean value) {
        this.value = value;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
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

    public String getValidUntil() {
        return validUntil;
    }

    public void setValidUntil(String validUntil) {
        this.validUntil = validUntil;
    }
}
