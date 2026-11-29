package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keys and budgets of the throttling, on the filter itself: IPv6 clients count per /64, and a request rejected by one
 * limit consumes neither.
 */
class RateLimitFilterTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void twoAddressesOfOneIpv6Slash64ShareOneBudget() throws Exception {
        RateLimitFilter filter = filter(2, 0);

        assertThat(RateLimitFilter.key("2001:db8:1:2::1")).isEqualTo(RateLimitFilter.key("2001:db8:1:2:ffff:abcd::9"))
                .isEqualTo("20010db800010002/64");
        assertThat(RateLimitFilter.key("2001:db8:1:3::1")).isNotEqualTo(RateLimitFilter.key("2001:db8:1:2::1"));
        assertThat(RateLimitFilter.key("203.0.113.7")).isEqualTo("203.0.113.7");

        assertThat(call(filter, "2001:db8:1:2::1").getStatus()).isEqualTo(200);
        assertThat(call(filter, "2001:db8:1:2:aaaa::2").getStatus()).isEqualTo(200);
        assertThat(call(filter, "2001:db8:1:2:bbbb::3").getStatus()).isEqualTo(429);
        // Another /64 has its own budget.
        assertThat(call(filter, "2001:db8:1:3::1").getStatus()).isEqualTo(200);
    }

    @Test
    void aRequestRejectedForOneClientDoesNotUseTheGlobalBudget() throws Exception {
        RateLimitFilter filter = filter(1, 3);

        assertThat(call(filter, "203.0.113.1").getStatus()).isEqualTo(200);
        for (int call = 0; call < 5; call++) {
            assertThat(call(filter, "203.0.113.1").getStatus()).isEqualTo(429);
        }
        // Two of the three global requests are left for the other clients.
        assertThat(call(filter, "203.0.113.2").getStatus()).isEqualTo(200);
        assertThat(call(filter, "203.0.113.3").getStatus()).isEqualTo(200);
        assertThat(call(filter, "203.0.113.4").getStatus()).isEqualTo(429);
    }

    @Test
    void aRequestRejectedByTheGlobalLimitDoesNotUseTheClientBudget() throws Exception {
        AtomicLong now = new AtomicLong();
        RateLimitFilter filter = filter(2, 1, now);

        assertThat(call(filter, "203.0.113.1").getStatus()).isEqualTo(200);
        // The global window (started at 0 s) is full: client 2 is refused twice from 10 s, its own window start.
        now.set(TimeUnit.SECONDS.toNanos(10));
        assertThat(call(filter, "203.0.113.2").getStatus()).isEqualTo(429);
        assertThat(call(filter, "203.0.113.2").getStatus()).isEqualTo(429);
        // At 61 s a new global window opens while client 2's window runs until 70 s: had the two refusals used its
        // budget of 2, it would be refused now.
        now.set(TimeUnit.SECONDS.toNanos(61));
        assertThat(call(filter, "203.0.113.2").getStatus()).isEqualTo(200);
    }

    @Test
    void theClientWindowRefusesItsThirdRequestWithinTheMinute() throws Exception {
        AtomicLong now = new AtomicLong();
        RateLimitFilter filter = filter(2, 0, now);

        assertThat(call(filter, "203.0.113.2").getStatus()).isEqualTo(200);
        assertThat(call(filter, "203.0.113.2").getStatus()).isEqualTo(200);
        now.set(TimeUnit.SECONDS.toNanos(45));
        MockHttpServletResponse refused = call(filter, "203.0.113.2");
        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(refused.getHeader("Retry-After")).isEqualTo("15");
        now.set(TimeUnit.SECONDS.toNanos(60));
        assertThat(call(filter, "203.0.113.2").getStatus()).isEqualTo(200);
    }

    @Test
    void aThrottledRequestGetsAJsonRpcErrorAndTheSecondsLeft() throws Exception {
        RateLimitFilter filter = filter(1, 0);
        call(filter, "203.0.113.1");

        MockHttpServletResponse response = call(filter, "203.0.113.1");

        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getContentType()).startsWith("application/json");
        int retryAfter = Integer.parseInt(response.getHeader("Retry-After"));
        assertThat(retryAfter).isBetween(1, 60);
        JsonNode body = jsonMapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
        assertThat(body.path("jsonrpc").asString()).isEqualTo("2.0");
        assertThat(body.path("id").isNull()).isTrue();
        assertThat(body.path("error").path("code").asInt()).isEqualTo(RateLimitFilter.RATE_LIMITED_CODE);
        assertThat(body.path("error").path("message").asString())
                .isEqualTo("Trop de requêtes vers Nudger : réessaie dans " + retryAfter + " s.");
    }

    @Test
    void everyPathOfThePublicPortIsCountedButTheActuator() throws Exception {
        RateLimitFilter filter = filter(1, 0);

        assertThat(call(filter, "203.0.113.1", "/whatever").getStatus()).isEqualTo(200);
        assertThat(call(filter, "203.0.113.1", "/mcp").getStatus()).isEqualTo(429);
        assertThat(call(filter, "203.0.113.1", "/actuator/health").getStatus()).isEqualTo(200);
    }

    private static RateLimitFilter filter(int perClient, int global) {
        return filter(perClient, global, new AtomicLong());
    }

    private static RateLimitFilter filter(int perClient, int global, AtomicLong now) {
        McpServerProperties properties = new McpServerProperties();
        properties.getRateLimit().setRequestsPerMinute(perClient);
        properties.getRateLimit().setGlobalRequestsPerMinute(global);
        return new RateLimitFilter(properties, new ClientIpResolver(properties), now::get);
    }

    private static MockHttpServletResponse call(RateLimitFilter filter, String peer) throws Exception {
        return call(filter, peer, "/mcp");
    }

    private static MockHttpServletResponse call(RateLimitFilter filter, String peer, String path) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setServletPath(path);
        request.setRemoteAddr(peer);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
