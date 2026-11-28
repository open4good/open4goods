package org.open4goods.mcpserver.config;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerStreamableHttpProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Fixed one-minute window throttling of the MCP endpoint per client IP.
 *
 * <p>front-api sees every agent call through one shared token and one IP, so the MCP server is
 * the only place where a single agent user can be limited. The client IP is
 * {@code CF-Connecting-IP} when Cloudflare sets it, otherwise the remote address resolved by the
 * forwarded headers. The IP is only used as an in-memory key, never logged.</p>
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger LOGGER = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final String CLOUDFLARE_IP_HEADER = "CF-Connecting-IP";

    private final int requestsPerMinute;
    private final String mcpEndpoint;
    private final Cache<String, AtomicInteger> counters = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(1))
            .maximumSize(100_000)
            .build();

    /**
     * @param properties     server settings ({@code mcp.rate-limit.requests-per-minute})
     * @param httpProperties MCP endpoint path
     */
    public RateLimitFilter(McpServerProperties properties, McpServerStreamableHttpProperties httpProperties) {
        this.requestsPerMinute = properties.getRateLimit().getRequestsPerMinute();
        this.mcpEndpoint = httpProperties.getMcpEndpoint();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return requestsPerMinute <= 0 || !mcpEndpoint.equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        int count = counters.get(clientIp(request), key -> new AtomicInteger()).incrementAndGet();
        if (count > requestsPerMinute) {
            if (count == requestsPerMinute + 1) {
                LOGGER.warn("MCP rate limit of {} requests per minute reached by one client", requestsPerMinute);
            }
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", "60");
            return;
        }
        chain.doFilter(request, response);
    }

    private static String clientIp(HttpServletRequest request) {
        String cloudflareIp = request.getHeader(CLOUDFLARE_IP_HEADER);
        return StringUtils.hasText(cloudflareIp) ? cloudflareIp.trim() : request.getRemoteAddr();
    }
}
