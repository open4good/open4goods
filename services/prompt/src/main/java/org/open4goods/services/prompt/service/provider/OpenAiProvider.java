package org.open4goods.services.prompt.service.provider;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.open4goods.services.prompt.config.GenAiServiceType;
import org.open4goods.services.prompt.config.PromptOptions;
import org.open4goods.services.prompt.config.PromptServiceConfig;
import org.open4goods.services.prompt.config.RetrievalMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatModel.ResponseFormat;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * OpenAI provider implementation.
 */
public class OpenAiProvider implements GenAiProvider {

    private static final Logger logger = LoggerFactory.getLogger(OpenAiProvider.class);
    private static final String RESPONSES_ENDPOINT = "https://api.openai.com/v1/responses";
    private static final int MAX_ERROR_CHARS = 500;

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final OpenAiChatModel chatModel;
    private final Environment environment;
    private final PromptServiceConfig promptServiceConfig;

    private final URI responsesEndpoint;

    public OpenAiProvider(OpenAiChatModel chatModel, Environment environment, PromptServiceConfig promptServiceConfig) {
        this(chatModel, environment, promptServiceConfig, URI.create(RESPONSES_ENDPOINT));
    }

    OpenAiProvider(OpenAiChatModel chatModel, Environment environment, PromptServiceConfig promptServiceConfig,
            URI responsesEndpoint) {
        this.responsesEndpoint = responsesEndpoint;
        this.objectMapper = new ObjectMapper();
        this.httpClient = HttpClient.newHttpClient();
        this.chatModel = chatModel;
        this.environment = environment;
        this.promptServiceConfig = promptServiceConfig;
        logger.info("****************************************************************");
        logger.info("Initializing OpenAiProvider with chatModel: {}", chatModel);
        logger.info("****************************************************************");
    }

    @Override
    public GenAiServiceType service() {
        return GenAiServiceType.OPEN_AI;
    }

    @Override
    public ProviderResult generateText(ProviderRequest request) {
        if (request.getRetrievalMode() == RetrievalMode.MODEL_WEB_SEARCH && request.isAllowWebSearch()) {
            String model = resolveModel(request.getOptions());
            return generateWithWebSearch(request);
        }
        return generateWithChatModel(request);
    }

    private ProviderResult generateWithChatModel(ProviderRequest request) {
        OpenAiChatOptions options = buildOptions(request.getOptions());
        if (StringUtils.hasText(request.getJsonSchema())) {
            options = withJsonSchema(options, request.getJsonSchema());
        }
        Prompt prompt = buildPrompt(request, options);
        try {
            ChatResponse response = chatModel.call(prompt);
            String content = response.getResult().getOutput().getText();
            Map<String, Object> metadata = new LinkedHashMap<>(extractAnnotationsFromResponse(response));
            if (response.getMetadata() != null && StringUtils.hasText(response.getMetadata().getModel())) {
                metadata.put(ProviderResult.META_RESPONSE_MODEL, response.getMetadata().getModel());
            }
            String finishReason = response.getResult().getMetadata() != null
                    ? response.getResult().getMetadata().getFinishReason()
                    : null;
            if (StringUtils.hasText(finishReason)) {
                metadata.put(ProviderResult.META_FINISH_REASON, finishReason);
            }
            metadata.put(ProviderResult.META_TRUNCATED, ProviderResult.isTruncatedFinishReason(finishReason));
            return new ProviderResult(service(), options.getModel(), content, content, metadata);
        } catch (RuntimeException e) {
            Throwable rootCause = rootCause(e);
            logger.error(
                    "OpenAI chat request failed for promptKey={}, model={}, retrievalMode={}, timeoutMs={}, systemChars={}, userChars={}, rootCause={}: {}",
                    request.getPromptKey(),
                    options.getModel(),
                    request.getRetrievalMode(),
                    request.getOptions() != null ? request.getOptions().getTimeoutMs() : null,
                    lengthOf(request.getSystemPrompt()),
                    lengthOf(request.getUserPrompt()),
                    rootCause.getClass().getName(),
                    rootCause.getMessage(),
                    e);
            throw e;
        }
    }

