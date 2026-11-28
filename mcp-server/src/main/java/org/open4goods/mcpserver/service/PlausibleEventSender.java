package org.open4goods.mcpserver.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends usage events to the Plausible Events API ({@code POST <host>/api/event}), off the request thread.
 *
 * <p>A tool call never waits for Plausible: {@link #submit(Supplier)} puts the event in a bounded queue and returns;
 * when the queue is full the event is dropped. One daemon thread builds and sends the queued events, one at a time,
 * with {@code mcp.analytics.plausible.timeout}. A failure is counted and logged at WARN, at most once a minute.</p>
 *
 * <p>The site's visitor figures stay clean (see {@code docs/operations/mcp-usage.md}):</p>
 * <ul>
 * <li>every event carries the same User-Agent ({@code Nudger-MCP-Server/<version>}) and the same
 * {@code X-Forwarded-For} ({@value #FORWARDED_FOR}): Plausible counts a visitor with a daily hash of the address and
 * the User-Agent (and the hostname of the URL, always the same here), so all MCP events are one visitor a day,
 * whoever calls;</li>
 * <li>events are non interactive ({@code interactive: false}): they do not count in the bounce rate;</li>
 * <li>their URL is {@code <mcp.site-base-url>/mcp-server/<name>}, a prefix no page of the site uses, to filter them
 * out of the site's statistics.</li>
 * </ul>
 *
 * <p>No address nor User-Agent of the MCP client is ever sent. The sender is off unless
 * {@code mcp.analytics.plausible.enabled} is true, the host and domain are set, and the domain is the host of
 * {@code mcp.site-base-url}, so beta (links to beta.nudger.fr) cannot send to the nudger.fr site.</p>
 */
@Service
public class PlausibleEventSender implements SmartLifecycle {

    /** Path prefix of every event URL. */
    public static final String EVENT_PATH = "/mcp-server/";

    /** Constant visitor address of every event: not a client address, the same for all calls. */
    public static final String FORWARDED_FOR = "127.0.0.1";

    /** Prefix of the constant User-Agent of every event. */
    public static final String USER_AGENT_PREFIX = "Nudger-MCP-Server/";

    /** Response header Plausible sets when it drops an event that it acknowledged with 202. */
    static final String DROPPED_HEADER = "x-plausible-dropped";

    /** Counter of the events, tag {@code result}: sent, rejected, failed or overflow. */
    public static final String METRIC = "mcp.analytics.events";

    private static final Logger LOGGER = LoggerFactory.getLogger(PlausibleEventSender.class);
    private static final long WARNING_INTERVAL_NANOS = Duration.ofMinutes(1).toNanos();

    private final boolean enabled;
    private final URI endpoint;
    private final String domain;
    private final String eventBaseUrl;
    private final String userAgent;
    private final Duration timeout;
    private final JsonMapper jsonMapper;
    private final BlockingQueue<Supplier<UsageEvent>> queue;
    private final Counter sent;
    private final Counter rejected;
    private final Counter failed;
    private final Counter overflow;
    private final AtomicLong lastWarning = new AtomicLong(System.nanoTime() - WARNING_INTERVAL_NANOS);
    private final AtomicLong silencedWarnings = new AtomicLong();

    private volatile HttpClient http;
    private volatile Thread worker;

    /**
     * @param properties server settings ({@code mcp.analytics.plausible.*}, {@code mcp.site-base-url})
     * @param registry   meter registry
     * @param jsonMapper Boot JSON mapper
     * @param version    MCP server version, part of the User-Agent
     */
    public PlausibleEventSender(McpServerProperties properties, MeterRegistry registry, JsonMapper jsonMapper,
            @Value("${spring.ai.mcp.server.version:unknown}") String version) {
        McpServerProperties.Plausible plausible = properties.getAnalytics().getPlausible();
        String siteBaseUrl = stripTrailingSlash(properties.getSiteBaseUrl());
        String disabledReason = disabledReason(plausible, siteBaseUrl);
        this.enabled = disabledReason == null;
        this.endpoint = enabled ? URI.create(stripTrailingSlash(plausible.getHost()) + "/api/event") : null;
        this.domain = plausible.getDomain();
        this.eventBaseUrl = siteBaseUrl + EVENT_PATH;
        this.userAgent = USER_AGENT_PREFIX + McpClientNames.version(version);
        this.timeout = plausible.getTimeout();
        this.jsonMapper = jsonMapper;
        this.queue = new ArrayBlockingQueue<>(Math.max(1, plausible.getQueueCapacity()));
        this.sent = counter(registry, "sent");
        this.rejected = counter(registry, "rejected");
        this.failed = counter(registry, "failed");
        this.overflow = counter(registry, "overflow");
        if (enabled) {
            LOGGER.info("MCP usage events sent to Plausible site {} on {}", domain, endpoint.getHost());
        }
        else if (plausible.isEnabled()) {
            LOGGER.warn("MCP usage events not sent to Plausible: {}", disabledReason);
        }
    }

    /**
     * @param plausible   Plausible settings
     * @param siteBaseUrl {@code mcp.site-base-url} without trailing slash
     * @return why events cannot be sent, {@code null} when they can
     */
    static String disabledReason(McpServerProperties.Plausible plausible, String siteBaseUrl) {
        if (!plausible.isEnabled()) {
            return "mcp.analytics.plausible.enabled is false";
        }
        if (!StringUtils.hasText(plausible.getHost()) || !plausible.getHost().matches("https?://[^/?#\\s]+/?")) {
            return "mcp.analytics.plausible.host must be the base URL of the Plausible instance (https://host)";
        }
        if (!StringUtils.hasText(plausible.getDomain())) {
            return "mcp.analytics.plausible.domain is empty";
        }
        String siteHost = siteHost(siteBaseUrl);
        if (!plausible.getDomain().trim().equalsIgnoreCase(siteHost)) {
            return "mcp.analytics.plausible.domain must be the host of mcp.site-base-url (" + siteHost + ")";
        }
        return null;
    }

    /**
     * @return whether events are sent at all; when false, {@link #submit(Supplier)} does nothing
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Queues an event without ever blocking. The supplier runs later, on the sender thread: building the event
     * (reading a tool result) stays off the request thread too.
     *
     * @param event builds the event; may return {@code null} to send nothing
     * @return whether the event was queued; {@code false} when disabled or when the queue is full
     */
    public boolean submit(Supplier<UsageEvent> event) {
        if (!enabled) {
            return false;
        }
        if (queue.offer(event)) {
            return true;
        }
        overflow.increment();
        warn("queue full (" + queue.size() + " events waiting), event dropped");
        return false;
    }

    @Override
    public void start() {
        if (!enabled || worker != null) {
            return;
        }
        http = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build();
        Thread thread = new Thread(this::drain, "mcp-plausible-sender");
        thread.setDaemon(true);
        worker = thread;
        thread.start();
    }

    @Override
    public void stop() {
        Thread thread = worker;
        worker = null;
        if (thread != null) {
            thread.interrupt();
        }
        HttpClient client = http;
        http = null;
        if (client != null) {
            client.shutdownNow();
        }
    }

    @Override
    public boolean isRunning() {
        return worker != null;
    }

    private void drain() {
        while (!Thread.currentThread().isInterrupted()) {
            Supplier<UsageEvent> next;
            try {
                next = queue.take();
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            send(next);
        }
    }

    private void send(Supplier<UsageEvent> supplier) {
        HttpClient client = http;
        if (client == null) {
            return;
        }
        try {
            UsageEvent event = supplier.get();
            if (event == null) {
                return;
            }
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .header("User-Agent", userAgent)
                    .header("X-Forwarded-For", FORWARDED_FOR)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(jsonMapper.writeValueAsBytes(payload(event))))
                    .build();
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() / 100 != 2) {
                failed.increment();
                warn("Plausible answered HTTP " + response.statusCode());
            }
            else if ("1".equals(response.headers().firstValue(DROPPED_HEADER).orElse(null))) {
                rejected.increment();
                warn("Plausible dropped the event (" + DROPPED_HEADER + ": 1), see docs/operations/mcp-usage.md");
            }
            else {
                sent.increment();
            }
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        catch (Exception e) {
            // Never the payload nor the exception message: only its type.
            failed.increment();
            warn(e.getClass().getSimpleName());
        }
    }

    /**
     * @param event usage event
     * @return the Events API body
     */
    Map<String, Object> payload(UsageEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("name", event.name());
        payload.put("domain", domain);
        payload.put("url", eventBaseUrl + event.path());
        payload.put("props", event.props());
        payload.put("interactive", false);
        return payload;
    }

    /**
     * @return the constant User-Agent of every event
     */
    String userAgent() {
        return userAgent;
    }

    private void warn(String reason) {
        long now = System.nanoTime();
        long last = lastWarning.get();
        if (now - last >= WARNING_INTERVAL_NANOS && lastWarning.compareAndSet(last, now)) {
            LOGGER.warn("MCP usage event not recorded by Plausible: {} ({} similar warning(s) silenced)", reason,
                    silencedWarnings.getAndSet(0));
        }
        else {
            silencedWarnings.incrementAndGet();
        }
    }

    private static Counter counter(MeterRegistry registry, String result) {
        return Counter.builder(METRIC)
                .description("MCP usage events for Plausible")
                .tag("result", result)
                .register(registry);
    }

    private static String siteHost(String siteBaseUrl) {
        try {
            String host = URI.create(siteBaseUrl).getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        }
        catch (IllegalArgumentException e) {
            return "";
        }
    }

    private static String stripTrailingSlash(String value) {
        String trimmed = value == null ? "" : value.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    /**
     * One Plausible event.
     *
     * @param name  event name, the Plausible goal ({@code MCP call}, {@code MCP init})
     * @param path  end of the event URL, after {@value PlausibleEventSender#EVENT_PATH}
     * @param props custom properties, bounded values only
     */
    public record UsageEvent(String name, String path, Map<String, String> props) {
    }
}
