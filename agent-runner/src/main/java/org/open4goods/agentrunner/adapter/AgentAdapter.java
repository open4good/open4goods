package org.open4goods.agentrunner.adapter;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.open4goods.agentrunner.dto.Provider;
import org.open4goods.agentrunner.dto.RunRequest;

import tools.jackson.databind.JsonNode;

/**
 * Drives one agent CLI. An adapter builds the command line and reads the CLI output; the process
 * itself is started by {@code ProcessExecutor}, so every provider gets the same isolation.
 */
public interface AgentAdapter {

    /**
     * @return the provider this adapter drives
     */
    Provider provider();

    /**
     * Writes the files the CLI needs (schema, MCP config) in the run working directory and builds
     * the command. The environment holds the provider key and nothing else of the runner.
     *
     * @param request the run request
     * @param context fresh home and working directories of this run
     * @return the command, environment and standard input
     * @throws IOException when a file cannot be written
     * @throws AgentRunException when the request cannot be executed (missing provider key)
     */
    Invocation prepare(RunRequest request, RunContext context) throws IOException, AgentRunException;

    /**
     * Reads the output of a finished process.
     *
     * @param output captured process output
     * @param context directories of this run
     * @return the validated outcome
     * @throws AgentRunException when the run must be reported as failed
     */
    Outcome parse(ProcessOutput output, RunContext context) throws AgentRunException;

    /**
     * @param home fresh HOME of the run
     * @param workDir fresh working directory of the run
     */
    record RunContext(Path home, Path workDir) {
    }

    /**
     * @param command executable and arguments
     * @param env complete environment of the process
     * @param stdin text written on standard input
     */
    record Invocation(List<String> command, Map<String, String> env, String stdin) {
    }

    /**
     * @param exitCode process exit code
     * @param stdout captured standard output (bounded)
     * @param stderr captured standard error (bounded)
     */
    record ProcessOutput(int exitCode, String stdout, String stderr) {
    }

    /**
     * @param result final JSON answer
     * @param usage token usage as reported, or null
     * @param costUsd cost as reported, or null when the CLI does not report one
     */
    record Outcome(JsonNode result, JsonNode usage, BigDecimal costUsd) {
    }
}
