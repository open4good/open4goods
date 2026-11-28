package org.open4goods.mcpserver.service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends usage events to the Plausible Events API ({@code POST <host>/api/event}), off the request thread, to the
 * dedicated site of the MCP server ({@code mcp.analytics.plausible.domain}, {@code mcp.nudger.fr}).
 *
 * <p>A tool call never waits for Plausible: {@link #submit(UsageEvent)} puts the small, already built event in a
 * bounded queue and returns; when the queue is full the event is dropped. One daemon thread sends the queued events,
 * one at a time, with {@code mcp.analytics.plausible.timeout}. A failure is counted and logged at WARN, at most once
 * a minute.</p>
 *
 * <p>Every event carries the same User-Agent ({@code Nudger-MCP-Server/<version>}) and {@code X-Forwarded-For}
 * ({@value #FORWARDED_FOR}): no address nor User-Agent of an MCP client ever reaches Plausible. Events are non
 * interactive. Visits and visitors of the site are therefore meaningless: its figures are the goals and their
 * properties.</p>
 *
 * <p>The sender is off unless {@code mcp.analytics.plausible.enabled} is true and the JVM runs with the
 * {@value #PRODUCTION_PROFILE} profile. The launcher sets that profile from the host's environment
 * ({@code spring.profiles.active=nudger,<env>}), not from a YAML file, so beta cannot send even with a copy of the
 * prod settings, and a renamed profile stops the events rather than mixing environments.</p>
 */
@Service
public class PlausibleEventSender implements SmartLifecycle {

    /** Constant visitor address of every event: not a client address, the same for all calls. */
    public static final String FORWARDED_FOR = "127.0.0.1";

    /** Prefix of the constant User-Agent of every event. */
    public static final String USER_AGENT_PREFIX = "Nudger-MCP-Server/";

    /** Profile the JVM must run with to send events. */
    public static final String PRODUCTION_PROFILE = "prod";

    /** Counter of the events, tag {@code result}: sent, rejected, failed or overflow. */
    public static final String METRIC = "mcp.analytics.events";

    /** Response header Plausible sets when it drops an event that it acknowledged with 202. */
    static final String DROPPED_HEADER = "x-plausible-dropped";

    /**
     * Below the web server's lifecycles (graceful shutdown and stop, {@code DEFAULT_PHASE - 1024} and
     * {@code - 2048}): the sender starts before the first request and stops after the in-flight requests ended, so
     * the events of the last calls are queued before it stops.
     */
    static final int PHASE = SmartLifecycle.DEFAULT_PHASE - 4096;

    private static final Logger LOGGER = LoggerFactory.getLogger(PlausibleEventSender.class);
    private static final long WARNING_INTERVAL_NANOS = Duration.ofMinutes(1).toNanos();

    private final boolean enabled;
    private final URI endpoint;
    private final String domain;
    private final String userAgent;
    private final Duration timeout;
    private final JsonMapper jsonMapper;
    private final BlockingQueue<UsageEvent> queue;
    private final Counter sent;
    private final Counter rejected;
    private final Counter failed;
    private final Counter overflow;
    private final AtomicLong lastWarning = new AtomicLong(System.nanoTime() - WARNING_INTERVAL_NANOS);
    private final AtomicLong silencedWarnings = new AtomicLong();

    private volatile boolean running;
    private volatile HttpClient http;
    private volatile Thread worker;

    /**
     * @param properties  server settings ({@code mcp.analytics.plausible.*})
     * @param environment active profiles
     * @param registry    meter registry
     * @param jsonMapper  Boot JSON mapper
     * @param version     MCP server version, part of the User-Agent
     */
    public PlausibleEventSender(McpServerProperties properties, Environment environment, MeterRegistry registry,
            JsonMapper jsonMapper, @Value("${spring.ai.mcp.server.version:unknown}") String version) {
        McpServerProperties.Plausible plausible = properties.getAnalytics().getPlausible();
        String disabledReason = disabledReason(plausible,
                environment.acceptsProfiles(Profiles.of(PRODUCTION_PROFILE)));
        this.enabled = disabledReason == null;
        this.endpoint = enabled ? URI.create(stripTrailingSlash(plausible.getHost()) + "/api/event") : null;
        this.domain = plausible.getDomain() == null ? "" : plausible.getDomain().trim();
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
     * @param plausible  Plausible settings
     * @param production whether the JVM runs with the {@value #PRODUCTION_PROFILE} profile
     * @return why events cannot be sent, {@code null} when they can
     */
    static String disabledReason(McpServerProperties.Plausible plausible, boolean production) {
        if (!plausible.isEnabled()) {
            return "mcp.analytics.plausible.enabled is false";
        }
        if (!production) {
            return "the JVM does not run with the '" + PRODUCTION_PROFILE + "' profile";
        }
        if (!StringUtils.hasText(plausible.getHost()) || !plausible.getHost().matches("https?://[^/?#\\s]+/?")) {
            return "mcp.analytics.plausible.host must be the base URL of the Plausible instance (https://host)";
        }
        if (!StringUtils.hasText(plausible.getDomain()) || !plausible.getDomain().trim().matches("[A-Za-z0-9.-]+")) {
            return "mcp.analytics.plausible.domain must be the site domain in Plausible (mcp.nudger.fr)";
        }
        return null;
    }

    /**
     * @return whether events are sent at all; when false, {@link #submit(UsageEvent)} does nothing
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Queues an event without ever blocking.
     *
     * @param event the event, small and already built
     * @return whether the event was queued; {@code false} when disabled or when the queue is full
     */
    public boolean submit(UsageEvent event) {
        if (!enabled || !running) {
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
        running = true;
        Thread thread = new Thread(this::drain, "mcp-plausible-sender");
        thread.setDaemon(true);
        worker = thread;
        thread.start();
    }

    /**
     * Stops taking events, lets the sender thread finish the queue for one timeout at most (an in-flight call
     * included), then stops it; events still queued are dropped.
     */
    @Override
    public void stop() {
        Thread thread = worker;
        if (thread == null) {
            return;
        }
        running = false;
        try {
            thread.join(timeout.toMillis() + 1000);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        thread.interrupt();
        worker = null;
        HttpClient client = http;
        http = null;
        if (client != null) {
            client.shutdownNow();
        }
        if (!queue.isEmpty()) {
            LOGGER.info("{} MCP usage event(s) not sent at shutdown", queue.size());
            queue.clear();
        }
    }

    @Override
    public boolean isRunning() {
        return worker != null;
    }

    @Override
    public int getPhase() {
        return PHASE;
    }

    private void drain() {
        while (true) {
            UsageEvent next;
            try {
                next = running ? queue.poll(1, TimeUnit.SECONDS) : queue.poll();
            }
            catch (InterruptedException e) {
                return;
            }
            if (next == null) {
                if (!running) {
                    return;
                }
                continue;
            }
            try {
                send(next);
            }
            catch (InterruptedException e) {
                return;
            }
            catch (Throwable e) {
                // An Error must not end the thread: later events would pile up and be dropped silently.
                failed.increment();
                warn(e.getClass().getSimpleName());
            }
        }
    }

    private void send(UsageEvent event) throws Exception {
        HttpClient client = http;
        if (client == null) {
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

    /**
     * @param event usage event
     * @return the Events API body; the URL is {@code https://<domain>/<path>}
     */
    Map<String, Object> payload(UsageEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("name", event.name());
        payload.put("domain", domain);
        payload.put("url", "https://" + domain + "/" + event.path());
        payload.put("props", event.props());
        payload.put("interactive", false);
        return payload;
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

    private static String stripTrailingSlash(String value) {
        String trimmed = value == null ? "" : value.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    /**
     * One Plausible event, built on the request thread: a few closed values, never a tool result.
     *
     * @param name  event name, the Plausible goal ({@code MCP call}, {@code MCP init})
     * @param path  path of the event URL, the tool name or {@code initialize}
     * @param props custom properties, closed values only
     */
    public record UsageEvent(String name, String path, Map<String, String> props) {
    }
}
