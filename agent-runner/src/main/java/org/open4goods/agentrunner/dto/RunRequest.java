package org.open4goods.agentrunner.dto;

import java.math.BigDecimal;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

/**
 * Request to start a run.
 *
 * @param runType caller label (for example {@code grill}, {@code article}), logged only
 * @param provider CLI to drive
 * @param model model name passed to the CLI, provider default when absent
 * @param prompt prompt, sent on standard input
 * @param jsonSchema JSON schema the final answer must match
 * @param mcpServers MCP servers by name (letters, digits, {@code -} and {@code _})
 * @param maxBudgetUsd spend ceiling, enforced by Claude Code only
 * @param maxTurns turn ceiling, enforced by Claude Code only
 * @param timeoutSeconds wall-clock timeout, capped by {@code runner.max-timeout}
 */
public record RunRequest(
        @NotBlank @Pattern(regexp = "[a-z0-9-]{1,40}") String runType,
        @NotNull Provider provider,
        @Pattern(regexp = "[A-Za-z0-9._:/-]{1,100}") String model,
        @NotBlank @Size(max = 200_000) String prompt,
        @NotNull JsonNode jsonSchema,
        Map<@Pattern(regexp = "[A-Za-z0-9_-]{1,40}") String, @Valid McpServerSpec> mcpServers,
        @DecimalMin("0.01") @DecimalMax("50") BigDecimal maxBudgetUsd,
        @Min(1) @Max(200) Integer maxTurns,
        @Min(1) Integer timeoutSeconds) {
}
