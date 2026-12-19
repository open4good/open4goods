package org.open4goods.nudgerfrontapi.service.css;

import java.util.Map;

/**
 * Result of one synchronisation run (GOU-2081).
 *
 * @param examined   products evaluated
 * @param inserted   inserts sent for a new or modified product
 * @param renewed    inserts sent again before the expiration of an unchanged product
 * @param deleted    deletes sent
 * @param unchanged  eligible products left alone (unchanged and far from expiration)
 * @param expired    known inputs whose expiration had passed at the start of the run
 * @param rejected   products whose call failed, by reason (a quota refusal then accepted on a new try does not count)
 * @param capped     true when the run stopped on {@code max-products-per-run}
 * @param aborted    true when the run stopped before its end: too many consecutive failures, access refused by Google
 *                   or shutdown of front-api, or failure
 * @param failure    short cause of a run that failed (exception class or refusal of Google, GOU-4496), null when it
 *                   ended; such a run is {@code aborted}, its counters are the ones reached before the failure
 * @param productErrors   products skipped on an error of their evaluation or mapping (GOU-4569); the run went on
 * @param verticalErrors  verticals skipped on an error of their read (GOU-4569); the next ones were treated
 * @param deletesWithheld deletes not sent because a guard refused them ({@code deleteGuard}): the products stay in
 *                        the state, are not renewed and expire at Google by themselves
 * @param deleteGuard     guard that withheld the deletes of the run ({@link #GUARD_NO_PARTNERS},
 *                        {@link #GUARD_TOO_MANY_DELETES}), null when none did
 */
public record CssSyncReport(long examined, long inserted, long renewed, long deleted, long unchanged, long expired,
        Map<String, Long> rejected, boolean capped, boolean aborted, String failure, long productErrors,
        long verticalErrors, long deletesWithheld, String deleteGuard) {

    /** No delete: the affiliation partners are not loaded, so the merchant domains of their portals are unknown. */
    public static final String GUARD_NO_PARTNERS = "NO_PARTNERS";

    /** No delete: more than {@code front.css.sync.max-delete-ratio} of the held products would be deleted. */
    public static final String GUARD_TOO_MANY_DELETES = "TOO_MANY_DELETES";

    /** A run without product or vertical error and without withheld delete. */
    public CssSyncReport(long examined, long inserted, long renewed, long deleted, long unchanged, long expired,
            Map<String, Long> rejected, boolean capped, boolean aborted, String failure) {
        this(examined, inserted, renewed, deleted, unchanged, expired, rejected, capped, aborted, failure, 0, 0, 0,
                null);
    }

    /** A run that ended, failed or not by its own rules, without an unexpected failure. */
    public CssSyncReport(long examined, long inserted, long renewed, long deleted, long unchanged, long expired,
            Map<String, Long> rejected, boolean capped, boolean aborted) {
        this(examined, inserted, renewed, deleted, unchanged, expired, rejected, capped, aborted, null);
    }

    /** @return the products and verticals skipped on an error */
    public long errorCount() {
        return productErrors + verticalErrors;
    }

    /** @return the total number of rejected products */
    public long rejectedCount() {
        return rejected.values().stream().mapToLong(Long::longValue).sum();
    }
}
