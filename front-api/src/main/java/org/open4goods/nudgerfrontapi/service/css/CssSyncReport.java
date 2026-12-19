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
 */
public record CssSyncReport(long examined, long inserted, long renewed, long deleted, long unchanged, long expired,
        Map<String, Long> rejected, boolean capped, boolean aborted, String failure) {

    /** A run that ended, failed or not by its own rules, without an unexpected failure. */
    public CssSyncReport(long examined, long inserted, long renewed, long deleted, long unchanged, long expired,
            Map<String, Long> rejected, boolean capped, boolean aborted) {
        this(examined, inserted, renewed, deleted, unchanged, expired, rejected, capped, aborted, null);
    }

    /** @return the total number of rejected products */
    public long rejectedCount() {
        return rejected.values().stream().mapToLong(Long::longValue).sum();
    }
}
