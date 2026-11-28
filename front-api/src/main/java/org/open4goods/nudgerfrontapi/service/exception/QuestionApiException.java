package org.open4goods.nudgerfrontapi.service.exception;

import org.springframework.http.HttpStatus;

/**
 * Error of the visitor questions endpoints, mapped to an RFC 9457 problem by the dedicated advice. The message
 * must never contain text typed by a visitor.
 */
public class QuestionApiException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final HttpStatus status;

    /**
     * @param status HTTP status answered
     * @param message safe, generic explanation
     */
    public QuestionApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    /** @return HTTP status answered */
    public HttpStatus getStatus() {
        return status;
    }
}
