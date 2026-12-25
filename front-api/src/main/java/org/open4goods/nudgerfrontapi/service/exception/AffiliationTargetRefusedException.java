package org.open4goods.nudgerfrontapi.service.exception;

/**
 * Exception thrown when the target of an affiliation token is not a domain known by Nudger (GOU-5221). It gives the
 * same {@code 400} as any invalid token; it is not logged one by one, {@code AffiliationTargetService} logs the
 * refusals once per minute.
 */
public class AffiliationTargetRefusedException extends InvalidAffiliationTokenException {

    /**
     * Create the exception. The message holds neither the token nor the target.
     */
    public AffiliationTargetRefusedException() {
        super("Affiliation target is not allowed.");
    }
}
