package org.open4goods.nudgerfrontapi.config.properties;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Brand pages (GOU-3433, lot 1): feature flag of the {@code /brands} endpoints and settings of the brand score per
 * vertical computed by {@link org.open4goods.nudgerfrontapi.service.BrandScoreService}. The feature is disabled by
 * default: both endpoints answer 404 until {@link #enabled} is {@code true} (beta first, through
 * {@code open4goods-config}; production on Goulven's decision).
 */
@ConfigurationProperties(prefix = "front.brands")
public class BrandsProperties {

    /** Feature flag of the {@code /brands} endpoints, {@code false} by default. */
    private boolean enabled = false;

    /**
     * How long the brand scores of a vertical are reused before the next Elasticsearch aggregation. The ImpactScore
     * only changes with the batch: a few hours are enough.
     */
    private Duration scoreCacheTtl = Duration.ofHours(6);

    /**
     * Interval between two refreshes of the brand scores of the enabled verticals while {@link #enabled} is on, off the
     * request threads (GOU-4661). Kept below {@link #scoreCacheTtl} so that the product page link, which reads the
     * cache only, keeps its scores. Read by {@code @Scheduled} as {@code front.brands.score-refresh-interval}.
     */
    private Duration scoreRefreshInterval = Duration.ofHours(2);

    /**
     * Number of most recent product recalls listed by {@code GET /brands/{slug}}; the total is always given. A negative
     * value reads as 0.
     */
    private int maxRecalls = 20;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Duration getScoreCacheTtl() {
        return scoreCacheTtl;
    }

    public void setScoreCacheTtl(Duration scoreCacheTtl) {
        this.scoreCacheTtl = scoreCacheTtl;
    }

    public Duration getScoreRefreshInterval() {
        return scoreRefreshInterval;
    }

    public void setScoreRefreshInterval(Duration scoreRefreshInterval) {
        this.scoreRefreshInterval = scoreRefreshInterval;
    }

    public int getMaxRecalls() {
        return maxRecalls;
    }

    public void setMaxRecalls(int maxRecalls) {
        this.maxRecalls = maxRecalls;
    }
}
