package org.open4goods.nudgerfrontapi.service.exception;

/**
 * Raised when the token of the service login is missing or wrong (GOU-4879).
 */
public class ServiceTokenRejectedException extends RuntimeException {

    /**
     * @param reason log-safe reason, never the presented value nor the configured fingerprint
     */
    public ServiceTokenRejectedException(String reason) {
        super(reason);
    }
}
