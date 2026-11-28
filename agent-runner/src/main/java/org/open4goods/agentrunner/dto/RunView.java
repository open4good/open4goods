package org.open4goods.agentrunner.dto;

import java.math.BigDecimal;
import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.JsonNode;

/**
 * Public view of a run. A figure the CLI did not report stays {@code null}, never zero.
 *
 * @param runId run identifier
 * @param status lifecycle status
 * @param result final JSON answer, set when {@code SUCCEEDED}
 * @param usage token usage as reported by the CLI
 * @param costUsd cost reported by the CLI (Claude Code only)
 * @param error failure reason, without prompt or provider output
 * @param createdAt acceptance time
 * @param finishedAt completion time
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RunView(String runId, RunStatus status, JsonNode result, JsonNode usage, BigDecimal costUsd,
        String error, Instant createdAt, Instant finishedAt) {
}
