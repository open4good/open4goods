package org.open4goods.mcpserver.config;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import io.modelcontextprotocol.server.transport.DefaultServerTransportSecurityValidator;
import io.modelcontextprotocol.server.transport.ServerTransportSecurityException;
import io.modelcontextprotocol.server.transport.ServerTransportSecurityValidator;

/**
 * Validates the {@code Origin} header of MCP requests, as the Streamable HTTP transport requires ("Servers MUST
 * validate the Origin header").
 *
 * <p>The check is the SDK's {@link DefaultServerTransportSecurityValidator}: a request without {@code Origin} (or
 * with a blank one) passes, which is how hosted connectors and internal agents call, server to server; a present
 * {@code Origin} must equal one of {@code mcp.allowed-origins} ({@code scheme://host[:port]}, a {@code :*} port
 * suffix accepting any port), otherwise the transport answers HTTP 403. The {@code Host} header is not checked.</p>
 *
 * <p>A rejected origin is logged at WARN, its value only, once per hour and value, so that a legitimate client
 * missing from the list can be found.</p>
 */
@SuppressWarnings("deprecation") // Spring AI 2.0.2 transport only takes this SDK interface.
public final class OriginValidator implements ServerTransportSecurityValidator {

    private static final Logger LOGGER = LoggerFactory.getLogger(OriginValidator.class);
    private static final String ORIGIN_HEADER = "Origin";
    private static final int LOGGED_LENGTH = 100;

    private final DefaultServerTransportSecurityValidator delegate;
    private final Cache<String, Boolean> logged = Caffeine.newBuilder()
            .maximumSize(1_000)
            .expireAfterWrite(Duration.ofHours(1))
            .build();

    /**
     * @param allowedOrigins accepted origins; trailing slashes and case are ignored
     */
    public OriginValidator(List<String> allowedOrigins) {
        this.delegate = DefaultServerTransportSecurityValidator.builder()
                .allowedOrigins(allowedOrigins.stream()
                        .map(origin -> origin.trim().replaceAll("/+$", "").toLowerCase(Locale.ROOT))
                        .filter(origin -> !origin.isEmpty())
                        .toList())
                .build();
    }

    @Override
    public void validateHeaders(Map<String, List<String>> headers) throws ServerTransportSecurityException {
        try {
            delegate.validateHeaders(headers);
        }
        catch (ServerTransportSecurityException exception) {
            String origin = loggable(origin(headers));
            if (logged.asMap().putIfAbsent(origin, Boolean.TRUE) == null) {
                LOGGER.warn("MCP request refused: Origin {} is not in mcp.allowed-origins", origin);
            }
            throw exception;
        }
    }

    private static String origin(Map<String, List<String>> headers) {
        return headers.entrySet().stream()
                .filter(entry -> ORIGIN_HEADER.equalsIgnoreCase(entry.getKey()))
                .map(Map.Entry::getValue)
                .filter(values -> values != null && !values.isEmpty())
                .map(List::getFirst)
                .findFirst()
                .orElse("");
    }

    /**
     * @param origin header value sent by the client
     * @return the value without control characters, at most {@value #LOGGED_LENGTH} characters
     */
    private static String loggable(String origin) {
        String clean = origin.replaceAll("[\\p{Cc}\\p{Cf}]", "?");
        return clean.length() > LOGGED_LENGTH ? clean.substring(0, LOGGED_LENGTH) + "..." : clean;
    }
}
