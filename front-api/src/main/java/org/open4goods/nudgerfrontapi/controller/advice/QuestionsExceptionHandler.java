package org.open4goods.nudgerfrontapi.controller.advice;

import org.open4goods.nudgerfrontapi.controller.api.QuestionsController;
import org.open4goods.nudgerfrontapi.controller.api.QuestionsEditorController;
import org.open4goods.nudgerfrontapi.service.exception.QuestionApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import jakarta.validation.ConstraintViolationException;

/**
 * RFC 9457 mapping for the visitor questions endpoints. Takes precedence over {@link GlobalExceptionHandler} and
 * deliberately logs neither exception messages nor payloads: they can echo the text typed by a visitor.
 */
@RestControllerAdvice(assignableTypes = { QuestionsController.class, QuestionsEditorController.class })
@Order(Ordered.HIGHEST_PRECEDENCE)
public class QuestionsExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(QuestionsExceptionHandler.class);

    @ExceptionHandler(QuestionApiException.class)
    public ProblemDetail handleQuestionApi(QuestionApiException ex) {
        ProblemDetail pd = ProblemDetail.forStatus(ex.getStatus());
        pd.setTitle(ex.getStatus().getReasonPhrase());
        pd.setDetail(ex.getMessage());
        return pd;
    }

    @ExceptionHandler({ MethodArgumentNotValidException.class, ConstraintViolationException.class,
            HttpMessageNotReadableException.class })
    public ProblemDetail handleInvalid(Exception ex) {
        LOGGER.warn("Invalid questions request: {}", ex.getClass().getSimpleName());
        ProblemDetail pd = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        pd.setTitle("Bad Request");
        pd.setDetail("Invalid request");
        return pd;
    }
}
