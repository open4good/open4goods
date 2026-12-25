package org.open4goods.nudgerfrontapi.config.properties;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Control of the target of {@code /contrib/} redirects (GOU-5221): domains and merchant names known by Nudger that
 * neither the affiliation partners, {@code front.merchant-domains} nor {@code front.amazon-search-link} give.
 */
@ConfigurationProperties("front.affiliation-target")
public class AffiliationTargetProperties {

    /**
     * Whether a redirect towards an unknown domain is refused. Switched off, the redirect goes through and is only
     * logged.
     */
    private boolean enabled = true;

    /** Additional domains a redirect may reach, sub-domains included. */
    private List<String> allowedDomains = new ArrayList<>();

    /** Additional merchant names (datasource names) recorded with a click. */
    private List<String> merchants = new ArrayList<>();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public List<String> getAllowedDomains() {
        return allowedDomains;
    }

    public void setAllowedDomains(List<String> allowedDomains) {
        this.allowedDomains = allowedDomains;
    }

    public List<String> getMerchants() {
        return merchants;
    }

    public void setMerchants(List<String> merchants) {
        this.merchants = merchants;
    }
}
