package org.open4goods.services.prompt.service.provider;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.open4goods.services.prompt.config.GenAiServiceType;
import org.open4goods.services.prompt.config.PromptOptions;
import org.open4goods.services.prompt.config.RetrievalMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.google.genai.metadata.GoogleGenAiUsage;
import org.springframework.ai.google.genai.schema.JsonSchemaConverter;
import org.springframework.ai.util.json.schema.JsonSchemaGenerator;
import org.springframework.util.StringUtils;

import tools.jackson.databind.node.ObjectNode;

/**
 * Gemini provider implementation using Spring AI Google GenAI with grounding.
 * <p>
 * Registered as an explicit bean in
 * {@code org.open4goods.services.prompt.config.AiProvidersConfiguration} (guarded by
 * {@code @ConditionalOnBean(GoogleGenAiChatModel.class)} at method level). It is
 * intentionally NOT a component-scanned {@code @Component}: a class-level
 * {@code @ConditionalOnBean} would be evaluated during component scan, before the
 * auto-configured {@link GoogleGenAiChatModel} bean exists, and the provider would be
 * silently excluded from the {@code ProviderRegistry}.
 * </p>
 */
public class GeminiProvider implements GenAiProvider {

	private static final Logger logger = LoggerFactory.getLogger(GeminiProvider.class);
	private final GoogleGenAiChatModel chatModel;

	public GeminiProvider(GoogleGenAiChatModel chatModel) {
		logger.info("DEBUG: Creating GeminiProvider with chatModel: {}", chatModel);
		this.chatModel = chatModel;
	}

	@Override
	public GenAiServiceType service() {
		return GenAiServiceType.GEMINI;
	}

	@Override
	public ProviderResult generateText(ProviderRequest request) {
		GoogleGenAiChatOptions options = buildOptions(request.getOptions(), request.getRetrievalMode(),
				request.isAllowWebSearch(), request.getJsonSchema());

		ChatResponse response = call(buildPrompt(request, options),
				request.getOptions() == null ? null : request.getOptions().getTimeoutMs());
		String content = response.getResult().getOutput().getText();
		Map<String, Object> metadata = new LinkedHashMap<>(extractGroundingMetadata(response));
		addAnswerMetadata(response, metadata);
		return new ProviderResult(service(), options.getModel(), content, content, metadata);
	}

	/**
	 * Calls the model, no longer than the prompt's {@code timeoutMs}, retries included. The Google client only takes
	 * a timeout for all its calls, so the bound is set here, on a thread that is interrupted when it is reached.
	 */
	private ChatResponse call(Prompt prompt, Long timeoutMs) {
		if (timeoutMs == null) {
			return chatModel.call(prompt);
		}
		FutureTask<ChatResponse> task = new FutureTask<>(() -> chatModel.call(prompt));
		Thread.ofVirtual().name("gemini-call").start(task);
		try {
			return task.get(timeoutMs, TimeUnit.MILLISECONDS);
		} catch (TimeoutException e) {
			task.cancel(true);
			throw new IllegalStateException("Gemini gave no answer within " + timeoutMs + " ms", e);
		} catch (InterruptedException e) {
			task.cancel(true);
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Gemini call interrupted", e);
		} catch (ExecutionException e) {
			if (e.getCause() instanceof RuntimeException cause) {
				throw cause;
			}
			throw new IllegalStateException("Gemini call failed: " + e.getCause().getMessage(), e.getCause());
		}
	}

	private GoogleGenAiChatOptions buildOptions(PromptOptions options, RetrievalMode retrievalMode,
			boolean allowWebSearch, String jsonSchema) {
		GoogleGenAiChatOptions.Builder builder = GoogleGenAiChatOptions.builder();
		String model = options == null ? "gemini-2.5-pro" : resolveModel(options);

		if (options != null) {
			builder.model(model);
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
			if (options.getMaxTokens() != null) {
				builder.maxOutputTokens(options.getMaxTokens());
			}
		} else {
			builder.model(model);
			builder.temperature(0.2);
			builder.topP(0.9);
		}

		// Gemini 3 supports structured output together with built-in tools. Older
		// models still keep the safer legacy behavior and rely on prompt-only JSON.
		boolean useGrounding = retrievalMode == RetrievalMode.MODEL_WEB_SEARCH && allowWebSearch;

		if (useGrounding) {
			builder.googleSearchRetrieval(true);
			builder.includeServerSideToolInvocations(true);
			logger.info("Enabled Google Search grounding for Gemini model {}", model);
		}
		if (jsonSchema != null && !jsonSchema.isBlank()
				&& (!useGrounding || supportsStructuredOutputWithGrounding(model))) {
			logger.debug("Enabling JSON structured output with Vertex-compatible schema for Gemini");
			builder.responseMimeType("application/json");
			builder.responseSchema(toVertexResponseSchema(jsonSchema));
		} else if (jsonSchema != null && !jsonSchema.isBlank()) {
			logger.info("Skipped Gemini response schema because model {} does not support structured output with "
					+ "grounding in this provider path", model);
		}

		return builder.build();
	}

