package org.open4goods.nudgerfrontapi.dto.question;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What the visitor sees on the tracking page. Never carries the private question, the email, the IP hash, the run
 * or the lease.
 */
public record QuestionTrackingDto(
        @Schema(description = "Workflow status.",
                allowableValues = {"submitted", "grill_ready", "grill_answered", "generating", "awaiting_review",
                        "published", "rejected", "expired", "failed"})
        String status,
        @Schema(description = "Public reformulation of the question, once known.", nullable = true)
        String reformulation,
        @Schema(description = "Grill to answer, present when the status is grill_ready.", nullable = true)
        List<GrillQuestionDto> grill,
        @Schema(description = "Vertical of the published page, present when the status is published.", nullable = true)
        String verticalId,
        @Schema(description = "Slug of the published page, present when the status is published.", nullable = true)
        String slug,
        @Schema(description = "Reason of the refusal, present when the status is rejected.", nullable = true)
        String rejectionReason,
        @Schema(description = "True when the request waits in the queue because of a high demand. The cause stays private.")
        boolean queued) {
}
