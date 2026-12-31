package org.open4goods.services.prompt.service.provider;

import java.util.Map;

import org.open4goods.services.prompt.config.GenAiServiceType;

/**
 * Provider result with response metadata.
 */
public class ProviderResult {

    /** Metadata key: the model the provider says really answered, which may differ from the requested one. */
    public static final String META_RESPONSE_MODEL = "responseModel";
    /** Metadata key: the provider's raw finish reason ({@code STOP}, {@code MAX_TOKENS}, {@code length}...). */
    public static final String META_FINISH_REASON = "finishReason";
    /** Metadata key: {@code Boolean.TRUE} when the answer was cut by the output token limit. */
    public static final String META_TRUNCATED = "truncated";
    /** Metadata key: the web search queries the provider ran, as a list of strings. */
    public static final String META_SEARCH_QUERIES = "webSearchQueries";
    /** Metadata key: the cost of the call in US dollars, when the provider reports it. */
    public static final String META_COST_USD = "costUsd";
    /** Metadata key: the tokens and searches of the call, as a {@link ProviderUsage}. */
    public static final String META_USAGE = "usage";

    private final GenAiServiceType provider;
    private final String model;
    private final String rawResponse;
    private final String content;
    private final Map<String, Object> metadata;

    public ProviderResult(GenAiServiceType provider, String model, String rawResponse, String content,
                          Map<String, Object> metadata) {
        this.provider = provider;
        this.model = model;
        this.rawResponse = rawResponse;
        this.content = content;
        this.metadata = metadata;
    }

    /**
     * Tells whether a provider finish reason means the answer was cut by the output token limit.
     *
     * @param finishReason Gemini {@code MAX_TOKENS}, OpenAI chat {@code length}, OpenAI Responses
     *                     {@code max_output_tokens}, Claude {@code max_tokens}; may be null
     * @return true when the answer is incomplete
     */
    public static boolean isTruncatedFinishReason(String finishReason) {
        if (finishReason == null) {
            return false;
        }
        String reason = finishReason.trim().toLowerCase(java.util.Locale.ROOT);
        return reason.equals("max_tokens") || reason.equals("length") || reason.equals("max_output_tokens");
    }

    public GenAiServiceType getProvider() {
        return provider;
    }

    public String getModel() {
        return model;
    }

    public String getRawResponse() {
        return rawResponse;
    }

    public String getContent() {
        return content;
    }

    public Map<String, Object> getMetadata() {
        return metadata;
    }
}
