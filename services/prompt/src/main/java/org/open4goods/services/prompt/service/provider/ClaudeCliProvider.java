package org.open4goods.services.prompt.service.provider;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.open4goods.services.prompt.config.GenAiServiceType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.FileSystemUtils;
import org.springframework.util.StringUtils;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Claude provider through the Claude Code CLI connected on the host ({@code claude -p}), with no API key of its
 * own (GOU-5819). It runs the CLI without a shell, sends the user prompt on the standard input, allows only the
 * WebSearch and WebFetch tools, starts in an empty folder in safe mode so that no {@code CLAUDE.md} nor setting of
 * the host enters the prompt, and reads the {@code stream-json} output: the answer, the model that answered,
 * the cost, and every search query and fetched page.
 * <p>
 * Registered only when {@code gen-ai-config.claude-cli.enabled} is true (see
 * {@code AiProvidersConfiguration}).
 * </p>
 */
public class ClaudeCliProvider implements GenAiProvider {

    private static final Logger logger = LoggerFactory.getLogger(ClaudeCliProvider.class);

    static final String DEFAULT_MODEL = "claude-opus-5-6";

    /** Runs a command with a standard input and returns its standard output. */
    @FunctionalInterface
    public interface CommandRunner {
        String run(List<String> command, String stdin, Duration timeout) throws IOException;
    }

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final String executable;
    private final Duration timeout;
    private final Double maxBudgetUsd;
    private final CommandRunner runner;

    public ClaudeCliProvider(String executable, Duration timeout, Double maxBudgetUsd) {
        this(executable, timeout, maxBudgetUsd, ClaudeCliProvider::runProcess);
    }

    ClaudeCliProvider(String executable, Duration timeout, Double maxBudgetUsd, CommandRunner runner) {
        this.executable = StringUtils.hasText(executable) ? executable : "claude";
        this.timeout = timeout != null ? timeout : Duration.ofMinutes(20);
        this.maxBudgetUsd = maxBudgetUsd;
        this.runner = runner;
    }

    @Override
    public GenAiServiceType service() {
        return GenAiServiceType.CLAUDE_CLI;
    }

    @Override
    public ProviderResult generateText(ProviderRequest request) {
        String model = request.getOptions() != null && StringUtils.hasText(request.getOptions().getModel())
                ? request.getOptions().getModel()
                : DEFAULT_MODEL;
        List<String> command = buildCommand(request, model);
        String output;
        try {
            output = runner.run(command, request.getUserPrompt(), timeout);
        } catch (IOException e) {
            throw new IllegalStateException("Claude CLI call failed: " + e.getMessage(), e);
        }
        return parse(output, model);
    }

    List<String> buildCommand(ProviderRequest request, String model) {
        List<String> command = new ArrayList<>(List.of(executable, "-p", "--output-format", "stream-json",
                "--verbose", "--model", model, "--no-session-persistence", "--strict-mcp-config",
                "--safe-mode"));
        String tools = request.isAllowWebSearch() ? "WebSearch,WebFetch" : "";
        command.addAll(List.of("--tools", tools));
        if (!tools.isEmpty()) {
            command.addAll(List.of("--allowedTools", tools));
        }
        if (StringUtils.hasText(request.getSystemPrompt())) {
            command.addAll(List.of("--system-prompt", request.getSystemPrompt()));
        }
        if (StringUtils.hasText(request.getJsonSchema())) {
            command.addAll(List.of("--json-schema", request.getJsonSchema()));
        }
        if (maxBudgetUsd != null) {
            command.addAll(List.of("--max-budget-usd", String.valueOf(maxBudgetUsd)));
        }
        return command;
    }

