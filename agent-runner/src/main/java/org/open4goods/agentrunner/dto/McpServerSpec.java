package org.open4goods.agentrunner.dto;

import java.util.Map;

import jakarta.validation.constraints.NotBlank;

/**
 * A streamable HTTP MCP server the agent may call.
 *
 * @param url server endpoint, http or https
 * @param headers optional headers sent to the server
 */
public record McpServerSpec(@NotBlank String url, Map<String, String> headers) {
}
