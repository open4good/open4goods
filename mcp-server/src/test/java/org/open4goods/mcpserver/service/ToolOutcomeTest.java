package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.exception.InvalidInputException;
import org.open4goods.mcpserver.exception.NotFoundException;
import org.open4goods.mcpserver.exception.UnavailableException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The outcome follows the class of the tool's failure, never its text.
 */
class ToolOutcomeTest {

    @AfterEach
    void unbind() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void failureClassGivesTheOutcome() {
        assertThat(ToolOutcome.of(new InvalidInputException("GTIN invalide"))).isEqualTo(ToolOutcome.INPUT_ERROR);
        assertThat(ToolOutcome.of(new NotFoundException(NotFoundException.UNKNOWN_TO_FRONT_API)))
                .isEqualTo(ToolOutcome.INPUT_ERROR);
        assertThat(ToolOutcome.of(new UnavailableException(UnavailableException.UNAVAILABLE)))
                .isEqualTo(ToolOutcome.UNAVAILABLE);
        assertThat(ToolOutcome.of(new UnavailableException(UnavailableException.BUSY)))
                .isEqualTo(ToolOutcome.UNAVAILABLE);
        assertThat(ToolOutcome.of(new UnavailableException(UnavailableException.INTERNAL)))
                .isEqualTo(ToolOutcome.INTERNAL_ERROR);
        assertThat(ToolOutcome.of(new IllegalStateException("bug"))).isEqualTo(ToolOutcome.INTERNAL_ERROR);
    }

    @Test
    void failureIsCarriedByTheRequest() {
        ServletRequestAttributes attributes = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(attributes);
        assertThat(ToolOutcome.recordedFailure(attributes)).isNull();

        ToolOutcome.recordFailure(new UnavailableException(UnavailableException.BUSY));

        assertThat(ToolOutcome.recordedFailure(attributes)).isEqualTo(ToolOutcome.UNAVAILABLE);
    }

    @Test
    void theReturnOfTheToolIsCarriedByTheRequest() {
        ServletRequestAttributes attributes = new ServletRequestAttributes(new MockHttpServletRequest());
        RequestContextHolder.setRequestAttributes(attributes);
        assertThat(ToolOutcome.returned(attributes)).isFalse();

        ToolOutcome.recordReturn();

        assertThat(ToolOutcome.returned(attributes)).isTrue();
        assertThat(ToolOutcome.recordedFailure(attributes)).isNull();
        assertThat(ToolOutcome.returned(null)).isFalse();
    }

    @Test
    void outsideARequestNothingIsRecorded() {
        ToolOutcome.recordFailure(new InvalidInputException("x"));

        assertThat(ToolOutcome.recordedFailure(null)).isNull();
    }
}