    private ProviderResult generateWithWebSearch(ProviderRequest request) {
        try {
            logger.info("Initiating OpenAI web search for prompt: {}", request.getPromptKey());
            Map<String, Object> body = new LinkedHashMap<>();
            String model = resolveModel(request.getOptions());
            body.put("model", model);
            body.put("input", buildInput(request));
            body.put("tools", List.of(Map.of("type", "web_search")));
            if (StringUtils.hasText(request.getJsonSchema())) {
                // The Responses API takes the output format under text.format, not response_format
                JsonNode schemaNode = objectMapper.readTree(request.getJsonSchema());
                body.put("text", Map.of("format", Map.of(
                        "type", "json_schema",
                        "name", "response",
                        "schema", schemaNode,
                        "strict", true
                )));
            }
            if (request.getOptions() != null && request.getOptions().getMaxTokens() != null) {
                body.put("max_output_tokens", request.getOptions().getMaxTokens());
            }
            String payload = objectMapper.writeValueAsString(body);
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(responsesEndpoint)
                    .header("Authorization", "Bearer " + resolveApiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload));
            applyTimeout(requestBuilder, request.getOptions());
            HttpResponse<String> response = httpClient.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 300) {
                throw new IllegalStateException("HTTP " + response.statusCode() + " " + errorExcerpt(response.body()));
            }
            String raw = response.body();
            logger.debug("OpenAI Responses API raw output length: {} chars", raw != null ? raw.length() : 0);
            Map<String, Object> metadata = new LinkedHashMap<>(extractAnnotationsFromRaw(raw));
            metadata.putAll(responsesMetadata(raw));
            String content;
            try {
                content = extractContent(raw);
            } catch (IllegalStateException e) {
                if (!Boolean.TRUE.equals(metadata.get(ProviderResult.META_TRUNCATED))) {
                    throw e;
                }
                // Cut while reasoning, before any text: an empty, paid answer, whose usage is kept
                content = "";
            }
            int citationCount = metadata.containsKey("citations") ? ((List<?>) metadata.get("citations")).size() : 0;
            logger.info("Extracted {} citations from OpenAI response", citationCount);
            return new ProviderResult(service(), model, raw, content, metadata);
        } catch (Exception e) {
            logger.error("OpenAI web search request failed: {}", e.getMessage(), e);
            throw new IllegalStateException("OpenAI web search request failed: " + e.getMessage(), e);
        }
    }

    /** The start of an error body on one line, without the key that OpenAI partly repeats in it. */
    static String errorExcerpt(String body) {
        String text = body == null ? "" : body.replaceAll("\\s+", " ").trim()
                .replaceAll("(?i)(sk-|bearer )[^\\s\"',]+", "$1***");
        return text.length() > MAX_ERROR_CHARS ? text.substring(0, MAX_ERROR_CHARS) + "..." : text;
    }

    /** Builds the Responses API input, whose text parts are typed {@code input_text}. */
    List<Map<String, Object>> buildInput(ProviderRequest request) {
        Map<String, Object> user = Map.of(
                "role", "user",
                "content", List.of(Map.of("type", "input_text", "text", request.getUserPrompt()))
        );
        if (StringUtils.hasText(request.getSystemPrompt())) {
            Map<String, Object> system = Map.of(
                    "role", "system",
                    "content", List.of(Map.of("type", "input_text", "text", request.getSystemPrompt()))
            );
            return List.of(system, user);
        }
        return List.of(user);
    }

    private OpenAiChatOptions buildOptions(PromptOptions options) {
        OpenAiChatOptions.Builder builder = OpenAiChatOptions.builder();
        String model = resolveModel(options);
        builder.model(model);
        boolean isReasoningModel = isReasoningModel(model);
        if (options != null) {
            if (!isReasoningModel) {
                if (options.getTemperature() != null) {
                    builder.temperature(options.getTemperature());
                } else {
                    builder.temperature(0.2);
                }
                if (options.getTopP() != null) {
                    builder.topP(options.getTopP());
                } else {
                    builder.topP(0.9);
                }
            }
            if (options.getMaxTokens() != null) {
                builder.maxCompletionTokens(options.getMaxTokens());
            }
            if (options.getSeed() != null) {
                builder.seed(options.getSeed());
            }
        } else if (!isReasoningModel) {
            builder.temperature(0.2);
            builder.topP(0.9);
        }
        return builder.build();
    }

    private boolean isReasoningModel(String model) {
        if (model == null) {
            return false;
        }
        String lower = model.toLowerCase();
        List<String> prefixes = promptServiceConfig != null && promptServiceConfig.getReasoningModelPrefixes() != null
                ? promptServiceConfig.getReasoningModelPrefixes()
                : List.of("o1", "o3", "o4", "gpt-5", "gpt5");
        return prefixes.stream().anyMatch(prefix -> lower.startsWith(prefix.toLowerCase()));
    }

    private OpenAiChatOptions withJsonSchema(OpenAiChatOptions options, String jsonSchema) {
        return options.mutate()
                .responseFormat(ResponseFormat.builder()
                        .type(ResponseFormat.Type.JSON_SCHEMA)
                        .jsonSchema(jsonSchema)
                        .build())
                .build();
    }

    private String resolveModel(PromptOptions options) {
        if (options != null && StringUtils.hasText(options.getModel())) {
            return options.getModel();
        }
        return "gpt-4o-mini";
    }

    private void applyTimeout(HttpRequest.Builder requestBuilder, PromptOptions options) {
        if (options != null && options.getTimeoutMs() != null) {
            requestBuilder.timeout(Duration.ofMillis(options.getTimeoutMs()));
        }
    }

    private Prompt buildPrompt(ProviderRequest request, OpenAiChatOptions options) {
        List<org.springframework.ai.chat.messages.Message> messages = new ArrayList<>();
        if (StringUtils.hasText(request.getSystemPrompt())) {
            messages.add(new SystemMessage(request.getSystemPrompt()));
        }
        messages.add(new UserMessage(request.getUserPrompt()));
        return new Prompt(messages, options);
    }

    private Map<String, Object> extractAnnotationsFromResponse(ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return Map.of();
        }
        Map<String, Object> metadata = response.getResult().getOutput().getMetadata();
        if (metadata == null || metadata.isEmpty()) {
            return Map.of();
        }
        Object annotations = metadata.get("annotations");
        if (annotations instanceof List<?> list) {
            List<Map<String, Object>> citations = OpenAiAnnotationParser.parseCitations(list);
            if (!citations.isEmpty()) {
                return Map.of("citations", citations);
            }
        }
        return Map.of();
    }

    private Map<String, Object> extractAnnotationsFromRaw(String rawResponse) {
        try {
            List<Map<String, Object>> citations = OpenAiAnnotationParser.parseCitations(objectMapper, rawResponse);
            if (!citations.isEmpty()) {
                return Map.of("citations", citations);
            }
            return Map.of();
        } catch (Exception e) {
            logger.warn("Failed to parse OpenAI annotations: {}", e.getMessage());
            return Map.of();
        }
    }

    String extractContent(String rawResponse) throws Exception {
        JsonNode root = objectMapper.readTree(rawResponse);
        JsonNode outputText = root.path("output_text");
        if (outputText.isTextual()) {
            return outputText.asText();
        }
        // With the web_search tool, the first output items are the search calls: read the message item
        for (JsonNode item : root.path("output")) {
            if (item.has("type") && !"message".equals(item.path("type").asText())) {
                continue;
            }
            for (JsonNode part : item.path("content")) {
                JsonNode text = part.path("text");
                if (text.isTextual()) {
                    return text.asText();
                }
            }
        }
        throw new IllegalStateException("Unable to extract content from OpenAI response.");
    }

    /**
     * Reads, from a Responses API answer, the model that really answered, whether the answer is complete
     * and the web search queries it ran.
     *
     * @param rawResponse the raw JSON answer
     * @return the metadata, empty when the answer cannot be read
     */
    Map<String, Object> responsesMetadata(String rawResponse) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        try {
            JsonNode root = objectMapper.readTree(rawResponse);
            if (root.path("model").isTextual()) {
                metadata.put(ProviderResult.META_RESPONSE_MODEL, root.path("model").asText());
            }
            String finishReason = root.path("incomplete_details").path("reason").isTextual()
                    ? root.path("incomplete_details").path("reason").asText()
                    : root.path("status").asText(null);
            if (StringUtils.hasText(finishReason)) {
                metadata.put(ProviderResult.META_FINISH_REASON, finishReason);
            }
            metadata.put(ProviderResult.META_TRUNCATED, "incomplete".equals(root.path("status").asText())
                    || ProviderResult.isTruncatedFinishReason(finishReason));
            List<String> queries = new ArrayList<>();
            int searches = 0;
            for (JsonNode item : root.path("output")) {
                if ("web_search_call".equals(item.path("type").asText())) {
                    JsonNode action = item.path("action");
                    // Opening a page or looking into it is a web_search_call too, but not a search
                    if ("search".equals(action.path("type").asText("search"))) {
                        searches++;
                    }
                    // "queries" repeats the deprecated "query"
                    if (action.path("query").isTextual() && action.path("queries").isEmpty()) {
                        queries.add(action.path("query").asText());
                    }
                    action.path("queries").forEach(q -> queries.add(q.asText()));
                }
            }
            if (!queries.isEmpty()) {
                metadata.put(ProviderResult.META_SEARCH_QUERIES, queries);
            }
            JsonNode usage = root.path("usage");
            if (usage.isObject()) {
                JsonNode reasoning = usage.path("output_tokens_details").path("reasoning_tokens");
                metadata.put(ProviderResult.META_USAGE, new ProviderUsage(usage.path("input_tokens").asLong(0),
                        usage.path("output_tokens").asLong(0), reasoning.isNumber() ? reasoning.asLong() : null,
                        searches));
            }
        } catch (Exception e) {
            logger.warn("Failed to read OpenAI response metadata: {}", e.getMessage());
        }
        return metadata;
    }

    private String resolveApiKey() {
        String apiKey = environment.getProperty("spring.ai.openai.api-key");
        if (!StringUtils.hasText(apiKey)) {
            throw new IllegalStateException("Missing spring.ai.openai.api-key for OpenAI web search");
        }
        // A trailing newline would make the header invalid, and the JDK repeats the header in its error
        return apiKey.strip();
    }

    /**
     * Returns the deepest cause available for concise provider failure diagnostics.
     *
     * @param throwable the exception raised by the provider call
     * @return the deepest non-null cause, or the original exception when no cause exists
     */
    private Throwable rootCause(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    /**
     * Returns the character length for optional prompt fragments.
     *
     * @param value the optional text value
     * @return the text length, or zero for {@code null}
     */
    private int lengthOf(String value) {
        return value == null ? 0 : value.length();
    }
}
