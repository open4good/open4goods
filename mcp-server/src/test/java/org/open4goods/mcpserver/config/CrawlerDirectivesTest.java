package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * {@code /robots.txt} disallows everything without using the quota, and every response, the MCP endpoint's and a
 * throttled one included, carries {@code X-Robots-Tag: noindex, nofollow}. Own limit of one request per minute, so
 * its counters are not shared with another test context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "mcp.rate-limit.requests-per-minute=1", "mcp.front-api-url=http://127.0.0.1:1" })
class CrawlerDirectivesTest {

    private static final String TOOLS_LIST = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void robotsTxtDisallowsEverythingOutsideTheQuota() throws Exception {
        for (int i = 0; i < 3; i++) {
            HttpResponse<String> robots = send(HttpRequest.newBuilder(uri("/robots.txt")).GET());
            assertThat(robots.statusCode()).isEqualTo(200);
            assertThat(robots.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/plain");
            assertThat(robots.body()).isEqualTo("User-agent: *\nDisallow: /\n");
            assertThat(robots.headers().firstValue("X-Robots-Tag")).hasValue("noindex, nofollow");
        }
        HttpResponse<String> head = send(HttpRequest.newBuilder(uri("/robots.txt"))
                .method("HEAD", HttpRequest.BodyPublishers.noBody()));
        assertThat(head.statusCode()).isEqualTo(200);
        assertThat(head.body()).isEmpty();

        // The quota of one request is still whole: the MCP endpoint answers, then throttles.
        HttpResponse<String> mcp = post();
        assertThat(mcp.statusCode()).isEqualTo(200);
        assertThat(mcp.body()).contains("\"tools\"");
        assertThat(mcp.headers().firstValue("X-Robots-Tag")).hasValue("noindex, nofollow");

        HttpResponse<String> throttled = post();
        assertThat(throttled.statusCode()).isEqualTo(429);
        assertThat(throttled.headers().firstValue("X-Robots-Tag")).hasValue("noindex, nofollow");

        // A crawler's GET on an install URL, the page Google listed.
        HttpResponse<String> crawled = send(HttpRequest.newBuilder(uri("/mcp?client=mistral")).GET());
        assertThat(crawled.headers().firstValue("X-Robots-Tag")).hasValue("noindex, nofollow");
    }

    private HttpResponse<String> post() throws Exception {
        return send(HttpRequest.newBuilder(uri("/mcp?client=claude"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(TOOLS_LIST)));
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String pathAndQuery) {
        return URI.create("http://localhost:" + port + pathAndQuery);
    }
}
