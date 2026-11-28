package org.open4goods.nudgerfrontapi.dto.question;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Answer to a submission: the secret token of the tracking page.
 */
public record QuestionSubmitResponseDto(
        @Schema(description = "Tracking token (256 bits, url-safe). Secret: whoever holds it follows the request.")
        String trackingToken) {
}
