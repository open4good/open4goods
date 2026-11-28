package org.open4goods.mcpserver.config;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 * suffix accepting any port), otherwise the transport answers HTTP 403. Both the configured and the received
 * origins are normalized first ({@link #normalize(String)}): case, a trailing slash and the default port of the
 * scheme do not matter. The {@code Host} header is not checked.</p>
 *
 * <p>A rejected origin is logged at WARN, its value only, so that a legitimate client missing from the list can be
 * found. At most one line per minute is written, with the number of refusals left unlogged since the previous one:
 * a client sending a new origin per request cannot flood the log.</p>
 */
@SuppressWarnings("deprecation") // Spring AI 2.0.2 transport only takes this SDK interface.
public final class OriginValidator implements ServerTransportSecurityValidator {

    private static final Logger LOGGER = LoggerFactory.getLogger(OriginValidator.class);
    private static final String ORIGIN_HEADER = "Origin";
    private static final int LOGGED_LENGTH = 100;
    private static final long LOG_INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(1);

    private final DefaultServerTransportSecurityValidator delegate;
    private final LongSupplier nanoTime;
    private long lastLog;
    private boolean logged;
    private int unlogged;

    /**
     * @param allowedOrigins accepted origins
     */
    public OriginValidator(List<String> allowedOrigins) {
        this(allowedOrigins, System::nanoTime);
    }

    /**
     * @param allowedOrigins accepted origins
     * @param nanoTime       monotonic time source of the log interval, replaced in tests
     */
    OriginValidator(List<String> allowedOrigins, LongSupplier nanoTime) {
        this.delegate = DefaultServerTransportSecurityValidator.builder()
                .allowedOrigins(allowedOrigins.stream()
                        .map(OriginValidator::normalize)
                        .filter(origin -> !origin.isEmpty())
                        .toList())
                .build();
        this.nanoTime = nanoTime;
    }

    @Override
    public void validateHeaders(Map<String, List<String>> headers) throws ServerTransportSecurityException {
        String origin = origin(headers);
        if (origin.isBlank()) {
            return;
        }
        try {
            delegate.validateHeaders(Map.of(ORIGIN_HEADER, List.of(normalize(origin))));
        }
        catch (ServerTransportSecurityException exception) {
            String line = refusalLog(origin);
            if (line != null) {
                LOGGER.warn("{}", line);
            }
            throw exception;
        }
    }

    /**
     * @param origin a configured or received origin
     * @return the origin trimmed, lower case, without trailing slash nor the default port of its scheme
     */
    static String normalize(String origin) {
        String value = origin == null ? "" : origin.trim().replaceAll("/+$", "").toLowerCase(Locale.ROOT);
        if (value.startsWith("https://") && value.endsWith(":443")) {
            return value.substring(0, value.length() - ":443".length());
        }
        if (value.startsWith("http://") && value.endsWith(":80")) {
            return value.substring(0, value.length() - ":80".length());
        }
        return value;
    }

    /**
     * @param origin refused origin, as received
     * @return the WARN line to write, or {@code null} when a line was written less than a minute ago (the refusal is
     *         then counted for the next line)
     */
    synchronized String refusalLog(String origin) {
        long now = nanoTime.getAsLong();
        if (logged && now - lastLog < LOG_INTERVAL_NANOS) {
            unlogged++;
            return null;
        }
        String line = "MCP request refused: Origin " + loggable(origin) + " is not in mcp.allowed-origins ("
                + unlogged + " other refusals not logged since the previous line)";
        logged = true;
        lastLog = now;
        unlogged = 0;
        return line;
    }

    private static String origin(Map<String, List<String>> headers) {
        return headers.entrySet().stream()
                .filter(entry -> ORIGIN_HEADER.equalsIgnoreCase(entry.getKey()))
                .map(Map.Entry::getValue)
                .filter(values -> values != null && !values.isEmpty())
                .map(List::getFirst)
                .filter(value -> value != null)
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
