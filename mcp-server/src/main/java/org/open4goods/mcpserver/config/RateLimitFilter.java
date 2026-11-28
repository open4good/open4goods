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
import org.springframework.web.filter.OncePerRequestFilter;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Fixed one-minute window throttling of the MCP endpoint, per client address and in total.
 *
 * <p>Hosted connectors (Claude, ChatGPT) call from their vendor's servers, so one address may carry
 * many users: the per address limit is generous and only stops a single abuser. The global limit
 * protects front-api, which sees every agent call through one token and one address. The client
 * address comes from {@link ClientIpResolver}; it is an in-memory key only, never logged.</p>
 *
 * <p>Requests received by the internal listener ({@link InternalListenerConfig}) are not throttled nor
 * counted: the filter tells them apart by the local port of the connection, which a client cannot forge.</p>
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger LOGGER = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final String GLOBAL_KEY = "*";

    private final int requestsPerMinute;
    private final int globalRequestsPerMinute;
    private final String mcpEndpoint;
    private final int internalPort;
    private final ClientIpResolver clientIpResolver;
    private final Cache<String, AtomicInteger> counters = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(1))
            .maximumSize(100_000)
            .build();

    /**
     * @param properties       server settings ({@code mcp.rate-limit.*})
     * @param httpProperties   MCP endpoint path
     * @param clientIpResolver client address resolution
     */
    public RateLimitFilter(McpServerProperties properties, McpServerStreamableHttpProperties httpProperties,
            ClientIpResolver clientIpResolver) {
        this.requestsPerMinute = properties.getRateLimit().getRequestsPerMinute();
        this.globalRequestsPerMinute = properties.getRateLimit().getGlobalRequestsPerMinute();
        this.mcpEndpoint = httpProperties.getMcpEndpoint();
        McpServerProperties.InternalListener internalListener = properties.getInternalListener();
        this.internalPort = internalListener.isEnabled() ? internalListener.getPort() : -1;
        this.clientIpResolver = clientIpResolver;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !mcpEndpoint.equals(request.getRequestURI()) || isInternal(request);
    }

    /**
     * @param request current request
     * @return whether it came through the internal listener; the local port is the connector's, never a header
     */
    private boolean isInternal(HttpServletRequest request) {
        return internalPort > 0 && request.getLocalPort() == internalPort;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (exceeded(clientIpResolver.clientIp(request), requestsPerMinute, "one client")
                || exceeded(GLOBAL_KEY, globalRequestsPerMinute, "all clients")) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", "60");
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean exceeded(String key, int limit, String scope) {
        if (limit <= 0) {
            return false;
        }
        int count = counters.get(key, unused -> new AtomicInteger()).incrementAndGet();
        if (count == limit + 1) {
            LOGGER.warn("MCP rate limit of {} requests per minute reached by {}", limit, scope);
        }
        return count > limit;
    }
}
