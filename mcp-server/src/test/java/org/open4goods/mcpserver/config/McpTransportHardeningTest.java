package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a client sees of the transport when it sends something wrong: no Java internals in a 400, tool errors said
 * once, and browser origins checked.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "mcp.rate-limit.requests-per-minute=1000", "mcp.front-api-url=http://127.0.0.1:1" })
class McpTransportHardeningTest {

    private static final String TOOLS_LIST = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void malformedMessagesGetAJsonRpcErrorWithoutStackTrace() throws Exception {
        for (String body : new String[] { "{not json", "[" + TOOLS_LIST + "]", "{\"jsonrpc\":\"2.0\",\"id\":1}" }) {
            HttpResponse<String> response = post(body, null);

            assertThat(response.statusCode()).as(body).isEqualTo(400);
            assertThat(response.body()).as(body)
                    .doesNotContain("stackTrace")
                    .doesNotContain("java.")
                    .doesNotContain("org.springframework")
                    .doesNotContain("io.modelcontextprotocol")
                    .doesNotContain("McpError")
                    .doesNotContain("RateLimitFilter");
            JsonNode error = jsonMapper.readTree(response.body());
            assertThat(error.path("code").asInt()).as(body).isEqualTo(-32600);
            assertThat(error.path("message").asString()).as(body).isNotBlank();
            assertThat(error.propertyNames()).as(body).containsOnly("code", "message");
        }
    }

    @Test
    void aToolErrorIsSaidOnce() throws Exception {
        // Valid for the inputSchema, refused by the server: two GTINs, but the same one.
        HttpResponse<String> response = post("""
                {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"compare_products",
                 "arguments":{"gtins":["4242005321452"," 4242005321452"]}}}
                """, null);

        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode result = jsonMapper.readTree(response.body()).path("result");
        assertThat(result.path("isError").asBoolean()).isTrue();
        // The SDK writes the message, a line separator and the root cause message, which is empty for our errors.
        assertThat(result.path("content").path(0).path("text").asString())
                .isEqualTo("Donne entre 2 et 3 GTIN différents." + System.lineSeparator());
    }

    @Test
    void aForeignBrowserOriginIsRefusedWhileServerToServerAndListedOriginsPass() throws Exception {
        HttpResponse<String> foreign = post(TOOLS_LIST, "https://evil.example");
        assertThat(foreign.statusCode()).isEqualTo(403);
        assertThat(foreign.body()).doesNotContain("tools");

        HttpResponse<String> noOrigin = post(TOOLS_LIST, null);
        assertThat(noOrigin.statusCode()).isEqualTo(200);
        assertThat(jsonMapper.readTree(noOrigin.body()).path("result").path("tools").isEmpty()).isFalse();

        assertThat(post(TOOLS_LIST, "https://claude.ai").statusCode()).isEqualTo(200);
        assertThat(post(TOOLS_LIST, "https://chatgpt.com").statusCode()).isEqualTo(200);
        assertThat(post(TOOLS_LIST, "https://claude.ai.evil.example").statusCode()).isEqualTo(403);
    }

    private HttpResponse<String> post(String body, String origin) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/mcp?client=claude"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (origin != null) {
            request.header("Origin", origin);
        }
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
