package org.open4goods.services.wikidataservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.services.wikidataservice.client.RestWikidataApiClient;
import org.open4goods.services.wikidataservice.client.WikidataUnavailableException;
import org.open4goods.services.wikidataservice.config.WikidataServiceProperties;
import org.open4goods.services.wikidataservice.model.WikidataEntity;
import org.open4goods.services.wikidataservice.repository.WikidataEntityRepository;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * GTIN search in the table of every Wikidata GTIN (GOU-4862), against a local HTTP server that counts the SPARQL
 * queries actually sent.
 */
class WikidataSearchServiceTest {

    private static final String NO_ROW = "{\"results\":{\"bindings\":[]}}";

    private HttpServer server;
    private ExecutorService serverThreads;
    private final AtomicInteger sparqlQueries = new AtomicInteger();
    private volatile int sparqlStatus = 200;
    private volatile String sparqlBody = NO_ROW;
    private volatile long sparqlDelayMs;
    private WikidataServiceProperties properties;
    private WikidataSearchService service;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/sparql", exchange -> {
            sparqlQueries.incrementAndGet();
            sleep(sparqlDelayMs);
            send(exchange, sparqlStatus, sparqlBody);
        });
        server.createContext("/w/api.php", exchange -> {
            String qId = exchange.getRequestURI().getQuery().replaceAll(".*&ids=(Q\\d+)&.*", "$1");
            send(exchange, 200, "{\"entities\":{\"" + qId + "\":{\"id\":\"" + qId + "\"}}}");
        });
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();

        properties = new WikidataServiceProperties();
        properties.setSparqlEndpoint(base + "/sparql");
        properties.setRestApiBase(base + "/w/api.php");
        WikidataEntityRepository repository = mock(WikidataEntityRepository.class);
        when(repository.findByGtins(anyString())).thenReturn(List.of());
        when(repository.findById(anyString())).thenReturn(Optional.empty());
        RestWikidataApiClient client = new RestWikidataApiClient(properties);
        service = new WikidataSearchService(client, repository,
                new WikidataLookupService(client, repository, new WikidataParser(properties.getLanguages()), properties),
                properties);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
        serverThreads.shutdownNow();
    }

    @Test
    void tenThreadsSearchingAThousandProductsSendOneSparqlQuery() throws Exception {
        sparqlBody = rows("Q7", "3760000000500");
        sparqlDelayMs = 200;

        List<Optional<WikidataEntity>> results = searchThousandProducts();

        assertThat(sparqlQueries).hasValue(1);
        assertThat(results.stream().flatMap(Optional::stream).map(WikidataEntity::getQId)).containsExactly("Q7");
    }

    @Test
    void leadingZerosDoNotPreventTheMatch() {
        sparqlBody = rows("Q1", "08806086155229", "Q2", "012345678905", "Q3", "4006381333931");

        assertThat(qIdOf("8806086155229")).isEqualTo("Q1");
        assertThat(qIdOf("08806086155229")).isEqualTo("Q1");
        assertThat(qIdOf("0012345678905")).isEqualTo("Q2");
        assertThat(qIdOf("04006381333931")).isEqualTo("Q3");
    }

    @Test
    void nonNumericValuesAreIgnored() {
        sparqlBody = rows("Q1", "978-2809822403", "Q2", "O0899152", "Q3", "0000", "Q4", "4006381333931");

        assertThat(service.searchByGtin("978-2809822403")).isEmpty();
        assertThat(service.searchByGtin("0000")).isEmpty();
        assertThat(service.searchByGtin("9782809822403")).isEmpty();
        assertThat(qIdOf("4006381333931")).isEqualTo("Q4");
    }

    @Test
    void failedFirstLoadFailsEveryProductWithASingleQuery() throws Exception {
        sparqlStatus = 502;
        sparqlDelayMs = 200;
        assertThatThrownBy(this::searchThousandProducts).hasCauseInstanceOf(WikidataUnavailableException.class);
        assertUnavailable();

        assertThat(sparqlQueries).hasValue(1);
    }

    @Test
    void answerWithoutUsableGtinIsAFailureNotAMiss() {
        for (String body : List.of(NO_ROW, rows("Q1", "O0899152"))) {
            sparqlBody = body;
            properties.setCircuitBreakerOpenDurationMs(0);
            assertUnavailable();
        }
        properties.setCircuitBreakerOpenDurationMs(600_000);
        assertUnavailable();
        assertUnavailable();

        assertThat(sparqlQueries).hasValue(3);
    }

    @Test
    void tableIsLoadedOnceWikidataAnswersAgainAfterTheDelay() throws InterruptedException {
        properties.setCircuitBreakerOpenDurationMs(1);
        sparqlStatus = 502;
        assertUnavailable();

        sparqlStatus = 200;
        sparqlBody = rows("Q1", "4006381333931");
        Thread.sleep(10);

        assertThat(qIdOf("4006381333931")).isEqualTo("Q1");
    }

    @Test
    void failedReloadKeepsThePreviousTable() {
        properties.setGtinIndexRefreshInHours(0);
        sparqlBody = rows("Q1", "4006381333931");
        assertThat(qIdOf("4006381333931")).isEqualTo("Q1");

        sparqlBody = NO_ROW;
        for (int i = 0; i < 5; i++) {
            assertThat(qIdOf("4006381333931")).isEqualTo("Q1");
            assertThat(service.searchByGtin("3760000000017")).isEmpty();
        }

        assertThat(sparqlQueries).as("first load, then one failed reload").hasValue(2);
    }

    @Test
    void expiredTableIsReplaced() {
        properties.setGtinIndexRefreshInHours(0);
        sparqlBody = rows("Q1", "4006381333931");
        assertThat(qIdOf("4006381333931")).isEqualTo("Q1");

        sparqlBody = rows("Q2", "3760000000017");

        assertThat(qIdOf("3760000000017")).isEqualTo("Q2");
        assertThat(service.searchByGtin("4006381333931")).isEmpty();
    }

    private List<Optional<WikidataEntity>> searchThousandProducts() throws Exception {
        ExecutorService batchThreads = Executors.newFixedThreadPool(10);
        try {
            List<Future<Optional<WikidataEntity>>> calls = new ArrayList<>();
            for (int i = 0; i < 1000; i++) {
                String gtin = String.valueOf(3_760_000_000_000L + i);
                calls.add(batchThreads.submit(() -> service.searchByGtin(gtin)));
            }
            batchThreads.shutdown();
            assertThat(batchThreads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
            List<Optional<WikidataEntity>> results = new ArrayList<>();
            for (Future<Optional<WikidataEntity>> call : calls) {
                results.add(call.get());
            }
            return results;
        } finally {
            batchThreads.shutdownNow();
        }
    }

    private void assertUnavailable() {
        assertThatThrownBy(() -> service.searchByGtin("3760000000017"))
                .isInstanceOf(WikidataUnavailableException.class);
    }

    private String qIdOf(String gtin) {
        return service.searchByGtin(gtin).map(WikidataEntity::getQId).orElse(null);
    }

    /** @param qIdsAndGtins alternating Q-id and GTIN */
    private static String rows(String... qIdsAndGtins) {
        return Stream.iterate(0, i -> i < qIdsAndGtins.length, i -> i + 2)
                .map(i -> "{\"item\":{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/entity/" + qIdsAndGtins[i]
                        + "\"},\"gtin\":{\"type\":\"literal\",\"value\":\"" + qIdsAndGtins[i + 1] + "\"}}")
                .collect(Collectors.joining(",", "{\"results\":{\"bindings\":[", "]}}"));
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
