package org.open4goods.services.wikidataservice.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.services.wikidataservice.config.WikidataServiceProperties;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Error handling of {@link RestWikidataApiClient} against a local HTTP server (GOU-3232): a failure is not an empty
 * result, and a server that does not answer fails within the configured read timeout.
 */
class RestWikidataApiClientTest {

    private static final String EMPTY_SPARQL = "{\"results\":{\"bindings\":[]}}";

    private HttpServer server;
    private volatile int status;
    private volatile String body;
    private volatile long delayMs;
    private RestWikidataApiClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::answer);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();

        WikidataServiceProperties properties = new WikidataServiceProperties();
        properties.setSparqlEndpoint(base + "/sparql");
        properties.setRestApiBase(base + "/w/api.php");
        properties.setReadTimeoutMs(300);
        client = new RestWikidataApiClient(properties);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void emptySparqlAnswerIsAnEmptyResult() {
        respond(200, EMPTY_SPARQL, 0);

        assertThat(client.sparqlSelect("SELECT ?item WHERE {}")).isEmpty();
    }

    @Test
    void badGatewayIsAnErrorNotAnEmptyResult() {
        respond(502, "<html>Bad Gateway</html>", 0);

        assertThatThrownBy(() -> client.sparqlSelect("SELECT ?item WHERE {}"))
                .isInstanceOf(WikidataUnavailableException.class);
        assertThatThrownBy(() -> client.getEntity("Q42", List.of("en")))
                .isInstanceOf(WikidataUnavailableException.class);
    }

    @Test
    void slowServerFailsWithinTheReadTimeout() {
        respond(200, EMPTY_SPARQL, 3000);

        long start = System.nanoTime();
        assertThatThrownBy(() -> client.sparqlSelect("SELECT ?item WHERE {}"))
                .isInstanceOf(WikidataUnavailableException.class);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertThat(elapsedMs).isLessThan(2000);
    }

    @Test
    void badRequestIsAnEmptyResult() {
        respond(400, "malformed query", 0);

        assertThat(client.sparqlSelect("SELECT")).isEmpty();
    }

    private void respond(int status, String body, long delayMs) {
        this.status = status;
        this.body = body;
        this.delayMs = delayMs;
    }

    private void answer(HttpExchange exchange) throws IOException {
        try {
            if (delayMs > 0) {
                Thread.sleep(delayMs);
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            // Client gone after its timeout.
        } finally {
            exchange.close();
        }
    }
}
