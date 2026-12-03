package org.open4goods.nudgerfrontapi.config.properties;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Brand pages (GOU-3433, lot 1): settings of the brand score per vertical computed by
 * {@link org.open4goods.nudgerfrontapi.service.BrandScoreService}.
 */
@ConfigurationProperties(prefix = "front.brands")
public class BrandsProperties {

    /**
     * How long the brand scores of a vertical are reused before the next Elasticsearch aggregation. The ImpactScore
     * only changes with the batch: a few hours are enough.
     */
    private Duration scoreCacheTtl = Duration.ofHours(6);

    public Duration getScoreCacheTtl() {
        return scoreCacheTtl;
    }

    public void setScoreCacheTtl(Duration scoreCacheTtl) {
        this.scoreCacheTtl = scoreCacheTtl;
    }
}
