package org.open4goods.brand.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Human validation of a {@link BrandNews} article: who checked it, when, and
 * the Paperclip answer that records it.
 *
 * <pre>{@code
 * "review": { "by": "goulven", "at": "2026-12-22T10:15:00Z", "ref": "GOU-4481/3f0c...-..." }
 * }</pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class BrandNewsReview {

    /** Fixed identifier of the reviewer ({@code "goulven"}), never an e-mail or a user id. */
    private String by;
    /** ISO 8601 date-time with offset of the validation, on or after {@link BrandNews#getSeenAt()}. */
    private String at;
    /** {@code GOU-<n>/<interactionId>}: the Paperclip issue and the answered interaction, never a URL. */
    private String ref;

    public String getBy() {
        return by;
    }

    public void setBy(String by) {
        this.by = by;
    }

    public String getAt() {
        return at;
    }

    public void setAt(String at) {
        this.at = at;
    }

    public String getRef() {
        return ref;
    }

    public void setRef(String ref) {
        this.ref = ref;
    }
}
