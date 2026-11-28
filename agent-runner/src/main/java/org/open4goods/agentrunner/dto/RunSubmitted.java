package org.open4goods.agentrunner.dto;

/**
 * Answer to {@code POST /runs}.
 *
 * @param runId identifier to poll
 */
public record RunSubmitted(String runId) {
}
