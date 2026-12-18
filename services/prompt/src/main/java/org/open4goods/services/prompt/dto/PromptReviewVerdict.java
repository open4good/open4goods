package org.open4goods.services.prompt.dto;

import java.util.List;

/**
 * Verdict expected from the reviewer of a prompt (GOU-4398). {@code corrected} is the full
 * corrected output, or empty when the output is published as is.
 *
 * @param ok        true when the output, with the corrections, is publishable
 * @param issues    the defects found
 * @param corrected the corrected output, or empty
 */
public record PromptReviewVerdict(boolean ok, List<String> issues, String corrected) {
}
