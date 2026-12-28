package org.open4goods.mcpserver.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Loopback HTTP stub: records every request and answers 202 with an empty body, like the Plausible Events API, or the
 * {@link #answer(int, String)} it is given. It can
 * hold requests, to play a slow Plausible or a slow front-api, and flag events as dropped by Plausible.
 */
public final class StubHttpServer implements AutoCloseable {

    private final HttpServer server;
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private final AtomicInteger arrivals = new AtomicInteger();
    private volatile CountDownLatch gate = new CountDownLatch(0);
    private volatile boolean dropping;
    private volatile int status = 202;
    private volatile byte[] answer = new byte[0];

    private StubHttpServer(HttpServer server) {
        this.server = server;
        server.createContext("/", this::handle);
        server.start();
    }

    /**
     * @return a started stub on a free loopback port
     */
    public static StubHttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(Executors.newCachedThreadPool());
            return new StubHttpServer(server);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * @return base URL of the stub, for {@code mcp.analytics.plausible.host} or {@code mcp.front-api-url}
     */
    public String host() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /**
     * @return requests that arrived, held ones included
     */
    public int arrivals() {
        return arrivals.get();
    }

    /**
     * @return the requests answered so far
     */
    public List<Received> received() {
        return List.copyOf(received);
    }

    /** Holds every request until {@link #release()}. */
    public void hold() {
        gate = new CountDownLatch(1);
    }

    /** Lets held and later requests through. */
    public void release() {
        gate.countDown();
    }

    /**
     * @param dropping whether to answer {@code x-plausible-dropped: 1}, as Plausible does for a filtered event
     */
    public void dropping(boolean dropping) {
        this.dropping = dropping;
    }

    /**
     * @param newStatus status of the next answers
     * @param body      their body
     */
    public void answer(int newStatus, String body) {
        this.answer = body.getBytes(StandardCharsets.UTF_8);
        this.status = newStatus;
    }

    @Override
    public void close() {
        release();
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        Map<String, String> headers = new TreeMap<>();
        exchange.getRequestHeaders().forEach((name, values) -> headers.put(name.toLowerCase(Locale.ROOT),
                String.join(",", values)));
        String body;
        try (InputStream in = exchange.getRequestBody()) {
            body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        arrivals.incrementAndGet();
        try {
            gate.await(10, TimeUnit.SECONDS);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        received.add(new Received(exchange.getRequestMethod(), exchange.getRequestURI().getPath(), headers, body));
        if (dropping) {
            exchange.getResponseHeaders().add("x-plausible-dropped", "1");
        }
        byte[] content = answer;
        exchange.sendResponseHeaders(status, content.length == 0 ? -1 : content.length);
        if (content.length > 0) {
            exchange.getResponseBody().write(content);
        }
        exchange.close();
    }

    /**
     * One request answered by the stub.
     *
     * @param method  HTTP method
     * @param path    request path
     * @param headers headers, names in lower case
     * @param body    request body
     */
    public record Received(String method, String path, Map<String, String> headers, String body) {
    }
}
