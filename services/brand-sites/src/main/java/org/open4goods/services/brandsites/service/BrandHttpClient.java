package org.open4goods.services.brandsites.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.zip.GZIPInputStream;

import org.open4goods.services.brandsites.service.SessionStopException.Kind;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import crawlercommons.robots.BaseRobotRules;
import crawlercommons.robots.SimpleRobotRulesParser;

/**
 * HTTP client of one reading session of one site, which holds the rules of ADR 0028, section 3:
 * <ul>
 * <li>at most one request per second per host, or the {@code Crawl-delay} of robots.txt when it is longer, for
 * every request (robots.txt, sitemaps, pages);</li>
 * <li>robots.txt read at the start of the session (crawler-commons); a forbidden address is never requested;</li>
 * <li>only the hosts of the YAML are contacted, redirects included: the redirects are followed one by one;</li>
 * <li>401, 403, 429, 503, a cut connection or an answer longer than {@link #ANSWER_TIMEOUT} stops the session
 * ({@link Kind#REFUSED}); an interruption of the thread, even while a body is read, is an {@link InterruptedException},
 * not a refusal.</li>
 * </ul>
 * No cookie and no session state is kept.
 */
public class BrandHttpClient {

    /** User agent of the reader; its product token {@code nudger} is the robots.txt name. */
    public static final String USER_AGENT = "Nudger/1.0 (+https://nudger.fr)";

    /** Name matched in the robots.txt groups. */
    static final String ROBOT_NAME = "nudger";

    /** Largest body read; a larger page is cut. */
    static final int MAX_BODY_BYTES = 32 * 1024 * 1024;

    /** Largest image downloaded, the size above which the image completion of the api drops a file. */
    static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024;

    private static final String ACCEPT_PAGES = "text/html,application/xhtml+xml,application/xml;q=0.9,text/plain;q=0.8";
    /** The formats the image completion reads: without this list, a host may answer in AVIF. */
    private static final String ACCEPT_IMAGES = "image/webp,image/png,image/jpeg,image/gif";
    private static final int MAX_REDIRECTS = 5;
    private static final Logger LOGGER = LoggerFactory.getLogger(BrandHttpClient.class);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    /**
     * Longest answer, from the request to the last byte: the timeout of the JDK request ends with the headers, and a body
     * that goes silent would hold the only thread of the readers.
     */
    static final Duration ANSWER_TIMEOUT = Duration.ofSeconds(60);

    private final BrandSite site;
    private final HttpClient http;
    private final Map<String, BaseRobotRules> robots = new HashMap<>();
    private final Map<String, Duration> delays = new HashMap<>();
    private final HostThrottle throttle;
    private final String accept;
    private final int maxBodyBytes;
    private final Duration answerTimeout;
    private int requests;

    /**
     * @param site the site read
     * @param http the JDK client; it must not follow redirects
     * @param throttle the request times of the hosts, shared by the sessions
     * @param answerTimeout the longest answer accepted, its body included ({@link #ANSWER_TIMEOUT})
     */
    BrandHttpClient(BrandSite site, HttpClient http, HostThrottle throttle, Duration answerTimeout) {
        this(site, http, throttle, answerTimeout, ACCEPT_PAGES, MAX_BODY_BYTES);
    }

    private BrandHttpClient(BrandSite site, HttpClient http, HostThrottle throttle, Duration answerTimeout, String accept,
            int maxBodyBytes) {
        this.site = site;
        this.http = http;
        this.throttle = throttle;
        this.answerTimeout = answerTimeout;
        this.accept = accept;
        this.maxBodyBytes = maxBodyBytes;
    }

    /**
     * The client that downloads the images of a site, under the same rules on its image hosts alone. A body cut at one
     * byte above {@link #MAX_IMAGE_BYTES} is an image too large.
     *
     * @param site the site read
     * @param http the JDK client; it must not follow redirects
     * @param throttle the request times of the hosts, shared with the pages
     * @param answerTimeout the longest answer accepted, its body included
     * @return the client
     */
    static BrandHttpClient forImages(BrandSite site, HttpClient http, HostThrottle throttle, Duration answerTimeout) {
        return new BrandHttpClient(site.imageSite(), http, throttle, answerTimeout, ACCEPT_IMAGES, MAX_IMAGE_BYTES + 1);
    }

