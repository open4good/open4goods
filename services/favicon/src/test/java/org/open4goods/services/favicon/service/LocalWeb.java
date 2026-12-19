package org.open4goods.services.favicon.service;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import org.open4goods.services.favicon.service.PublicWebClient.PublicDnsResolver;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

/**
 * A small web on one local server, without Internet: names are resolved by {@link #host}, checked by the production
 * {@link PublicDnsResolver}, and only then is the connection led to the local server.
 */
class LocalWeb implements AutoCloseable {

    static final String PUBLIC_IP = "93.184.215.14";

    /** Names looked up, connections opened ({@code host:port}) and requests received ({@code host/path}). */
    final List<String> lookups = new CopyOnWriteArrayList<>();
    final List<String> connections = new CopyOnWriteArrayList<>();
    final List<String> requests = new CopyOnWriteArrayList<>();

    private final Map<String, String[]> dns = new ConcurrentHashMap<>();
    private final Map<String, HttpHandler> pages = new ConcurrentHashMap<>();
    private final HttpServer server;

    LocalWeb() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task, "local-web");
            thread.setDaemon(true);
            return thread;
        }));
        server.createContext("/", exchange -> {
            String key = exchange.getRequestHeaders().getFirst("Host").replace(":80", "") + exchange.getRequestURI();
            requests.add(key);
            HttpHandler page = pages.get(key);
            if (page == null) {
                answer(exchange, 404, new byte[0]);
            } else {
                page.handle(exchange);
            }
        });
        server.start();
    }

    LocalWeb host(String name, String... addresses) {
        dns.put(name, addresses);
        return this;
    }

    LocalWeb page(String key, HttpHandler handler) {
        pages.put(key, handler);
        return this;
    }

    LocalWeb page(String key, byte[] body) {
        return page(key, exchange -> answer(exchange, 200, body));
    }

    LocalWeb page(String key, String body) {
        return page(key, body.getBytes());
    }

    LocalWeb redirect(String key, String location) {
        return page(key, exchange -> {
            exchange.getResponseHeaders().set("Location", location);
            answer(exchange, 302, "<link rel=\"icon\" href=\"/moved.png\">".getBytes());
        });
    }

    int port() {
        return server.getAddress().getPort();
    }

    PublicWebClient client(Duration timeout) {
        return new PublicWebClient(new PublicDnsResolver() {
            @Override
            InetAddress[] lookup(String host) throws UnknownHostException {
                lookups.add(host);
                String[] addresses = dns.get(host);
                if (addresses == null) {
                    throw new UnknownHostException(host);
                }
                InetAddress[] resolved = new InetAddress[addresses.length];
                for (int i = 0; i < addresses.length; i++) {
                    resolved[i] = InetAddress.getByName(addresses[i]);
                }
                return resolved;
            }

            @Override
            public List<InetSocketAddress> resolve(String host, int port) throws UnknownHostException {
                resolve(host);
                connections.add(host + ":" + port);
                return List.of(server.getAddress());
            }
        }, timeout);
    }

    static void answer(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            exchange.getResponseBody().write(body);
        }
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
