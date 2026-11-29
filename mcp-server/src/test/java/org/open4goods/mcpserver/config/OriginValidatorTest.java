package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import io.modelcontextprotocol.server.transport.ServerTransportSecurityException;

/**
 * Origin normalization on both sides of the comparison, and a WARN that cannot flood the log.
 */
class OriginValidatorTest {

    private final AtomicLong now = new AtomicLong();
    private final OriginValidator validator = new OriginValidator(
            List.of("https://Claude.ai/", "http://localhost:*", " https://chatgpt.com:443 "), now::get);

    @Test
    void caseTrailingSlashAndDefaultPortDoNotMatter() {
        for (String origin : new String[] { "https://claude.ai", "HTTPS://CLAUDE.AI/", "https://claude.ai:443",
                "https://chatgpt.com", "http://localhost:6274" }) {
            assertThatCode(() -> validator.validateHeaders(headers(origin))).as(origin).doesNotThrowAnyException();
        }
        assertThatCode(() -> validator.validateHeaders(Map.of())).doesNotThrowAnyException();
        assertThatCode(() -> validator.validateHeaders(headers(" "))).doesNotThrowAnyException();
    }

    @Test
    void foreignOriginsAndOtherPortsAreRefused() {
        for (String origin : new String[] { "https://evil.example", "https://claude.ai.evil.example",
                "https://claude.ai:8443", "http://claude.ai", "null" }) {
            assertThatThrownBy(() -> validator.validateHeaders(headers(origin))).as(origin)
                    .isInstanceOfSatisfying(ServerTransportSecurityException.class,
                            exception -> assertThat(exception.getStatusCode()).isEqualTo(403));
        }
    }

    @Test
    void atMostOneWarnLinePerMinuteWithTheCountOfTheOthers() {
        assertThat(validator.refusalLog("https://a.example")).isEqualTo(
                "MCP request refused: Origin https://a.example is not in mcp.allowed-origins (0 other refusals not "
                        + "logged since the previous line)");
        for (int refusal = 0; refusal < 1_000; refusal++) {
            now.addAndGet(TimeUnit.MILLISECONDS.toNanos(50));
            assertThat(validator.refusalLog("https://new-" + refusal + ".example")).isNull();
        }
        now.addAndGet(TimeUnit.SECONDS.toNanos(10));
        assertThat(validator.refusalLog("https://b.example\r\nforged")).isEqualTo(
                "MCP request refused: Origin https://b.example??forged is not in mcp.allowed-origins (1000 other "
                        + "refusals not logged since the previous line)");
    }

    private static Map<String, List<String>> headers(String origin) {
        return Map.of("origin", List.of(origin));
    }
}
