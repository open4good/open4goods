package org.open4goods.services.prompt.config;

/**
 * Enumeration representing the supported generative AI service types.
 */
public enum GenAiServiceType {
    OPEN_AI,
    GEMINI,
    /** Claude through the Claude Code CLI connected on the host ({@code claude -p}), opt-in (GOU-5819). */
    CLAUDE_CLI
}
