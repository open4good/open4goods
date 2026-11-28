package org.open4goods.agentrunner.config;

import java.nio.file.Path;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Runner configuration, bound from {@code runner.*}.
 *
 * @param token shared bearer token required by the API (empty rejects every request)
 * @param concurrency number of runs executed at the same time
 * @param queueCapacity number of runs waiting for a free slot before the API answers 429
 * @param resultTtl how long a finished run stays readable
 * @param maxTimeout upper bound of the per-run wall-clock timeout
 * @param defaultTimeout timeout used when the request gives none
 * @param workRoot parent directory of the per-run home and working directories
 * @param maxOutputBytes cap on the captured stdout of a run
 * @param claude Claude Code CLI settings
 * @param codex Codex CLI settings
 */
@ConfigurationProperties(prefix = "runner")
public record RunnerProperties(
        String token,
        int concurrency,
        int queueCapacity,
        Duration resultTtl,
        Duration maxTimeout,
        Duration defaultTimeout,
        Path workRoot,
        int maxOutputBytes,
        Cli claude,
        Cli codex) {

    /**
     * Settings of one provider CLI.
     *
     * @param binary executable path or name
     * @param apiKey the only secret the CLI process receives
     */
    public record Cli(String binary, String apiKey) {
    }

    /**
     * Applies defaults to unset values.
     */
    public RunnerProperties {
        token = token == null ? "" : token;
        concurrency = concurrency <= 0 ? 2 : concurrency;
        queueCapacity = queueCapacity <= 0 ? 100 : queueCapacity;
        resultTtl = resultTtl == null ? Duration.ofHours(24) : resultTtl;
        maxTimeout = maxTimeout == null ? Duration.ofMinutes(15) : maxTimeout;
        defaultTimeout = defaultTimeout == null ? Duration.ofMinutes(5) : defaultTimeout;
        workRoot = workRoot == null ? Path.of(System.getProperty("java.io.tmpdir"), "agent-runner") : workRoot;
        maxOutputBytes = maxOutputBytes <= 0 ? 8 * 1024 * 1024 : maxOutputBytes;
        claude = claude == null ? new Cli("claude", "") : claude;
        codex = codex == null ? new Cli("codex", "") : codex;
    }
}
