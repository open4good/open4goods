package org.open4goods.mcpserver.config;

import java.io.IOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Fixed one-minute window throttling of the public listener, per client and in total.
 *
 * <p>Every request of the public port is counted, whatever its path: comparing the raw request URI with
 * {@code /mcp} let {@code /%6Dcp} or {@code /mcp;x=1} reach the endpoint unthrottled, since the router decodes
 * the path. Only two kinds of requests are exempt:</p>
 * <ul>
 * <li>requests received by the internal listener ({@link InternalListenerConfig}), told apart by the local port of
 * the connection, which a client cannot forge;</li>
 * <li>actuator requests (servlet path, decoded and normalised like the routing), never proxied by Caddy and never
 * calling front-api, so that health probes keep answering under a flood.</li>
 * </ul>
 * <p>{@code /robots.txt} never reaches this filter: {@link CrawlerDirectivesFilter} answers it first.</p>
 *
 * <p>Hosted connectors (Claude, ChatGPT) call from their vendor's servers, so one address may carry many users:
 * the per client limit is generous and only stops a single abuser. The client is the address from
 * {@link ClientIpResolver}, an IPv6 address counting for its whole /64 (one subscriber's prefix). The global
 * limit is a hard cap that protects front-api, of which the clients outside {@link ExemptRanges} (the hosted
 * assistants) only use a part, so that scripts never take the assistants' room; its counter lives outside the
 * size-bounded per client cache, so it is never evicted. A request rejected by one limit consumes neither. A rejected
 * request gets HTTP 429, a JSON-RPC error body and a {@code Retry-After} equal to the seconds left in the window that
 * rejected it.</p>
 *
 * <p>The filter resolves the client once and leaves it in the request ({@link #CLIENT_ATTRIBUTE}) for the budget of
 * tool calls, which {@link ObservedServerTransport} applies once the JSON-RPC message is parsed.</p>
 *
 * <p>Client addresses are in-memory keys only, never logged.</p>
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    /** Implementation-defined JSON-RPC server error code of a throttled request. */
    static final int RATE_LIMITED_CODE = -32000;

    /** Request attribute holding the {@link Client} of a request of the public port. */
    static final String CLIENT_ATTRIBUTE = RateLimitFilter.class.getName() + ".client";

    private static final Logger LOGGER = LoggerFactory.getLogger(RateLimitFilter.class);
    private static final String ACTUATOR_PATH = "/actuator";
    private static final long WINDOW_NANOS = TimeUnit.MINUTES.toNanos(1);
    private static final int IPV6_PREFIX_BYTES = 8;

    private final int requestsPerMinute;
    private final int globalRequestsPerMinute;
    private final int nonExemptRequestsPerMinute;
    private final int internalPort;
    private final ClientIpResolver clientIpResolver;
    private final ExemptRanges exemptRanges;
    private final LongSupplier nanoTime;
    private final GlobalWindow global = new GlobalWindow();
    private final Cache<String, Window> clients = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofMinutes(2))
            .maximumSize(100_000)
            .build();

    /**
     * @param properties       server settings ({@code mcp.rate-limit.*}, {@code mcp.internal-listener.*})
     * @param clientIpResolver client address resolution
     * @param exemptRanges     addresses of the hosted assistants
     */
    @Autowired
    public RateLimitFilter(McpServerProperties properties, ClientIpResolver clientIpResolver,
            ExemptRanges exemptRanges) {
        this(properties, clientIpResolver, exemptRanges, System::nanoTime);
    }

    /**
     * @param properties       server settings
     * @param clientIpResolver client address resolution
     * @param exemptRanges     addresses of the hosted assistants
     * @param nanoTime         monotonic time source, replaced in tests
     */
    RateLimitFilter(McpServerProperties properties, ClientIpResolver clientIpResolver, ExemptRanges exemptRanges,
            LongSupplier nanoTime) {
        this.requestsPerMinute = properties.getRateLimit().getRequestsPerMinute();
        this.globalRequestsPerMinute = properties.getRateLimit().getGlobalRequestsPerMinute();
        this.nonExemptRequestsPerMinute = properties.getRateLimit().getGlobalNonExemptRequestsPerMinute();
        McpServerProperties.InternalListener internalListener = properties.getInternalListener();
        this.internalPort = internalListener.isEnabled() ? internalListener.getPort() : -1;
        this.clientIpResolver = clientIpResolver;
        this.exemptRanges = exemptRanges;
        this.nanoTime = nanoTime;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return isInternal(request) || isActuator(request);
    }

    /**
     * @param request current request
     * @return whether it came through the internal listener; the local port is the connector's, never a header
     */
    private boolean isInternal(HttpServletRequest request) {
        return internalPort > 0 && request.getLocalPort() == internalPort;
    }

    private static boolean isActuator(HttpServletRequest request) {
        String path = request.getServletPath();
        return path != null && (path.equals(ACTUATOR_PATH) || path.startsWith(ACTUATOR_PATH + "/"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        long now = nanoTime.getAsLong();
        String address = clientIpResolver.clientIp(request);
        Client caller = new Client(key(address), exemptRanges.contains(address));
        request.setAttribute(CLIENT_ATTRIBUTE, caller);
        Window client = requestsPerMinute > 0 ? clients.get(caller.key(), unused -> new Window()) : null;
        long clientWait = client == null ? 0 : client.tryAcquire(now, requestsPerMinute);
        if (clientWait > 0) {
            reject(response, clientWait);
            return;
        }
        long globalWait = globalRequestsPerMinute > 0 ? global.tryAcquire(now, caller.exempt()) : 0;
        if (globalWait > 0) {
            if (client != null) {
                // The request is not served: it must not use the client's budget either.
                client.release(now);
            }
            reject(response, globalWait);
            return;
        }
        chain.doFilter(request, response);
    }

    private static void reject(HttpServletResponse response, long waitNanos) throws IOException {
        long seconds = Math.max(1, (waitNanos + TimeUnit.SECONDS.toNanos(1) - 1) / TimeUnit.SECONDS.toNanos(1));
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(seconds));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":" + RATE_LIMITED_CODE
                + ",\"message\":\"Trop de requêtes vers Nudger : réessaie dans " + seconds + " s.\"}}");
    }

    /**
     * @param address client address from {@link ClientIpResolver}
     * @return the throttling key: the address itself, or {@code <first 64 bits>/64} for an IPv6 address
     */
    static String key(String address) {
        InetAddress parsed = ClientIpResolver.literal(address);
        if (parsed instanceof Inet6Address) {
            byte[] bytes = parsed.getAddress();
            return HexFormat.of().formatHex(bytes, 0, IPV6_PREFIX_BYTES) + "/64";
        }
        return parsed == null ? String.valueOf(address) : parsed.getHostAddress();
    }

    /**
     * The client of a request, in memory only.
     *
     * @param key    throttling key of its address
     * @param exempt whether its address belongs to a hosted assistant ({@link ExemptRanges})
     */
    record Client(String key, boolean exempt) {
    }

    /**
     * The window of all clients together. One window for the cap and the part of the non exempt clients: with a window
     * each, scripts could spend two parts within one window of the cap.
     */
    private final class GlobalWindow {

        private long start;
        private int count;
        private int nonExemptCount;
        private boolean started;
        private boolean warned;

        synchronized long tryAcquire(long now, boolean exempt) {
            if (!started || now - start >= WINDOW_NANOS) {
                started = true;
                start = now;
                count = 0;
                nonExemptCount = 0;
                warned = false;
            }
            boolean partSpent = !exempt && nonExemptRequestsPerMinute > 0
                    && nonExemptCount >= nonExemptRequestsPerMinute;
            if (partSpent || count >= globalRequestsPerMinute) {
                if (!warned) {
                    warned = true;
                    LOGGER.warn("MCP rate limit of {} requests per minute reached by {}",
                            partSpent ? nonExemptRequestsPerMinute : globalRequestsPerMinute,
                            partSpent ? "all non exempt clients" : "all clients");
                }
                return Math.max(1, start + WINDOW_NANOS - now);
            }
            count++;
            if (!exempt) {
                nonExemptCount++;
            }
            return 0;
        }
    }

    /**
     * The fixed one-minute window of one client, which starts with its first request. It counts accepted requests only.
     */
    static final class Window {

        private long start;
        private int count;
        private boolean started;
        private boolean warned;

        /**
         * @param now   current {@link System#nanoTime()}
         * @param limit accepted requests per window
         * @return 0 when the request is accepted and counted, else the nanoseconds left in the window
         */
        synchronized long tryAcquire(long now, int limit) {
            if (!started || now - start >= WINDOW_NANOS) {
                started = true;
                start = now;
                count = 0;
                warned = false;
            }
            if (count >= limit) {
                if (!warned) {
                    warned = true;
                    LOGGER.warn("MCP rate limit of {} requests per minute reached by one client", limit);
                }
                return Math.max(1, start + WINDOW_NANOS - now);
            }
            count++;
            return 0;
        }

        /**
         * Gives back a request counted at {@code acquiredAt}, if its window is still the current one.
         *
         * @param acquiredAt time passed to the accepted {@link #tryAcquire(long, int)}
         */
        synchronized void release(long acquiredAt) {
            if (started && acquiredAt - start < WINDOW_NANOS && acquiredAt >= start && count > 0) {
                count--;
            }
        }
    }
}
