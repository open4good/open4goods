package org.open4goods.agentrunner.adapter;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.open4goods.agentrunner.config.RunnerProperties;
import org.open4goods.agentrunner.dto.McpServerSpec;
import org.open4goods.agentrunner.dto.Provider;
import org.open4goods.agentrunner.dto.RunRequest;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Codex adapter: {@code codex exec --json} with the shell tool disabled. The final answer is read
 * from the {@code -o} file, usage from the JSONL events. Codex reports no cost, so the cost stays
 * absent. Budget and turn limits do not exist for {@code exec}: only the wall-clock timeout bounds
 * a Codex run.
 *
 * <p>Whether {@code web_search="live"} works in {@code exec} mode is not confirmed by the Codex
 * documentation (ADR 0023): check it against the pinned CLI version when it is bumped.</p>
 */
@Component
public class CodexAdapter implements AgentAdapter {

    private static final String RESULT_FILE = "result.json";

    private final RunnerProperties.Cli cli;
    private final JsonMapper mapper;

    /**
     * @param properties runner configuration
     * @param mapper JSON mapper
     */
    public CodexAdapter(RunnerProperties properties, JsonMapper mapper) {
        this.cli = properties.codex();
        this.mapper = mapper;
    }

    @Override
    public Provider provider() {
        return Provider.CODEX;
    }

    @Override
    public Invocation prepare(RunRequest request, RunContext context) throws IOException, AgentRunException {
        if (cli.apiKey().isBlank()) {
            throw new AgentRunException("Codex provider key is not configured");
        }
        Path schema = context.workDir().resolve("schema.json");
        mapper.writeValue(schema, request.jsonSchema());

        List<String> command = new ArrayList<>(List.of(cli.binary(), "exec", "--json",
                "--output-schema", schema.toString(),
                "-o", context.workDir().resolve(RESULT_FILE).toString(),
                "--ephemeral", "--skip-git-repo-check", "--ignore-user-config", "--ignore-rules",
                "--sandbox", "read-only",
                "-C", context.workDir().toString(),
                "-c", "features.shell_tool=false",
                "-c", "approval_policy=\"never\"",
                "-c", "web_search=\"live\""));
        if (request.model() != null) {
            command.add("-m");
            command.add(request.model());
        }
        Map<String, McpServerSpec> servers = request.mcpServers() == null ? Map.of() : request.mcpServers();
        for (Map.Entry<String, McpServerSpec> server : servers.entrySet()) {
            McpServerSpec spec = server.getValue();
            McpUrls.requireHttp(spec.url());
            String prefix = "mcp_servers." + server.getKey();
            command.add("-c");
            command.add(prefix + ".url=" + toml(spec.url()));
            if (spec.headers() != null && !spec.headers().isEmpty()) {
                command.add("-c");
                command.add(prefix + ".http_headers={ " + spec.headers().entrySet().stream()
                        .map(h -> toml(h.getKey()) + " = " + toml(h.getValue()))
                        .collect(Collectors.joining(", ")) + " }");
            }
        }
        command.add("-");

        Map<String, String> env = new LinkedHashMap<>();
        env.put("CODEX_API_KEY", cli.apiKey());
        env.put("CODEX_HOME", context.home().resolve(".codex").toString());
        Files.createDirectories(context.home().resolve(".codex"));
        return new Invocation(command, env, request.prompt());
    }

    @Override
    public Outcome parse(ProcessOutput output, RunContext context) throws AgentRunException {
        long input = 0;
        long cached = 0;
        long out = 0;
        boolean usageSeen = false;
        for (String line : output.stdout().split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode event;
            try {
                event = mapper.readTree(line);
            } catch (RuntimeException e) {
                continue;
            }
            String type = event.path("type").asString("");
            if ("turn.failed".equals(type) || "error".equals(type)) {
                String message = event.path("error").path("message").asString(event.path("message").asString("error"));
                throw new AgentRunException("Codex failed: " + message);
            }
            if ("turn.completed".equals(type) && event.path("usage").isObject()) {
                usageSeen = true;
                input += event.path("usage").path("input_tokens").asLong(0);
                cached += event.path("usage").path("cached_input_tokens").asLong(0);
                out += event.path("usage").path("output_tokens").asLong(0);
            }
        }
        if (output.exitCode() != 0) {
            throw new AgentRunException("Codex failed (exit code " + output.exitCode() + ")");
        }
        Path file = context.workDir().resolve(RESULT_FILE);
        String text;
        try {
            text = Files.exists(file) ? Files.readString(file) : "";
        } catch (IOException e) {
            throw new AgentRunException("Codex result file is unreadable");
        }
        if (text.isBlank()) {
            throw new AgentRunException("Codex returned no final message");
        }
        JsonNode result;
        try {
            result = mapper.readTree(text);
        } catch (RuntimeException e) {
            throw new AgentRunException("Codex final message is not JSON");
        }
        if (!result.isObject()) {
            throw new AgentRunException("Codex final message is not a JSON object");
        }
        ObjectNode usage = null;
        if (usageSeen) {
            usage = mapper.createObjectNode();
            usage.put("input_tokens", input);
            usage.put("cached_input_tokens", cached);
            usage.put("output_tokens", out);
        }
        return new Outcome(result, usage, (BigDecimal) null);
    }

    /** TOML basic string. */
    private static String toml(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }
}