	private String toVertexResponseSchema(String jsonSchema) {
		try {
			ObjectNode openApiSchema = JsonSchemaConverter.convertToOpenApiSchema(JsonSchemaConverter.fromJson(jsonSchema));
			JsonSchemaGenerator.convertTypeValuesToUpperCase(openApiSchema);
			return openApiSchema.toPrettyString();
		} catch (RuntimeException e) {
			logger.warn("Could not convert JSON schema to Vertex schema format; using original schema", e);
			return jsonSchema;
		}
	}

	private boolean supportsStructuredOutputWithGrounding(String model) {
		return model != null && model.toLowerCase().startsWith("gemini-3");
	}

	private String resolveModel(PromptOptions options) {
		if (options != null && StringUtils.hasText(options.getModel())) {
			return options.getModel();
		}
		return "gemini-2.5-pro";
	}

	private Prompt buildPrompt(ProviderRequest request, GoogleGenAiChatOptions options) {
		List<org.springframework.ai.chat.messages.Message> messages = new ArrayList<>();
		if (StringUtils.hasText(request.getSystemPrompt())) {
			messages.add(new SystemMessage(request.getSystemPrompt()));
		}
		messages.add(new UserMessage(request.getUserPrompt()));
		return new Prompt(messages, options);
	}

	private Map<String, Object> extractGroundingMetadata(ChatResponse response) {
		if (response == null || response.getResult() == null || response.getResult().getMetadata() == null) {
			logger.debug("No metadata available in response");
			return Map.of();
		}
		// ChatGenerationMetadata usually exposes a map-like view. We copy it to ensure mutability.
        Map<String, Object> metadata = new LinkedHashMap<>();
        try {
             response.getResult().getMetadata().entrySet().forEach(e -> metadata.put(e.getKey(), e.getValue()));

             // Kept at every log level: the proposals keep their search evidence (GOU-5819)
             if (!metadata.containsKey("groundingMetadata") && metadata.containsKey("grounding_metadata")) {
                 metadata.put("groundingMetadata", metadata.get("grounding_metadata"));
             }
             logger.debug("Gemini Metadata Keys: {}", metadata.keySet());
        } catch (Exception e) {
        	logger.warn("Error extractGroundingMetadata  ",e);
        }
		return metadata;
	}

	/**
	 * Adds the model that really answered, the finish reason, the truncation flag and the server-side
	 * tool invocations (Google search calls and their answers) to the metadata. Spring AI keeps the last
	 * two on the assistant message, not on the generation metadata.
	 *
	 * @param response the chat response
	 * @param metadata the metadata to complete
	 */
	private void addAnswerMetadata(ChatResponse response, Map<String, Object> metadata) {
		if (response.getMetadata() != null && StringUtils.hasText(response.getMetadata().getModel())) {
			metadata.put(ProviderResult.META_RESPONSE_MODEL, response.getMetadata().getModel());
		}
		String finishReason = response.getResult().getMetadata() != null
				? response.getResult().getMetadata().getFinishReason()
				: null;
		Map<String, Object> properties = response.getResult().getOutput().getMetadata();
		if (!StringUtils.hasText(finishReason) && properties != null && properties.get("finishReason") != null) {
			finishReason = String.valueOf(properties.get("finishReason"));
		}
		if (StringUtils.hasText(finishReason)) {
			metadata.put(ProviderResult.META_FINISH_REASON, finishReason);
		}
		metadata.put(ProviderResult.META_TRUNCATED, ProviderResult.isTruncatedFinishReason(finishReason));
		if (properties != null && properties.get("serverSideToolInvocations") != null) {
			metadata.put("serverSideToolInvocations", properties.get("serverSideToolInvocations"));
		}
		Usage usage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
		if (usage != null && usage.getTotalTokens() != null && usage.getTotalTokens() > 0) {
			metadata.put(ProviderResult.META_USAGE, usage(usage, searches(metadata.get("serverSideToolInvocations"))));
		}
	}

	/** Gemini counts the reasoning and the tool results beside the answer and the prompt: they are added here. */
	private static ProviderUsage usage(Usage usage, Integer searches) {
		long input = orZero(usage.getPromptTokens());
		long output = orZero(usage.getCompletionTokens());
		Long reasoning = null;
		if (usage instanceof GoogleGenAiUsage google) {
			input += orZero(google.getToolUsePromptTokenCount());
			reasoning = orZero(google.getThoughtsTokenCount());
			output += reasoning;
		}
		return new ProviderUsage(input, output, reasoning, searches);
	}

	private static long orZero(Integer value) {
		return value == null ? 0 : value;
	}

	/**
	 * Counts the search queries, the unit Google bills, not the calls: one call may hold several.
	 *
	 * @param invocations the server-side tool invocations kept by Spring AI, or null
	 * @return the number of queries, or null when the answer tells nothing about its tools
	 */
	private static Integer searches(Object invocations) {
		if (!(invocations instanceof List<?> list)) {
			return null;
		}
		int count = 0;
		for (Object invocation : list) {
			if (invocation instanceof Map<?, ?> map && map.get("args") instanceof Map<?, ?> args
					&& args.get("queries") instanceof List<?> queries) {
				count += queries.size();
			}
		}
		return count;
	}
}
