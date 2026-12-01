package org.open4goods.services.wikidataservice.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.services.wikidataservice.config.WikidataServiceProperties;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Error handling of {@link RestWikidataApiClient} against a local HTTP server (GOU-3232): a failure is not an empty
 * result, and a server that does not answer fails within the configured read timeout. At most
 * {@code sparql-max-concurrent-queries} SPARQL queries are in flight, whatever the number of threads (GOU-3242).
 */
class RestWikidataApiClientTest {

    private static final String EMPTY_SPARQL = "{\"results\":{\"bindings\":[]}}";

    private HttpServer server;
    private ExecutorService serverThreads;
    private final AtomicInteger inFlight = new AtomicInteger();
    private final AtomicInteger maxInFlight = new AtomicInteger();
    private final AtomicInteger served = new AtomicInteger();
    private WikidataServiceProperties properties;
    private volatile int status;
    private volatile String body;
    private volatile long delayMs;
    private RestWikidataApiClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::answer);
        // One thread per request: the server must not serialise the queries the client lets through.
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();

        properties = new WikidataServiceProperties();
        properties.setSparqlEndpoint(base + "/sparql");
        properties.setRestApiBase(base + "/w/api.php");
        properties.setReadTimeoutMs(300);
        client = new RestWikidataApiClient(properties);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        serverThreads.shutdownNow();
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
    void entityIsReadFromTheMediaWikiApi() {
        respond(200, "{\"entities\":{\"Q42\":{\"id\":\"Q42\",\"labels\":{}}}}", 0);

        assertThat(client.getEntity("Q42", List.of("en", "fr"))).containsEntry("id", "Q42");
    }

    @Test
    void badRequestIsAnEmptyResult() {
        respond(400, "malformed query", 0);

        assertThat(client.sparqlSelect("SELECT")).isEmpty();
    }

    @Test
    void tenThreadsNeverHaveMoreSparqlQueriesInFlightThanTheLimit() throws Exception {
        properties.setSparqlMaxConcurrentQueries(4);
        properties.setReadTimeoutMs(5000);
        RestWikidataApiClient limited = new RestWikidataApiClient(properties);
        respond(200, EMPTY_SPARQL, 150);

        ExecutorService batchThreads = Executors.newFixedThreadPool(10);
        try {
            List<Future<List<?>>> calls = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                calls.add(batchThreads.submit(() -> limited.sparqlSelect("SELECT ?item WHERE {}")));
            }
            for (Future<List<?>> call : calls) {
                assertThat(call.get(30, TimeUnit.SECONDS)).isEmpty();
            }
        } finally {
            batchThreads.shutdownNow();
        }

        assertThat(served.get()).isEqualTo(30);
        assertThat(maxInFlight.get()).isEqualTo(4);
    }

    @Test
    void entityFetchesAreNotHeldBySparqlSlots() throws Exception {
        properties.setSparqlMaxConcurrentQueries(1);
        properties.setReadTimeoutMs(5000);
        RestWikidataApiClient limited = new RestWikidataApiClient(properties);
        respond(200, "{\"entities\":{}}", 150);

        ExecutorService batchThreads = Executors.newFixedThreadPool(4);
        try {
            List<Future<?>> calls = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                calls.add(batchThreads.submit(() -> limited.getEntity("Q42", List.of("en"))));
            }
            for (Future<?> call : calls) {
                call.get(30, TimeUnit.SECONDS);
            }
        } finally {
            batchThreads.shutdownNow();
        }

        assertThat(maxInFlight.get()).isGreaterThan(1);
    }

    private void respond(int status, String body, long delayMs) {
        this.status = status;
        this.body = body;
        this.delayMs = delayMs;
    }

    private void answer(HttpExchange exchange) throws IOException {
        maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
        try {
            if (delayMs > 0) {
                Thread.sleep(delayMs);
            }
            // Left before the answer is sent: the client may free its slot as soon as it reads the answer.
            inFlight.decrementAndGet();
            served.incrementAndGet();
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