    /**
     * @return a JDK client without redirects and without cookies
     */
    public static HttpClient defaultHttpClient() {
        return HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(20)).build();
    }

    /**
     * Reads robots.txt on every host of the site. A 4xx other than 401, 403 and 429 allows everything (RFC 9309);
     * 5xx or a cut connection stops the session.
     *
     * @throws SessionStopException when a host refuses the reader
     * @throws InterruptedException when the thread is interrupted
     */
    public void loadRobots() throws SessionStopException, InterruptedException {
        SimpleRobotRulesParser parser = new SimpleRobotRulesParser();
        for (String origin : site.origins()) {
            String url = origin + "/robots.txt";
            Response response = send(URI.create(url));
            BaseRobotRules rules;
            if (response.status() == 200) {
                rules = parser.parseContent(url, response.body(), response.contentType(), List.of(ROBOT_NAME));
            } else if (response.status() >= 400 && response.status() < 500) {
                rules = parser.failedFetch(response.status());
            } else {
                throw new SessionStopException(Kind.REFUSED, "robots.txt HTTP " + response.status() + " on " + origin);
            }
            robots.put(origin, rules);
            long crawlDelay = rules.getCrawlDelay();
            Duration delay = crawlDelay > site.delay().toMillis() ? Duration.ofMillis(crawlDelay) : site.delay();
            delays.put(origin, delay);
            // the robots.txt request itself waits for the Crawl-delay of the host
            throttle.done(origin, delay);
        }
    }

    /**
     * @param uri an absolute address
     * @return {@code true} when the host is declared and robots.txt allows the address
     */
    public boolean isAllowed(URI uri) {
        BaseRobotRules rules = robots.get(BrandSite.origin(uri));
        return rules != null && rules.isAllowed(uri.toString());
    }

    /**
     * Requests an address and follows its redirects one by one. Each hop must be on a declared host, allowed by
     * robots.txt, and accepted by the guard.
     *
     * @param uri an allowed address
     * @param guard returns a refusal reason for a redirect target, or empty to follow it
     * @return the last response, or the refusal
     * @throws SessionStopException when the site refuses the reader
     * @throws InterruptedException when the thread is interrupted
     */
    public Fetch fetch(URI uri, Function<URI, Optional<String>> guard) throws SessionStopException, InterruptedException {
        URI current = uri;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!site.isDeclared(current)) {
                return Fetch.refused(current, "host not declared: " + BrandSite.origin(current));
            }
            if (!isAllowed(current)) {
                return Fetch.refused(current, "forbidden by robots.txt: " + current);
            }
            if (hop > 0) {
                Optional<String> refusal = guard.apply(current);
                if (refusal.isPresent()) {
                    return Fetch.refused(current, refusal.get());
                }
            }
            Response response = send(current);
            if (response.status() / 100 != 3 || response.location() == null) {
                return new Fetch(current, response, null);
            }
            try {
                current = current.resolve(response.location().strip());
            } catch (IllegalArgumentException e) {
                return Fetch.refused(current, "invalid redirect: " + response.location());
            }
        }
        return Fetch.refused(current, "more than " + MAX_REDIRECTS + " redirects");
    }

    /** @return the number of requests sent in this session */
    public int requests() {
        return requests;
    }

    private Response send(URI uri) throws SessionStopException, InterruptedException {
        String origin = BrandSite.origin(uri);
        throttle.await(origin);
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(REQUEST_TIMEOUT).GET()
                .header("User-Agent", USER_AGENT)
                .header("Accept", accept)
                .header("Accept-Language", "fr-FR,fr;q=0.9")
                .header("Accept-Encoding", "gzip")
                .build();
        requests++;
        long deadline = System.nanoTime() + answerTimeout.toNanos();
        try {
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            byte[] body = readBefore(deadline, response);
            if (status == 401 || status == 403 || status == 429 || status == 503) {
                throw new SessionStopException(Kind.REFUSED, "HTTP " + status + " on " + uri);
            }
            return new Response(status, response.headers().firstValue("Content-Type").orElse(null),
                    response.headers().firstValue("Location").orElse(null), body);
        } catch (IOException e) {
            // the JDK body stream turns an interruption into an IOException: the api stops, the site did not refuse
            if (Thread.currentThread().isInterrupted() || e.getCause() instanceof InterruptedException) {
                InterruptedException interrupted = new InterruptedException("interrupted while reading " + uri);
                interrupted.initCause(e);
                throw interrupted;
            }
            throw new SessionStopException(Kind.REFUSED, "connection cut on " + uri + ": " + e.getClass().getSimpleName());
        } finally {
            throttle.done(origin, delays.getOrDefault(origin, site.delay()));
        }
    }

    /** Reads the body, closed from outside at the deadline: a read of a silent body has no timeout of its own. */
    private byte[] readBefore(long deadline, HttpResponse<InputStream> response) throws IOException {
        AtomicBoolean expired = new AtomicBoolean();
        try (InputStream in = response.body()) {
            CompletableFuture<Void> cut = CompletableFuture.runAsync(() -> {
                expired.set(true);
                try {
                    in.close();
                } catch (IOException e) {
                    LOGGER.debug("Body of {} already closed", response.uri(), e);
                }
            }, CompletableFuture.delayedExecutor(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
            try {
                byte[] body = read(response.headers().firstValue("Content-Encoding").orElse(""), in, maxBodyBytes);
                if (expired.get()) {
                    throw new HttpTimeoutException("no end of the body after " + answerTimeout);
                }
                return body;
            } finally {
                cut.cancel(false);
            }
        }
    }

    private static byte[] read(String encoding, InputStream raw, int maxBytes) throws IOException {
        InputStream in = "gzip".equalsIgnoreCase(encoding.strip()) ? new GZIPInputStream(raw) : raw;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int read;
        while ((read = in.read(buffer)) >= 0 && out.size() < maxBytes) {
            out.write(buffer, 0, Math.min(read, maxBytes - out.size()));
        }
        return out.toByteArray();
    }

    /**
     * One HTTP response.
     *
     * @param status the status
     * @param contentType the content type, or null
     * @param location the {@code Location} header, or null
     * @param body the body, decompressed
     */
    public record Response(int status, String contentType, String location, byte[] body) {
    }

    /**
     * The result of {@link BrandHttpClient#fetch}.
     *
     * @param finalUri the last address requested or refused
     * @param response the last response, null when a hop was refused
     * @param refusal the reason a hop was refused, null otherwise
     */
    public record Fetch(URI finalUri, Response response, String refusal) {

        static Fetch refused(URI uri, String reason) {
            return new Fetch(uri, null, reason);
        }
    }
}
