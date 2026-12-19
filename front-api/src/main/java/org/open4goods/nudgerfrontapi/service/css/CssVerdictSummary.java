package org.open4goods.nudgerfrontapi.service.css;

import java.util.List;

/**
 * Totals of one read of the verdict of Google (GOU-4496), kept in {@code verdict/summary.json}: no GTIN, the line per
 * GTIN stays in the NDJSON file of the day.
 *
 * @param readAt           end of the read (ISO instant)
 * @param failure          short cause of a failed read (for instance {@code PERMISSION_DENIED}), null when it succeeded;
 *                         the figures of a failed read are empty, never to be shown as zeros
 * @param country          country of the totals
 * @param products         products Google holds
 * @param approved         products approved in {@code country} by every destination that names it
 * @param pending          products pending in {@code country} for a destination, none refusing it
 * @param disapproved      products refused in {@code country} by at least one destination
 * @param noStatus         products whose status does not name {@code country}
 * @param withIssues       products with at least one issue applying to {@code country}
 * @param destinations     distinct {@code destination} values read (not documented by Google)
 * @param issues           the 20 most frequent issues applying to {@code country}, in products
 * @param quotas           quota groups of the account
 */
public record CssVerdictSummary(String readAt, String failure, String country, long products, long approved,
        long pending, long disapproved, long noStatus, long withIssues, List<String> destinations, List<Issue> issues,
        List<Quota> quotas) {

    /**
     * @param code        issue code
     * @param attribute   attribute concerned, empty when none
     * @param servability {@code disapproved}, {@code demoted}...
     * @param products    products with this issue
     */
    public record Issue(String code, String attribute, String servability, long products) {
    }

    /**
     * @param name        last segment of the quota group name
     * @param usage       calls of the day
     * @param limit       calls allowed a day
     * @param minuteLimit calls allowed a minute
     */
    public record Quota(String name, long usage, long limit, long minuteLimit) {
    }

    static CssVerdictSummary failed(String readAt, String failure, String country) {
        return new CssVerdictSummary(readAt, failure, country, 0, 0, 0, 0, 0, 0, List.of(), List.of(), List.of());
    }
}
