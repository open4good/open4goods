package org.open4goods.ui.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * IndexNow notifications of the product pages ({@code indexnow.*}, GOU-5591). See
 * {@code docs/operations/indexnow-product-pages.md}.
 */
@ConfigurationProperties(prefix = "indexnow")
public class IndexNowProperties {

    /**
     * Whether the product pages that changed, entered or left the sitemap are sent to IndexNow after each generation.
     * Even when true, nothing is sent for an edition whose base URL is not https://nudger.fr.
     */
    private boolean enabled = false;

    /**
     * Largest number of URLs to send after a generation, the URLs pending from previous ones included. Above it
     * nothing is sent, the URLs stay pending and an ERROR is logged.
     */
    private int maxUrls = 5000;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxUrls() {
        return maxUrls;
    }

    public void setMaxUrls(int maxUrls) {
        this.maxUrls = maxUrls;
    }
}
