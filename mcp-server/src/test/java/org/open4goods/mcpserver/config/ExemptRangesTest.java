package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.service.StubHttpServer;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import tools.jackson.databind.json.JsonMapper;

/**
 * OpenAI's published list, read over HTTP: a valid one replaces the current one whole, any other leaves it in place.
 */
class ExemptRangesTest {

    private static final String LIST = """
            {"creationTime":"2026-12-28T00:00:00.000000","prefixes":[{"ipv4Prefix":"203.0.113.16/28"},
             {"ipv6Prefix":"2001:db8:5::/48"}]}
            """;

    private final StubHttpServer source = StubHttpServer.start();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private Instant now = Instant.parse("2026-12-28T10:00:00Z");
    private ExemptRanges ranges;

    @BeforeEach
    void setUp() {
        McpServerProperties properties = new McpServerProperties();
        properties.getRateLimit().setOpenaiRangesUrl(source.host() + "/list.json");
        ranges = new ExemptRanges(properties, JsonMapper.builder().build(), new Clock() {

            @Override
            public ZoneId getZone() {
                return ZoneId.of("Europe/Paris");
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now;
            }
        }, registry);
    }

    @AfterEach
    void close() {
        ranges.stop();
        source.close();
    }

    @Test
    void aValidListReplacesTheBundledOne() {
        assertThat(ranges.contains("203.0.113.20")).isFalse();
        // The bundled copy was published days before: its age says so until the first reading.
        assertThat(age()).isGreaterThan(Duration.ofDays(1).toSeconds());

        source.answer(200, LIST);
        ranges.refresh();

        assertThat(ranges.contains("203.0.113.20")).isTrue();
        assertThat(ranges.contains("203.0.113.32")).isFalse();
        assertThat(ranges.contains("2001:db8:5:1::1")).isTrue();
        assertThat(ranges.contains("2001:db8:6::1")).isFalse();
        assertThat(age()).isZero();

        // The next list drops the ranges it no longer holds.
        source.answer(200, "{\"prefixes\":[{\"ipv4Prefix\":\"198.51.100.0/24\"}]}");
        ranges.refresh();
        assertThat(ranges.contains("198.51.100.1")).isTrue();
        assertThat(ranges.contains("203.0.113.20")).isFalse();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            500 | {"prefixes":[{"ipv4Prefix":"198.51.100.0/24"}]}
            302 | {"prefixes":[{"ipv4Prefix":"198.51.100.0/24"}]}
            200 | <html>maintenance</html>
            200 | {"prefixes":[{"ipv4Prefix":"198.51.100.0/24"}
            200 | []
            200 | {"prefixes":[]}
            200 | {"prefixes":[{"ipv4Prefix":"198.51.100.0/24"},{"other":"x"}]}
            200 | {"prefixes":[{"ipv4Prefix":"198.51.100.0/24"},{"ipv4Prefix":"/"}]}
            200 | {"prefixes":[{"ipv4Prefix":"198.51.100.0/24"},{"ipv4Prefix":"example.org/24"}]}
            200 | {"prefixes":[{"ipv4Prefix":"198.51.100.0/24"},{"ipv4Prefix":"198.51.0.0/15"}]}
            200 | {"prefixes":[{"ipv4Prefix":"198.51.100.0/24"},{"ipv6Prefix":"2001:db8::/31"}]}
            200 | {"prefixes":[{"ipv4Prefix":"198.51.100.0/24"},{"ipv4Prefix":"2001:db8::/32"}]}
            """)
    void anUnusableListLeavesTheLastValidOne(int status, String body) {
        source.answer(200, LIST);
        ranges.refresh();
        now = now.plusSeconds(3600);

        source.answer(status, body);
        ranges.refresh();

        assertThat(source.arrivals()).isEqualTo(2);
        assertThat(ranges.contains("203.0.113.20")).isTrue();
        assertThat(ranges.contains("198.51.100.1")).isFalse();
        assertThat(age()).isEqualTo(3600);
    }

    @Test
    void aListTooLargeLeavesTheLastValidOne() {
        source.answer(200, LIST);
        ranges.refresh();

        source.answer(200, "{\"prefixes\":[{\"ipv4Prefix\":\"198.51.100.0/24\"}],\"padding\":\""
                + "x".repeat(ExemptRanges.MAX_LIST_BYTES) + "\"}");
        ranges.refresh();

        assertThat(ranges.contains("203.0.113.20")).isTrue();
        assertThat(ranges.contains("198.51.100.1")).isFalse();
    }

    @Test
    void theReadingRunsOnItsOwnThread() {
        source.answer(200, LIST);
        source.hold();

        // Returns although the source does not answer.
        ranges.start();
        assertThat(ranges.contains("203.0.113.20")).isFalse();

        await().atMost(Duration.ofSeconds(10)).until(() -> source.arrivals() == 1);
        source.release();
        await().atMost(Duration.ofSeconds(10)).until(() -> ranges.contains("203.0.113.20"));
    }

    private double age() {
        return registry.get(ExemptRanges.AGE_METRIC).gauge().value();
    }
}
