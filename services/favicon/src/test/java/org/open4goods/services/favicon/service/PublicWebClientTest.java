package org.open4goods.services.favicon.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.open4goods.services.favicon.service.LocalWeb.PUBLIC_IP;

import java.io.IOException;
import java.time.Duration;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.services.favicon.service.PublicWebClient.RefusedUrlException;

@Timeout(20)
class PublicWebClientTest {

    private static final byte[] ICON = {1, 2, 3};

    private LocalWeb web;
    private PublicWebClient client;

    @BeforeEach
    void setUp() throws IOException {
        web = new LocalWeb().host("shop.example", PUBLIC_IP).host("cdn.example", PUBLIC_IP, "2a00:1450:4007:80e::2003")
                .host("intranet.example", "10.0.0.1");
        client = web.client(Duration.ofSeconds(5));
    }

    @AfterEach
    void tearDown() {
        web.close();
    }

    @Test
    void readsAPublicPageAndIcon() throws IOException {
        web.page("shop.example/a?b=1", "<p>shop</p>").page("cdn.example/icon.png", ICON);

        assertThat(client.page("http://shop.example/a?b=1#c")).asString().isEqualTo("<p>shop</p>");
        assertThat(client.icon("http://cdn.example:80/icon.png")).isEqualTo(ICON);
        // One lookup per connection: the address checked is the one connected to
        assertThat(web.lookups).containsExactly("shop.example", "cdn.example");
        assertThat(web.connections).containsExactly("shop.example:80", "cdn.example:80");
    }

    @Test
    void encodesTheCharactersAUrlCannotCarry() throws IOException {
        web.page("shop.example/ic%C3%B4ne%201.png", ICON);

        assertThat(client.icon("http://shop.example/ic\u00f4ne 1.png")).isEqualTo(ICON);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "file:///tmp/icon.png", "file:/tmp/icon.png", "jar:file:/app.jar!/icon.png", "classpath:/icon.png",
            "gopher://shop.example/", "ftp://shop.example/icon.png", "data:image/png;base64,AAAA", "/icon.png", "",
            "http://shop.example:8080/", "http://shop.example:81/", "https://shop.example:8443/",
            "http://user@shop.example/", "http://user:pass@shop.example/", "http://shop.example\\@intranet.example/",
            "http://boulanger", "https://kodak/", "http://https:/shop.example", "http://localhost/",
            "http://localhost./", "http://[::1]/", "http://2130706433/"})
    void refusesAUrlWithoutLookingItsHostUp(String url) {
        assertThatThrownBy(() -> client.page(url)).isInstanceOf(RefusedUrlException.class);
        assertThatThrownBy(() -> client.icon(url)).isInstanceOf(RefusedUrlException.class);
        assertThat(web.lookups).isEmpty();
        assertThat(web.connections).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "127.0.0.1", "10.0.0.1", "172.17.0.1", "192.168.1.1", "169.254.1.1", "100.64.0.1", "0.0.0.0",
            "224.0.0.1", "::1", "fd00::1", "fe80::1", "ff02::1", "::ffff:127.0.0.1", "::127.0.0.1",
            "64:ff9b::a00:1", "2002:a00:1::1"})
    void refusesAHostWithAnAddressThatIsNotPublic(String address) {
        web.host("one.example", address).host("several.example", PUBLIC_IP, address);

        for (String host : new String[] {"one.example", "several.example"}) {
            assertThatThrownBy(() -> client.page("http://" + host + "/")).isInstanceOf(RefusedUrlException.class);
            assertThatThrownBy(() -> client.icon("https://" + host + "/")).isInstanceOf(RefusedUrlException.class);
        }
        assertThat(web.connections).isEmpty();
        assertThat(web.requests).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://127.0.0.1/", "http://127.1/", "http://10.1/", "https://169.254.1.1/",
            "http://[::ffff:127.0.0.1]/", "http://[::127.0.0.1]/"})
    void refusesAddressesWrittenInTheUrlWithTheSystemResolver(String url) {
        assertThatThrownBy(() -> new PublicWebClient(Duration.ofSeconds(5)).page(url))
                .isInstanceOf(RefusedUrlException.class);
    }

    @Test
    void followsTheRedirectsOfAnIcon() throws IOException {
        web.redirect("shop.example/favicon.ico", "/img/favicon.ico")
                .redirect("shop.example/img/favicon.ico", "http://cdn.example/icon.png")
                .page("cdn.example/icon.png", ICON);

        assertThat(client.icon("http://shop.example/favicon.ico")).isEqualTo(ICON);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://intranet.example/icon.png", "//intranet.example/icon.png", "http://127.0.0.1/icon.png",
            "http://shop.example:8080/icon.png", "http://user@shop.example/icon.png"})
    void checksEachRedirect(String location) {
        web.host("127.0.0.1", "127.0.0.1").redirect("shop.example/favicon.ico", location);

        assertThatThrownBy(() -> client.icon("http://shop.example/favicon.ico"))
                .isInstanceOf(RefusedUrlException.class);
        assertThat(web.connections).containsExactly("shop.example:80");
        assertThat(web.requests).containsExactly("shop.example/favicon.ico");
    }

    @Test
    void checksARedirectToAnotherScheme() {
        web.redirect("shop.example/favicon.ico", "file:///tmp/icon.png");

        assertThatThrownBy(() -> client.icon("http://shop.example/favicon.ico"))
                .isInstanceOf(RefusedUrlException.class);
    }

    @Test
    void stopsAfterFiveRedirects() {
        IntStream.range(0, 10).forEach(i -> web.redirect("shop.example/" + i, "/" + (i + 1)));

        assertThatThrownBy(() -> client.icon("http://shop.example/0")).isInstanceOf(IOException.class);
        assertThat(web.requests).hasSize(6);
    }

    @Test
    void doesNotFollowTheRedirectOfAPage() {
        web.redirect("shop.example/", "http://cdn.example/");

        assertThatThrownBy(() -> client.page("http://shop.example/")).hasMessageContaining("302");
        assertThat(web.requests).containsExactly("shop.example/");
    }

    @Test
    void boundsTheSizes() throws IOException {
        web.page("shop.example/", new byte[PublicWebClient.MAX_PAGE_BYTES + 10])
                .page("shop.example/largest.ico", new byte[PublicWebClient.MAX_ICON_BYTES])
                .page("shop.example/larger.ico", new byte[PublicWebClient.MAX_ICON_BYTES + 1]);

        assertThat(client.page("http://shop.example/")).hasSize(PublicWebClient.MAX_PAGE_BYTES);
        assertThat(client.icon("http://shop.example/largest.ico")).hasSize(PublicWebClient.MAX_ICON_BYTES);
        assertThatThrownBy(() -> client.icon("http://shop.example/larger.ico")).hasMessageContaining("larger");
    }

    @Test
    void boundsTheWholeDurationOfASlowBody() {
        web.page("shop.example/slow.ico", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (var body = exchange.getResponseBody()) {
                for (int i = 0; i < 100; i++) {
                    body.write(1);
                    body.flush();
                    Thread.sleep(100);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        PublicWebClient hurried = web.client(Duration.ofMillis(500));

        long start = System.nanoTime();
        assertThatThrownBy(() -> hurried.icon("http://shop.example/slow.ico")).isInstanceOf(IOException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    }
}
