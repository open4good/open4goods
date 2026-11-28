package org.open4goods.agentrunner.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * End-to-end test of the asynchronous API with a fake Claude CLI.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RunApiIntegrationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static Path cli;
    private static Path workRoot;

    @LocalServerPort
    int port;

    @BeforeAll
    static void fakeCli() throws Exception {
        Path dir = Files.createTempDirectory("fakecli");
        workRoot = Files.createTempDirectory("runs");
        cli = dir.resolve("claude");
        Files.writeString(cli, "#!/bin/sh\ncat >/dev/null\nsleep 1\necho '{\"type\":\"result\",\"is_error\":false,"
                + "\"structured_output\":{\"ok\":true},\"total_cost_usd\":0.1}'\n");
        Files.setPosixFilePermissions(cli, PosixFilePermissions.fromString("rwxr-xr-x"));
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) throws Exception {
        registry.add("runner.token", () -> "secret");
        registry.add("runner.claude.binary", () -> cli.toString());
        registry.add("runner.claude.api-key", () -> "k");
        registry.add("runner.work-root", () -> workRoot.toString());
    }

    private HttpResponse<String> call(String method, String path, String token, String body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        b.header("Content-Type", "application/json");
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static final String BODY = "{\"runType\":\"grill\",\"provider\":\"claude-code\",\"prompt\":\"q\","
            + "\"jsonSchema\":{\"type\":\"object\"},\"timeoutSeconds\":20}";

    @Test
    void requiresTheSharedToken() throws Exception {
        assertThat(call("POST", "/runs", null, BODY).statusCode()).isEqualTo(401);
        assertThat(call("POST", "/runs", "wrong", BODY).statusCode()).isEqualTo(401);
        assertThat(call("GET", "/runs/x", null, null).statusCode()).isEqualTo(401);
    }

    @Test
    void rejectsInvalidRequestAndUnknownRun() throws Exception {
        assertThat(call("POST", "/runs", "secret", "{\"runType\":\"x\"}").statusCode()).isEqualTo(400);
        assertThat(call("GET", "/runs/unknown", "secret", null).statusCode()).isEqualTo(404);
    }

    @Test
    void runIsAcceptedThenCompletes() throws Exception {
        HttpResponse<String> accepted = call("POST", "/runs", "secret", BODY);
        assertThat(accepted.statusCode()).isEqualTo(202);
        String id = MAPPER.readTree(accepted.body()).path("runId").asString();

        JsonNode view = MAPPER.readTree(call("GET", "/runs/" + id, "secret", null).body());
        assertThat(view.path("status").asString()).isIn("QUEUED", "RUNNING");

        for (int i = 0; i < 100 && !"SUCCEEDED".equals(view.path("status").asString()); i++) {
            Thread.sleep(100);
            view = MAPPER.readTree(call("GET", "/runs/" + id, "secret", null).body());
        }
        assertThat(view.path("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(view.path("result").path("ok").asBoolean()).isTrue();
        assertThat(view.path("costUsd").asDouble()).isEqualTo(0.1);
        try (var files = Files.list(workRoot)) {
            assertThat(files.toList()).as("run directories are deleted").isEmpty();
        }
    }

    @Test
    void healthIsOpen() throws Exception {
        assertThat(call("GET", "/actuator/health", null, null).statusCode()).isEqualTo(200);
    }
}
