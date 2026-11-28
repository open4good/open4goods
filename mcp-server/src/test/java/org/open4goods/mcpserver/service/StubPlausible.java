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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Stub of the Plausible Events API ({@code POST /api/event}): records every request, answers 202 like Plausible, and
 * can hold requests to simulate a slow Plausible or flag them as dropped.
 */
public final class StubPlausible implements AutoCloseable {

    private final HttpServer server;
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private volatile CountDownLatch gate = new CountDownLatch(0);
    private volatile boolean dropping;

    private StubPlausible(HttpServer server) {
        this.server = server;
        server.createContext("/api/event", this::handle);
        server.start();
    }

    /**
     * @return a started stub on a free loopback port
     */
    public static StubPlausible start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(Executors.newCachedThreadPool());
            return new StubPlausible(server);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * @return base URL to put in {@code mcp.analytics.plausible.host}
     */
    public String host() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /**
     * @return the requests received so far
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
        exchange.sendResponseHeaders(202, -1);
        exchange.close();
    }

    /**
     * One request received by the stub.
     *
     * @param method  HTTP method
     * @param path    request path
     * @param headers headers, names in lower case
     * @param body    request body
     */
    public record Received(String method, String path, Map<String, String> headers, String body) {
    }
}
