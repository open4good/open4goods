package org.open4goods.services.prompt.service.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.services.prompt.config.PromptOptions;
import org.open4goods.services.prompt.config.RetrievalMode;
import org.springframework.mock.env.MockEnvironment;

import com.sun.net.httpserver.HttpServer;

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

    private static final String KEY = "sk-proj-secret_123";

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

    /** The provider on a local server giving one answer to every request. */
    private static ProviderResult callAnswering(int status, String body) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            return new OpenAiProvider(null, new MockEnvironment().withProperty("spring.ai.openai.api-key", KEY), null,
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1/responses"))
                    .generateText(new ProviderRequest("k", "system", "user", new PromptOptions(),
                            RetrievalMode.MODEL_WEB_SEARCH, null, true, Map.of()));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void usageKeepsTheTokensAndCountsOnlyTheSearches() throws Exception {
        ProviderResult result = callAnswering(200, """
                {"model": "gpt-5.2", "status": "completed", "output": [
                  {"type": "web_search_call", "action": {"type": "search", "queries": ["froid", "EPREL"]}},
                  {"type": "web_search_call", "action": {"type": "open_page", "url": "https://example.org"}},
                  {"type": "message", "content": [{"type": "output_text", "text": "{}"}]}],
                 "usage": {"input_tokens": 9000, "output_tokens": 2500,
                           "output_tokens_details": {"reasoning_tokens": 1800}}}""");

        assertThat(result.getMetadata()).containsEntry(ProviderResult.META_USAGE,
                new ProviderUsage(9000, 2500, 1800L, 1));
    }

    @Test
    void answerCutWhileReasoningKeepsItsUsage() throws Exception {
        ProviderResult result = callAnswering(200, """
                {"status": "incomplete", "incomplete_details": {"reason": "max_output_tokens"},
                 "output": [{"type": "reasoning", "summary": []}],
                 "usage": {"input_tokens": 9000, "output_tokens": 32000}}""");

        assertThat(result.getContent()).isEmpty();
        assertThat(result.getMetadata()).containsEntry(ProviderResult.META_TRUNCATED, true)
                .containsEntry(ProviderResult.META_USAGE, new ProviderUsage(9000, 32000, null, 0));
    }

    @Test
    void refusedRequestKeepsTheStatusAndTheReasonWithoutTheKey() {
        assertThatThrownBy(() -> callAnswering(400, "{\"error\": {\n \"message\": \"Unsupported parameter: "
                + "'temperature' (key " + KEY + ")\"}}" + "x".repeat(2000)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP 400").hasMessageContaining("Unsupported parameter: 'temperature'")
                .message().doesNotContain(KEY).doesNotContain("secret").hasSizeLessThan(600);
    }
}
