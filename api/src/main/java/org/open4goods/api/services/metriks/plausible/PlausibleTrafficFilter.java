package org.open4goods.api.services.metriks.plausible;

import java.util.List;

/**
 * The only definition of the traffic counted by Metriks (GOU-5230): the visits of {@code nudger.fr} without the robot.
 * {@link PlausibleStatsClient} sends it as the {@code filters} of its reads; nothing is removed from Plausible.
 * <p>
 * The robot is a visit without source, in Chrome on Windows or Linux, from a country outside {@link #HOME_COUNTRIES}
 * (or unknown). It is a bound: a real visitor matching all four criteria is excluded too.
 * <p>
 * Documented in {@code frontend/docs/analytics-events.md} ("Trafic hors robot"): keep both in line.
 */
final class PlausibleTrafficFilter {

    private static final String HOSTNAME = "nudger.fr";
    /**
     * Names Plausible gives to these systems: Linux is {@code GNU/Linux}, or the distribution when the user agent
     * names it. The match is exact and case sensitive.
     */
    private static final List<String> SYSTEMS = List.of("Windows", "GNU/Linux", "Ubuntu");
    private static final List<String> HOME_COUNTRIES = List.of("FR", "BE", "CH", "LU", "CA", "MC");

    private static final List<Object> ROBOT = List.of("and", List.of(
            List.of("is", "visit:source", List.of("Direct / None")),
            List.of("is", "visit:browser", List.of("Chrome")),
            List.of("is", "visit:os", SYSTEMS),
            List.of("is_not", "visit:country", HOME_COUNTRIES)));

    /** {@code filters} of a Stats API v2 query; {@code event:hostname} is only accepted at the top level. */
    static final List<Object> FILTERS = List.of(
            List.of("is", "event:hostname", List.of(HOSTNAME)),
            List.of("not", ROBOT));

    private PlausibleTrafficFilter() {
    }
}
