package org.open4goods.services.favicon.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.open4goods.services.favicon.service.LocalWeb.PUBLIC_IP;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.services.favicon.config.FaviconConfig;
import org.open4goods.services.favicon.controller.FaviconController;
import org.open4goods.services.favicon.dto.FaviconResponse;
import org.open4goods.services.favicon.exception.FaviconException;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import com.sun.net.httpserver.HttpServer;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

@Timeout(20)
class FaviconServiceImplTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0};
    private static final byte[] GIF = "GIF89a......".getBytes();
    private static final String FALLBACK = "icons.example/get?url=";

    @TempDir
    Path folder;

    private LocalWeb web;
    private FaviconConfig config;
    private FaviconServiceImpl service;

    @BeforeEach
    void setUp() throws IOException {
        web = new LocalWeb().host("shop.example", PUBLIC_IP).host("www.shop.example", PUBLIC_IP)
                .host("icons.example", PUBLIC_IP).host("intranet.example", "10.0.0.1");
        config = new FaviconConfig();
        config.setFallbackUrl("http://" + FALLBACK + "{url}");
        RemoteFileCachingService files = new RemoteFileCachingService(folder.resolve("cache").toString(),
                new RemoteFileCachingProperties(), folder.resolve("tmp").toFile());
        service = new FaviconServiceImpl(config, files, new SimpleMeterRegistry(), web.client(Duration.ofSeconds(5)));
    }

    @AfterEach
    void tearDown() {
        web.close();
    }

    @Test
    void returnsTheIconOfAPublicSite() {
        web.page("shop.example/p/1", "<title>no icon</title>")
                .page("shop.example/", "<link rel=icon sizes=16x16 href=/16.png><link rel=icon sizes=32x32 href=img/32.gif>")
                .redirect("shop.example/img/32.gif", "http://www.shop.example/32.gif")
                .page("www.shop.example/32.gif", GIF);

        FaviconResponse favicon = service.getFavicon("http://shop.example/p/1");

        assertThat(favicon.faviconData()).isEqualTo(GIF);
        assertThat(favicon.contentType()).isEqualTo("image/gif");
        assertThat(web.requests).containsExactly("shop.example/p/1", "shop.example/", "shop.example/img/32.gif",
                "www.shop.example/32.gif");

        assertThat(service.getFavicon("http://shop.example/p/1")).isSameAs(favicon);
        assertThat(service.hasFavicon("http://shop.example/p/1")).isTrue();
        assertThat(web.requests).hasSize(4);
    }

    @Test
    void acceptsABareDomain() {
        web.page("shop.example/", "<link rel='shortcut icon' href='/favicon.png'>").page("shop.example/favicon.png", PNG);

        assertThat(service.getFavicon("shop.example").contentType()).isEqualTo("image/png");
    }

    @Test
    void skipsTheIconLinksThatAreNotPublicImages() throws IOException {
        Path local = Files.write(folder.resolve("icon.png"), PNG);
        web.page("shop.example/", "<link rel=icon sizes=any href='" + local.toUri() + "'>"
                + "<link rel=icon sizes=64x64 href='http://intranet.example/icon.png'>"
                + "<link rel=icon sizes=48x48 href='classpath:/favicon-test/icon.gif'>"
                + "<link rel=icon sizes=32x32 href='/page.ico'><link rel=icon sizes=16x16 href='/icon.gif'>")
                .page("shop.example/page.ico", "<!doctype html><html></html>")
                .page("shop.example/icon.gif", GIF);

        assertThat(service.getFavicon("http://shop.example").faviconData()).isEqualTo(GIF);
        assertThat(web.connections).containsOnly("shop.example:80");
    }

    @Test
    void asksTheFallbackWhenTheSiteHasNoIcon() {
        web.page("shop.example/", "<title>no icon</title>").page(FALLBACK + "http%3A%2F%2Fshop.example", PNG);

        assertThat(service.getFavicon("http://shop.example/").faviconData()).isEqualTo(PNG);
    }

    @Test
    void asksTheFallbackForADomainThatDoesNotResolve() {
        web.page(FALLBACK + "http%3A%2F%2Fclosed.example", PNG);

        assertThat(service.getFavicon("http://closed.example/a").faviconData()).isEqualTo(PNG);
        assertThat(web.connections).containsExactly("icons.example:80");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://boulanger", "boulanger", "kodak", "https:/shop.example", "http://intranet.example/icon.png",
            "http://shop.example:8080/", "file:///tmp/icon.png", "file:/tmp/icon.png", "gopher://shop.example/",
            "http://user@shop.example/", "http://shop.example/a b", "javascript:alert(1)"})
    void doesNotContactAnythingForAnotherUrl(String url) {
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        Logger logger = (Logger) LoggerFactory.getLogger("org.open4goods.services");
        logger.setLevel(Level.DEBUG);
        logger.addAppender(logs);
        FaviconController controller = new FaviconController(service);

        assertThatThrownBy(() -> service.getFavicon(url)).isInstanceOf(FaviconException.class);
        // Same answer from the cache; the frontend turns a 400 into its placeholder
        assertThat(controller.getFavicon(url).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(controller.hasFavicon(url).getBody()).isFalse();

        assertThat(web.connections).isEmpty();
        logger.detachAppender(logs);
        // Nothing above DEBUG, no stack trace
        assertThat(logs.list).isNotEmpty().allSatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.DEBUG);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @Test
    void readsTheMappedResourcesAsConfigured() throws IOException {
        HttpServer mapped = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        mapped.createContext("/icon.png", exchange -> LocalWeb.answer(exchange, 200, PNG));
        mapped.start();
        try {
            config.setDomainMapping(Map.of(
                    "file.example", "file:" + Files.write(folder.resolve("icon.png"), PNG),
                    "classpath.example", "classpath:/favicon-test/icon.gif",
                    "http.example", "http://127.0.0.1:" + mapped.getAddress().getPort() + "/icon.png",
                    "boulanger", "file:" + folder.resolve("icon.png")));

            assertThat(service.getFavicon("https://www.file.example/p").faviconData()).isEqualTo(PNG);
            assertThat(service.getFavicon("classpath.example").contentType()).isEqualTo("image/gif");
            assertThat(service.getFavicon("http://http.example").faviconData()).isEqualTo(PNG);
            assertThat(service.getFavicon("https://boulanger").faviconData()).isEqualTo(PNG);
            assertThat(web.lookups).isEmpty();
        } finally {
            mapped.stop(0);
        }
    }

    @Test
    void boundsTheInMemoryCache() {
        for (int i = 0; i < 6_000; i++) {
            assertThat(service.hasFavicon("site-" + i)).isFalse();
        }
        service.faviconCache.cleanUp();
        assertThat(service.faviconCache.estimatedSize()).isBetween(1L, 4_096L);

        byte[] large = new byte[PublicWebClient.MAX_ICON_BYTES];
        for (int i = 0; i < 100; i++) {
            service.faviconCache.put("large-" + i, new FaviconResponse(large, "image/png"));
        }
        service.faviconCache.cleanUp();
        assertThat(service.faviconCache.asMap().values().stream().mapToLong(icon -> icon.faviconData().length).sum())
                .isLessThanOrEqualTo(32L * 1024 * 1024);
    }

    @Test
    void keepsAFailureForAShorterTime() {
        web.page("shop.example/", "<link rel=icon href=/icon.png>").page("shop.example/icon.png", PNG);
        service.getFavicon("http://shop.example");
        service.hasFavicon("boulanger");

        var expiry = service.faviconCache.policy().expireVariably().orElseThrow();
        assertThat(expiry.getExpiresAfter("http://shop.example")).hasValueSatisfying(
                ttl -> assertThat(ttl).isBetween(Duration.ofHours(23), Duration.ofDays(1)));
        assertThat(expiry.getExpiresAfter("http://boulanger")).hasValueSatisfying(
                ttl -> assertThat(ttl).isBetween(Duration.ofMinutes(50), Duration.ofHours(1)));
    }
}
