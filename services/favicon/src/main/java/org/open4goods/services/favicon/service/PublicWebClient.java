package org.open4goods.services.favicon.service;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.client5.http.classic.HttpClient;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.ManagedHttpClientConnectionFactory;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.config.Http1Config;
import org.apache.hc.core5.io.Closer;
import org.apache.hc.core5.util.Timeout;
import org.jsoup.helper.HttpConnection;

/**
 * Reads the pages and icons of public web sites, and nothing else: {@code http} or {@code https}, port 80 or 443, no
 * user information, a host with a dot and only public addresses. Any other URL, redirects included, gives a
 * {@link RefusedUrlException} before a connection is opened. Sizes and durations are bounded.
 */
class PublicWebClient {

    /** Pages are cut at this size, as jsoup does: icon links are in the head. */
    static final int MAX_PAGE_BYTES = 2 * 1024 * 1024;
    static final int MAX_ICON_BYTES = 1024 * 1024;
    private static final int MAX_ICON_REDIRECTS = 5;

    private final HttpClient httpClient;
    private final Duration timeout;

    /** @param timeout longest duration of a read: connections, redirects and body */
    PublicWebClient(Duration timeout) {
        this(new PublicDnsResolver(), timeout);
    }

    /** For tests: the client connects to the addresses given by the resolver. */
    PublicWebClient(DnsResolver dnsResolver, Duration timeout) {
        this.timeout = timeout;
        Timeout limit = Timeout.of(timeout);
        // Shop pages can have long headers (Content-Security-Policy)
        Http1Config headers = Http1Config.custom().setMaxLineLength(64 * 1024).setMaxHeaderCount(200).build();
        this.httpClient = HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        .setDnsResolver(dnsResolver)
                        .setDefaultConnectionConfig(
                                ConnectionConfig.custom().setConnectTimeout(limit).setSocketTimeout(limit).build())
                        .setConnectionFactory(ManagedHttpClientConnectionFactory.builder().http1Config(headers).build())
                        .setMaxConnTotal(50).setMaxConnPerRoute(10)
                        .build())
                .setDefaultRequestConfig(
                        RequestConfig.custom().setConnectionRequestTimeout(limit).setResponseTimeout(limit).build())
                .setUserAgent(HttpConnection.DEFAULT_UA)
                .setConnectionReuseStrategy((request, response, context) -> false)
                .disableRedirectHandling().disableAutomaticRetries().disableCookieManagement().disableAuthCaching()
                .build();
    }

    /** Reads a page, without following redirects; its first {@link #MAX_PAGE_BYTES} bytes are returned. */
    byte[] page(String url) throws IOException {
        byte[] body = fetch(url, MAX_PAGE_BYTES, 0);
        return body.length > MAX_PAGE_BYTES ? Arrays.copyOf(body, MAX_PAGE_BYTES) : body;
    }

    /** Reads an icon, following a few redirects; fails above {@link #MAX_ICON_BYTES}. */
    byte[] icon(String url) throws IOException {
        byte[] body = fetch(url, MAX_ICON_BYTES, MAX_ICON_REDIRECTS);
        if (body.length > MAX_ICON_BYTES) {
            throw new IOException("icon larger than " + MAX_ICON_BYTES + " bytes");
        }
        return body;
    }

    /** Returns at most {@code maxBytes + 1} bytes: the last one tells a longer body. */
    private byte[] fetch(String url, int maxBytes, int maxRedirects) throws IOException {
        String target = url;
        long end = System.nanoTime() + timeout.toNanos();
        for (int redirects = 0;; redirects++) {
            HttpGet request = new HttpGet(checkedUri(target));
            request.setHeader(HttpHeaders.ACCEPT, "*/*");
            CompletableFuture<Void> deadline = CompletableFuture.runAsync(request::cancel,
                    CompletableFuture.delayedExecutor(end - System.nanoTime(), TimeUnit.NANOSECONDS));
            ClassicHttpResponse response = null;
            try {
                response = httpClient.executeOpen(null, request, null);
                int status = response.getCode();
                Header location = response.getFirstHeader(HttpHeaders.LOCATION);
                if (status >= 300 && status < 400 && location != null && redirects < maxRedirects) {
                    target = new URL(new URL(target), location.getValue()).toString();
                    continue;
                }
                if (status < 200 || status >= 300) {
                    throw new IOException("HTTP status " + status);
                }
                return response.getEntity() == null ? new byte[0]
                        : response.getEntity().getContent().readNBytes(maxBytes + 1);
            } finally {
                deadline.cancel(false);
                // Drops the connection, so that close does not read the rest of the body
                request.cancel();
                Closer.closeQuietly(response);
            }
        }
    }

    private static URI checkedUri(String url) throws RefusedUrlException {
        URI uri;
        try {
            uri = new URI(url.trim().replace(" ", "%20"));
        } catch (URISyntaxException e) {
            throw new RefusedUrlException("invalid URL");
        }
        String host = uri.getHost();
        if (host == null || host.indexOf('.') <= 0 || host.endsWith(".")) {
            throw new RefusedUrlException("not a domain name");
        }
        if (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())) {
            throw new RefusedUrlException("not an http(s) URL");
        }
        if (uri.getRawUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 80 && uri.getPort() != 443)) {
            throw new RefusedUrlException("user information, or port other than 80 and 443");
        }
        return URI.create(uri.toASCIIString());
    }

    /**
     * Gives the addresses of a host when all of them are public, or refuses it. The HTTP client connects to the
     * addresses returned here, without a second lookup.
     */
    static class PublicDnsResolver extends SystemDefaultDnsResolver {

        @Override
        public InetAddress[] resolve(String host) throws UnknownHostException {
            InetAddress[] addresses = lookup(host);
            if (!Arrays.stream(addresses).allMatch(PublicAddresses::isPublic)) {
                throw new RefusedUrlException("address that is not public");
            }
            return addresses;
        }

        /** System lookup, replaced in tests. */
        InetAddress[] lookup(String host) throws UnknownHostException {
            return super.resolve(host);
        }
    }

    /** A URL that is not contacted; an {@link UnknownHostException}, the only failure a DNS resolver can give. */
    static class RefusedUrlException extends UnknownHostException {

        RefusedUrlException(String reason) {
            super(reason);
        }
    }
}
