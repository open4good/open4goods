package org.open4goods.nudgerfrontapi.service.exception;

/**
 * Raised when the service login is called in an environment where it does not exist (GOU-4879).
 */
public class ServiceLoginDisabledException extends RuntimeException {

    public ServiceLoginDisabledException() {
        super("Service login is disabled");
    }
}
