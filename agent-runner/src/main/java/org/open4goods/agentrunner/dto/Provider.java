package org.open4goods.agentrunner.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Supported agent CLI providers.
 */
public enum Provider {
    /** Claude Code CLI. */
    @JsonProperty("claude-code")
    CLAUDE_CODE,
    /** Codex CLI. */
    @JsonProperty("codex")
    CODEX
}
