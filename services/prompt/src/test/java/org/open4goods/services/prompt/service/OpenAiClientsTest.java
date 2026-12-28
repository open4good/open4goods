package org.open4goods.services.prompt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.services.prompt.dto.openai.BatchJobResponse;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import com.sun.net.httpserver.HttpServer;

/**
 * Tests {@link OpenAiFilesClient} and {@link OpenAiBatchClient} against a local HTTP server.
 */
class OpenAiClientsTest {

    private static final String BATCH = """
            {"id":"batch_1","object":"batch","status":"completed","input_file_id":"file-1","output_file_id":"file-2",
             "created_at":1700000000,"completed_at":null,"request_counts":{"total":2,"completed":2,"failed":0},
             "metadata":null,"added_by_openai_later":true}""";

    @TempDir
    Path tempDir;

    /** Requests received: method, path, headers of interest, then body. */
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final CountDownLatch released = new CountDownLatch(1);
    private HttpServer server;
    private String baseUrl;
    private MockEnvironment environment;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        environment = new MockEnvironment()
                .withProperty("spring.ai.openai.api-key", "test-key")
                .withProperty("spring.ai.openai.batch.endpoint", baseUrl + "/batches");
    }

    @AfterEach
    void stopServer() {
        released.countDown();
        server.stop(0);
    }

    @Test
    void submitsABatchFromAnUploadedFile() throws IOException {
        respond("/files", 200, "{\"id\":\"file-1\",\"object\":\"file\",\"bytes\":9,\"created_at\":1700000000}");
        respond("/batches", 200, BATCH);
        Path input = Files.writeString(tempDir.resolve("input.jsonl"), "{\"a\":\"\u00e9\"}");

        BatchJobResponse job = batchClient(Duration.ofSeconds(10)).submitBatch(input.toFile());

        assertThat(job.id()).isEqualTo("batch_1");
        assertThat(job.requestCounts().total()).isEqualTo(2);
        assertThat(job.completedAt()).isNull();
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0)).startsWith("POST /files Bearer test-key multipart/form-data;boundary=")
                .contains("name=\"file\"; filename=\"input.jsonl\"", "{\"a\":\"\u00e9\"}", "name=\"purpose\"", "batch");
        assertThat(requests.get(1)).isEqualTo("POST /batches Bearer test-key application/json "
                + "{\"input_file_id\":\"file-1\",\"endpoint\":\"/v1/chat/completions\",\"completion_window\":\"24h\",\"metadata\":null}");
    }

    @Test
    void downloadsTheOutputOfABatch() {
        respond("/batches/batch_1", 200, BATCH);
        respond("/files/file-2/content", 200, "{\"line\":1}\n{\"line\":2}\n");

        assertThat(batchClient(Duration.ofSeconds(10)).downloadBatchOutput("batch_1"))
                .isEqualTo("{\"line\":1}\n{\"line\":2}\n");
        assertThat(requests).allSatisfy(request -> assertThat(request).startsWith("GET ").contains("Bearer test-key"));
    }

    @Test
    void httpErrorsKeepTheirStatusAndBody() throws IOException {
        respond("/files", 401, "{\"error\":\"key\"}");
        respond("/batches", 500, "{\"error\":\"down\"}");
        Path input = Files.writeString(tempDir.resolve("input.jsonl"), "{}");

        assertThatThrownBy(() -> filesClient(Duration.ofSeconds(10)).uploadFile(input.toFile(), "batch"))
                .isInstanceOf(HttpClientErrorException.Unauthorized.class);
        assertThatThrownBy(() -> batchClient(Duration.ofSeconds(10)).getBatchStatus("batch_1"))
                .isInstanceOfSatisfying(HttpServerErrorException.InternalServerError.class,
                        e -> assertThat(e.getResponseBodyAsString()).contains("down"));
    }

    @Test
    void aSilentServerEndsInATimeout() {
        server.createContext("/", exchange -> {
            try (exchange) {
                released.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        assertThatThrownBy(() -> filesClient(Duration.ofMillis(200)).downloadFileContent("file-2"))
                .isInstanceOf(ResourceAccessException.class).hasCauseInstanceOf(SocketTimeoutException.class);
        assertThatThrownBy(() -> batchClient(Duration.ofMillis(200)).getBatchStatus("batch_1"))
                .isInstanceOf(ResourceAccessException.class).hasCauseInstanceOf(SocketTimeoutException.class);
    }

    /** Both classes have a second constructor for these tests: Spring must still pick the public one. */
    @Test
    void springCreatesBothClients() {
        try (var context = new AnnotationConfigApplicationContext(OpenAiFilesClient.class, OpenAiBatchClient.class)) {
            assertThat(context.getBean(OpenAiBatchClient.class)).isNotNull();
        }
    }

    private OpenAiFilesClient filesClient(Duration readTimeout) {
        return new OpenAiFilesClient(environment, baseUrl + "/files", readTimeout);
    }

    private OpenAiBatchClient batchClient(Duration readTimeout) {
        return new OpenAiBatchClient(filesClient(readTimeout), environment, readTimeout);
    }

    private void respond(String path, int status, String json) {
        server.createContext(path, exchange -> {
            try (exchange) {
                requests.add(String.join(" ", exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                        exchange.getRequestHeaders().getFirst("Authorization"),
                        exchange.getRequestHeaders().getFirst("Content-Type"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            }
        });
    }
}
