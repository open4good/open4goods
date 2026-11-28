package org.open4goods.api.services.question;

import java.math.BigDecimal;
import java.util.Map;

import tools.jackson.databind.JsonNode;

/**
 * Port to the agent runner (ADR 0023, section 2; contract {@code docs/architecture/agent-runner-api.md}).
 * The orchestrator only knows this interface, so tests use a fake runner.
 */
public interface AgentRunnerClient {

    /**
     * Starts a run.
     *
     * @param spec the run
     * @return the run id to poll
     * @throws AgentRunnerException when the runner refuses or is unreachable
     */
    String submit(RunSpec spec);

    /**
     * Reads a run.
     *
     * @param runId run id
     * @return its state; {@link RunState#UNKNOWN} when the runner no longer knows the id
     * @throws AgentRunnerException when the runner is unreachable
     */
    RunOutcome get(String runId);

    /**
     * A run to start.
     *
     * @param runType        {@code grill} or {@code article}
     * @param model          model name
     * @param prompt         prompt text
     * @param jsonSchema     schema of the final answer
     * @param mcpServers     MCP servers by name
     * @param maxBudgetUsd   spend ceiling
     * @param timeoutSeconds wall-clock timeout
     */
    record RunSpec(String runType, String model, String prompt, JsonNode jsonSchema, Map<String, McpServer> mcpServers,
            BigDecimal maxBudgetUsd, int timeoutSeconds) {
    }

    /**
     * An MCP server the run may call.
     *
     * @param url     endpoint
     * @param headers optional headers
     */
    record McpServer(String url, Map<String, String> headers) {
    }

    /** State of a run as seen by the orchestrator. */
    enum RunState {
        /** Queued or running. */
        PENDING,
        /** Finished with a result. */
        SUCCEEDED,
        /** Finished without a valid result. */
        FAILED,
        /** Killed by the wall-clock timeout. */
        TIMED_OUT,
        /** The runner does not know the id (restart of the runner, result expired). */
        UNKNOWN
    }

    /**
     * Reading of a run.
     *
     * @param state   state
     * @param result  final answer, only when {@code SUCCEEDED}
     * @param costUsd cost reported by the CLI, {@code null} when not reported (never zero)
     * @param error   failure reason, never the prompt
     */
    record RunOutcome(RunState state, JsonNode result, BigDecimal costUsd, String error) {
    }

    /** The runner refused the call or is unreachable. */
    class AgentRunnerException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        /** @param message reason, without prompt nor visitor text */
        public AgentRunnerException(String message) {
            super(message);
        }

        /**
         * @param message reason, without prompt nor visitor text
         * @param cause   cause
         */
        public AgentRunnerException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