    /**
     * Reads the {@code stream-json} lines of a CLI run.
     *
     * @param output the CLI standard output
     * @param requestedModel the model asked for
     * @return the answer and its metadata
     * @throws IllegalStateException when the CLI reports an error or gives no result
     */
    ProviderResult parse(String output, String requestedModel) {
        JsonNode result = null;
        String lastStopReason = null;
        LinkedHashSet<String> queries = new LinkedHashSet<>();
        LinkedHashSet<String> pages = new LinkedHashSet<>();
        for (String line : output.split("\n")) {
            if (!line.trim().startsWith("{")) {
                continue;
            }
            JsonNode node = objectMapper.readTree(line);
            String type = node.path("type").asText();
            if ("result".equals(type)) {
                result = node;
            } else if ("assistant".equals(type)) {
                JsonNode message = node.path("message");
                if (message.path("stop_reason").isTextual()) {
                    lastStopReason = message.path("stop_reason").asText();
                }
                for (JsonNode part : message.path("content")) {
                    if ("tool_use".equals(part.path("type").asText())) {
                        JsonNode input = part.path("input");
                        if ("WebSearch".equals(part.path("name").asText()) && input.path("query").isTextual()) {
                            queries.add(input.path("query").asText());
                        } else if ("WebFetch".equals(part.path("name").asText()) && input.path("url").isTextual()) {
                            pages.add(input.path("url").asText());
                        }
                    }
                }
            }
        }
        if (result == null) {
            throw new IllegalStateException("Claude CLI gave no result line");
        }
        if (result.path("is_error").asBoolean(false)) {
            throw new IllegalStateException("Claude CLI error (" + result.path("subtype").asText() + "): "
                    + abbreviate(result.path("result").asText())
                    // A run stopped by its budget is paid all the same
                    + (result.path("total_cost_usd").isNumber()
                            ? ", cost " + result.path("total_cost_usd").asDouble() + " USD" : ""));
        }
        String content = result.hasNonNull("structured_output")
                ? objectMapper.writeValueAsString(result.get("structured_output"))
                : result.path("result").asText();
        Map<String, Object> metadata = new LinkedHashMap<>();
        String responseModel = mainModel(result.path("modelUsage"));
        metadata.put(ProviderResult.META_RESPONSE_MODEL, responseModel != null ? responseModel : requestedModel);
        String finishReason = result.path("stop_reason").isTextual() ? result.path("stop_reason").asText()
                : lastStopReason;
        if (finishReason != null) {
            metadata.put(ProviderResult.META_FINISH_REASON, finishReason);
        }
        metadata.put(ProviderResult.META_TRUNCATED, ProviderResult.isTruncatedFinishReason(finishReason));
        metadata.put(ProviderResult.META_SEARCH_QUERIES, new ArrayList<>(queries));
        metadata.put("fetchedPages", new ArrayList<>(pages));
        if (result.path("total_cost_usd").isNumber()) {
            metadata.put(ProviderResult.META_COST_USD, result.path("total_cost_usd").asDouble());
        }
        ProviderUsage usage = usage(result.path("modelUsage"), queries.size());
        if (usage != null) {
            metadata.put(ProviderResult.META_USAGE, usage);
        }
        return new ProviderResult(service(), requestedModel, content, content, metadata);
    }

    /**
     * Sums every model of the run, helper models included. The CLI does not tell the reasoning tokens apart.
     *
     * @param modelUsage the usage per model of the result line
     * @param seenSearches the searches seen in the messages, used when the CLI counts none
     * @return the usage, or null when the CLI gives none
     */
    private static ProviderUsage usage(JsonNode modelUsage, int seenSearches) {
        if (modelUsage.isEmpty()) {
            return null;
        }
        long input = 0;
        long output = 0;
        int searches = 0;
        for (JsonNode model : modelUsage) {
            input += model.path("inputTokens").asLong(0) + model.path("cacheReadInputTokens").asLong(0)
                    + model.path("cacheCreationInputTokens").asLong(0);
            output += model.path("outputTokens").asLong(0);
            searches += model.path("webSearchRequests").asInt(0);
        }
        return new ProviderUsage(input, output, null, Math.max(searches, seenSearches));
    }

    /** The model with the most output tokens: the one that wrote the answer, not a helper model. */
    private static String mainModel(JsonNode modelUsage) {
        String best = null;
        long bestTokens = -1;
        for (Map.Entry<String, JsonNode> entry : modelUsage.properties()) {
            long tokens = entry.getValue().path("outputTokens").asLong(0);
            if (tokens > bestTokens) {
                best = entry.getKey();
                bestTokens = tokens;
            }
        }
        return best;
    }

    private static String abbreviate(String text) {
        return text.length() > 300 ? text.substring(0, 300) + "..." : text;
    }

    private static String runProcess(List<String> command, String stdin, Duration timeout) throws IOException {
        Path folder = Files.createTempDirectory("claude-cli-");
        try {
            return runProcess(command, stdin, timeout, folder);
        } finally {
            FileSystemUtils.deleteRecursively(folder);
        }
    }

    private static String runProcess(List<String> command, String stdin, Duration timeout, Path folder)
            throws IOException {
        Process process = new ProcessBuilder(command).directory(folder.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        CompletableFuture<byte[]> stdout = CompletableFuture.supplyAsync(() -> readAll(process.getInputStream()));
        try (OutputStream in = process.getOutputStream()) {
            in.write((stdin == null ? "" : stdin).getBytes(StandardCharsets.UTF_8));
        }
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new IOException("Claude CLI timed out after " + timeout);
            }
            String output = new String(stdout.get(), StandardCharsets.UTF_8);
            if (process.exitValue() != 0 && !output.contains("\"type\":\"result\"")) {
                throw new IOException("Claude CLI exited with code " + process.exitValue());
            }
            return output;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("Claude CLI interrupted", e);
        } catch (java.util.concurrent.ExecutionException e) {
            throw new IOException("Cannot read Claude CLI output", e);
        }
    }

    private static byte[] readAll(InputStream stream) {
        try (stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            stream.transferTo(out);
            return out.toByteArray();
        } catch (IOException e) {
            logger.warn("Cannot read Claude CLI output: {}", e.getMessage());
            return new byte[0];
        }
    }
}
