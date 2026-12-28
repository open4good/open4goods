package org.open4goods.mcpserver.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.open4goods.mcpserver.config.ClientIpResolver.Cidr;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Addresses exempt from the per address tool call budget: the published ranges of the hosted assistants, whose
 * servers carry many users behind one address. Only the address counts, never the User-Agent nor {@code ?client=},
 * which any script can copy.
 *
 * <p>Anthropic's ranges are settings ({@code mcp.rate-limit.anthropic-ranges}). OpenAI publishes a list that changes
 * ({@code mcp.rate-limit.openai-ranges-url}): the server starts with the copy bundled in the JAR, then reads the list
 * once ready and every {@code mcp.rate-limit.openai-ranges-refresh}, on its own thread. A list is taken whole or not at
 * all: an unreadable, empty or too large one, or one holding a prefix wider than /{@value #MIN_IPV4_PREFIX} (IPv4) or
 * /{@value #MIN_IPV6_PREFIX} (IPv6), leaves the last valid list in place.</p>
 */
@Component
public class ExemptRanges {

    /** Gauge: seconds since the last valid reading of OpenAI's list (publication of the bundled copy before it). */
    public static final String AGE_METRIC = "mcp.ratelimit.openai.ranges.age";

    static final int MIN_IPV4_PREFIX = 16;
    static final int MIN_IPV6_PREFIX = 32;

    /** The list weighs 14 KB (400 prefixes) in December 2026. */
    static final int MAX_LIST_BYTES = 256 * 1024;

    private static final Logger LOGGER = LoggerFactory.getLogger(ExemptRanges.class);
    private static final String BUNDLED_LIST = "/chatgpt-connectors.json";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);

    private final List<Cidr> anthropicRanges;
    private final String openAiUrl;
    private final Duration refresh;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private volatile List<Cidr> openAiRanges;
    private volatile Instant lastRead;
    private ScheduledExecutorService scheduler;

    /**
     * @param properties server settings ({@code mcp.rate-limit.*})
     * @param jsonMapper Boot JSON mapper
     * @param clock      server clock
     * @param registry   meter registry
     */
    public ExemptRanges(McpServerProperties properties, JsonMapper jsonMapper, Clock clock, MeterRegistry registry) {
        McpServerProperties.RateLimit rateLimit = properties.getRateLimit();
        this.anthropicRanges = rateLimit.getAnthropicRanges().stream().map(Cidr::parse).toList();
        this.openAiUrl = rateLimit.getOpenaiRangesUrl();
        this.refresh = rateLimit.getOpenaiRangesRefresh();
        this.jsonMapper = jsonMapper;
        this.clock = clock;
        loadBundledList();
        Gauge.builder(AGE_METRIC, this, ranges -> Duration.between(ranges.lastRead, clock.instant()).toSeconds())
                .description("Age of the last valid reading of OpenAI's published ranges")
                .baseUnit("seconds")
                .register(registry);
    }

    /**
     * @param address client address from {@link ClientIpResolver}
     * @return whether it belongs to a published range of a hosted assistant
     */
    public boolean contains(String address) {
        InetAddress client = ClientIpResolver.literal(address);
        return client != null && (contains(anthropicRanges, client) || contains(openAiRanges, client));
    }

    private static boolean contains(List<Cidr> ranges, InetAddress client) {
        for (Cidr range : ranges) {
            if (range.contains(client)) {
                return true;
            }
        }
        return false;
    }

    /** Starts the periodic reading, off the startup and request threads. An empty URL keeps the bundled copy. */
    @EventListener(ApplicationReadyEvent.class)
    synchronized void start() {
        if (scheduler != null || !StringUtils.hasText(openAiUrl) || !refresh.isPositive()) {
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "mcp-openai-ranges");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.scheduleWithFixedDelay(this::refresh, 0, refresh.toMillis(), TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    synchronized void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }

    /** Reads OpenAI's list and replaces the current one if it is valid. Never throws: the next reading must run. */
    void refresh() {
        try {
            List<Cidr> ranges = parse(jsonMapper.readTree(download()));
            openAiRanges = ranges;
            lastRead = clock.instant();
            LOGGER.info("OpenAI ranges read: {} prefixes", ranges.size());
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        catch (Exception e) {
            // The class of any other failure only: its message may quote what the source answered.
            LOGGER.warn("OpenAI ranges not read, the list of {} is kept: {}", lastRead,
                    e instanceof InvalidListException ? e.getMessage() : e.getClass().getSimpleName());
        }
    }

    private byte[] download() throws Exception {
        HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER).build();
        try {
            // The wait covers the body too, which HttpRequest.timeout does not.
            HttpResponse<byte[]> response = http
                    .sendAsync(HttpRequest.newBuilder(URI.create(openAiUrl)).build(), info -> new LimitedBody())
                    .get(READ_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            if (response.statusCode() != 200) {
                throw new InvalidListException("HTTP " + response.statusCode());
            }
            return response.body();
        }
        catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        }
        finally {
            http.shutdownNow();
        }
    }

    private void loadBundledList() {
        try (InputStream in = ExemptRanges.class.getResourceAsStream(BUNDLED_LIST)) {
            JsonNode list = jsonMapper.readTree(in);
            openAiRanges = parse(list);
            lastRead = LocalDateTime.parse(list.path("creationTime").asString()).toInstant(ZoneOffset.UTC);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * @param list OpenAI's document: {@code {"prefixes":[{"ipv4Prefix":"…"},{"ipv6Prefix":"…"}]}}
     * @return its ranges
     * @throws InvalidListException when any part of it is unusable
     */
    static List<Cidr> parse(JsonNode list) {
        JsonNode prefixes = list == null ? null : list.get("prefixes");
        if (prefixes == null || !prefixes.isArray() || prefixes.isEmpty()) {
            throw new InvalidListException("no prefix");
        }
        List<Cidr> ranges = new ArrayList<>(prefixes.size());
        for (JsonNode entry : prefixes) {
            JsonNode ipv4 = entry.get("ipv4Prefix");
            JsonNode ipv6 = entry.get("ipv6Prefix");
            if (ipv4 == null && ipv6 == null) {
                throw new InvalidListException("entry without prefix");
            }
            if (ipv4 != null) {
                ranges.add(range(ipv4, 4, MIN_IPV4_PREFIX));
            }
            if (ipv6 != null) {
                ranges.add(range(ipv6, 16, MIN_IPV6_PREFIX));
            }
        }
        return List.copyOf(ranges);
    }

    private static Cidr range(JsonNode value, int addressBytes, int minPrefix) {
        Cidr range;
        try {
            range = Cidr.parse(value.asString());
        }
        catch (RuntimeException e) {
            throw new InvalidListException("unreadable prefix");
        }
        if (range.network().length != addressBytes) {
            throw new InvalidListException("prefix of the wrong IP version");
        }
        if (range.prefix() < minPrefix) {
            throw new InvalidListException("prefix wider than /" + minPrefix);
        }
        return range;
    }

    /** A list that must not replace the current one; the message never quotes the source. */
    static final class InvalidListException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        InvalidListException(String message) {
            super(message);
        }
    }

    /** Body reader that gives up past {@link #MAX_LIST_BYTES}. */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {

        private final HttpResponse.BodySubscriber<byte[]> body = HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private long received;

        @Override
        public CompletionStage<byte[]> getBody() {
            return body.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription newSubscription) {
            subscription = newSubscription;
            body.onSubscribe(newSubscription);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            received += buffers.stream().mapToLong(ByteBuffer::remaining).sum();
            if (received > MAX_LIST_BYTES) {
                subscription.cancel();
                body.onError(new InvalidListException("list too large"));
                return;
            }
            body.onNext(buffers);
        }

        @Override
        public void onError(Throwable failure) {
            body.onError(failure);
        }

        @Override
        public void onComplete() {
            body.onComplete();
        }
    }
}
