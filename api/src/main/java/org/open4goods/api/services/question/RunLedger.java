package org.open4goods.api.services.question;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Persistent count of the runs paid for, the basis of the daily caps and the monthly budget (ADR 0023, section 2).
 * A run is booked when it is submitted, at an estimated cost, and the cost is corrected once the CLI reports it.
 */
public interface RunLedger {

    /**
     * Books a run at submission.
     *
     * @param runType       {@code grill} or {@code article}
     * @param requestId     id of the question request
     * @param runId         runner run id
     * @param attempt       attempt number of the request this run belongs to
     * @param estimatedCost cost booked until the real one is known
     * @param atMs          epoch milliseconds
     */
    void book(String runType, String requestId, String runId, int attempt, BigDecimal estimatedCost, long atMs);

    /**
     * @param requestId id of the question request
     * @param attempt   attempt number
     * @return the run already booked for that request and attempt, so that it is resumed and never submitted twice
     */
    Optional<String> findRun(String requestId, int attempt);

    /**
     * Replaces the estimated cost of a run by the one the CLI reported.
     *
     * @param runId runner run id
     * @param cost  reported cost
     */
    void correctCost(String runId, BigDecimal cost);

    /**
     * @param runType {@code grill} or {@code article}
     * @param sinceMs epoch milliseconds
     * @return runs of that type booked since the instant
     */
    long countSince(String runType, long sinceMs);

    /**
     * @param sinceMs epoch milliseconds
     * @return cost booked since the instant, all run types
     */
    BigDecimal spentSince(long sinceMs);
}
