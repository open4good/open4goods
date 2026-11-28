package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.service.PlausibleEventSender.UsageEvent;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends to a stub Plausible: the Events API body and the constant headers, the beta guard, and a full queue that
 * drops events instead of blocking the caller.
 */
class PlausibleEventSenderTest {

    private static final UsageEvent EVENT = new UsageEvent("MCP call", "get_product",
            Map.of("tool", "get_product", "outcome", "ok"));

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private StubPlausible plausible;
    private PlausibleEventSender sender;

    @BeforeEach
    void startStub() {
        plausible = StubPlausible.start();
    }

    @AfterEach
    void stop() {
        if (sender != null) {
            sender.stop();
        }
        plausible.close();
    }

    @Test
    void sendsANonInteractiveEventUnderTheMcpServerPrefixWithConstantVisitorHeaders() {
        sender = start(properties("https://nudger.fr/", 10));

        assertThat(sender.submit(() -> EVENT)).isTrue();

        await().atMost(Duration.ofSeconds(5)).until(() -> plausible.received().size() == 1);
        StubPlausible.Received request = plausible.received().getFirst();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.path()).isEqualTo("/api/event");
        assertThat(request.headers()).containsEntry("user-agent", "Nudger-MCP-Server/0.1.0")
                .containsEntry("x-forwarded-for", "127.0.0.1")
                .containsEntry("content-type", "application/json");
        JsonNode body = jsonMapper.readTree(request.body());
        assertThat(body.path("name").asString()).isEqualTo("MCP call");
        assertThat(body.path("domain").asString()).isEqualTo("nudger.fr");
        assertThat(body.path("url").asString()).isEqualTo("https://nudger.fr/mcp-server/get_product");
        assertThat(body.path("interactive").isBoolean()).isTrue();
        assertThat(body.path("interactive").asBoolean()).isFalse();
        assertThat(body.path("props").path("tool").asString()).isEqualTo("get_product");
        await().atMost(Duration.ofSeconds(5)).until(() -> count("sent") == 1);
    }

    @Test
    void disabledSenderMakesNoHttpCall() {
        McpServerProperties properties = properties("https://nudger.fr", 10);
        properties.getAnalytics().getPlausible().setEnabled(false);
        sender = start(properties);

        assertThat(sender.isEnabled()).isFalse();
        assertThat(sender.isRunning()).isFalse();
        assertThat(sender.submit(() -> EVENT)).isFalse();
        assertThat(plausible.received()).isEmpty();
    }

    @Test
    void betaCannotSendToTheNudgerSite() {
        // Beta hands out beta.nudger.fr links: a nudger.fr domain there would mix beta calls into the prod site.
        McpServerProperties properties = properties("https://beta.nudger.fr", 10);
        sender = start(properties);

        assertThat(sender.isEnabled()).isFalse();
        assertThat(sender.submit(() -> EVENT)).isFalse();
        assertThat(PlausibleEventSender.disabledReason(properties.getAnalytics().getPlausible(), "https://beta.nudger.fr"))
                .contains("host of mcp.site-base-url (beta.nudger.fr)");
        assertThat(plausible.received()).isEmpty();
    }

    @Test
    void fullQueueDropsEventsWithoutBlocking() {
        plausible.hold();
        sender = start(properties("https://nudger.fr", 2));
        int accepted = 0;

        long start = System.nanoTime();
        for (int i = 0; i < 50; i++) {
            if (sender.submit(() -> EVENT)) {
                accepted++;
            }
        }
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(elapsed).isLessThan(Duration.ofSeconds(1));
        // Two queued, plus the one the sender thread may already be sending.
        assertThat(accepted).isBetween(2, 3);
        assertThat(count("overflow")).isEqualTo(50 - accepted);
        plausible.release();
        int sent = accepted;
        await().atMost(Duration.ofSeconds(10)).until(() -> count("sent") == sent);
    }

    @Test
    void eventDroppedByPlausibleIsCountedAsRejected() {
        plausible.dropping(true);
        sender = start(properties("https://nudger.fr", 10));

        sender.submit(() -> EVENT);

        await().atMost(Duration.ofSeconds(5)).until(() -> count("rejected") == 1);
        assertThat(count("sent")).isZero();
    }

    private PlausibleEventSender start(McpServerProperties properties) {
        PlausibleEventSender started = new PlausibleEventSender(properties, registry, jsonMapper, "0.1.0");
        started.start();
        return started;
    }

    private McpServerProperties properties(String siteBaseUrl, int queueCapacity) {
        McpServerProperties properties = new McpServerProperties();
        properties.setSiteBaseUrl(siteBaseUrl);
        McpServerProperties.Plausible plausibleSettings = properties.getAnalytics().getPlausible();
        plausibleSettings.setEnabled(true);
        plausibleSettings.setHost(plausible.host());
        plausibleSettings.setDomain("nudger.fr");
        plausibleSettings.setQueueCapacity(queueCapacity);
        plausibleSettings.setTimeout(Duration.ofSeconds(15));
        return properties;
    }

    private double count(String result) {
        return registry.get(PlausibleEventSender.METRIC).tag("result", result).counter().count();
    }
}
