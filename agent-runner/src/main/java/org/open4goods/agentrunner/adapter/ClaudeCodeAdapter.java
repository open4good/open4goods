package org.open4goods.agentrunner.adapter;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.open4goods.agentrunner.config.RunnerProperties;
import org.open4goods.agentrunner.dto.McpServerSpec;
import org.open4goods.agentrunner.dto.Provider;
import org.open4goods.agentrunner.dto.RunRequest;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Claude Code adapter: {@code claude -p --bare} with only web tools and the MCP tools, schema
 * enforced by the CLI. A run fails when {@code mcp_server_errors} is not empty, when the CLI
 * reports an error or when {@code structured_output} is absent.
 */
@Component
public class ClaudeCodeAdapter implements AgentAdapter {

    private static final String DEFAULT_TURNS = "20";

    private final RunnerProperties.Cli cli;
    private final JsonMapper mapper;

    /**
     * @param properties runner configuration
     * @param mapper JSON mapper
     */
    public ClaudeCodeAdapter(RunnerProperties properties, JsonMapper mapper) {
        this.cli = properties.claude();
        this.mapper = mapper;
    }

    @Override
    public Provider provider() {
        return Provider.CLAUDE_CODE;
    }

    @Override
    public Invocation prepare(RunRequest request, RunContext context) throws IOException, AgentRunException {
        if (cli.apiKey().isBlank()) {
            throw new AgentRunException("Claude Code provider key is not configured");
        }
        Path schema = context.workDir().resolve("schema.json");
        mapper.writeValue(schema, request.jsonSchema());

        Map<String, McpServerSpec> servers = request.mcpServers() == null ? Map.of() : request.mcpServers();
        ObjectNode config = mapper.createObjectNode();
        ObjectNode serversNode = config.putObject("mcpServers");
        List<String> allowed = new ArrayList<>();
        for (Map.Entry<String, McpServerSpec> server : servers.entrySet()) {
            McpServerSpec spec = server.getValue();
            McpUrls.requireHttp(spec.url());
            ObjectNode node = serversNode.putObject(server.getKey());
            node.put("type", "http");
            node.put("url", spec.url());
            if (spec.headers() != null && !spec.headers().isEmpty()) {
                ObjectNode headers = node.putObject("headers");
                spec.headers().forEach(headers::put);
            }
            allowed.add("mcp__" + server.getKey() + "__*");
        }
        Path mcpConfig = context.workDir().resolve("mcp.json");
        mapper.writeValue(mcpConfig, config);

        List<String> command = new ArrayList<>(List.of(cli.binary(), "-p", "--bare",
                "--tools", "WebSearch,WebFetch",
                "--permission-mode", "dontAsk",
                "--mcp-config", mcpConfig.toString(), "--strict-mcp-config",
                "--json-schema", mapper.writeValueAsString(request.jsonSchema()),
                "--output-format", "json",
                "--max-turns", request.maxTurns() == null ? DEFAULT_TURNS : request.maxTurns().toString()));
        if (!allowed.isEmpty()) {
            command.add("--allowedTools");
            command.add(String.join(",", allowed));
        }
        if (request.maxBudgetUsd() != null) {
            command.add("--max-budget-usd");
            command.add(request.maxBudgetUsd().toPlainString());
        }
        if (request.model() != null) {
            command.add("--model");
            command.add(request.model());
        }
        Map<String, String> env = new LinkedHashMap<>();
        env.put("ANTHROPIC_API_KEY", cli.apiKey());
        return new Invocation(command, env, request.prompt());
    }

    @Override
    public Outcome parse(ProcessOutput output, RunContext context) throws AgentRunException {
        JsonNode root = lastResult(output.stdout());
        if (root == null) {
            throw new AgentRunException("Claude Code returned no JSON result (exit code " + output.exitCode() + ")");
        }
        JsonNode mcpErrors = root.path("mcp_server_errors");
        if (mcpErrors.isArray() && !mcpErrors.isEmpty() || mcpErrors.isObject() && !mcpErrors.isEmpty()) {
            throw new AgentRunException("MCP server error: " + mcpErrors);
        }
        if (root.path("is_error").asBoolean(false) || output.exitCode() != 0) {
            throw new AgentRunException("Claude Code failed: " + root.path("subtype").asString("error")
                    + " (exit code " + output.exitCode() + ")");
        }
        JsonNode structured = root.get("structured_output");
        if (structured == null || structured.isNull() || !structured.isObject()) {
            throw new AgentRunException("Claude Code returned no structured_output");
        }
        JsonNode cost = root.get("total_cost_usd");
        BigDecimal costUsd = cost != null && cost.isNumber() ? cost.decimalValue() : null;
        JsonNode usage = root.get("usage");
        return new Outcome(structured, usage == null || usage.isNull() ? null : usage, costUsd);
    }

    /** Reads the single result object, or the last {@code result} element of an event array. */
    private JsonNode lastResult(String stdout) {
        try {
            JsonNode node = mapper.readTree(stdout);
            if (node.isArray()) {
                JsonNode found = null;
                for (JsonNode element : node) {
                    if ("result".equals(element.path("type").asString(""))) {
                        found = element;
                    }
                }
                return found;
            }
            return node.isObject() ? node : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
