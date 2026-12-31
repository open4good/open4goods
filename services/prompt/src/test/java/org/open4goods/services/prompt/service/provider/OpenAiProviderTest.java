package org.open4goods.services.prompt.service.provider;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.services.prompt.config.PromptOptions;
import org.open4goods.services.prompt.config.RetrievalMode;

/**
 * Tests how {@link OpenAiProvider} talks to the Responses API, used for the prompts with web search.
 */
class OpenAiProviderTest {

    private static final String ANSWER = """
            {"model": "gpt-5.2-2025-12-11", "status": "%s", "incomplete_details": %s, "output": [
              {"type": "reasoning", "summary": []},
              {"type": "web_search_call", "action": {"type": "search", "query": "froid", "queries": ["froid", "EPREL"]}},
              {"type": "message", "content": [{"type": "output_text", "text": "{\\"criteria\\":[]}"}]}
            ]}""";

    private final OpenAiProvider provider = new OpenAiProvider(null, null, null);

    @Test
    void contentIsReadAfterTheSearchCalls() throws Exception {
        assertThat(provider.extractContent(ANSWER.formatted("completed", "null"))).isEqualTo("{\"criteria\":[]}");
    }

    @Test
    void metadataKeepsTheRealModelAndTheSearches() {
        Map<String, Object> metadata = provider.responsesMetadata(ANSWER.formatted("completed", "null"));

        assertThat(metadata).containsEntry(ProviderResult.META_RESPONSE_MODEL, "gpt-5.2-2025-12-11")
                .containsEntry(ProviderResult.META_FINISH_REASON, "completed")
                .containsEntry(ProviderResult.META_TRUNCATED, false)
                .containsEntry(ProviderResult.META_SEARCH_QUERIES, List.of("froid", "EPREL"));
    }

    @Test
    void answerCutByTheTokenLimitIsMarkedTruncated() {
        assertThat(provider.responsesMetadata(
                ANSWER.formatted("incomplete", "{\"reason\": \"max_output_tokens\"}")))
                .containsEntry(ProviderResult.META_FINISH_REASON, "max_output_tokens")
                .containsEntry(ProviderResult.META_TRUNCATED, true);
    }

    @Test
    void inputUsesTheContentTypeOfTheResponsesApi() {
        ProviderRequest request = new ProviderRequest("k", "system", "user", new PromptOptions(),
                RetrievalMode.MODEL_WEB_SEARCH, null, true, Map.of());

        assertThat(provider.buildInput(request)).extracting(message -> message.get("content")).containsExactly(
                List.of(Map.of("type", "input_text", "text", "system")),
                List.of(Map.of("type", "input_text", "text", "user")));
    }
}
