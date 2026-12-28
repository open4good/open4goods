package org.open4goods.api.controller.api;

import org.open4goods.api.services.BatchAlreadyRunningException;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Global exception handler for the API module.
 * Maps specific exceptions to standardized RFC 9457 Problem Detail responses.
 */
@RestControllerAdvice
public class ApiExceptionHandler
{

    /**
     * Handles {@link ResourceNotFoundException} and returns a 404 Not Found response.
     *
     * @param ex the exception to handle
     * @return the RFC 9457 problem detail representation
     */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handleResourceNotFoundException(ResourceNotFoundException ex)
    {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        problemDetail.setTitle("Resource Not Found");
        return problemDetail;
    }

    /**
     * Handles {@link BatchAlreadyRunningException} and returns a 409 Conflict response naming the batch in progress.
     *
     * @param ex the exception to handle
     * @return the RFC 9457 problem detail representation
     */
    @ExceptionHandler(BatchAlreadyRunningException.class)
    public ProblemDetail handleBatchAlreadyRunningException(BatchAlreadyRunningException ex)
    {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
        problemDetail.setTitle("Batch Already Running");
        return problemDetail;
    }
}
