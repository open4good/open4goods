package org.open4goods.nudgerfrontapi.config.properties;

import org.open4goods.model.localization.Edition;
import org.open4goods.model.product.ProductIndexRule;

/**
 * Settings of one edition of the site, under {@code front.editions.<tag>} (ADR 0025, sections 6 to 8).
 * <p>
 * A missing value keeps the safe default of the ADR: the default edition is live with the D2 rule, any other edition is
 * {@code noindex} with the strict rule. An edition opens to indexing in the environment configuration, never in the
 * repository.
 * </p>
 */
public class EditionProperties {

    /** Whether the edition may be indexed. */
    public enum Status {
        /** Served, never indexable, and target of no hreflang. */
        NOINDEX,
        /** Indexable page by page. */
        LIVE
    }

    /** Absolute URL of the edition's site, without path. Without it, no hreflang points to the edition. */
    private String baseUrl;

    /** Indexing status, {@code live} by default for the default edition and {@code noindex} for the others. */
    private Status status;

    /** Rule of the product pages, {@code offer-or-score} by default for the default edition, else {@code offer-and-score}. */
    private ProductIndexRule indexRule;

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public Status getStatus() {
        return status;
    }

    public void setStatus(Status status) {
        this.status = status;
    }

    public ProductIndexRule getIndexRule() {
        return indexRule;
    }

    public void setIndexRule(ProductIndexRule indexRule) {
        this.indexRule = indexRule;
    }

    /**
     * @param edition edition these settings belong to
     * @return {@code true} when its pages may be indexed
     */
    public boolean isLive(Edition edition) {
        return status == null ? edition == Edition.DEFAULT : status == Status.LIVE;
    }

    /**
     * @param edition edition these settings belong to
     * @return the rule of its product pages, never {@code null}
     */
    public ProductIndexRule indexRule(Edition edition) {
        return indexRule == null ? ProductIndexRule.defaultFor(edition) : indexRule;
    }
}
